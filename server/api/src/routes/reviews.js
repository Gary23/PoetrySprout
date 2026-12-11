import crypto from 'node:crypto';
import { DEFAULT_ALGO_CONFIG, parseSnapshotForUndo } from '../domain/scheduler.js';
import { applyPoemEventWithReplay, awardStarsAndStreak } from '../domain/reviewService.js';

async function getUserConfig(app, userId) {
  const s = await app.prisma.userSetting.findUnique({ where: { userId } });
  return {
    dayCutoffHour: s?.dayCutoffHour ?? DEFAULT_ALGO_CONFIG.dayCutoffHour,
    targetRetention: s?.targetRetention ?? DEFAULT_ALGO_CONFIG.targetRetention,
    maxIntervalDays: s?.maxIntervalDays ?? DEFAULT_ALGO_CONFIG.maxIntervalDays,
  };
}

export async function reviewRoutes(app) {
  // 初学每日跟读打卡（不推进复习间隔，仅记录熟读天数与偷看信号，奖励 +1 星星）
  app.post('/api/v1/poems/:id/read-practice', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const { clientEventId, reviewedAt, durationSec, assistMode, peekCount } = request.body || {};
    const eventId = clientEventId || crypto.randomUUID();

    const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: eventId } });
    if (dup) {
      const owned = await app.prisma.childProfile.findFirst({
        where: { id: dup.profileId, userId: request.user.sub },
      });
      if (!owned) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
      const poem = await app.prisma.poem.findUnique({ where: { id: dup.poemId } });
      return { deduplicated: true, poem, log: dup };
    }

    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
    if (poem.status !== 'LEARNING') {
      return reply.code(409).send({ error: 'INVALID_STATUS', message: '仅初学中的古诗可记录跟读打卡' });
    }

    const now = reviewedAt ? new Date(reviewedAt) : new Date();
    const cfg = await getUserConfig(app, request.user.sub);
    const result = await applyPoemEventWithReplay(
      app.prisma,
      poem,
      {
        clientEventId: eventId,
        rating: 'READ_PRACTICE',
        reviewedAt: now,
        durationSec,
        assistMode: assistMode ?? 'FULL',
        peekCount: peekCount ?? 0,
        cfgSnapshot: cfg,
      },
      cfg
    );

    await awardStarsAndStreak(app.prisma, poem.profileId, result.starsAwarded, now);
    return { poem: result.poem, log: result.log };
  });

  // 首次独立背诵通关 → 自动计算 D0 并进入 ACTIVE / EARLY_1（次日巩固 +1 天）
  app.post('/api/v1/poems/:id/first-recite', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const { clientEventId, reviewedAt, durationSec, assistMode, peekCount, learningReadDays, learningPeekCount } =
      request.body || {};
    const eventId = clientEventId || crypto.randomUUID();

    const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: eventId } });
    if (dup) {
      const owned = await app.prisma.childProfile.findFirst({
        where: { id: dup.profileId, userId: request.user.sub },
      });
      if (!owned) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
      const poem = await app.prisma.poem.findUnique({ where: { id: dup.poemId } });
      return { deduplicated: true, poem, log: dup };
    }

    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
    if (poem.status !== 'LEARNING') {
      return reply.code(409).send({ error: 'ALREADY_STARTED', message: '该古诗已进入记忆调度曲线' });
    }

    const now = reviewedAt ? new Date(reviewedAt) : new Date();
    const cfg = await getUserConfig(app, request.user.sub);
    const result = await applyPoemEventWithReplay(
      app.prisma,
      poem,
      {
        clientEventId: eventId,
        rating: 'FIRST_RECITED',
        reviewedAt: now,
        durationSec,
        assistMode: assistMode ?? 'BLIND',
        peekCount: peekCount ?? 0,
        learningReadDays,
        learningPeekCount,
        cfgSnapshot: cfg,
      },
      cfg
    );

    await awardStarsAndStreak(app.prisma, poem.profileId, result.starsAwarded, now);
    return { poem: result.poem, log: result.log };
  });

  // 4 级复习打卡（支持 assistMode/peekCount 门控与往日 reviewedAt 补录重放）
  app.post('/api/v1/poems/:id/review', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const { rating, clientEventId, reviewedAt, durationSec, assistMode, peekCount, weakLineIndices, note } =
      request.body || {};

    if (!['PERFECT', 'GOOD', 'FUZZY', 'FORGOT'].includes(rating)) {
      return reply
        .code(400)
        .send({ error: 'INVALID_RATING', message: '评价等级必须为 PERFECT / GOOD / FUZZY / FORGOT' });
    }

    const eventId = clientEventId || crypto.randomUUID();
    const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: eventId } });
    if (dup) {
      const owned = await app.prisma.childProfile.findFirst({
        where: { id: dup.profileId, userId: request.user.sub },
      });
      if (!owned) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
      const poem = await app.prisma.poem.findUnique({ where: { id: dup.poemId } });
      return { deduplicated: true, poem, log: dup };
    }

    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });
    if (poem.status !== 'ACTIVE') {
      return reply.code(409).send({ error: 'INVALID_STATUS', message: '当前状态不可直接提交复习打卡' });
    }

    const now = reviewedAt ? new Date(reviewedAt) : new Date();
    const cfg = await getUserConfig(app, request.user.sub);
    const result = await applyPoemEventWithReplay(
      app.prisma,
      poem,
      {
        clientEventId: eventId,
        rating,
        reviewedAt: now,
        durationSec,
        assistMode: assistMode ?? 'BLIND',
        peekCount: peekCount ?? 0,
        weakLineIndices,
        note,
        cfgSnapshot: cfg,
      },
      cfg
    );

    await awardStarsAndStreak(app.prisma, poem.profileId, result.starsAwarded, now);
    return { poem: result.poem, log: result.log };
  });

  // 无损撤销最近一次打卡（兼容 schemaVersion 2 与旧快照三层还原，并回滚星星）
  app.post('/api/v1/poems/:id/undo', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });

    const lastLog = await app.prisma.poemReviewLog.findFirst({
      where: { poemId: poem.id, revertedAt: null },
      orderBy: [{ reviewedAt: 'desc' }, { createdAt: 'desc' }],
    });
    if (!lastLog) {
      return reply.code(404).send({ error: 'NO_LOG_TO_UNDO', message: '没有可撤销的打卡记录' });
    }

    const snap = parseSnapshotForUndo(lastLog.beforeSnapshot);
    if (!snap) {
      return reply.code(422).send({ error: 'INVALID_SNAPSHOT', message: '历史快照损坏，无法安全撤销' });
    }

    const starsToRollback = Math.max(0, lastLog.starsAwarded ?? 0);

    const restoredPoem = await app.prisma.$transaction(async (tx) => {
      const updated = await tx.poem.update({
        where: { id: poem.id },
        data: {
          status: snap.status,
          subPhase: snap.subPhase,
          difficulty: snap.difficulty,
          stability: snap.stability,
          recoveryTargetS: snap.recoveryTargetS,
          graduatedAt: snap.graduatedAt,
          learningReadDays: snap.learningReadDays,
          learningReadCount: snap.learningReadCount,
          learningPeekCount: snap.learningPeekCount,
          lastReadAt: snap.lastReadAt,
          firstRecitedAt: snap.firstRecitedAt,
          lastReviewedAt: snap.lastReviewedAt,
          nextDueAt: snap.nextDueAt,
          lapseStreak: snap.lapseStreak,
          totalLapses: snap.totalLapses,
          isLeech: snap.isLeech,
          version: { increment: 1 },
        },
      });

      await tx.poemReviewLog.update({
        where: { id: lastLog.id },
        data: { revertedAt: new Date() },
      });

      if (starsToRollback > 0) {
        const profile = await tx.childProfile.findUnique({ where: { id: poem.profileId } });
        if (profile) {
          await tx.childProfile.update({
            where: { id: profile.id },
            data: { totalStars: Math.max(0, (profile.totalStars ?? 0) - starsToRollback) },
          });
        }
      }

      return updated;
    });

    return { ok: true, poem: restoredPoem, revertedLogId: lastLog.id };
  });
}
