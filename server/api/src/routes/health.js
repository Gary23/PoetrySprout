export async function healthRoutes(app) {
  app.get('/', async () => {
    return { service: 'poetry-api', status: 'running', version: '1.0.0' };
  });

  app.get('/health', async (_request, reply) => {
    try {
      await app.prisma.$queryRaw`SELECT 1`;
      return { ok: true, service: 'poetry-api', db: 'connected' };
    } catch (err) {
      app.log.error(err);
      return reply.code(503).send({ ok: false, service: 'poetry-api', db: 'disconnected' });
    }
  });
}
