import crypto from 'node:crypto';
import fs from 'node:fs';
import { getPresetCatalog } from './presets.js';
import { validateIllustrationImage } from '../domain/imageInspector.js';
import {
  buildBlobStoragePath,
  cleanupOrphanBlobs,
  fileExistsReadable,
  getIllustrationsStorageRoot,
  resolveSafeBlobPath,
  writeBlobAtomically,
} from '../domain/illustrationStorage.js';
import { ValidationError } from '../domain/validators.js';

const PRESET_CODE_RE = /^[A-Z0-9_-]{1,32}$/;
const SHA256_RE = /^[a-f0-9]{64}$/;

function verifyAdminToken(request, reply) {
  const expected = String(process.env.ILLUSTRATION_ADMIN_TOKEN || '').trim();
  if (!expected) {
    reply.code(503).send({
      error: 'ADMIN_UPLOAD_DISABLED',
      message: '服务端未配置 ILLUSTRATION_ADMIN_TOKEN，已禁止管理上传',
    });
    return false;
  }
  const provided = String(request.headers['x-admin-token'] || '');
  if (!provided) {
    reply.code(401).send({ error: 'UNAUTHORIZED_ADMIN', message: '缺少管理凭证' });
    return false;
  }
  const expectedHash = crypto.createHash('sha256').update(expected).digest();
  const providedHash = crypto.createHash('sha256').update(provided).digest();
  if (!crypto.timingSafeEqual(expectedHash, providedHash)) {
    reply.code(401).send({ error: 'UNAUTHORIZED_ADMIN', message: '管理凭证无效' });
    return false;
  }
  return true;
}

function findPresetPoem(presetCode) {
  if (!PRESET_CODE_RE.test(String(presetCode || ''))) return null;
  return getPresetCatalog().poems.find((p) => p.presetCode === presetCode) || null;
}

function computeContentHash(frames) {
  const canonical = frames
    .map((f) => `${f.sceneIndex}:${f.lineIndex}:${f.sha256}`)
    .join('|');
  return crypto.createHash('sha256').update(canonical).digest('hex');
}

function computeManifestEtag(sets) {
  if (!sets.length) return 'empty-v1';
  const sorted = [...sets].sort((a, b) => a.presetCode.localeCompare(b.presetCode));
  const payload = sorted
    .map((s) => `${s.presetCode}:${s.manifestVersion}:${s.contentHash}`)
    .join('|');
  return crypto.createHash('sha256').update(payload).digest('hex').slice(0, 32);
}

function matchesIfNoneMatch(headerVal, etagValue) {
  const raw = String(headerVal || '').trim();
  if (!raw) return false;
  const quoted = `"${etagValue}"`;
  return raw === quoted || raw === etagValue || raw === `W/${quoted}`;
}

export async function illustrationsRoutes(app) {
  // 作用域隔离：仅在本插件路由中支持最大 2MB 的图片二进制流
  app.addContentTypeParser(
    /^image\/(jpeg|png|webp)(\s*;.*)?$/i,
    { parseAs: 'buffer', bodyLimit: 2 * 1024 * 1024 },
    (req, body, done) => done(null, body)
  );

  // 1. 查询单首诗云端绘本状态（管理通道）
  app.get('/api/v1/admin/illustrations/:presetCode', async (request, reply) => {
    if (!verifyAdminToken(request, reply)) return;
    const { presetCode } = request.params;
    const preset = findPresetPoem(presetCode);
    if (!preset) {
      return reply.code(404).send({ error: 'PRESET_NOT_FOUND', message: '未找到对应预置古诗' });
    }

    const existing = await app.prisma.poemIllustrationSet.findUnique({
      where: { presetCode },
      include: {
        frames: {
          orderBy: { sceneIndex: 'asc' },
          include: { blob: true },
        },
      },
    });

    if (!existing) {
      return {
        exists: false,
        presetCode,
        title: preset.title,
        expectedFrameCount: preset.contentLines.length,
        manifestVersion: 0,
        contentHash: null,
        frames: [],
      };
    }

    return {
      exists: true,
      presetCode,
      title: preset.title,
      expectedFrameCount: preset.contentLines.length,
      manifestVersion: existing.manifestVersion,
      contentHash: existing.contentHash,
      styleTag: existing.styleTag ?? null,
      updatedAt: existing.updatedAt?.toISOString() ?? null,
      frames: existing.frames.map((f) => ({
        sceneIndex: f.sceneIndex,
        lineIndex: f.lineIndex,
        captionText: f.captionText,
        sha256: f.blobSha256,
        mimeType: f.blob?.mimeType ?? null,
        sizeBytes: f.blob?.sizeBytes ?? null,
        width: f.blob?.width ?? null,
        height: f.blob?.height ?? null,
      })),
    };
  });

  // 2. 内容寻址上传单张图片 Blob（管理通道）
  app.put('/api/v1/admin/illustrations/blobs/:sha256', async (request, reply) => {
    if (!verifyAdminToken(request, reply)) return;
    const targetSha = String(request.params.sha256 || '').toLowerCase();
    if (!SHA256_RE.test(targetSha)) {
      return reply.code(400).send({ error: 'INVALID_SHA256', message: 'sha256 格式非法' });
    }

    const contentType = String(request.headers['content-type'] || '');
    if (!/^image\/(jpeg|png|webp)(\s*;.*)?$/i.test(contentType)) {
      return reply.code(415).send({ error: 'UNSUPPORTED_MEDIA_TYPE', message: '仅支持 JPG、PNG 或 WebP 图片' });
    }

    const buf = request.body;
    let inspected;
    try {
      inspected = validateIllustrationImage(buf);
    } catch (err) {
      if (err instanceof ValidationError) {
        return reply.code(err.statusCode).send({ error: err.error, message: err.message });
      }
      throw err;
    }

    const actualSha = crypto.createHash('sha256').update(buf).digest('hex');
    if (actualSha !== targetSha) {
      return reply.code(400).send({
        error: 'SHA256_MISMATCH',
        message: '上传图片的 sha256 与路径参数不一致',
      });
    }

    const storageRoot = getIllustrationsStorageRoot();
    const existingBlob = await app.prisma.illustrationBlob.findUnique({
      where: { sha256: targetSha },
    });
    if (existingBlob) {
      const absExisting = resolveSafeBlobPath(storageRoot, existingBlob.storagePath);
      if (await fileExistsReadable(absExisting)) {
        return reply.code(200).send({
          ok: true,
          alreadyExists: true,
          sha256: existingBlob.sha256,
          mimeType: existingBlob.mimeType,
          sizeBytes: existingBlob.sizeBytes,
          width: existingBlob.width,
          height: existingBlob.height,
        });
      }
    }

    const storagePath = buildBlobStoragePath(targetSha, inspected.mimeType);
    await writeBlobAtomically(storageRoot, storagePath, buf);

    const saved = await app.prisma.illustrationBlob.upsert({
      where: { sha256: targetSha },
      create: {
        sha256: targetSha,
        mimeType: inspected.mimeType,
        sizeBytes: inspected.sizeBytes,
        width: inspected.width,
        height: inspected.height,
        storagePath,
      },
      update: {
        mimeType: inspected.mimeType,
        sizeBytes: inspected.sizeBytes,
        width: inspected.width,
        height: inspected.height,
        storagePath,
      },
    });

    return reply.code(201).send({
      ok: true,
      alreadyExists: false,
      sha256: saved.sha256,
      mimeType: saved.mimeType,
      sizeBytes: saved.sizeBytes,
      width: saved.width,
      height: saved.height,
    });
  });

  // 3. 原子发布 / 更新整首古诗绘本集（管理通道）
  app.put('/api/v1/admin/illustrations/:presetCode', async (request, reply) => {
    if (!verifyAdminToken(request, reply)) return;
    const { presetCode } = request.params;
    const preset = findPresetPoem(presetCode);
    if (!preset) {
      return reply.code(404).send({ error: 'PRESET_NOT_FOUND', message: '未找到对应预置古诗' });
    }

    const body = request.body || {};
    const rawFrames = Array.isArray(body.frames) ? body.frames : null;
    if (!rawFrames) {
      return reply.code(400).send({ error: 'INVALID_INPUT', message: '缺少 frames 数组' });
    }

    const expectedCount = preset.contentLines.length;
    if (rawFrames.length !== expectedCount) {
      return reply.code(400).send({
        error: 'FRAME_COUNT_MISMATCH',
        message: `《${preset.title}》共 ${expectedCount} 句，必须提交 ${expectedCount} 张图（当前 ${rawFrames.length} 张）`,
        expectedFrameCount: expectedCount,
        actualFrameCount: rawFrames.length,
      });
    }

    const normalizedFrames = rawFrames.map((item) => ({
      sceneIndex: item?.sceneIndex,
      lineIndex: item?.lineIndex,
      sha256: String(item?.sha256 || '').toLowerCase(),
    }));

    normalizedFrames.sort((a, b) => Number(a.sceneIndex) - Number(b.sceneIndex));
    for (let i = 0; i < normalizedFrames.length; i += 1) {
      const f = normalizedFrames[i];
      if (!Number.isInteger(f.sceneIndex) || !Number.isInteger(f.lineIndex) || f.sceneIndex !== i || f.lineIndex !== i) {
        return reply.code(400).send({
          error: 'INVALID_SCENE_INDEX',
          message: `分镜序号与行号必须连续且为 0..${expectedCount - 1}`,
        });
      }
      if (!SHA256_RE.test(f.sha256)) {
        return reply.code(400).send({
          error: 'INVALID_SHA256',
          message: `第 ${i} 帧 sha256 格式非法`,
        });
      }
    }

    const storageRoot = getIllustrationsStorageRoot();
    const uniqueShas = [...new Set(normalizedFrames.map((f) => f.sha256))];
    const blobs = await app.prisma.illustrationBlob.findMany({
      where: { sha256: { in: uniqueShas } },
    });
    const blobMap = new Map(blobs.map((b) => [b.sha256, b]));
    const missingShas = [];
    for (const sha of uniqueShas) {
      const blob = blobMap.get(sha);
      if (!blob) {
        missingShas.push(sha);
        continue;
      }
      const absPath = resolveSafeBlobPath(storageRoot, blob.storagePath);
      if (!(await fileExistsReadable(absPath))) {
        missingShas.push(sha);
      }
    }
    if (missingShas.length > 0) {
      return reply.code(400).send({
        error: 'MISSING_BLOB',
        message: '部分图片 Blob 尚未上传或磁盘文件缺失',
        missingShas,
      });
    }

    const normalizedStyleTag =
      typeof body.styleTag === 'string' && body.styleTag.trim() ? body.styleTag.trim().slice(0, 64) : null;
    const contentHash = computeContentHash(normalizedFrames);
    const frameCreateRows = normalizedFrames.map((f) => ({
      sceneIndex: f.sceneIndex,
      lineIndex: f.lineIndex,
      captionText: preset.contentLines[f.lineIndex],
      blobSha256: f.sha256,
    }));

    const result = await app.prisma.$transaction(async (tx) => {
      const existing = await tx.poemIllustrationSet.findUnique({
        where: { presetCode },
      });

      if (existing) {
        if (existing.contentHash === contentHash && (existing.styleTag ?? null) === normalizedStyleTag) {
          return {
            changed: false,
            conflict: false,
            manifestVersion: existing.manifestVersion,
          };
        }
        const updated = await tx.poemIllustrationSet.updateMany({
          where: { id: existing.id, manifestVersion: existing.manifestVersion },
          data: {
            frameCount: expectedCount,
            contentHash,
            styleTag: normalizedStyleTag,
            manifestVersion: existing.manifestVersion + 1,
            publishedAt: new Date(),
          },
        });
        if (updated.count === 0) {
          return { changed: false, conflict: true, manifestVersion: existing.manifestVersion };
        }
        await tx.poemIllustrationFrame.deleteMany({ where: { setId: existing.id } });
        await tx.poemIllustrationFrame.createMany({
          data: frameCreateRows.map((row) => ({ setId: existing.id, ...row })),
        });
        return {
          changed: true,
          conflict: false,
          manifestVersion: existing.manifestVersion + 1,
        };
      }

      const created = await tx.poemIllustrationSet.create({
        data: {
          scope: 'PRESET',
          presetCode,
          manifestVersion: 1,
          frameCount: expectedCount,
          contentHash,
          styleTag: normalizedStyleTag,
          publishedAt: new Date(),
          frames: {
            create: frameCreateRows,
          },
        },
      });
      return {
        changed: true,
        conflict: false,
        manifestVersion: created.manifestVersion,
      };
    });

    if (result.conflict) {
      return reply.code(409).send({
        error: 'CONCURRENT_PUBLISH_CONFLICT',
        message: '检测到并发发布同一首古诗绘本，请重试',
      });
    }

    cleanupOrphanBlobs(app.prisma, storageRoot).catch(() => {});

    return {
      ok: true,
      changed: result.changed,
      presetCode,
      manifestVersion: result.manifestVersion,
      frameCount: expectedCount,
      contentHash,
    };
  });

  // 4. 下线 / 删除单首古诗绘本集（管理通道）
  app.delete('/api/v1/admin/illustrations/:presetCode', async (request, reply) => {
    if (!verifyAdminToken(request, reply)) return;
    const { presetCode } = request.params;
    if (!PRESET_CODE_RE.test(String(presetCode || ''))) {
      return reply.code(400).send({ error: 'INVALID_PRESET_CODE' });
    }

    const del = await app.prisma.poemIllustrationSet.deleteMany({
      where: { presetCode },
    });
    if (del.count > 0) {
      cleanupOrphanBlobs(app.prisma, getIllustrationsStorageRoot()).catch(() => {});
    }

    return {
      ok: true,
      deleted: del.count > 0,
      presetCode,
    };
  });

  // 5. 客户端拉取已发布绘本轻量清单（JWT 鉴权，支持 ETag / 304）
  app.get('/api/v1/illustrations/manifest', { preHandler: [app.authenticate] }, async (request, reply) => {
    const rawFilter = request.query?.presetCodes;
    const filterCodes =
      typeof rawFilter === 'string' && rawFilter.trim().length > 0
        ? rawFilter
            .split(',')
            .map((s) => s.trim())
            .filter((s) => PRESET_CODE_RE.test(s))
        : null;

    const sets = await app.prisma.poemIllustrationSet.findMany({
      where: {
        scope: 'PRESET',
        presetCode: filterCodes && filterCodes.length > 0 ? { in: filterCodes } : { not: null },
      },
      orderBy: { presetCode: 'asc' },
      include: {
        frames: {
          orderBy: { sceneIndex: 'asc' },
          include: { blob: true },
        },
      },
    });

    const manifestEtag = computeManifestEtag(sets);
    if (matchesIfNoneMatch(request.headers['if-none-match'], manifestEtag)) {
      return reply
        .code(304)
        .header('ETag', `"${manifestEtag}"`)
        .header('Cache-Control', 'private, no-cache')
        .send();
    }

    return reply
      .code(200)
      .header('ETag', `"${manifestEtag}"`)
      .header('Cache-Control', 'private, no-cache')
      .send({
        schemaVersion: 1,
        serverTime: new Date().toISOString(),
        manifestEtag,
        sets: sets.map((s) => ({
          presetCode: s.presetCode,
          manifestVersion: s.manifestVersion,
          updatedAt: s.updatedAt?.toISOString() ?? null,
          frames: s.frames.map((f) => ({
            sceneIndex: f.sceneIndex,
            lineIndex: f.lineIndex,
            captionText: f.captionText,
            sha256: f.blobSha256,
            mimeType: f.blob?.mimeType || 'image/jpeg',
            sizeBytes: f.blob?.sizeBytes || 0,
            width: f.blob?.width || 0,
            height: f.blob?.height || 0,
          })),
        })),
      });
  });

  // 6. 客户端按分镜流式下载单张绘本图片（JWT 鉴权，支持 ETag / 304）
  app.get(
    '/api/v1/illustrations/:presetCode/:sceneIndex',
    { preHandler: [app.authenticate] },
    async (request, reply) => {
      const { presetCode, sceneIndex: rawSceneIndex } = request.params;
      if (!PRESET_CODE_RE.test(String(presetCode || ''))) {
        return reply.code(404).send({ error: 'ILLUSTRATION_NOT_FOUND' });
      }
      const sceneIndex = Number(rawSceneIndex);
      if (!Number.isInteger(sceneIndex) || sceneIndex < 0 || sceneIndex > 99) {
        return reply.code(404).send({ error: 'ILLUSTRATION_NOT_FOUND' });
      }

      const set = await app.prisma.poemIllustrationSet.findUnique({
        where: { presetCode },
        include: {
          frames: {
            where: { sceneIndex },
            include: { blob: true },
          },
        },
      });
      const frame = set?.frames?.[0];
      const blob = frame?.blob;
      if (!set || !frame || !blob) {
        return reply.code(404).send({ error: 'ILLUSTRATION_NOT_FOUND' });
      }

      if (matchesIfNoneMatch(request.headers['if-none-match'], blob.sha256)) {
        return reply
          .code(304)
          .header('ETag', `"${blob.sha256}"`)
          .header('Cache-Control', 'private, max-age=86400')
          .send();
      }

      const absPath = resolveSafeBlobPath(getIllustrationsStorageRoot(), blob.storagePath);
      if (!(await fileExistsReadable(absPath))) {
        return reply.code(404).send({ error: 'ILLUSTRATION_NOT_FOUND' });
      }

      return reply
        .code(200)
        .header('Content-Type', blob.mimeType)
        .header('Content-Length', String(blob.sizeBytes))
        .header('ETag', `"${blob.sha256}"`)
        .header('X-Illustration-Sha256', blob.sha256)
        .header('X-Manifest-Version', String(set.manifestVersion))
        .header('Cache-Control', 'private, max-age=86400')
        .header('X-Content-Type-Options', 'nosniff')
        .send(fs.createReadStream(absPath));
    }
  );
}
