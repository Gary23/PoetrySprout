/**
 * 诗芽 PoetrySprout · 艾宾浩斯纯自然日 8 阶段 + 任意节点遗忘恢复引擎
 * 端云同构核心纯函数（与 Android Kotlin EbbinghausScheduler 100% 对齐）
 */

export const STANDARD_STAGES = [
  { stage: 1, name: '次日巩固（连背第2天）', baseGapDays: 1 },
  { stage: 2, name: '二日连固（连背第3天）', baseGapDays: 1 },
  { stage: 3, name: '短期强化', baseGapDays: 2 },
  { stage: 4, name: '一周检验', baseGapDays: 4 },
  { stage: 5, name: '半月检验', baseGapDays: 7 },
  { stage: 6, name: '月度检验', baseGapDays: 15 },
  { stage: 7, name: '双月检验', baseGapDays: 30 },
  { stage: 8, name: '百日毕业考', baseGapDays: 45 },
];

export const DEFAULT_ALGO_CONFIG = {
  dayCutoffHour: 4,
  spotCheckFirstDays: 120,
  spotCheckLaterDays: 180,
};

const BASE_GAP_MAP = Object.fromEntries(STANDARD_STAGES.map((s) => [s.stage, s.baseGapDays]));
const STAGE_NAME_MAP = Object.fromEntries(STANDARD_STAGES.map((s) => [s.stage, s.name]));

export function getStageName(stage) {
  if (stage <= 0) return '初学中';
  if (stage >= 9) return '已毕业';
  return STAGE_NAME_MAP[stage] || `第${stage}轮`;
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

export function clampEf(ef) {
  return Math.min(2.5, Math.max(1.3, Number(ef.toFixed(2))));
}

/**
 * 计算某标准阶段的实际间隔天数（Stage 1~4 固定整数天；Stage 5~8 受 ef 难度系数微调）
 */
export function calcStageGapDays(stage, ef = 2.0) {
  const base = BASE_GAP_MAP[stage] ?? 1;
  if (stage <= 4) return base;
  const factor = Math.min(1.25, Math.max(0.65, ef / 2.0));
  return Math.max(1, Math.round(base * factor));
}

export function nextSpotCheckDays(masteredCheckCount, cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  return masteredCheckCount === 0 ? merged.spotCheckFirstDays : merged.spotCheckLaterDays;
}

/**
 * 首次独立完整背诵通关 → 正式启动艾宾浩斯曲线，进入 Stage 1（次日巩固 +1 天）
 */
export function onFirstRecited(now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  return {
    status: 'REVIEWING',
    stage: 1,
    easeFactor: 2.0,
    firstRecitedAt: new Date(now),
    lastReviewedAt: new Date(now),
    nextDueAt: addNaturalDays(now, 1, merged.dayCutoffHour),
    relearnSteps: [],
    relearnStepIndex: 0,
    relearnFuzzyStreak: 0,
    resumeStage: null,
    masteredCheckCount: 0,
    lapseStreak: 0,
    totalLapses: 0,
    isLeech: false,
  };
}

/**
 * 提取可序列化状态快照（用于无损撤销与日志审计）
 */
export function extractSnapshot(state) {
  return {
    status: state.status,
    stage: state.stage,
    easeFactor: state.easeFactor,
    firstRecitedAt: state.firstRecitedAt ? new Date(state.firstRecitedAt).toISOString() : null,
    lastReviewedAt: state.lastReviewedAt ? new Date(state.lastReviewedAt).toISOString() : null,
    nextDueAt: state.nextDueAt ? new Date(state.nextDueAt).toISOString() : null,
    relearnSteps: [...(state.relearnSteps || [])],
    relearnStepIndex: state.relearnStepIndex ?? 0,
    relearnFuzzyStreak: state.relearnFuzzyStreak ?? 0,
    resumeStage: state.resumeStage ?? null,
    masteredCheckCount: state.masteredCheckCount ?? 0,
    lapseStreak: state.lapseStreak ?? 0,
    totalLapses: state.totalLapses ?? 0,
    isLeech: Boolean(state.isLeech),
  };
}

/**
 * 任意节点复习打卡核心引擎
 * @param {object} prev 当前调度状态
 * @param {'PERFECT'|'GOOD'|'FUZZY'|'FORGOT'} rating 4 级评价
 * @param {Date} now 真实打卡时间（支持补录）
 * @param {object} cfg 算法配置
 */
export function applyReview(prev, rating, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  const next = {
    ...prev,
    relearnSteps: [...(prev.relearnSteps || [])],
    lastReviewedAt: new Date(now),
  };

  if (prev.status === 'LEARNING') {
    throw new Error('初学中的古诗请先完成首次独立背诵通关（onFirstRecited）');
  }

  // 1. 毕业荣誉抽查分支（MASTERED）
  if (prev.status === 'MASTERED') {
    if (rating === 'PERFECT' || rating === 'GOOD') {
      next.masteredCheckCount = (prev.masteredCheckCount ?? 0) + 1;
      next.relearnFuzzyStreak = 0;
      next.lapseStreak = 0;
      if (rating === 'PERFECT') {
        next.easeFactor = clampEf(prev.easeFactor + 0.05);
      }
      next.nextDueAt = addNaturalDays(now, nextSpotCheckDays(next.masteredCheckCount, merged), merged.dayCutoffHour);
      return next;
    }
    // 毕业抽查遗忘：保留历史勋章，转入抢救队列，完成后恢复 MASTERED
    next.status = 'RELEARNING';
    next.resumeStage = 9;
    next.relearnSteps = rating === 'FUZZY' ? [1, 7] : [1, 3, 7, 15];
    next.relearnStepIndex = 0;
    next.relearnFuzzyStreak = 0;
    next.easeFactor = clampEf(prev.easeFactor - (rating === 'FUZZY' ? 0.15 : 0.25));
    next.lapseStreak = (prev.lapseStreak ?? 0) + 1;
    next.totalLapses = (prev.totalLapses ?? 0) + 1;
    next.isLeech = Boolean(prev.isLeech) || next.totalLapses >= 4;
    next.nextDueAt = addNaturalDays(now, next.relearnSteps[0], merged.dayCutoffHour);
    return next;
  }

  // 2. 抢救加固中分支（RELEARNING）
  if (prev.status === 'RELEARNING') {
    if (rating === 'PERFECT' || rating === 'GOOD') {
      next.relearnFuzzyStreak = 0;
      const nextIdx = (prev.relearnStepIndex ?? 0) + 1;
      if (nextIdx < next.relearnSteps.length) {
        next.relearnStepIndex = nextIdx;
        next.nextDueAt = addNaturalDays(now, next.relearnSteps[nextIdx], merged.dayCutoffHour);
        return next;
      }
      // 抢救最后一步通过 → 回归目标阶段 resumeStage
      const targetStage = prev.resumeStage ?? 5;
      next.relearnSteps = [];
      next.relearnStepIndex = 0;
      next.resumeStage = null;
      next.lapseStreak = 0;
      if (targetStage >= 9) {
        next.status = 'MASTERED';
        next.stage = 9;
        next.nextDueAt = addNaturalDays(
          now,
          nextSpotCheckDays(next.masteredCheckCount ?? 0, merged),
          merged.dayCutoffHour
        );
      } else {
        next.status = 'REVIEWING';
        next.stage = targetStage;
        next.nextDueAt = addNaturalDays(now, calcStageGapDays(targetStage, next.easeFactor), merged.dayCutoffHour);
      }
      return next;
    }

    if (rating === 'FUZZY' && (prev.relearnFuzzyStreak ?? 0) === 0) {
      next.easeFactor = clampEf(prev.easeFactor - 0.10);
      next.relearnFuzzyStreak = 1;
      next.totalLapses = (prev.totalLapses ?? 0) + 1;
      next.isLeech = Boolean(prev.isLeech) || next.totalLapses >= 4;
      next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
      return next;
    }

    // 抢救中再次 FORGOT，或连续两次 FUZZY 视同 FORGOT：重置回抢救第 1 步，目标阶段再降 1 档，触发钉子户检测
    next.relearnStepIndex = 0;
    next.relearnFuzzyStreak = 0;
    next.resumeStage = prev.resumeStage === 9 ? 6 : Math.max(4, (prev.resumeStage ?? 5) - 1);
    next.easeFactor = clampEf(prev.easeFactor - 0.20);
    next.lapseStreak = (prev.lapseStreak ?? 0) + 1;
    next.totalLapses = (prev.totalLapses ?? 0) + 1;
    next.isLeech = Boolean(prev.isLeech) || next.lapseStreak >= 2 || next.totalLapses >= 4;
    next.nextDueAt = addNaturalDays(now, next.relearnSteps[0] ?? 1, merged.dayCutoffHour);
    return next;
  }

  // 3. 标准复习中分支（REVIEWING, stage 1..8）
  if (rating === 'PERFECT' || rating === 'GOOD') {
    next.relearnFuzzyStreak = 0;
    next.lapseStreak = 0;
    if (rating === 'PERFECT') {
      next.easeFactor = clampEf(prev.easeFactor + 0.05);
    }
    if (prev.stage >= 8) {
      next.status = 'MASTERED';
      next.stage = 9;
      next.masteredCheckCount = 0;
      next.nextDueAt = addNaturalDays(now, merged.spotCheckFirstDays, merged.dayCutoffHour);
    } else {
      next.stage = prev.stage + 1;
      next.nextDueAt = addNaturalDays(now, calcStageGapDays(next.stage, next.easeFactor), merged.dayCutoffHour);
    }
    return next;
  }

  if (rating === 'FUZZY') {
    next.relearnFuzzyStreak = 0;
    next.easeFactor = clampEf(prev.easeFactor - 0.15);
    next.totalLapses = (prev.totalLapses ?? 0) + 1;
    if (prev.stage <= 2) {
      next.stage = prev.stage;
      next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
    } else if (prev.stage === 3) {
      next.stage = 2;
      next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
    } else if (prev.stage <= 5) {
      next.status = 'RELEARNING';
      next.relearnSteps = [1];
      next.relearnStepIndex = 0;
      next.resumeStage = 4;
      next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
    } else {
      // Stage 6/7/8 模糊：轻度抢救 [+1d, +3d] → 回退 2 档（4/5/6）
      next.status = 'RELEARNING';
      next.relearnSteps = [1, 3];
      next.relearnStepIndex = 0;
      next.resumeStage = prev.stage - 2;
      next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
    }
    next.isLeech = Boolean(prev.isLeech) || next.totalLapses >= 4;
    return next;
  }

  // FORGOT（重度遗忘）
  next.relearnFuzzyStreak = 0;
  next.easeFactor = clampEf(prev.easeFactor - 0.25);
  next.lapseStreak = (prev.lapseStreak ?? 0) + 1;
  next.totalLapses = (prev.totalLapses ?? 0) + 1;
  next.isLeech = Boolean(prev.isLeech) || next.lapseStreak >= 2 || next.totalLapses >= 4;

  if (prev.stage <= 3) {
    // 早期遗忘重置回 Stage 1，重新完成连背 3 天
    next.stage = 1;
    next.nextDueAt = addNaturalDays(now, 1, merged.dayCutoffHour);
    return next;
  }

  // Stage 4..8 触发纯天级抢救队列
  const steps = prev.stage <= 5 ? [1, 3] : [1, 3, 7];
  next.status = 'RELEARNING';
  next.relearnSteps = steps;
  next.relearnStepIndex = 0;
  next.resumeStage = prev.stage <= 4 ? 4 : prev.stage === 5 ? 5 : 6;
  next.nextDueAt = addNaturalDays(now, steps[0], merged.dayCutoffHour);
  return next;
}

/**
 * 估算当前记忆保留率 R(t) = exp(-t / S)，返回 0..100 百分比
 */
export function estimateRetentionPercent(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  if (!poem.lastReviewedAt || poem.status === 'LEARNING' || poem.status === 'PAUSED') return 0;
  const elapsed = Math.max(0, diffNaturalDays(poem.lastReviewedAt, now, cfg.dayCutoffHour));
  let scheduledGap = 1;
  if (poem.status === 'RELEARNING') {
    scheduledGap = (poem.relearnSteps || [1])[poem.relearnStepIndex ?? 0] ?? 1;
  } else if (poem.status === 'MASTERED') {
    scheduledGap = nextSpotCheckDays(poem.masteredCheckCount ?? 0, cfg);
  } else {
    scheduledGap = calcStageGapDays(poem.stage, poem.easeFactor ?? 2.0);
  }
  const stabilityS = Math.max(1, scheduledGap / -Math.log(0.8)); // 到期时 R(I) = 80%
  const retention = Math.exp(-elapsed / stabilityS);
  return Math.max(5, Math.min(100, Math.round(retention * 100)));
}

function isScheduledStatus(status) {
  return status === 'REVIEWING' || status === 'RELEARNING' || status === 'MASTERED';
}

export function remainingReviewQuota(dailyReviewCap, todayReviewCount) {
  return Math.max(0, dailyReviewCap - Math.max(0, todayReviewCount));
}

/**
 * 计算到期任务的遗忘风险优先级分（分越高越优先复习）
 */
export function computePriorityScore(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  if (!poem.nextDueAt || !isScheduledStatus(poem.status)) return -1;
  let scheduledGap;
  if (poem.status === 'RELEARNING') {
    scheduledGap = (poem.relearnSteps || [1])[poem.relearnStepIndex ?? 0] ?? 1;
  } else if (poem.status === 'MASTERED') {
    scheduledGap = nextSpotCheckDays(poem.masteredCheckCount ?? 0, merged);
  } else {
    scheduledGap = calcStageGapDays(poem.stage, poem.easeFactor ?? 2.0);
  }
  const elapsed = poem.lastReviewedAt
    ? Math.max(0, diffNaturalDays(poem.lastReviewedAt, now, merged.dayCutoffHour))
    : scheduledGap;

  const isRelearningBonus = poem.status === 'RELEARNING' ? 100 : 0;
  const overdueRatio = Math.min(3.0, elapsed / Math.max(1, scheduledGap));
  const earlyStageBonus = poem.status !== 'MASTERED' && poem.stage <= 3 ? 25 : 0;
  const difficultyBonus = (2.5 - (poem.easeFactor ?? 2.0)) * 20;

  return Number((isRelearningBonus + overdueRatio * 50 + earlyStageBonus + difficultyBonus).toFixed(2));
}

/**
 * 判断某首诗在给定时间是否到期（按自然日比较）
 */
export function isDueToday(poem, now = new Date(), cfg = DEFAULT_ALGO_CONFIG) {
  const merged = { ...DEFAULT_ALGO_CONFIG, ...cfg };
  if (!poem.nextDueAt || !isScheduledStatus(poem.status)) return false;
  return diffNaturalDays(poem.nextDueAt, now, merged.dayCutoffHour) >= 0;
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
    if (!p.nextDueAt || !isScheduledStatus(p.status)) continue;
    const diff = diffNaturalDays(now, p.nextDueAt, merged.dayCutoffHour);
    if (diff <= 0) {
      counts[0].count += 1; // 逾期与今日到期统一计入今日
    } else if (diff < days) {
      counts[diff].count += 1;
    }
  }
  return counts;
}

export function formatLocalYmd(date) {
  const d = new Date(date);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}
