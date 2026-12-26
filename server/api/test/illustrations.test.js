import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { buildApp } from '../src/server.js';
import { parseImageDimensions, validateIllustrationImage } from '../src/domain/imageInspector.js';
import { cleanupOrphanBlobs, writeBlobAtomically } from '../src/domain/illustrationStorage.js';
import { computeIncrementalPlan, scanIllustrationDirectory } from '../scripts/upload-illustrations.mjs';
import { getPresetCatalog } from '../src/routes/presets.js';

function makePng(width, height) {
  const ihdr = Buffer.alloc(25);
  ihdr.write('IHDR', 0, 'ascii');
  ihdr.writeUInt32BE(width, 4);
  ihdr.writeUInt32BE(height, 8);
  ihdr[12] = 8;
  ihdr[13] = 2;
  // Simplified minimal PNG header + IHDR chunk (validates magic + IHDR bounds)
  const buf = Buffer.alloc(33);
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]).copy(buf, 0);
  buf.writeUInt32BE(13, 8);
  ihdr.copy(buf, 12);
  return buf;
}

function makeJpeg(width, height) {
  // SOI + APP0(4 bytes) + SOF0(width,height) + EOI
  return Buffer.from([
    0xff, 0xd8,
    0xff, 0xe0, 0x00, 0x04, 0x00, 0x00,
    0xff, 0xc0, 0x00, 0x11, 0x08,
    (height >> 8) & 0xff, height & 0xff,
    (width >> 8) & 0xff, width & 0xff,
    0x03, 0x01, 0x11, 0x00, 0x02, 0x11, 0x01, 0x03, 0x11, 0x01,
    0xff, 0xd9,
  ]);
}

function makeWebpVp8(width, height) {
  const buf = Buffer.alloc(30);
  buf.write('RIFF', 0, 'ascii');
  buf.writeUInt32LE(22, 4);
  buf.write('WEBP', 8, 'ascii');
  buf.write('VP8 ', 12, 'ascii');
  buf.writeUInt32LE(10, 16);
  buf[23] = 0x9d;
  buf[24] = 0x01;
  buf[25] = 0x2a;
  buf.writeUInt16LE(width & 0x3fff, 26);
  buf.writeUInt16LE(height & 0x3fff, 28);
  return buf;
}

function makeWebpVp8L(width, height) {
  const buf = Buffer.alloc(25);
  buf.write('RIFF', 0, 'ascii');
  buf.writeUInt32LE(17, 4);
  buf.write('WEBP', 8, 'ascii');
  buf.write('VP8L', 12, 'ascii');
  buf.writeUInt32LE(5, 16);
  buf[20] = 0x2f;
  const packed = (((height - 1) & 0x3fff) << 14) | ((width - 1) & 0x3fff);
  buf[21] = packed & 0xff;
  buf[22] = (packed >>> 8) & 0xff;
  buf[23] = (packed >>> 16) & 0xff;
  buf[24] = (packed >>> 24) & 0xff;
  return buf;
}

function makeWebpVp8X(width, height) {
  const buf = Buffer.alloc(30);
  buf.write('RIFF', 0, 'ascii');
  buf.writeUInt32LE(22, 4);
  buf.write('WEBP', 8, 'ascii');
  buf.write('VP8X', 12, 'ascii');
  buf.writeUInt32LE(10, 16);
  const w = width - 1;
  const h = height - 1;
  buf[24] = w & 0xff;
  buf[25] = (w >> 8) & 0xff;
  buf[26] = (w >> 16) & 0xff;
  buf[27] = h & 0xff;
  buf[28] = (h >> 8) & 0xff;
  buf[29] = (h >> 16) & 0xff;
  return buf;
}

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

function createIllustrationsMockPrisma() {
  const users = [{ id: 'user_1', email: 'parent@example.com', passwordHash: 'hash' }];
  const blobs = new Map(); // sha256 -> row
  const sets = new Map(); // presetCode -> set row
  const frames = []; // { id, setId, sceneIndex, lineIndex, captionText, blobSha256, createdAt, updatedAt }
  let seq = 1;

  function hydrateSet(set, include) {
    if (!set) return null;
    const copy = { ...set };
    if (include?.frames) {
      let matched = frames.filter((f) => f.setId === set.id);
      if (include.frames.where?.sceneIndex !== undefined) {
        matched = matched.filter((f) => f.sceneIndex === include.frames.where.sceneIndex);
      }
      matched.sort((a, b) => a.sceneIndex - b.sceneIndex);
      copy.frames = matched.map((f) => ({
        ...f,
        ...(include.frames.include?.blob ? { blob: blobs.get(f.blobSha256) || null } : {}),
      }));
    }
    return copy;
  }

  const prisma = {
    user: {
      findUnique: async ({ where }) => users.find((u) => u.id === where.id || u.email === where.email) || null,
    },
    illustrationBlob: {
      findUnique: async ({ where }) => blobs.get(where.sha256) || null,
      findMany: async ({ where }) => {
        const list = [...blobs.values()];
        if (where?.sha256?.in) {
          const set = new Set(where.sha256.in);
          return list.filter((b) => set.has(b.sha256));
        }
        if (where?.frames?.none && where?.createdAt?.lt) {
          const referenced = new Set(frames.map((f) => f.blobSha256));
          return list.filter((b) => !referenced.has(b.sha256) && b.createdAt < where.createdAt.lt);
        }
        return list;
      },
      upsert: async ({ where, create, update }) => {
        const existing = blobs.get(where.sha256);
        if (existing) {
          const updated = { ...existing, ...update };
          blobs.set(where.sha256, updated);
          return updated;
        }
        const created = { ...create, createdAt: new Date() };
        blobs.set(where.sha256, created);
        return created;
      },
      delete: async ({ where }) => {
        const referenced = frames.some((f) => f.blobSha256 === where.sha256);
        if (referenced) throw new Error('Foreign key constraint');
        blobs.delete(where.sha256);
      },
    },
    poemIllustrationSet: {
      findUnique: async ({ where, include }) => {
        const row = where.presetCode
          ? sets.get(where.presetCode)
          : [...sets.values()].find((s) => s.id === where.id) || null;
        return hydrateSet(row, include);
      },
      findMany: async ({ where, include }) => {
        let list = [...sets.values()];
        if (where?.scope) list = list.filter((s) => s.scope === where.scope);
        if (where?.presetCode?.in) {
          const allowed = new Set(where.presetCode.in);
          list = list.filter((s) => allowed.has(s.presetCode));
        }
        list.sort((a, b) => a.presetCode.localeCompare(b.presetCode));
        return list.map((s) => hydrateSet(s, include));
      },
      create: async ({ data }) => {
        const now = new Date();
        const setRow = {
          id: `set_${seq++}`,
          scope: data.scope || 'PRESET',
          presetCode: data.presetCode,
          poemId: null,
          manifestVersion: data.manifestVersion ?? 1,
          frameCount: data.frameCount,
          contentHash: data.contentHash,
          styleTag: data.styleTag ?? null,
          publishedAt: data.publishedAt || now,
          createdAt: now,
          updatedAt: now,
        };
        sets.set(setRow.presetCode, setRow);
        for (const f of data.frames?.create || []) {
          frames.push({
            id: `frm_${seq++}`,
            setId: setRow.id,
            ...f,
            createdAt: now,
            updatedAt: now,
          });
        }
        return setRow;
      },
      updateMany: async ({ where, data }) => {
        const found = [...sets.values()].find(
          (s) => s.id === where.id && (where.manifestVersion === undefined || s.manifestVersion === where.manifestVersion)
        );
        if (!found) return { count: 0 };
        Object.assign(found, data, { updatedAt: new Date() });
        return { count: 1 };
      },
      deleteMany: async ({ where }) => {
        const target = sets.get(where.presetCode);
        if (!target) return { count: 0 };
        sets.delete(where.presetCode);
        for (let i = frames.length - 1; i >= 0; i -= 1) {
          if (frames[i].setId === target.id) frames.splice(i, 1);
        }
        return { count: 1 };
      },
    },
    poemIllustrationFrame: {
      deleteMany: async ({ where }) => {
        let count = 0;
        for (let i = frames.length - 1; i >= 0; i -= 1) {
          if (frames[i].setId === where.setId) {
            frames.splice(i, 1);
            count += 1;
          }
        }
        return { count };
      },
      createMany: async ({ data }) => {
        const now = new Date();
        for (const row of data) {
          frames.push({ id: `frm_${seq++}`, ...row, createdAt: now, updatedAt: now });
        }
        return { count: data.length };
      },
    },
    $transaction: async (fn) => fn(prisma),
  };

  return { prisma, blobs, sets, frames };
}

test('imageInspector：JPEG/PNG/WebP 解析与畸形流防御', () => {
  assert.deepEqual(parseImageDimensions(makePng(1280, 720), 'image/png'), { width: 1280, height: 720 });
  assert.deepEqual(parseImageDimensions(makeJpeg(1600, 900), 'image/jpeg'), { width: 1600, height: 900 });
  assert.deepEqual(parseImageDimensions(makeWebpVp8(1664, 936), 'image/webp'), { width: 1664, height: 936 });
  assert.deepEqual(parseImageDimensions(makeWebpVp8L(1664, 936), 'image/webp'), { width: 1664, height: 936 });
  assert.deepEqual(parseImageDimensions(makeWebpVp8X(1664, 936), 'image/webp'), { width: 1664, height: 936 });

  // 畸形 JPEG：0 长度段与无限 0xFF 填充不死循环
  const zeroLenJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x00, 0xff, 0xd9]);
  assert.equal(parseImageDimensions(zeroLenJpeg, 'image/jpeg'), null);

  const ffFlood = Buffer.concat([Buffer.from([0xff, 0xd8]), Buffer.alloc(5000, 0xff)]);
  assert.equal(parseImageDimensions(ffFlood, 'image/jpeg'), null);

  // 截断 WebP 头安全返回 null
  assert.equal(parseImageDimensions(makeWebpVp8L(1664, 936).subarray(0, 22), 'image/webp'), null);

  // 竖图与超大体积拦截
  assert.throws(() => validateIllustrationImage(makePng(720, 1280)), { error: 'INVALID_ASPECT_RATIO' });
  const fakeHuge = Buffer.concat([makePng(1280, 720), Buffer.alloc(1_600_000)]);
  assert.throws(() => validateIllustrationImage(fakeHuge), { error: 'ILLUSTRATION_TOO_LARGE' });
});

test('illustrations API：管理鉴权(503/401)、Blob 上传校验、原子发布、Manifest 304 与流式下载', async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), 'poetry-illu-test-'));
  const prevStorage = process.env.ILLUSTRATIONS_STORAGE_DIR;
  const prevToken = process.env.ILLUSTRATION_ADMIN_TOKEN;
  process.env.ILLUSTRATIONS_STORAGE_DIR = tmpDir;
  delete process.env.ILLUSTRATION_ADMIN_TOKEN;

  const { prisma } = createIllustrationsMockPrisma();
  const app = await buildApp({ prisma, logger: false });

  try {
    // 1. 未配置管理 Token 时 fail-closed 返回 503
    const disabledRes = await app.inject({
      method: 'GET',
      url: '/api/v1/admin/illustrations/DBJ-002',
    });
    assert.equal(disabledRes.statusCode, 503);
    assert.equal(disabledRes.json().error, 'ADMIN_UPLOAD_DISABLED');

    // 2. 配置 Token 后校验 401 与 200
    process.env.ILLUSTRATION_ADMIN_TOKEN = 'secret-admin-token-123';
    const unauthRes = await app.inject({
      method: 'GET',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'wrong-token' },
    });
    assert.equal(unauthRes.statusCode, 401);

    const statusRes = await app.inject({
      method: 'GET',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
    });
    assert.equal(statusRes.statusCode, 200);
    assert.equal(statusRes.json().exists, false);
    assert.equal(statusRes.json().expectedFrameCount, 4);

    // 3. 路径穿越或未知 presetCode 返回 404
    const badPresetRes = await app.inject({
      method: 'GET',
      url: '/api/v1/admin/illustrations/..%2Fetc',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
    });
    assert.equal(badPresetRes.statusCode, 404);

    // 4. 伪造图片 / 竖图 / SHA256 不匹配拦截
    const fakeTxt = Buffer.from('not-an-image-at-all-123456');
    const badImgRes = await app.inject({
      method: 'PUT',
      url: `/api/v1/admin/illustrations/blobs/${sha256(fakeTxt)}`,
      headers: { 'x-admin-token': 'secret-admin-token-123', 'content-type': 'image/jpeg' },
      payload: fakeTxt,
    });
    assert.equal(badImgRes.statusCode, 400);
    assert.equal(badImgRes.json().error, 'INVALID_IMAGE');

    const portrait = makePng(640, 1080);
    const portraitRes = await app.inject({
      method: 'PUT',
      url: `/api/v1/admin/illustrations/blobs/${sha256(portrait)}`,
      headers: { 'x-admin-token': 'secret-admin-token-123', 'content-type': 'image/png' },
      payload: portrait,
    });
    assert.equal(portraitRes.statusCode, 400);
    assert.equal(portraitRes.json().error, 'INVALID_ASPECT_RATIO');

    const validImg0 = makeJpeg(1664, 936);
    const mismatchRes = await app.inject({
      method: 'PUT',
      url: `/api/v1/admin/illustrations/blobs/${'0'.repeat(64)}`,
      headers: { 'x-admin-token': 'secret-admin-token-123', 'content-type': 'image/jpeg' },
      payload: validImg0,
    });
    assert.equal(mismatchRes.statusCode, 400);
    assert.equal(mismatchRes.json().error, 'SHA256_MISMATCH');

    // 5. 上传 4 张 DBJ-002《画》合法图片并验证重复幂等
    const imgs = [
      makeJpeg(1664, 936),
      makePng(1280, 720),
      makeWebpVp8(1600, 900),
      makeWebpVp8L(1536, 864),
    ];
    const shas = imgs.map((buf) => sha256(buf));

    for (let i = 0; i < imgs.length; i += 1) {
      const mime = i === 0 ? 'image/jpeg' : i === 1 ? 'image/png' : 'image/webp';
      const up1 = await app.inject({
        method: 'PUT',
        url: `/api/v1/admin/illustrations/blobs/${shas[i]}`,
        headers: { 'x-admin-token': 'secret-admin-token-123', 'content-type': mime },
        payload: imgs[i],
      });
      assert.equal(up1.statusCode, 201);
      assert.equal(up1.json().alreadyExists, false);
    }

    const dupUp = await app.inject({
      method: 'PUT',
      url: `/api/v1/admin/illustrations/blobs/${shas[0]}`,
      headers: { 'x-admin-token': 'secret-admin-token-123', 'content-type': 'image/jpeg' },
      payload: imgs[0],
    });
    assert.equal(dupUp.statusCode, 200);
    assert.equal(dupUp.json().alreadyExists, true);

    // 6. 帧数不匹配 / 缺失 Blob 拦截
    const countMismatch = await app.inject({
      method: 'PUT',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
      payload: {
        frames: [{ sceneIndex: 0, lineIndex: 0, sha256: shas[0] }],
      },
    });
    assert.equal(countMismatch.statusCode, 400);
    assert.equal(countMismatch.json().error, 'FRAME_COUNT_MISMATCH');

    const missingBlob = await app.inject({
      method: 'PUT',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
      payload: {
        frames: [
          { sceneIndex: 0, lineIndex: 0, sha256: shas[0] },
          { sceneIndex: 1, lineIndex: 1, sha256: shas[1] },
          { sceneIndex: 2, lineIndex: 2, sha256: shas[2] },
          { sceneIndex: 3, lineIndex: 3, sha256: 'f'.repeat(64) },
        ],
      },
    });
    assert.equal(missingBlob.statusCode, 400);
    assert.equal(missingBlob.json().error, 'MISSING_BLOB');

    // 7. 原子发布与同内容幂等
    const publishPayload = {
      styleTag: 'ink-v1',
      frames: shas.map((s, idx) => ({ sceneIndex: idx, lineIndex: idx, sha256: s })),
    };
    const pub1 = await app.inject({
      method: 'PUT',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
      payload: publishPayload,
    });
    assert.equal(pub1.statusCode, 200);
    assert.equal(pub1.json().changed, true);
    assert.equal(pub1.json().manifestVersion, 1);

    const pubSame = await app.inject({
      method: 'PUT',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
      payload: publishPayload,
    });
    assert.equal(pubSame.statusCode, 200);
    assert.equal(pubSame.json().changed, false);
    assert.equal(pubSame.json().manifestVersion, 1);

    // 8. 客户端 JWT 鉴权、清单 ETag 304 与流式下载
    const noJwt = await app.inject({ method: 'GET', url: '/api/v1/illustrations/manifest' });
    assert.equal(noJwt.statusCode, 401);

    const userToken = app.jwt.sign({ sub: 'user_1', email: 'parent@example.com' });
    const manifestRes = await app.inject({
      method: 'GET',
      url: '/api/v1/illustrations/manifest',
      headers: { authorization: `Bearer ${userToken}` },
    });
    assert.equal(manifestRes.statusCode, 200);
    const manifestBody = manifestRes.json();
    assert.equal(manifestBody.sets.length, 1);
    assert.equal(manifestBody.sets[0].presetCode, 'DBJ-002');
    assert.equal(manifestBody.sets[0].frames[0].captionText, '远看山有色，');

    const manifest304 = await app.inject({
      method: 'GET',
      url: '/api/v1/illustrations/manifest',
      headers: {
        authorization: `Bearer ${userToken}`,
        'if-none-match': manifestRes.headers.etag,
      },
    });
    assert.equal(manifest304.statusCode, 304);

    const dlRes = await app.inject({
      method: 'GET',
      url: '/api/v1/illustrations/DBJ-002/2',
      headers: { authorization: `Bearer ${userToken}` },
    });
    assert.equal(dlRes.statusCode, 200);
    assert.equal(dlRes.headers['content-type'], 'image/webp');
    assert.equal(dlRes.headers['x-content-type-options'], 'nosniff');
    assert.equal(dlRes.headers['x-illustration-sha256'], shas[2]);
    assert.deepEqual(dlRes.rawPayload, imgs[2]);

    const dl304 = await app.inject({
      method: 'GET',
      url: '/api/v1/illustrations/DBJ-002/2',
      headers: {
        authorization: `Bearer ${userToken}`,
        'if-none-match': dlRes.headers.etag,
      },
    });
    assert.equal(dl304.statusCode, 304);

    // 9. 下线与孤儿 Blob 宽限清理
    const delRes = await app.inject({
      method: 'DELETE',
      url: '/api/v1/admin/illustrations/DBJ-002',
      headers: { 'x-admin-token': 'secret-admin-token-123' },
    });
    assert.equal(delRes.statusCode, 200);
    assert.equal(delRes.json().deleted, true);

    const dlAfterDel = await app.inject({
      method: 'GET',
      url: '/api/v1/illustrations/DBJ-002/2',
      headers: { authorization: `Bearer ${userToken}` },
    });
    assert.equal(dlAfterDel.statusCode, 404);

    // 宽限期内不删，graceMs=0 立即删孤儿文件
    const keepOrphan = await cleanupOrphanBlobs(prisma, tmpDir, 3_600_000);
    assert.equal(keepOrphan.deletedCount, 0);
    const gcOrphan = await cleanupOrphanBlobs(prisma, tmpDir, 0);
    assert.equal(gcOrphan.deletedCount, 4);
  } finally {
    await app.close();
    await fs.rm(tmpDir, { recursive: true, force: true });
    if (prevStorage === undefined) delete process.env.ILLUSTRATIONS_STORAGE_DIR;
    else process.env.ILLUSTRATIONS_STORAGE_DIR = prevStorage;
    if (prevToken === undefined) delete process.env.ILLUSTRATION_ADMIN_TOKEN;
    else process.env.ILLUSTRATION_ADMIN_TOKEN = prevToken;
  }
});

test('upload-illustrations CLI：目录扫描校验、缺帧拦截与增量计划计算', async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), 'poetry-cli-test-'));
  try {
    const poems = getPresetCatalog().poems;
    const dbj002 = path.join(tmpDir, 'DBJ-002');
    const dbj003 = path.join(tmpDir, 'DBJ-003');
    await fs.mkdir(dbj002, { recursive: true });
    await fs.mkdir(dbj003, { recursive: true });

    // DBJ-002 放齐 4 帧合规图，另放 .DS_Store 应忽略
    const imgs = [makeJpeg(1664, 936), makePng(1280, 720), makeWebpVp8(1600, 900), makeWebpVp8X(1536, 864)];
    await fs.writeFile(path.join(dbj002, '.DS_Store'), 'junk');
    await fs.writeFile(path.join(dbj002, '01_a.jpg'), imgs[0]);
    await fs.writeFile(path.join(dbj002, '02_b.png'), imgs[1]);
    await fs.writeFile(path.join(dbj002, '03_c.webp'), imgs[2]);
    await fs.writeFile(path.join(dbj002, '04_d.webp'), imgs[3]);

    // DBJ-003 故意只放 3 帧（少 1 帧）
    await fs.writeFile(path.join(dbj003, '01_a.jpg'), imgs[0]);
    await fs.writeFile(path.join(dbj003, '02_b.jpg'), imgs[0]);
    await fs.writeFile(path.join(dbj003, '03_c.jpg'), imgs[0]);

    const scanned = await scanIllustrationDirectory(tmpDir, poems);
    assert.equal(scanned.length, 2);

    const res002 = scanned.find((s) => s.presetCode === 'DBJ-002');
    assert.equal(res002.valid, true);
    assert.equal(res002.frames.length, 4);

    const res003 = scanned.find((s) => s.presetCode === 'DBJ-003');
    assert.equal(res003.valid, false);
    assert.match(res003.error, /共 4 句/);

    // 增量对比：全一致时跳过，改 1 帧时只传那 1 帧
    const remoteAllSame = {
      exists: true,
      frames: res002.frames.map((f) => ({ sceneIndex: f.sceneIndex, sha256: f.sha256 })),
    };
    assert.deepEqual(computeIncrementalPlan(res002.frames, remoteAllSame), {
      needsPublish: false,
      blobsToUpload: [],
    });

    const remoteOneChanged = {
      exists: true,
      frames: res002.frames.map((f, i) => ({
        sceneIndex: f.sceneIndex,
        sha256: i === 2 ? '0'.repeat(64) : f.sha256,
      })),
    };
    const diffPlan = computeIncrementalPlan(res002.frames, remoteOneChanged);
    assert.equal(diffPlan.needsPublish, true);
    assert.equal(diffPlan.blobsToUpload.length, 1);
    assert.equal(diffPlan.blobsToUpload[0].sceneIndex, 2);
  } finally {
    await fs.rm(tmpDir, { recursive: true, force: true });
  }
});
