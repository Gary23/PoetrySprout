/**
 * 诗芽 PoetrySprout · 儿童定制版 FSRS（DSR）记忆调度引擎
 * 端云同构核心纯函数（与 Android Kotlin PoetryScheduler 100% 对齐）
 */

export const FSRS_PARAMS = {
  F: 19 / 81,
  C: -0.5,
  W8: 0.92,
  W9: 0.22,
  W10: 1.05,
  EASY_MULT: 1.30,
  W11: 2.10,
  W12: 0.25,
  W13: 0.42,
  W14: 0.65,
  GRADUATION_S: 90.0,
  LEECH_CLEAR_S: 30.0,
  MAX_STABILITY: 365.0,
};

export const DEFAULT_ALGO_CONFIG = {
  dayCutoffHour: 4,
  targetRetention: 0.93, // 稳固模式（默认）；轻松模式为 0.90
  maxIntervalDays: 180,
};

export const PUNCT_RE = /[\s\p{P}\p{S}]/gu;

export function clamp(val, min, max) {
  return Math.min(max, Math.max(min, val));
}

export function round2(val) {
  return Number(Number(val).toFixed(2));
}

export function round3(val) {
  return Number(Number(val).toFixed(3));
}

/**
 * 计算自然日目标到期时间：统一对齐至目标自然日早晨 07:00（本地时间）
 */
export function addNaturalDays(anchorDate, days, cutoffHour = 4) {
  const base = new Date(anchorDate);
  if (base.getHours() < cutoffHour) {
    base.setDate(base.getDate() - 1);
  }
  base.setDate(base.getDate() + days);
  base.setHours(7, 0, 0, 0);
  return base;
}

/**
 * 计算自然日差值（to - from，单位：天）
 */
export function diffNaturalDays(fromDate, toDate, cutoffHour = 4) {
  const a = new Date(fromDate);
  if (a.getHours() < cutoffHour) a.setDate(a.getDate() - 1);
  a.setHours(0, 0, 0, 0);

  const b = new Date(toDate);
  if (b.getHours() < cutoffHour) b.setDate(b.getDate() - 1);
  b.setHours(0, 0, 0, 0);

  return Math.round((b.getTime() - a.getTime()) / 86_400_000);
}

export function formatLocalYmd(date) {
  const d = new Date(date);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function createInitialLearningState() {
  return {
    status: 'LEARNING',
    subPhase: 'NONE',
    difficulty: 5.0,
    stability: 0.0,
    recoveryTargetS: null,
    firstRecitedAt: null,
    lastReviewedAt: null,
    nextDueAt: null,
    graduatedAt: null,
    learningReadDays: 0,
    learningReadCount: 0,
    learningPeekCount: 0,
    lastReadAt: null,
    lapseStreak: 0,
    totalLapses: 0,
    isLeech: false,
  };
}

/**
 * 幂律遗忘曲线 R(t, S) = (1 + F * t / S)^C
 */
export function computeRetrievability(elapsedDays, stability) {
  if (stability <= 0) return 0;
  const t = Math.max(0, elapsedDays);
  return Math.pow(1 + FSRS_PARAMS.F * (t / stability), FSRS_PARAMS.C);
}

/**
 * 稳定性 S 到计划间隔 I（纯自然日）的换算
 */
export function calcIntervalDays(stability, cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const r = clamp(merged.targetRetention ?? 0.93, 0.80, 0.97);
  const maxDays = Math.max(30, merged.maxIntervalDays ?? 180);
  const raw = stability * (1 / FSRS_PARAMS.F) * (Math.pow(r, 1 / FSRS_PARAMS.C) - 1);
  return Math.round(clamp(raw, 1, maxDays));
}

/**
 * 初始难度 D0 自动计算（无语音识别，确定性端云同构）
 */
export function computeInitialDifficulty(
  contentLines = [],
  tags = [],
  presetCode = null,
  learningReadDays = 0,
  learningPeekCount = 0
) {
  const charCount = (Array.isArray(contentLines) ? contentLines : [])
    .join('')
    .replace(PUNCT_RE, '').length;

  let baseD = 7.2;
  if (charCount <= 22) baseD = 3.5;
  else if (charCount <= 32) baseD = 4.8;
  else if (charCount <= 48) baseD = 6.0;

  const isExtension =
    (Array.isArray(tags) && tags.includes('拓展80首')) ||
    (typeof presetCode === 'string' && presetCode >= 'DBJ-076');
  const extensionBias = isExtension ? 0.4 : 0.0;

  let learningBias = 0.0;
  if (learningReadDays <= 1 && learningPeekCount === 0) {
    learningBias = -0.4;
  } else {
    if (learningReadDays >= 4) {
      learningBias += Math.min(1.0, (learningReadDays - 3) * 0.3);
    }
    if (learningPeekCount >= 4) {
      learningBias += Math.min(0.8, (learningPeekCount - 3) * 0.15);
    }
  }

  return clamp(round2(baseD + extensionBias + learningBias), 1.0, 9.5);
}

/**
 * 辅助模式与偷看字格门控规则
 */
export function resolveEffectiveRating(rawRating, assistMode = 'BLIND', peekCount = 0) {
  if (rawRating === 'FORGOT') return 'FORGOT';
  const mode = assistMode || 'BLIND';
  if (mode !== 'BLIND') return 'FUZZY';
  if ((peekCount ?? 0) >= 1) return 'FUZZY';
  return rawRating;
}

/**
 * 初学跟读打卡（不推进复习曲线，仅累计天数与偷看信号）
 */
export function onReadPractice(prev, now = new Date(), peekCount = 0, cfg = DEFAULT_ALGO_CONFIG) {
  if (prev.status !== 'LEARNING') {
    throw new Error('仅初学中的古诗可记录跟读打卡');
  }
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const ts = new Date(now);
  const isNewDay =
    !prev.lastReadAt || diffNaturalDays(prev.lastReadAt, ts, merged.dayCutoffHour) > 0;
  return {
    ...prev,
    learningReadDays: (prev.learningReadDays ?? 0) + (isNewDay ? 1 : 0),
    learningReadCount: (prev.learningReadCount ?? 0) + 1,
    learningPeekCount: (prev.learningPeekCount ?? 0) + Math.max(0, peekCount ?? 0),
    lastReadAt: ts,
  };
}

/**
 * 首次独立完整背诵通关 → 正式开启 FSRS 曲线（EARLY_1, S=1.0, +1天）
 */
export function onFirstRecited(
  prev,
  meta = { contentLines: [], tags: [], presetCode: null },
  now = new Date(),
  cfg = DEFAULT_ALGO_CONFIG
) {
  if (prev.status !== 'LEARNING') {
    throw new Error('仅初学中的古诗可记录首次独立背诵通关');
  }
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const ts = new Date(now);
  const d0 = computeInitialDifficulty(
    meta.contentLines ?? [],
    meta.tags ?? [],
    meta.presetCode ?? null,
    prev.learningReadDays ?? 0,
    prev.learningPeekCount ?? 0
  );
  return {
    ...prev,
    status: 'ACTIVE',
    subPhase: 'EARLY_1',
    difficulty: d0,
    stability: 1.0,
    recoveryTargetS: null,
    firstRecitedAt: ts,
    lastReviewedAt: ts,
    nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
    lapseStreak: 0,
    totalLapses: 0,
    isLeech: false,
  };
}

function finishReview(nextState, effectiveRating, retrievability, nextGapDays) {
  return {
    nextState,
    effectiveRating,
    retrievability: round3(retrievability),
    nextGapDays,
  };
}

/**
 * 任意节点复习打卡核心引擎
 */
export function applyReview(
  prev,
  rawRating,
  now = new Date(),
  cfg = DEFAULT_ALGO_CONFIG,
  ctx = {}
) {
  if (prev.status !== 'ACTIVE') {
    throw new Error('仅 ACTIVE 状态古诗可提交正式复习评价');
  }
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const ts = new Date(now);
  const eff = resolveEffectiveRating(rawRating, ctx.assistMode ?? 'BLIND', ctx.peekCount ?? 0);
  const elapsed = prev.lastReviewedAt
    ? Math.max(0, diffNaturalDays(prev.lastReviewedAt, ts, merged.dayCutoffHour))
    : 1;
  const R = computeRetrievability(elapsed, prev.stability);

  // 同日重复正反馈保护：不跨睡眠跳阶段、不刷低 D、不膨胀 S
  if (elapsed === 0 && (eff === 'GOOD' || eff === 'PERFECT')) {
    const keepGap = prev.nextDueAt
      ? Math.max(1, diffNaturalDays(ts, prev.nextDueAt, merged.dayCutoffHour))
      : calcIntervalDays(prev.stability, merged);
    return finishReview({ ...prev, lastReviewedAt: ts }, eff, R, keepGap);
  }

  const deltaMap = { FORGOT: 1.30, FUZZY: 0.55, GOOD: -0.15, PERFECT: -0.50 };
  const dNext = round2(clamp(prev.difficulty + deltaMap[eff], 1.0, 10.0));

  // 1. 重度遗忘分支（必须先判 RECOVER，再判 EARLY / 低 S）
  if (eff === 'FORGOT') {
    const lapseStreak = (prev.lapseStreak ?? 0) + 1;
    const totalLapses = (prev.totalLapses ?? 0) + 1;
    const isLeech = Boolean(prev.isLeech) || lapseStreak >= 2 || totalLapses >= 4;

    if (prev.subPhase === 'RECOVER') {
      const halved = round2(Math.max(1.0, (prev.recoveryTargetS ?? 2.0) * 0.5));
      const backToEarly = halved <= 1.5;
      return finishReview(
        {
          ...prev,
          subPhase: backToEarly ? 'EARLY_1' : 'RECOVER',
          difficulty: dNext,
          stability: 1.0,
          recoveryTargetS: backToEarly ? null : halved,
          lastReviewedAt: ts,
          nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
          lapseStreak,
          totalLapses,
          isLeech,
        },
        eff,
        R,
        1
      );
    }

    if (prev.subPhase === 'EARLY_1' || prev.subPhase === 'EARLY_2' || prev.stability < 4.0) {
      return finishReview(
        {
          ...prev,
          subPhase: 'EARLY_1',
          difficulty: dNext,
          stability: 1.0,
          recoveryTargetS: null,
          lastReviewedAt: ts,
          nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
          lapseStreak,
          totalLapses,
          isLeech,
        },
        eff,
        R,
        1
      );
    }

    const sForget = round2(
      clamp(
        FSRS_PARAMS.W11 *
          Math.pow(dNext, -FSRS_PARAMS.W12) *
          (Math.pow(prev.stability + 1, FSRS_PARAMS.W13) - 1) *
          Math.exp(FSRS_PARAMS.W14 * (1 - R)),
        2.0,
        Math.max(2.0, prev.stability * 0.45)
      )
    );
    return finishReview(
      {
        ...prev,
        subPhase: 'RECOVER',
        difficulty: dNext,
        stability: 1.0,
        recoveryTargetS: sForget,
        lastReviewedAt: ts,
        nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
        lapseStreak,
        totalLapses,
        isLeech,
      },
      eff,
      R,
      1
    );
  }

  // 2. 早期跨睡眠巩固（EARLY_1 / EARLY_2）
  if (prev.subPhase === 'EARLY_1') {
    if (eff === 'FUZZY') {
      const totalLapses = (prev.totalLapses ?? 0) + 1;
      return finishReview(
        {
          ...prev,
          difficulty: dNext,
          stability: 1.0,
          lastReviewedAt: ts,
          nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
          totalLapses,
          isLeech: Boolean(prev.isLeech) || totalLapses >= 4,
        },
        eff,
        R,
        1
      );
    }
    const gap = eff === 'PERFECT' ? 2 : 1;
    const sNext = eff === 'PERFECT' ? 2.0 : 1.5;
    return finishReview(
      {
        ...prev,
        subPhase: 'EARLY_2',
        difficulty: dNext,
        stability: sNext,
        lastReviewedAt: ts,
        nextDueAt: addNaturalDays(ts, gap, merged.dayCutoffHour),
        lapseStreak: 0,
      },
      eff,
      R,
      gap
    );
  }

  if (prev.subPhase === 'EARLY_2') {
    if (eff === 'FUZZY') {
      const totalLapses = (prev.totalLapses ?? 0) + 1;
      return finishReview(
        {
          ...prev,
          difficulty: dNext,
          stability: 1.5,
          lastReviewedAt: ts,
          nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
          totalLapses,
          isLeech: Boolean(prev.isLeech) || totalLapses >= 4,
        },
        eff,
        R,
        1
      );
    }
    const sNext = eff === 'PERFECT' ? 4.0 : 3.0;
    const gap = calcIntervalDays(sNext, merged);
    return finishReview(
      {
        ...prev,
        subPhase: 'NORMAL',
        difficulty: dNext,
        stability: sNext,
        lastReviewedAt: ts,
        nextDueAt: addNaturalDays(ts, gap, merged.dayCutoffHour),
        lapseStreak: 0,
      },
      eff,
      R,
      gap
    );
  }

  // 3. 次日唤醒确认（RECOVER）
  if (prev.subPhase === 'RECOVER') {
    if (eff === 'FUZZY') {
      const totalLapses = (prev.totalLapses ?? 0) + 1;
      const tightened = round2(Math.max(1.5, (prev.recoveryTargetS ?? 2.0) * 0.75));
      return finishReview(
        {
          ...prev,
          difficulty: dNext,
          stability: 1.0,
          recoveryTargetS: tightened,
          lastReviewedAt: ts,
          nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
          totalLapses,
          isLeech: Boolean(prev.isLeech) || totalLapses >= 4,
        },
        eff,
        R,
        1
      );
    }
    const sNext = round2(Math.max(2.0, prev.recoveryTargetS ?? 3.0));
    const gap = calcIntervalDays(sNext, merged);
    const isLeech = sNext >= FSRS_PARAMS.LEECH_CLEAR_S ? false : Boolean(prev.isLeech);
    return finishReview(
      {
        ...prev,
        subPhase: 'NORMAL',
        difficulty: dNext,
        stability: sNext,
        recoveryTargetS: null,
        lastReviewedAt: ts,
        nextDueAt: addNaturalDays(ts, gap, merged.dayCutoffHour),
        graduatedAt: prev.graduatedAt ?? (sNext >= FSRS_PARAMS.GRADUATION_S ? ts : null),
        lapseStreak: 0,
        isLeech,
      },
      eff,
      R,
      gap
    );
  }

  // 4. 常规 DSR 区间（NORMAL）
  if (eff === 'FUZZY') {
    const totalLapses = (prev.totalLapses ?? 0) + 1;
    const targetS = round2(Math.max(2.0, prev.stability * 0.65));
    return finishReview(
      {
        ...prev,
        subPhase: 'RECOVER',
        difficulty: dNext,
        stability: 1.0,
        recoveryTargetS: targetS,
        lastReviewedAt: ts,
        nextDueAt: addNaturalDays(ts, 1, merged.dayCutoffHour),
        totalLapses,
        isLeech: Boolean(prev.isLeech) || totalLapses >= 4,
      },
      eff,
      R,
      1
    );
  }

  const mult = eff === 'PERFECT' ? FSRS_PARAMS.EASY_MULT : 1.0;
  // 防除零兜底：异常历史或旧数据若出现 stability <= 0，下限钳制为 0.5
  const safeS = Math.max(0.5, prev.stability);
  const growth =
    1 +
    Math.exp(FSRS_PARAMS.W8) *
      (11 - dNext) *
      Math.pow(safeS, -FSRS_PARAMS.W9) *
      (Math.exp(FSRS_PARAMS.W10 * (1 - R)) - 1) *
      mult;
  const sNext = round2(Math.min(FSRS_PARAMS.MAX_STABILITY, safeS * growth));
  const gap = calcIntervalDays(sNext, merged);
  const graduatedAt = prev.graduatedAt ?? (sNext >= FSRS_PARAMS.GRADUATION_S ? ts : null);
  const isLeech = sNext >= FSRS_PARAMS.LEECH_CLEAR_S ? false : Boolean(prev.isLeech);

  return finishReview(
    {
      ...prev,
      subPhase: 'NORMAL',
      difficulty: dNext,
      stability: sNext,
      recoveryTargetS: null,
      lastReviewedAt: ts,
      nextDueAt: addNaturalDays(ts, gap, merged.dayCutoffHour),
      graduatedAt,
      lapseStreak: 0,
      isLeech,
    },
    eff,
    R,
    gap
  );
}

/**
 * 往日补录事件序重放纯函数
 */
export function replayEventsFrom(
  anchorState,
  sortedEvents,
  meta = { contentLines: [], tags: [], presetCode: null },
  fallbackCfg = DEFAULT_ALGO_CONFIG
) {
  let curr = { ...anchorState };
  const updatedLogs = [];
  for (const ev of sortedEvents) {
    const evCfg = ev.cfgSnapshot ?? fallbackCfg;
    const beforeSnap = curr;
    if (ev.rating === 'READ_PRACTICE') {
      curr = onReadPractice(curr, ev.reviewedAt, ev.peekCount ?? 0, evCfg);
      updatedLogs.push({
        eventId: ev.id,
        beforeSnapshot: beforeSnap,
        afterSnapshot: curr,
        effectiveRating: 'READ_PRACTICE',
      });
    } else if (ev.rating === 'FIRST_RECITED') {
      curr = onFirstRecited(curr, meta, ev.reviewedAt, evCfg);
      updatedLogs.push({
        eventId: ev.id,
        beforeSnapshot: beforeSnap,
        afterSnapshot: curr,
        effectiveRating: 'FIRST_RECITED',
      });
    } else {
      const res = applyReview(curr, ev.rating, ev.reviewedAt, evCfg, {
        assistMode: ev.assistMode,
        peekCount: ev.peekCount,
      });
      curr = res.nextState;
      updatedLogs.push({
        eventId: ev.id,
        beforeSnapshot: beforeSnap,
        afterSnapshot: curr,
        effectiveRating: res.effectiveRating,
        retrievability: res.retrievability,
      });
    }
  }
  return { finalState: curr, updatedLogs };
}

/**
 * 估算当前记忆保留率百分比（0..100）
 */
export function estimateRetentionPercent(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  if (!poem.lastReviewedAt || poem.status !== 'ACTIVE' || poem.stability <= 0) return 0;
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const elapsed = Math.max(0, diffNaturalDays(poem.lastReviewedAt, now, merged.dayCutoffHour));
  const R = computeRetrievability(elapsed, poem.stability);
  return clamp(Math.round(R * 100), 5, 100);
}

/**
 * 判断某首诗在给定时间是否到期（按自然日比较）
 */
export function isDueToday(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  if (poem.status !== 'ACTIVE' || !poem.nextDueAt) return false;
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  return diffNaturalDays(poem.nextDueAt, now, merged.dayCutoffHour) >= 0;
}

/**
 * 客观风险排序分（分值越高越优先）
 */
export function computePriorityScore(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  if (poem.status !== 'ACTIVE' || !poem.nextDueAt) return -1;
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  let tier = 0;
  if (poem.subPhase === 'RECOVER') tier = 2;
  else if (poem.subPhase === 'EARLY_1' || poem.subPhase === 'EARLY_2') tier = 1;

  const elapsed = poem.lastReviewedAt
    ? Math.max(0, diffNaturalDays(poem.lastReviewedAt, now, merged.dayCutoffHour))
    : 1;
  const rPercent = computeRetrievability(elapsed, poem.stability) * 100;
  return round2(tier * 1000 + (100 - rPercent) * 10 + (poem.difficulty ?? 5.0));
}

export function remainingReviewQuota(dailyReviewCap, todayReviewCount) {
  return Math.max(0, dailyReviewCap - Math.max(0, todayReviewCount));
}

/**
 * 生成未来 N 天（含今天）每日待复习首数预报
 */
export function buildForecast(poems, days = 7, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const counts = Array.from({ length: days }, (_, offset) => {
    const d = addNaturalDays(now, offset, merged.dayCutoffHour);
    return {
      offset,
      date: formatLocalYmd(d),
      count: 0,
    };
  });

  for (const p of poems) {
    if (p.status !== 'ACTIVE' || !p.nextDueAt) continue;
    const diff = diffNaturalDays(now, p.nextDueAt, merged.dayCutoffHour);
    if (diff <= 0) {
      counts[0].count += 1;
    } else if (diff < days) {
      counts[diff].count += 1;
    }
  }
  return counts;
}

/**
 * 5 阶诗芽成长树派生映射（纯派生，不入库）
 */
export function deriveGrowthTier(poem) {
  if (poem.status === 'LEARNING') {
    return { tier: 0, code: 'LEARNING', label: '初学跟读', icon: '🌱' };
  }
  if (poem.subPhase === 'RECOVER') {
    return { tier: -1, code: 'RECOVER', label: '露珠唤醒', icon: '💧' };
  }
  if (poem.stability >= FSRS_PARAMS.GRADUATION_S || poem.graduatedAt != null) {
    return { tier: 5, code: 'TIER_5', label: '硕果毕业', icon: '🍎' };
  }
  if (poem.stability >= 40) {
    return { tier: 4, code: 'TIER_4', label: '繁花盛开', icon: '🌸' };
  }
  if (poem.stability >= 15) {
    return { tier: 3, code: 'TIER_3', label: '含苞待放', icon: '🌷' };
  }
  if (poem.stability >= 4) {
    return { tier: 2, code: 'TIER_2', label: '抽枝展叶', icon: '🌿' };
  }
  return { tier: 1, code: 'TIER_1', label: '初生新芽', icon: '🌱' };
}

function toIsoOrNull(val) {
  if (!val) return null;
  const d = new Date(val);
  return Number.isNaN(d.getTime()) ? null : d.toISOString();
}

function toDateOrNull(val) {
  if (val == null) return null;
  const d = typeof val === 'number' ? new Date(val) : new Date(val);
  return Number.isNaN(d.getTime()) ? null : d;
}

/**
 * 提取可序列化 v2 状态快照（用于无损撤销与日志审计）
 */
export function extractSnapshot(state, extra = {}) {
  return {
    schemaVersion: 2,
    status: state.status,
    subPhase: state.subPhase ?? 'NONE',
    difficulty: state.difficulty ?? 5.0,
    stability: state.stability ?? 0.0,
    recoveryTargetS: state.recoveryTargetS ?? null,
    graduatedAt: toIsoOrNull(state.graduatedAt),
    learningReadDays: state.learningReadDays ?? 0,
    learningReadCount: state.learningReadCount ?? 0,
    learningPeekCount: state.learningPeekCount ?? 0,
    lastReadAt: toIsoOrNull(state.lastReadAt),
    firstRecitedAt: toIsoOrNull(state.firstRecitedAt),
    lastReviewedAt: toIsoOrNull(state.lastReviewedAt),
    nextDueAt: toIsoOrNull(state.nextDueAt),
    lapseStreak: state.lapseStreak ?? 0,
    totalLapses: state.totalLapses ?? 0,
    isLeech: Boolean(state.isLeech),
    ...extra,
  };
}

/**
 * 共享旧快照迁移规则（与 3.3 节 100% 一致）
 */
export function migrateLegacySnapshot(legacyObj) {
  const easeFactor = legacyObj.easeFactor ?? 2.0;
  const dMig = clamp(round2(5.0 - (easeFactor - 2.0) * 4.0), 1.5, 8.5);
  const firstRecitedAt = toDateOrNull(legacyObj.firstRecitedAt ?? legacyObj.firstRecitedAtMs);
  const lastReviewedAt = toDateOrNull(legacyObj.lastReviewedAt ?? legacyObj.lastReviewedAtMs);
  const nextDueAt = toDateOrNull(legacyObj.nextDueAt ?? legacyObj.nextDueAtMs);

  const stageMap = { 3: 3.0, 4: 6.0, 5: 11.0, 6: 22.0, 7: 45.0, 8: 70.0 };
  const resumeMap = { 4: 5.0, 5: 8.0, 6: 15.0, 9: 30.0 };

  function mapActiveFields(origStatus) {
    if (origStatus === 'LEARNING') {
      return { subPhase: 'NONE', stability: 0.0, recoveryTargetS: null, graduatedAt: null };
    }
    if (origStatus === 'REVIEWING') {
      const stage = legacyObj.stage ?? 1;
      if (stage <= 1) return { subPhase: 'EARLY_1', stability: 1.0, recoveryTargetS: null, graduatedAt: null };
      if (stage === 2) return { subPhase: 'EARLY_2', stability: 1.5, recoveryTargetS: null, graduatedAt: null };
      return {
        subPhase: 'NORMAL',
        stability: stageMap[stage] ?? 70.0,
        recoveryTargetS: null,
        graduatedAt: null,
      };
    }
    if (origStatus === 'RELEARNING') {
      const rStage = legacyObj.resumeStage;
      return {
        subPhase: 'RECOVER',
        stability: 1.0,
        recoveryTargetS: resumeMap[rStage] ?? 6.0,
        graduatedAt: rStage === 9 ? (lastReviewedAt ?? firstRecitedAt ?? new Date()) : null,
      };
    }
    if (origStatus === 'MASTERED') {
      const checkCount = legacyObj.masteredCheckCount ?? 0;
      return {
        subPhase: 'NORMAL',
        stability: checkCount > 0 ? 180.0 : 110.0,
        recoveryTargetS: null,
        graduatedAt: lastReviewedAt ?? firstRecitedAt ?? new Date(),
      };
    }
    return { subPhase: 'NONE', stability: 0.0, recoveryTargetS: null, graduatedAt: null };
  }

  let newStatus = 'ACTIVE';
  let mapped;
  if (legacyObj.status === 'LEARNING') {
    newStatus = 'LEARNING';
    mapped = mapActiveFields('LEARNING');
  } else if (legacyObj.status === 'PAUSED') {
    newStatus = 'PAUSED';
    const prev = legacyObj.pausedPrevStatus || 'REVIEWING';
    mapped = mapActiveFields(prev);
  } else {
    newStatus = 'ACTIVE';
    mapped = mapActiveFields(legacyObj.status);
  }

  return {
    status: newStatus,
    subPhase: mapped.subPhase,
    difficulty: dMig,
    stability: mapped.stability,
    recoveryTargetS: mapped.recoveryTargetS,
    graduatedAt: mapped.graduatedAt,
    learningReadDays: 0,
    learningReadCount: 0,
    learningPeekCount: 0,
    lastReadAt: null,
    firstRecitedAt,
    lastReviewedAt,
    nextDueAt,
    lapseStreak: legacyObj.lapseStreak ?? 0,
    totalLapses: legacyObj.totalLapses ?? 0,
    isLeech: Boolean(legacyObj.isLeech),
  };
}

/**
 * 三层跨版本撤销快照还原
 */
export function parseSnapshotForUndo(jsonOrObj) {
  if (!jsonOrObj) return null;
  const obj = typeof jsonOrObj === 'string' ? JSON.parse(jsonOrObj) : jsonOrObj;
  if (!obj || typeof obj !== 'object') return null;

  if (obj.schemaVersion === 2) {
    return {
      status: obj.status,
      subPhase: obj.subPhase ?? 'NONE',
      difficulty: obj.difficulty ?? 5.0,
      stability: obj.stability ?? 0.0,
      recoveryTargetS: obj.recoveryTargetS ?? null,
      graduatedAt: toDateOrNull(obj.graduatedAt),
      learningReadDays: obj.learningReadDays ?? 0,
      learningReadCount: obj.learningReadCount ?? 0,
      learningPeekCount: obj.learningPeekCount ?? 0,
      lastReadAt: toDateOrNull(obj.lastReadAt),
      firstRecitedAt: toDateOrNull(obj.firstRecitedAt),
      lastReviewedAt: toDateOrNull(obj.lastReviewedAt),
      nextDueAt: toDateOrNull(obj.nextDueAt),
      lapseStreak: obj.lapseStreak ?? 0,
      totalLapses: obj.totalLapses ?? 0,
      isLeech: Boolean(obj.isLeech),
    };
  }

  // Layer 1 & 2: 旧快照识别与 JS ISO 字符串 / ms 字段适配
  if ('stage' in obj || obj.status === 'REVIEWING' || obj.status === 'RELEARNING' || obj.status === 'MASTERED') {
    return migrateLegacySnapshot(obj);
  }

  return null;
}
