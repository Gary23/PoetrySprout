import crypto from 'node:crypto';
import fastifyJwt from '@fastify/jwt';

export function hashToken(rawToken) {
  return crypto.createHash('sha256').update(rawToken).digest('hex');
}

export function generateRefreshToken() {
  return crypto.randomBytes(48).toString('base64url');
}

export async function registerAuthPlugin(app) {
  const secret = process.env.JWT_SECRET || 'dev-poetry-jwt-secret-change-me';

  await app.register(fastifyJwt, {
    secret,
    sign: { expiresIn: '2h' },
  });

  app.decorate('authenticate', async function authenticate(request, reply) {
    try {
      await request.jwtVerify();
    } catch (_err) {
      return reply.code(401).send({ error: 'UNAUTHORIZED', message: '登录状态已失效，请重新登录' });
    }
  });
}
