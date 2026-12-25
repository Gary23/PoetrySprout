import bcrypt from 'bcryptjs';
import { generateRefreshToken, hashToken } from '../plugins/auth.js';
import { ValidationError, normalizeNickname } from '../domain/validators.js';

const REFRESH_TTL_DAYS = 30;

async function issueTokens(app, user) {
  const accessToken = app.jwt.sign({ sub: user.id, email: user.email });
  const rawRefresh = generateRefreshToken();
  const expiresAt = new Date(Date.now() + REFRESH_TTL_DAYS * 86_400_000);

  await app.prisma.refreshToken.create({
    data: {
      tokenHash: hashToken(rawRefresh),
      userId: user.id,
      expiresAt,
    },
  });

  return { accessToken, refreshToken: rawRefresh, expiresInSec: 7200 };
}

export async function authRoutes(app) {
  app.post('/api/v1/auth/register', async (request, reply) => {
    const { email, password, displayName, childNickname } = request.body || {};
    if (!email || !password || String(password).length < 6) {
      return reply.code(400).send({ error: 'INVALID_INPUT', message: '请提供有效邮箱及不少于 6 位密码' });
    }
    const normalizedEmail = String(email).trim().toLowerCase();
    const exists = await app.prisma.user.findUnique({ where: { email: normalizedEmail } });
    if (exists) {
      return reply.code(409).send({ error: 'EMAIL_EXISTS', message: '该邮箱已注册' });
    }

    let resolvedNickname = '小诗童';
    if (childNickname !== undefined && childNickname !== null) {
      try {
        resolvedNickname = normalizeNickname(childNickname);
      } catch (err) {
        if (err instanceof ValidationError) {
          return reply.code(err.statusCode).send({ error: err.error, message: err.message });
        }
        throw err;
      }
    }

    const passwordHash = await bcrypt.hash(String(password), 10);
    const user = await app.prisma.user.create({
      data: {
        email: normalizedEmail,
        passwordHash,
        displayName: displayName || normalizedEmail.split('@')[0],
        settings: { create: {} },
        profiles: {
          create: {
            nickname: resolvedNickname,
            grade: '低年级',
          },
        },
      },
      include: { profiles: true, settings: true },
    });

    const tokens = await issueTokens(app, user);
    return reply.code(201).send({
      ...tokens,
      user: {
        id: user.id,
        email: user.email,
        displayName: user.displayName,
        profiles: user.profiles,
        settings: user.settings,
      },
    });
  });

  app.post('/api/v1/auth/login', async (request, reply) => {
    const { email, password } = request.body || {};
    if (!email || !password) {
      return reply.code(400).send({ error: 'INVALID_INPUT', message: '请输入邮箱和密码' });
    }
    const normalizedEmail = String(email).trim().toLowerCase();
    const user = await app.prisma.user.findUnique({
      where: { email: normalizedEmail },
      include: { profiles: true, settings: true },
    });
    if (!user || !(await bcrypt.compare(String(password), user.passwordHash))) {
      return reply.code(401).send({ error: 'INVALID_CREDENTIALS', message: '邮箱或密码错误' });
    }

    const tokens = await issueTokens(app, user);
    return {
      ...tokens,
      user: {
        id: user.id,
        email: user.email,
        displayName: user.displayName,
        profiles: user.profiles,
        settings: user.settings,
      },
    };
  });

  app.post('/api/v1/auth/refresh', async (request, reply) => {
    const { refreshToken } = request.body || {};
    if (!refreshToken) {
      return reply.code(400).send({ error: 'INVALID_INPUT', message: '缺少 refreshToken' });
    }
    const tokenHash = hashToken(String(refreshToken));
    const stored = await app.prisma.refreshToken.findUnique({
      where: { tokenHash },
      include: { user: true },
    });
    if (!stored || stored.expiresAt < new Date()) {
      return reply.code(401).send({ error: 'INVALID_REFRESH', message: '刷新凭证无效或已过期' });
    }

    // Refresh Token 轮换
    await app.prisma.refreshToken.delete({ where: { id: stored.id } });
    return issueTokens(app, stored.user);
  });

  app.post('/api/v1/auth/logout', async (request) => {
    const { refreshToken } = request.body || {};
    if (refreshToken) {
      await app.prisma.refreshToken.deleteMany({
        where: { tokenHash: hashToken(String(refreshToken)) },
      });
    }
    return { ok: true };
  });

  app.get('/api/v1/me', { preHandler: [app.authenticate] }, async (request, reply) => {
    const user = await app.prisma.user.findUnique({
      where: { id: request.user.sub },
      include: { profiles: true, settings: true },
    });
    if (!user) return reply.code(404).send({ error: 'NOT_FOUND' });
    return {
      id: user.id,
      email: user.email,
      displayName: user.displayName,
      profiles: user.profiles,
      settings: user.settings,
    };
  });
}
