import { DEFAULT_ALGO_CONFIG, buildForecast, formatLocalYmd } from '../domain/ebbinghaus.js';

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
      spotCheckFirstDays: setting?.spotCheckFirstDays ?? DEFAULT_ALGO_CONFIG.spotCheckFirstDays,
      spotCheckLaterDays: setting?.spotCheckLaterDays ?? DEFAULT_ALGO_CONFIG.spotCheckLaterDays,
    };

    const now = new Date();
    const thirtyDaysAgo = new Date(now.getTime() - 29 * 86_400_000);
    const [poems, recentLogs] = await Promise.all([
      app.prisma.poem.findMany({ where: { profileId: profile.id, deletedAt: null } }),
      app.prisma.poemReviewLog.findMany({
        where: { profileId: profile.id, revertedAt: null, reviewedAt: { gte: thirtyDaysAgo } },
      }),
    ]);

    const statusCounts = { LEARNING: 0, REVIEWING: 0, RELEARNING: 0, MASTERED: 0, PAUSED: 0 };
    for (const p of poems) {
      statusCounts[p.status] = (statusCounts[p.status] || 0) + 1;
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

    return {
      profile,
      totalPoems: poems.length,
      statusCounts,
      forecast7Days: buildForecast(poems, 7, now, cfg),
      heatmap30Days: heatmap,
      leechPoems,
    };
  });

  // 更新家长算法与显示设置
  app.patch('/api/v1/settings', { preHandler: [app.authenticate] }, async (request) => {
    const body = request.body || {};
    const data = {};
    if (typeof body.dailyReviewCap === 'number') data.dailyReviewCap = Math.min(15, Math.max(3, Math.round(body.dailyReviewCap)));
    if (typeof body.dayCutoffHour === 'number') data.dayCutoffHour = Math.min(6, Math.max(0, Math.round(body.dayCutoffHour)));
    if (typeof body.spotCheckFirstDays === 'number') data.spotCheckFirstDays = Math.max(60, Math.round(body.spotCheckFirstDays));
    if (typeof body.spotCheckLaterDays === 'number') data.spotCheckLaterDays = Math.max(90, Math.round(body.spotCheckLaterDays));
    if (typeof body.showPinyinByDefault === 'boolean') data.showPinyinByDefault = body.showPinyinByDefault;
    if (typeof body.parentLockEnabled === 'boolean') data.parentLockEnabled = body.parentLockEnabled;
    if (typeof body.ttsSpeed === 'number') data.ttsSpeed = Math.min(1.3, Math.max(0.5, body.ttsSpeed));

    return app.prisma.userSetting.upsert({
      where: { userId: request.user.sub },
      create: { userId: request.user.sub, ...data },
      update: data,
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
      _version: 1,
      exportedAt: new Date().toISOString(),
      settings: user?.settings ?? null,
      profiles: user?.profiles ?? [],
    };
  });
}
