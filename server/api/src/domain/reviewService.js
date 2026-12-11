import {
  DEFAULT_ALGO_CONFIG,
  applyReview,
  createInitialLearningState,
  extractSnapshot,
  formatLocalYmd,
  onFirstRecited,
  onReadPractice,
  parseSnapshotForUndo,
  replayEventsFrom,
} from './scheduler.js';

export function eventTypeOrder(rating) {
  if (rating === 'READ_PRACTICE') return 0;
  if (rating === 'FIRST_RECITED') return 1;
  return 2;
}

export function sortEventsAsc(events) {
  return [...events].sort((a, b) => {
    const dt = new Date(a.reviewedAt).getTime() - new Date(b.reviewedAt).getTime();
    if (dt !== 0) return dt;
    return eventTypeOrder(a.rating) - eventTypeOrder(b.rating);
  });
}

export function computeStarsForRating(rating) {
  if (rating === 'READ_PRACTICE') return 1;
  if (rating === 'FIRST_RECITED') return 5;
  if (rating === 'PERFECT') return 3;
  if (rating === 'GOOD') return 2;
  return 1;
}

export async function awardStarsAndStreak(prisma, profileId, starDelta, actionDate) {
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
      totalStars: Math.max(0, (profile.totalStars ?? 0) + starDelta),
      streakDays: nextStreak,
      lastActiveOn: todayYmd,
    },
  });
}

function toPoemScheduleUpdate(state) {
  return {
    status: state.status,
    subPhase: state.subPhase,
    difficulty: state.difficulty,
    stability: state.stability,
    recoveryTargetS: state.recoveryTargetS,
    graduatedAt: state.graduatedAt,
    learningReadDays: state.learningReadDays,
    learningReadCount: state.learningReadCount,
    learningPeekCount: state.learningPeekCount,
    lastReadAt: state.lastReadAt,
    firstRecitedAt: state.firstRecitedAt,
    lastReviewedAt: state.lastReviewedAt,
    nextDueAt: state.nextDueAt,
    lapseStreak: state.lapseStreak,
    totalLapses: state.totalLapses,
    isLeech: state.isLeech,
  };
}

/**
 * 统一处理单条诗目打卡事件（支持正常追加与往日补录事件序重放）
 */
export async function applyPoemEventWithReplay(prisma, poem, event, fallbackCfg = DEFAULT_ALGO_CONFIG) {
  const at = new Date(event.reviewedAt);
  const evCfg = event.cfgSnapshot ?? fallbackCfg;
  const meta = {
    contentLines: Array.isArray(poem.contentLines) ? poem.contentLines : [],
    tags: Array.isArray(poem.tags) ? poem.tags : [],
    presetCode: poem.presetCode ?? null,
  };

  const existingLogs = await prisma.poemReviewLog.findMany({
    where: { poemId: poem.id, revertedAt: null },
    orderBy: [{ reviewedAt: 'asc' }, { createdAt: 'asc' }],
  });

  const latestLog = existingLogs.length > 0 ? existingLogs[existingLogs.length - 1] : null;
  const isBackfill = latestLog && at.getTime() < new Date(latestLog.reviewedAt).getTime();

  const mergedWeak = Array.from(
    new Set([
      ...(poem.weakLineIndices || []),
      ...(Array.isArray(event.weakLineIndices) ? event.weakLineIndices.map(Number) : []),
    ])
  );
  const starsAwarded = computeStarsForRating(event.rating);

  if (!isBackfill) {
    const beforeSnapshot = extractSnapshot(poem);
    let nextState;
    let effectiveRating = event.rating;
    let retrievability = null;

    if (event.rating === 'READ_PRACTICE') {
      nextState = onReadPractice(poem, at, event.peekCount ?? 0, evCfg);
    } else if (event.rating === 'FIRST_RECITED') {
      const baseForFirst = {
        ...poem,
        learningReadDays: event.learningReadDays ?? poem.learningReadDays ?? 0,
        learningPeekCount: event.learningPeekCount ?? poem.learningPeekCount ?? 0,
      };
      nextState = onFirstRecited(baseForFirst, meta, at, evCfg);
    } else {
      const res = applyReview(poem, event.rating, at, evCfg, {
        assistMode: event.assistMode ?? 'BLIND',
        peekCount: event.peekCount ?? 0,
      });
      nextState = res.nextState;
      effectiveRating = res.effectiveRating;
      retrievability = res.retrievability;
    }

    const afterSnapshot = extractSnapshot(
      nextState,
      retrievability != null ? { retrievabilityAtReview: retrievability } : {}
    );

    const [updatedPoem, log] = await prisma.$transaction([
      prisma.poem.update({
        where: { id: poem.id },
        data: {
          ...toPoemScheduleUpdate(nextState),
          weakLineIndices: mergedWeak,
          version: { increment: 1 },
        },
      }),
      prisma.poemReviewLog.create({
        data: {
          clientEventId: event.clientEventId,
          profileId: poem.profileId,
          poemId: poem.id,
          rating: event.rating,
          reviewedAt: at,
          durationSec: event.durationSec ?? null,
          assistMode: event.assistMode ?? 'BLIND',
          peekCount: event.peekCount ?? 0,
          effectiveRating,
          cfgSnapshot: evCfg,
          starsAwarded,
          weakLineIndices: Array.isArray(event.weakLineIndices) ? event.weakLineIndices.map(Number) : [],
          note: event.note ? String(event.note) : null,
          beforeSnapshot,
          afterSnapshot,
        },
      }),
    ]);

    return { poem: updatedPoem, log, starsAwarded };
  }

  // 往日补录分支：从锚点重放后续全部未撤销日志
  let anchorLog = null;
  const laterLogs = [];
  for (const l of existingLogs) {
    if (new Date(l.reviewedAt).getTime() <= at.getTime()) {
      anchorLog = l;
    } else {
      laterLogs.push(l);
    }
  }

  const anchorState = anchorLog
    ? parseSnapshotForUndo(anchorLog.afterSnapshot) ?? createInitialLearningState()
    : createInitialLearningState();

  const newEventObj = {
    id: '__new__',
    rating: event.rating,
    reviewedAt: at,
    assistMode: event.assistMode ?? 'BLIND',
    peekCount: event.peekCount ?? 0,
    cfgSnapshot: evCfg,
  };

  const replayList = sortEventsAsc([
    newEventObj,
    ...laterLogs.map((l) => ({
      id: l.id,
      rating: l.rating,
      reviewedAt: l.reviewedAt,
      assistMode: l.assistMode ?? 'BLIND',
      peekCount: l.peekCount ?? 0,
      cfgSnapshot: l.cfgSnapshot ?? fallbackCfg,
    })),
  ]);

  const replayed = replayEventsFrom(anchorState, replayList, meta, fallbackCfg);
  const newPatch = replayed.updatedLogs.find((p) => p.eventId === '__new__');

  const result = await prisma.$transaction(async (tx) => {
    const createdLog = await tx.poemReviewLog.create({
      data: {
        clientEventId: event.clientEventId,
        profileId: poem.profileId,
        poemId: poem.id,
        rating: event.rating,
        reviewedAt: at,
        durationSec: event.durationSec ?? null,
        assistMode: event.assistMode ?? 'BLIND',
        peekCount: event.peekCount ?? 0,
        effectiveRating: newPatch.effectiveRating,
        cfgSnapshot: evCfg,
        starsAwarded,
        weakLineIndices: Array.isArray(event.weakLineIndices) ? event.weakLineIndices.map(Number) : [],
        note: event.note ? String(event.note) : null,
        beforeSnapshot: extractSnapshot(newPatch.beforeSnapshot),
        afterSnapshot: extractSnapshot(
          newPatch.afterSnapshot,
          newPatch.retrievability != null ? { retrievabilityAtReview: newPatch.retrievability } : {}
        ),
      },
    });

    for (const patch of replayed.updatedLogs) {
      if (patch.eventId === '__new__') continue;
      await tx.poemReviewLog.update({
        where: { id: patch.eventId },
        data: {
          effectiveRating: patch.effectiveRating,
          beforeSnapshot: extractSnapshot(patch.beforeSnapshot),
          afterSnapshot: extractSnapshot(
            patch.afterSnapshot,
            patch.retrievability != null ? { retrievabilityAtReview: patch.retrievability } : {}
          ),
        },
      });
    }

    const finalState = poem.status === 'PAUSED'
      ? { ...replayed.finalState, status: 'PAUSED' }
      : replayed.finalState;

    const updatedPoem = await tx.poem.update({
      where: { id: poem.id },
      data: {
        ...toPoemScheduleUpdate(finalState),
        weakLineIndices: mergedWeak,
        version: { increment: 1 },
      },
    });

    return { poem: updatedPoem, log: createdLog, starsAwarded };
  });

  return result;
}
