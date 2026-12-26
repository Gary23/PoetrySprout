import Fastify from 'fastify';
import cors from '@fastify/cors';
import { createPrismaClient } from './plugins/prisma.js';
import { registerAuthPlugin } from './plugins/auth.js';
import { healthRoutes } from './routes/health.js';
import { authRoutes } from './routes/auth.js';
import { presetRoutes } from './routes/presets.js';
import { poemRoutes } from './routes/poems.js';
import { reviewRoutes } from './routes/reviews.js';
import { syncRoutes } from './routes/sync.js';
import { statsRoutes } from './routes/stats.js';
import { profileRoutes } from './routes/profile.js';
import { illustrationsRoutes } from './routes/illustrations.js';

export async function buildApp({ prisma = createPrismaClient(), logger = true } = {}) {
  const app = Fastify({ logger });

  app.decorate('prisma', prisma);
  await app.register(cors, { origin: true });
  await registerAuthPlugin(app);

  await app.register(healthRoutes);
  await app.register(authRoutes);
  await app.register(presetRoutes);
  await app.register(poemRoutes);
  await app.register(reviewRoutes);
  await app.register(syncRoutes);
  await app.register(statsRoutes);
  await app.register(profileRoutes);
  await app.register(illustrationsRoutes);

  return app;
}

const isMain = import.meta.url === `file://${process.argv[1]}`;
if (isMain) {
  const prisma = createPrismaClient();
  const app = await buildApp({ prisma, logger: true });
  const port = Number(process.env.PORT || 3001);

  const shutdown = async () => {
    await app.close();
    await prisma.$disconnect();
    process.exit(0);
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);

  await app.listen({ port, host: '0.0.0.0' });
}
