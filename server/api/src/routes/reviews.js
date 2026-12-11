import crypto from 'node:crypto';
import {
  DEFAULT_ALGO_CONFIG,
  applyReview,
  extractSnapshot,
  formatLocalYmd,
  onFirstRecited,
} from '../domain/ebbinghaus.js';

async function getUserConfig(app, userId) {
  const s = await app.prisma.userSetting.findUnique({ where: { userId } });
  return {
    dayCutoffHour: s?.dayCutoffHour ?? DEFAULT_ALGO_CONFIG.dayCutoffHour,
    spotCheckFirstDays: s?.spotCheckFirstDays ?? DEFAULT_ALGO_CONFIG.spotCheckFirstDays,
    spotCheckLaterDays: s?.spotCheckLaterDays ?? DEFAULT_ALGO_CONFIG.spotCheckLaterDays,
  };
}

async function awardStarsAndStreak(prisma, profileId, starDelta, actionDate) {
  const profile = await prisma.childProfile.findUnique({ where: { id: profileId } });
  if (!profile) return;

  const todayYmd = formatLocalYmd(actionDate);
  const yesterday = new Date(actionDate);
  yesterday.setDate(yesterday.getDate() - 1);
  const yesterdayYmd = formatLocalYmd(yesterday);

  let nextStreak = profile.streakDays;
  if (profile.lastActiveOn === todayYmd) {
    nextStreak = Math.max(1, profile.streakDays);
  } else if (profile.lastActiveOn === yesterdayYmd) {
    nextStreak = profile.streakDays + 1;
  } else {
    nextStreak = 1;
  }

  await prisma.childProfile.update({
    where: { id: profileId },
    data: {
      totalStars: { increment: starDelta },
      streakDays: nextStreak,
      lastActiveOn: todayYmd,
    },
  });
}

export async function reviewRoutes(app) {
  // 首次独立背诵通关 → 正式进入艾宾浩斯 Stage 1（次日巩固 +1 天）
  app.post('/api/v1/poems/:id/first-recite', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const { clientEventId, reviewedAt, durationSec, assistMode } = request.body || {};
    const eventId = clientEventId || crypto.randomUUID();

    const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: eventId } });
    if (dup) {
      const poem = await app.prisma.poem.findUnique({ where: { id: dup.poemId } });
      return { deduplicated: true, poem, log: dup };
    }

    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
    if (poem.status !== 'LEARNING') {
      return reply.code(409).send({ error: 'ALREADY_STARTED', message: '该古诗已进入艾宾浩斯曲线' });
    }

    const now = reviewedAt ? new Date(reviewedAt) : new Date();
    const cfg = await getUserConfig(app, request.user.sub);
    const beforeSnapshot = extractSnapshot(poem);
    const nextState = onFirstRecited(now, cfg);
    const afterSnapshot = extractSnapshot(nextState);

    const [updatedPoem, log] = await app.prisma.$transaction([
      app.prisma.poem.update({
        where: { id: poem.id },
        data: {
          ...nextState,
          version: { increment: 1 },
        },
      }),
      app.prisma.poemReviewLog.create({
        data: {
          clientEventId: eventId,
          profileId: poem.profileId,
          poemId: poem.id,
          rating: 'FIRST_RECITED',
          reviewedAt: now,
          durationSec: durationSec ?? null,
          assistMode: assistMode ?? 'BLIND',
          beforeSnapshot,
          afterSnapshot,
        },
      }),
    ]);

    await awardStarsAndStreak(app.prisma, poem.profileId, 5, now);
    return { poem: updatedPoem, log };
  });

  // 4 级复习打卡（脱口而出 / 想了一下 / 有点模糊 / 忘记了）
  app.post('/api/v1/poems/:id/review', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const { rating, clientEventId, reviewedAt, durationSec, assistMode, weakLineIndices, note } = request.body || {};

    if (!['PERFECT', 'GOOD', 'FUZZY', 'FORGOT'].includes(rating)) {
      return reply.code(400).send({ error: 'INVALID_RATING', message: '评价等级必须为 PERFECT / GOOD / FUZZY / FORGOT' });
    }

    const eventId = clientEventId || crypto.randomUUID();
    const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: eventId } });
    if (dup) {
      const poem = await app.prisma.poem.findUnique({ where: { id: dup.poemId } });
      return { deduplicated: true, poem, log: dup };
    }

    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
    if (poem.status === 'LEARNING' || poem.status === 'PAUSED') {
      return reply.code(409).send({ error: 'INVALID_STATUS', message: '当前状态不可直接提交复习打卡' });
    }

    const now = reviewedAt ? new Date(reviewedAt) : new Date();
    const cfg = await getUserConfig(app, request.user.sub);
    const beforeSnapshot = extractSnapshot(poem);
    const nextState = applyReview(poem, rating, now, cfg);
    const afterSnapshot = extractSnapshot(nextState);

    const mergedWeak = Array.from(
      new Set([...(poem.weakLineIndices || []), ...(Array.isArray(weakLineIndices) ? weakLineIndices.map(Number) : [])])
    );

    const [updatedPoem, log] = await app.prisma.$transaction([
      app.prisma.poem.update({
        where: { id: poem.id },
        data: {
          status: nextState.status,
          stage: nextState.stage,
          easeFactor: nextState.easeFactor,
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
          weakLineIndices: mergedWeak,
          version: { increment: 1 },
        },
      }),
      app.prisma.poemReviewLog.create({
        data: {
          clientEventId: eventId,
          profileId: poem.profileId,
          poemId: poem.id,
          rating,
          reviewedAt: now,
          durationSec: durationSec ?? null,
          assistMode: assistMode ?? null,
          weakLineIndices: Array.isArray(weakLineIndices) ? weakLineIndices.map(Number) : [],
          note: note ? String(note) : null,
          beforeSnapshot,
          afterSnapshot,
        },
      }),
    ]);

    const starReward = rating === 'PERFECT' ? 3 : rating === 'GOOD' ? 2 : 1;
    await awardStarsAndStreak(app.prisma, poem.profileId, starReward, now);
    return { poem: updatedPoem, log };
  });

  // 无损撤销最近一次打卡（按 beforeSnapshot 完整回滚）
  app.post('/api/v1/poems/:id/undo', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });

    const lastLog = await app.prisma.poemReviewLog.findFirst({
      where: { poemId: poem.id, revertedAt: null },
      orderBy: { createdAt: 'desc' },
    });
    if (!lastLog) {
      return reply.code(404).send({ error: 'NO_LOG_TO_UNDO', message: '没有可撤销的打卡记录' });
    }

    const snap = lastLog.beforeSnapshot;
    const [restoredPoem] = await app.prisma.$transaction([
      app.prisma.poem.update({
        where: { id: poem.id },
        data: {
          status: snap.status,
          stage: snap.stage,
          easeFactor: snap.easeFactor,
          firstRecitedAt: snap.firstRecitedAt ? new Date(snap.firstRecitedAt) : null,
          lastReviewedAt: snap.lastReviewedAt ? new Date(snap.lastReviewedAt) : null,
          nextDueAt: snap.nextDueAt ? new Date(snap.nextDueAt) : null,
          relearnSteps: snap.relearnSteps || [],
          relearnStepIndex: snap.relearnStepIndex ?? 0,
          relearnFuzzyStreak: snap.relearnFuzzyStreak ?? 0,
          resumeStage: snap.resumeStage ?? null,
          masteredCheckCount: snap.masteredCheckCount ?? 0,
          lapseStreak: snap.lapseStreak ?? 0,
          totalLapses: snap.totalLapses ?? 0,
          isLeech: Boolean(snap.isLeech),
          version: { increment: 1 },
        },
      }),
      app.prisma.poemReviewLog.update({
        where: { id: lastLog.id },
        data: { revertedAt: new Date() },
      }),
    ]);

    return { ok: true, poem: restoredPoem, revertedLogId: lastLog.id };
  });
}
