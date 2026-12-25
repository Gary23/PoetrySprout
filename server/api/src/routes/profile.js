import crypto from 'node:crypto';
import {
  ValidationError,
  clampClientTimestamp,
  normalizeNickname,
  shouldAcceptClientMutation,
} from '../domain/validators.js';

const MAX_AVATAR_BYTES = 256 * 1024;
const AVATAR_BODY_LIMIT_BYTES = 300 * 1024;

function detectImageMime(buf) {
  if (!Buffer.isBuffer(buf) || buf.length < 12) return null;
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    return 'image/jpeg';
  }
  if (
    buf[0] === 0x89 &&
    buf[1] === 0x50 &&
    buf[2] === 0x4e &&
    buf[3] === 0x47 &&
    buf[4] === 0x0d &&
    buf[5] === 0x0a &&
    buf[6] === 0x1a &&
    buf[7] === 0x0a
  ) {
    return 'image/png';
  }
  if (
    buf.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buf.subarray(8, 12).toString('ascii') === 'WEBP'
  ) {
    return 'image/webp';
  }
  return null;
}

function parseOptionalIntHeader(val) {
  if (val === undefined || val === null || val === '') return -1;
  const n = Number(val);
  return Number.isInteger(n) && n >= 0 ? n : -1;
}

export async function profileRoutes(app) {
  // 严格限定在 profileRoutes 插件作用域内注册二进制图片解析器（含可选参数）
  app.addContentTypeParser(
    /^image\/(jpeg|png|webp)(\s*;.*)?$/i,
    { parseAs: 'buffer', bodyLimit: AVATAR_BODY_LIMIT_BYTES },
    (req, body, done) => done(null, body)
  );

  // 修改孩子名称
  app.patch('/api/v1/profile', { preHandler: [app.authenticate] }, async (request, reply) => {
    const body = request.body || {};
    let nickname;
    try {
      nickname = normalizeNickname(body.nickname);
    } catch (err) {
      if (err instanceof ValidationError) {
        return reply.code(err.statusCode).send({ error: err.error, message: err.message });
      }
      throw err;
    }

    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(body.profileId ? { id: body.profileId } : {}) },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const nowMs = Date.now();
    const baseRevision = Number.isInteger(body.baseRevision) ? body.baseRevision : -1;
    const clientUpdatedAtMs = clampClientTimestamp(body.clientUpdatedAt, nowMs);
    const serverRevision = profile.profileRevision ?? 0;
    const serverCompareMs = profile.profileClientUpdatedAt?.getTime() ?? 0;

    if (
      !shouldAcceptClientMutation({
        serverExists: true,
        serverRevision,
        serverCompareMs,
        baseRevision,
        clientUpdatedAtMs,
      })
    ) {
      return {
        ok: true,
        applied: false,
        reason: 'CONFLICT_SERVER_NEWER',
        profile,
        profileRevision: serverRevision,
      };
    }

    const updated = await app.prisma.childProfile.update({
      where: { id: profile.id },
      data: {
        nickname,
        profileRevision: serverRevision + 1,
        profileClientUpdatedAt: new Date(clientUpdatedAtMs),
      },
    });

    return {
      ok: true,
      applied: true,
      reason: 'APPLIED',
      profile: updated,
      profileRevision: updated.profileRevision,
    };
  });

  // 上传 / 更换孩子头像
  app.put('/api/v1/profile/avatar', { preHandler: [app.authenticate] }, async (request, reply) => {
    const contentType = String(request.headers['content-type'] || '');
    if (!/^image\/(jpeg|png|webp)(\s*;.*)?$/i.test(contentType)) {
      return reply.code(415).send({ error: 'UNSUPPORTED_MEDIA_TYPE', message: '仅支持 JPG、PNG 或 WebP 图片' });
    }
    const buf = request.body;
    if (!Buffer.isBuffer(buf) || buf.length === 0) {
      return reply.code(400).send({ error: 'INVALID_IMAGE', message: '请上传有效的图片文件' });
    }
    if (buf.length > MAX_AVATAR_BYTES) {
      return reply.code(413).send({ error: 'AVATAR_TOO_LARGE', message: '头像图片不能超过 256 KB' });
    }

    const detectedMime = detectImageMime(buf);
    if (!detectedMime) {
      return reply.code(400).send({
        error: 'INVALID_IMAGE',
        message: '仅支持 JPG、PNG 或 WebP 图片',
      });
    }

    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const nowMs = Date.now();
    const baseRevision = parseOptionalIntHeader(request.headers['x-base-revision']);
    const clientUpdatedAtMs = clampClientTimestamp(request.headers['x-client-updated-at'], nowMs);
    const serverRevision = profile.avatarRevision ?? 0;
    const serverCompareMs = profile.avatarUpdatedAt?.getTime() ?? 0;

    if (
      !shouldAcceptClientMutation({
        serverExists: true,
        serverRevision,
        serverCompareMs,
        baseRevision,
        clientUpdatedAtMs,
      })
    ) {
      return {
        ok: true,
        applied: false,
        reason: 'CONFLICT_SERVER_NEWER',
        avatarSha256: profile.avatarSha256 ?? null,
        avatarRevision: serverRevision,
        avatarUpdatedAt: profile.avatarUpdatedAt?.toISOString() ?? null,
      };
    }

    const sha256 = crypto.createHash('sha256').update(buf).digest('hex');
    const avatarUpdatedAtDate = new Date(clientUpdatedAtMs);

    const updatedProfile = await app.prisma.$transaction(async (tx) => {
      await tx.childProfileAvatar.upsert({
        where: { profileId: profile.id },
        create: {
          profileId: profile.id,
          mimeType: detectedMime,
          data: buf,
          sizeBytes: buf.length,
          sha256,
        },
        update: {
          mimeType: detectedMime,
          data: buf,
          sizeBytes: buf.length,
          sha256,
        },
      });
      return tx.childProfile.update({
        where: { id: profile.id },
        data: {
          avatarSha256: sha256,
          avatarMime: detectedMime,
          avatarRevision: serverRevision + 1,
          avatarUpdatedAt: avatarUpdatedAtDate,
        },
      });
    });

    return {
      ok: true,
      applied: true,
      reason: 'APPLIED',
      avatarSha256: sha256,
      avatarMime: detectedMime,
      sizeBytes: buf.length,
      avatarRevision: updatedProfile.avatarRevision,
      avatarUpdatedAt: avatarUpdatedAtDate.toISOString(),
    };
  });

  // 下载孩子头像（支持 ETag / If-None-Match 304）
  app.get('/api/v1/profile/avatar', { preHandler: [app.authenticate] }, async (request, reply) => {
    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    if (!profile.avatarSha256) {
      return reply.code(404).send({ error: 'AVATAR_NOT_FOUND' });
    }

    const avatar = await app.prisma.childProfileAvatar.findUnique({
      where: { profileId: profile.id },
    });
    if (!avatar || !avatar.data) {
      return reply.code(404).send({ error: 'AVATAR_NOT_FOUND' });
    }

    const etag = `"${avatar.sha256}"`;
    const ifNoneMatch = String(request.headers['if-none-match'] || '').trim();
    if (ifNoneMatch === etag || ifNoneMatch === avatar.sha256) {
      return reply
        .code(304)
        .header('ETag', etag)
        .header('Cache-Control', 'private, max-age=3600')
        .send();
    }

    return reply
      .code(200)
      .header('Content-Type', avatar.mimeType)
      .header('ETag', etag)
      .header('Cache-Control', 'private, max-age=3600')
      .header('X-Content-Type-Options', 'nosniff')
      .send(Buffer.isBuffer(avatar.data) ? avatar.data : Buffer.from(avatar.data));
  });

  // 恢复默认头像（幂等删除 + 并发冲突判定）
  app.delete('/api/v1/profile/avatar', { preHandler: [app.authenticate] }, async (request, reply) => {
    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const nowMs = Date.now();
    const rawBaseRev = request.headers['x-base-revision'] ?? request.query?.baseRevision;
    const rawClientAt = request.headers['x-client-updated-at'] ?? request.query?.clientUpdatedAt;
    const baseRevision = parseOptionalIntHeader(rawBaseRev);
    const clientUpdatedAtMs = clampClientTimestamp(rawClientAt, nowMs);
    const serverRevision = profile.avatarRevision ?? 0;
    const serverCompareMs = profile.avatarUpdatedAt?.getTime() ?? 0;

    if (
      !shouldAcceptClientMutation({
        serverExists: true,
        serverRevision,
        serverCompareMs,
        baseRevision,
        clientUpdatedAtMs,
      })
    ) {
      return {
        ok: true,
        applied: false,
        reason: 'CONFLICT_SERVER_NEWER',
        avatarSha256: profile.avatarSha256 ?? null,
        avatarRevision: serverRevision,
        avatarUpdatedAt: profile.avatarUpdatedAt?.toISOString() ?? null,
      };
    }

    const avatarUpdatedAtDate = new Date(clientUpdatedAtMs);
    const updatedProfile = await app.prisma.$transaction(async (tx) => {
      await tx.childProfileAvatar.deleteMany({ where: { profileId: profile.id } });
      return tx.childProfile.update({
        where: { id: profile.id },
        data: {
          avatarSha256: null,
          avatarMime: null,
          avatarRevision: serverRevision + 1,
          avatarUpdatedAt: avatarUpdatedAtDate,
        },
      });
    });

    return {
      ok: true,
      applied: true,
      reason: 'APPLIED',
      avatarSha256: null,
      avatarRevision: updatedProfile.avatarRevision,
      avatarUpdatedAt: avatarUpdatedAtDate.toISOString(),
    };
  });
}
