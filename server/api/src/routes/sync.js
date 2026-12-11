import {
  DEFAULT_ALGO_CONFIG,
  applyReview,
  extractSnapshot,
  onFirstRecited,
} from '../domain/ebbinghaus.js';

export async function syncRoutes(app) {
  // 离线增量推送：支持古诗 upsert + 打卡事件流幂等重放
  app.post('/api/v1/sync/push', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId, poems = [], reviewEvents = [] } = request.body || {};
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

    const appliedPoems = [];
    for (const item of poems) {
      if (!item.id || !item.title || !Array.isArray(item.contentLines)) continue;
      const existing = await app.prisma.poem.findUnique({ where: { id: item.id } });
      if (!existing) {
        const created = await app.prisma.poem.create({
          data: {
            id: item.id,
            profileId: profile.id,
            presetCode: item.presetCode ?? null,
            title: item.title,
            dynasty: item.dynasty ?? null,
            author: item.author ?? null,
            contentLines: item.contentLines,
            pinyinLines: item.pinyinLines ?? [],
            translation: item.translation ?? null,
            tags: item.tags ?? [],
            weakLineIndices: item.weakLineIndices ?? [],
            status: item.status ?? 'LEARNING',
            stage: item.stage ?? 0,
            easeFactor: item.easeFactor ?? 2.0,
            startedAt: item.startedAt ? new Date(item.startedAt) : new Date(),
            firstRecitedAt: item.firstRecitedAt ? new Date(item.firstRecitedAt) : null,
            lastReviewedAt: item.lastReviewedAt ? new Date(item.lastReviewedAt) : null,
            nextDueAt: item.nextDueAt ? new Date(item.nextDueAt) : null,
            relearnSteps: item.relearnSteps ?? [],
            relearnStepIndex: item.relearnStepIndex ?? 0,
            relearnFuzzyStreak: item.relearnFuzzyStreak ?? 0,
            resumeStage: item.resumeStage ?? null,
            masteredCheckCount: item.masteredCheckCount ?? 0,
            lapseStreak: item.lapseStreak ?? 0,
            totalLapses: item.totalLapses ?? 0,
            isLeech: Boolean(item.isLeech),
            version: item.version ?? 1,
            deletedAt: item.deletedAt ? new Date(item.deletedAt) : null,
          },
        });
        appliedPoems.push(created.id);
      } else if (existing.profileId === profile.id && (item.version ?? 1) >= existing.version) {
        await app.prisma.poem.update({
          where: { id: existing.id },
          data: {
            title: item.title,
            dynasty: item.dynasty ?? existing.dynasty,
            author: item.author ?? existing.author,
            contentLines: item.contentLines,
            pinyinLines: item.pinyinLines ?? existing.pinyinLines,
            translation: item.translation ?? existing.translation,
            tags: item.tags ?? existing.tags,
            weakLineIndices: item.weakLineIndices ?? existing.weakLineIndices,
            deletedAt: item.deletedAt ? new Date(item.deletedAt) : null,
            version: { increment: 1 },
          },
        });
        appliedPoems.push(existing.id);
      }
    }

    // 打卡事件按发生时间升序幂等重放
    const sortedEvents = [...reviewEvents].sort(
      (a, b) => new Date(a.reviewedAt).getTime() - new Date(b.reviewedAt).getTime()
    );
    const appliedEventIds = [];
    for (const ev of sortedEvents) {
      if (!ev.clientEventId || !ev.poemId || !ev.rating) continue;
      const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: ev.clientEventId } });
      if (dup) continue;

      const poem = await app.prisma.poem.findFirst({
        where: { id: ev.poemId, profileId: profile.id },
      });
      if (!poem) continue;

      const at = ev.reviewedAt ? new Date(ev.reviewedAt) : new Date();
      const beforeSnapshot = extractSnapshot(poem);
      const nextState =
        ev.rating === 'FIRST_RECITED'
          ? onFirstRecited(at, cfg)
          : applyReview(poem, ev.rating, at, cfg);
      const afterSnapshot = extractSnapshot(nextState);

      await app.prisma.$transaction([
        app.prisma.poem.update({
          where: { id: poem.id },
          data: {
            status: nextState.status,
            stage: nextState.stage,
            easeFactor: nextState.easeFactor,
            firstRecitedAt: nextState.firstRecitedAt ?? poem.firstRecitedAt,
            lastReviewedAt: nextState.lastReviewedAt,
            nextDueAt: nextState.nextDueAt,
            relearnSteps: nextState.relearnSteps,
            relearnStepIndex: nextState.relearnStepIndex,
            relearnFuzzyStreak: nextState.relearnFuzzyStreak,
            resumeStage: nextState.resumeStage,
            masteredCheckCount: nextState.masteredCheckCount,
            lapseStreak: nextState.lapseStreak,
            totalLapses: nextState.totalLapses,
            isLeech: nextState.isLeech,
            version: { increment: 1 },
          },
        }),
        app.prisma.poemReviewLog.create({
          data: {
            clientEventId: ev.clientEventId,
            profileId: profile.id,
            poemId: poem.id,
            rating: ev.rating,
            reviewedAt: at,
            durationSec: ev.durationSec ?? null,
            assistMode: ev.assistMode ?? null,
            weakLineIndices: ev.weakLineIndices ?? [],
            note: ev.note ?? null,
            beforeSnapshot,
            afterSnapshot,
          },
        }),
      ]);
      appliedEventIds.push(ev.clientEventId);
    }

    return {
      ok: true,
      serverTime: new Date().toISOString(),
      appliedPoemsCount: appliedPoems.length,
      appliedEventsCount: appliedEventIds.length,
    };
  });

  // 离线增量拉取
  app.get('/api/v1/sync/pull', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId, since } = request.query || {};
    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(profileId ? { id: profileId } : {}) },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const sinceDate = since ? new Date(String(since)) : new Date(0);
    const [poems, reviewLogs, settings] = await Promise.all([
      app.prisma.poem.findMany({
        where: { profileId: profile.id, updatedAt: { gt: sinceDate } },
        orderBy: { updatedAt: 'asc' },
      }),
      app.prisma.poemReviewLog.findMany({
        where: { profileId: profile.id, createdAt: { gt: sinceDate } },
        orderBy: { reviewedAt: 'asc' },
      }),
      app.prisma.userSetting.findUnique({ where: { userId: request.user.sub } }),
    ]);

    return {
      serverTime: new Date().toISOString(),
      profile,
      settings,
      poems,
      reviewLogs,
    };
  });
}
