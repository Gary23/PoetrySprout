import { DEFAULT_ALGO_CONFIG, buildForecast, formatLocalYmd } from '../domain/scheduler.js';
import { ValidationError, sanitizeSettingsPayload } from '../domain/validators.js';

export async function statsRoutes(app) {
  app.get('/api/v1/stats/overview', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId } = request.query || {};
    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(profileId ? { id: profileId } : {}) },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const setting = await app.prisma.userSetting.findUnique({ where: { userId: request.user.sub } });
    const cfg = {
      dayCutoffHour: setting?.dayCutoffHour ?? DEFAULT_ALGO_CONFIG.dayCutoffHour,
      targetRetention: setting?.targetRetention ?? DEFAULT_ALGO_CONFIG.targetRetention,
      maxIntervalDays: setting?.maxIntervalDays ?? DEFAULT_ALGO_CONFIG.maxIntervalDays,
    };

    const now = new Date();
    const thirtyDaysAgo = new Date(now.getTime() - 29 * 86_400_000);
    const [poems, recentLogs] = await Promise.all([
      app.prisma.poem.findMany({ where: { profileId: profile.id, deletedAt: null } }),
      app.prisma.poemReviewLog.findMany({
        where: { profileId: profile.id, revertedAt: null, reviewedAt: { gte: thirtyDaysAgo } },
      }),
    ]);

    const statusCounts = { LEARNING: 0, ACTIVE: 0, GRADUATED: 0, PAUSED: 0 };
    for (const p of poems) {
      if (p.status === 'LEARNING') statusCounts.LEARNING += 1;
      else if (p.status === 'ACTIVE') statusCounts.ACTIVE += 1;
      else if (p.status === 'PAUSED') statusCounts.PAUSED += 1;
      if (p.graduatedAt) statusCounts.GRADUATED += 1;
    }

    const heatmapMap = {};
    for (const log of recentLogs) {
      const ymd = formatLocalYmd(log.reviewedAt);
      heatmapMap[ymd] = (heatmapMap[ymd] || 0) + 1;
    }

    const heatmap = Array.from({ length: 30 }, (_, idx) => {
      const d = new Date(thirtyDaysAgo.getTime() + idx * 86_400_000);
      const ymd = formatLocalYmd(d);
      return { date: ymd, count: heatmapMap[ymd] || 0 };
    });

    const leechPoems = poems
      .filter((p) => p.isLeech || p.totalLapses > 0)
      .sort((a, b) => b.totalLapses - a.totalLapses)
      .slice(0, 10);

    const forecast7Days = buildForecast(poems, 7, now, cfg);
    const avgNext3Days = Number(
      (((forecast7Days[0]?.count ?? 0) + (forecast7Days[1]?.count ?? 0) + (forecast7Days[2]?.count ?? 0)) / 3).toFixed(1)
    );

    return {
      profile,
      totalPoems: poems.length,
      statusCounts,
      forecast7Days,
      avgNext3Days,
      heatmap30Days: heatmap,
      leechPoems,
    };
  });

  // 更新家长算法与显示设置
  app.patch('/api/v1/settings', { preHandler: [app.authenticate] }, async (request, reply) => {
    let data;
    try {
      data = sanitizeSettingsPayload(request.body || {});
    } catch (err) {
      if (err instanceof ValidationError) {
        return reply.code(err.statusCode).send({ error: err.error, message: err.message });
      }
      throw err;
    }
    const existing = await app.prisma.userSetting.findUnique({ where: { userId: request.user.sub } });
    const now = new Date();
    const nextRevision = (existing?.revision ?? 0) + 1;

    return app.prisma.userSetting.upsert({
      where: { userId: request.user.sub },
      create: { userId: request.user.sub, ...data, revision: 1, clientUpdatedAt: now },
      update: { ...data, revision: nextRevision, clientUpdatedAt: now },
    });
  });

  // 全量 JSON 导出备份
  app.get('/api/v1/export', { preHandler: [app.authenticate] }, async (request) => {
    const user = await app.prisma.user.findUnique({
      where: { id: request.user.sub },
      include: {
        settings: true,
        profiles: {
          include: {
            poems: { where: { deletedAt: null }, include: { reviewLogs: true } },
          },
        },
      },
    });
    return {
      _app: 'poetry-sprout',
      _version: 2,
      exportedAt: new Date().toISOString(),
      settings: user?.settings ?? null,
      profiles: user?.profiles ?? [],
    };
  });
}
