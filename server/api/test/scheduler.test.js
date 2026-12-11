import test from 'node:test';
import assert from 'node:assert/strict';
import {
  FSRS_PARAMS,
  DEFAULT_ALGO_CONFIG,
  addNaturalDays,
  diffNaturalDays,
  createInitialLearningState,
  computeRetrievability,
  calcIntervalDays,
  computeInitialDifficulty,
  resolveEffectiveRating,
  onReadPractice,
  onFirstRecited,
  applyReview,
  replayEventsFrom,
  estimateRetentionPercent,
  isDueToday,
  computePriorityScore,
  buildForecast,
  deriveGrowthTier,
  extractSnapshot,
  parseSnapshotForUndo,
} from '../src/domain/scheduler.js';

const LINES_20 = ['床前明月光', '疑是地上霜', '举头望明月', '低头思故乡']; // 20 chars
const LINES_28 = ['朝辞白帝彩云间', '千里江陵一日还', '两岸猿声啼不住', '轻舟已过万重山']; // 28 chars
const LINES_56 = [
  '昔人已乘黄鹤去',
  '此地空余黄鹤楼',
  '黄鹤一去不复返',
  '白云千载空悠悠',
  '晴川历历汉阳树',
  '芳草萋萋鹦鹉洲',
  '日暮乡关何处是',
  '烟波江上使人愁',
]; // 56 chars

test('场景1：简单短诗（20字，1天速通，全程盲背 PERFECT，稳固 0.93）', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  let t = new Date('2026-01-01T19:00:00+08:00');
  let s = createInitialLearningState();
  s = onReadPractice(s, t, 0, cfg);
  assert.equal(s.learningReadDays, 1);

  s = onFirstRecited(s, { contentLines: LINES_20, tags: ['必背75首'], presetCode: 'DBJ-001' }, t, cfg);
  assert.equal(s.difficulty, 3.1);
  assert.equal(s.subPhase, 'EARLY_1');
  assert.equal(s.stability, 1.0);

  const gaps = [diffNaturalDays(t, s.nextDueAt, cfg.dayCutoffHour)];
  for (let i = 0; i < 8; i++) {
    t = s.nextDueAt;
    const res = applyReview(s, 'PERFECT', t, cfg, { assistMode: 'BLIND', peekCount: 0 });
    s = res.nextState;
    gaps.push(res.nextGapDays);
  }
  assert.deepEqual(gaps, [1, 2, 3, 8, 19, 42, 84, 156, 180]);
  assert.ok(s.graduatedAt !== null);
  assert.ok(s.stability >= FSRS_PARAMS.GRADUATION_S);
});

test('场景2：中等绝句（28字，2天熟读，全程盲背 GOOD，稳固 0.93）', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  let t = new Date('2026-01-01T19:00:00+08:00');
  let s = createInitialLearningState();
  s = onReadPractice(s, t, 0, cfg);
  t = addNaturalDays(t, 1, cfg.dayCutoffHour);
  s = onReadPractice(s, t, 0, cfg);
  assert.equal(s.learningReadDays, 2);

  s = onFirstRecited(s, { contentLines: LINES_28, tags: ['必背75首'], presetCode: 'DBJ-010' }, t, cfg);
  assert.equal(s.difficulty, 4.8);

  const gaps = [diffNaturalDays(t, s.nextDueAt, cfg.dayCutoffHour)];
  for (let i = 0; i < 9; i++) {
    t = s.nextDueAt;
    const res = applyReview(s, 'GOOD', t, cfg, { assistMode: 'BLIND', peekCount: 0 });
    s = res.nextState;
    gaps.push(res.nextGapDays);
  }
  assert.deepEqual(gaps, [1, 1, 2, 4, 8, 14, 23, 38, 60, 92]);
  assert.ok(s.graduatedAt !== null);
});

test('场景3：中等绝句（轻松档 0.90）单参数平滑拉宽间隔', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.90 };
  let t = new Date('2026-01-01T19:00:00+08:00');
  let s = createInitialLearningState();
  s = onReadPractice(s, t, 0, cfg);
  t = addNaturalDays(t, 1, cfg.dayCutoffHour);
  s = onReadPractice(s, t, 0, cfg);
  s = onFirstRecited(s, { contentLines: LINES_28, tags: [], presetCode: 'DBJ-010' }, t, cfg);
  assert.equal(s.difficulty, 4.8);

  const gaps = [diffNaturalDays(t, s.nextDueAt, cfg.dayCutoffHour)];
  for (let i = 0; i < 8; i++) {
    t = s.nextDueAt;
    const res = applyReview(s, 'GOOD', t, cfg, { assistMode: 'BLIND', peekCount: 0 });
    s = res.nextState;
    gaps.push(res.nextGapDays);
  }
  assert.deepEqual(gaps, [1, 1, 3, 7, 16, 33, 63, 114, 180]);
  assert.ok(s.graduatedAt !== null);
});

test('场景4：较难长诗（56字，拓展，4天熟读+偷看5次）初始难度 8.20 且步长收窄', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  let t = new Date('2026-01-01T19:00:00+08:00');
  let s = createInitialLearningState();
  for (let d = 0; d < 4; d++) {
    s = onReadPractice(s, addNaturalDays(t, d, cfg.dayCutoffHour), d === 0 ? 5 : 0, cfg);
  }
  t = addNaturalDays(t, 3, cfg.dayCutoffHour);
  s = onFirstRecited(s, { contentLines: LINES_56, tags: ['拓展80首'], presetCode: 'DBJ-080' }, t, cfg);
  assert.equal(s.difficulty, 8.2);

  // EARLY_1 -> FUZZY -> +1d, then GOOD -> +1d, EARLY_2 GOOD -> +2d, NORMAL GOOD -> +3d -> +4d -> +6d
  const gaps = [diffNaturalDays(t, s.nextDueAt, cfg.dayCutoffHour)];
  const ratings = ['FUZZY', 'GOOD', 'GOOD', 'GOOD', 'GOOD', 'GOOD'];
  for (const r of ratings) {
    t = s.nextDueAt;
    const res = applyReview(s, r, t, cfg, { assistMode: 'BLIND', peekCount: 0 });
    s = res.nextState;
    gaps.push(res.nextGapDays);
  }
  assert.deepEqual(gaps, [1, 1, 1, 2, 3, 4, 6]);
});

test('场景5：中期忘光（S=35.27 隔23天评 FORGOT）重学节省效应生效，不打回原点', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  const t0 = new Date('2026-01-01T19:00:00+08:00');
  let s = {
    ...createInitialLearningState(),
    status: 'ACTIVE',
    subPhase: 'NORMAL',
    difficulty: 4.8,
    stability: 35.27,
    firstRecitedAt: t0,
    lastReviewedAt: t0,
    nextDueAt: addNaturalDays(t0, 23, cfg.dayCutoffHour),
  };
  const t1 = addNaturalDays(t0, 23, cfg.dayCutoffHour);
  const res1 = applyReview(s, 'FORGOT', t1, cfg);
  s = res1.nextState;
  assert.equal(s.subPhase, 'RECOVER');
  assert.equal(res1.nextGapDays, 1);
  assert.ok(s.recoveryTargetS >= 4.5 && s.recoveryTargetS <= 6.0);

  // 次日唤醒通过 -> 恢复到 recoveryTargetS，再按 GOOD 稳步回升
  const t2 = s.nextDueAt;
  const res2 = applyReview(s, 'GOOD', t2, cfg);
  s = res2.nextState;
  assert.equal(s.subPhase, 'NORMAL');
  assert.ok(s.stability >= 4.5);
  assert.ok(res2.nextGapDays >= 3);
});

test('场景6：已毕业超期忘光（S=120 评 FORGOT，再连忘）RECOVER 分支优先并逐级折半', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  const t0 = new Date('2026-01-01T19:00:00+08:00');
  let s = {
    ...createInitialLearningState(),
    status: 'ACTIVE',
    subPhase: 'NORMAL',
    difficulty: 3.5,
    stability: 120.0,
    graduatedAt: t0,
    firstRecitedAt: t0,
    lastReviewedAt: t0,
    nextDueAt: addNaturalDays(t0, 80, cfg.dayCutoffHour),
  };

  let t = addNaturalDays(t0, 80, cfg.dayCutoffHour);
  s = applyReview(s, 'FORGOT', t, cfg).nextState;
  assert.equal(s.subPhase, 'RECOVER');
  const target1 = s.recoveryTargetS;
  assert.ok(target1 > 2.0 && target1 <= 120 * 0.45);
  assert.ok(s.graduatedAt !== null); // 毕业勋章永久保留

  // 连忘折半，直到 <= 1.5 才退回 EARLY_1
  t = s.nextDueAt;
  s = applyReview(s, 'FORGOT', t, cfg).nextState;
  assert.equal(s.subPhase, 'RECOVER');
  assert.equal(s.recoveryTargetS, Number((target1 * 0.5).toFixed(2)));
  assert.equal(s.isLeech, true);

  while (s.subPhase === 'RECOVER') {
    t = s.nextDueAt;
    s = applyReview(s, 'FORGOT', t, cfg).nextState;
  }
  assert.equal(s.subPhase, 'EARLY_1');
  assert.equal(s.recoveryTargetS, null);
  assert.ok(s.graduatedAt !== null);
});

test('场景7：同日重复防刷 + 提前抽查保护 + 出游超期 Spacing Effect', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  const t0 = new Date('2026-01-10T09:00:00+08:00');
  const base = {
    ...createInitialLearningState(),
    status: 'ACTIVE',
    subPhase: 'NORMAL',
    difficulty: 4.8,
    stability: 11.27,
    firstRecitedAt: new Date('2026-01-01T09:00:00+08:00'),
    lastReviewedAt: t0,
    nextDueAt: addNaturalDays(t0, 8, cfg.dayCutoffHour),
  };

  // 同日重复 GOOD：不涨 S、不降 D、不推迟 nextDueAt
  const sameDayRes = applyReview(base, 'GOOD', new Date('2026-01-10T20:00:00+08:00'), cfg);
  assert.equal(sameDayRes.nextState.stability, 11.27);
  assert.equal(sameDayRes.nextState.difficulty, 4.8);
  assert.equal(sameDayRes.nextState.nextDueAt.getTime(), base.nextDueAt.getTime());

  // 提前 +2 天抽查 GOOD：仅微涨
  const earlyRes = applyReview(base, 'GOOD', addNaturalDays(t0, 2, cfg.dayCutoffHour), cfg);
  assert.ok(earlyRes.nextGapDays <= 9);
  assert.ok(earlyRes.nextState.stability < 14);

  // 出游超期 +21 天 PERFECT：Spacing Effect 奖励跃升
  const lateRes = applyReview(base, 'PERFECT', addNaturalDays(t0, 21, cfg.dayCutoffHour), cfg);
  assert.ok(lateRes.nextGapDays >= 25);
});

test('场景8：非盲背与偷看门控（resolveEffectiveRating）及 RECOVER 摘帽', () => {
  assert.equal(resolveEffectiveRating('PERFECT', 'BLIND', 0), 'PERFECT');
  assert.equal(resolveEffectiveRating('PERFECT', 'BLIND', 1), 'FUZZY');
  assert.equal(resolveEffectiveRating('GOOD', 'FIRST_CHAR', 0), 'FUZZY');
  assert.equal(resolveEffectiveRating('FORGOT', 'FULL', 3), 'FORGOT');

  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  const t0 = new Date('2026-01-01T19:00:00+08:00');
  let s = {
    ...createInitialLearningState(),
    status: 'ACTIVE',
    subPhase: 'NORMAL',
    difficulty: 4.8,
    stability: 10.0,
    firstRecitedAt: t0,
    lastReviewedAt: t0,
    nextDueAt: addNaturalDays(t0, 7, cfg.dayCutoffHour),
  };
  const t1 = addNaturalDays(t0, 7, cfg.dayCutoffHour);
  const res1 = applyReview(s, 'PERFECT', t1, cfg, { assistMode: 'BLIND', peekCount: 1 });
  assert.equal(res1.effectiveRating, 'FUZZY');
  assert.equal(res1.nextState.subPhase, 'RECOVER');
  assert.equal(res1.nextGapDays, 1);

  // 次日盲背零偷看通过
  const t2 = res1.nextState.nextDueAt;
  const res2 = applyReview(res1.nextState, 'GOOD', t2, cfg, { assistMode: 'BLIND', peekCount: 0 });
  assert.equal(res2.nextState.subPhase, 'NORMAL');
  assert.ok(res2.nextGapDays >= 4);

  // RECOVER 恢复后若 S >= 30 自动摘除 isLeech
  const leechRecover = {
    ...s,
    subPhase: 'RECOVER',
    stability: 1.0,
    recoveryTargetS: 32.0,
    isLeech: true,
    lapseStreak: 2,
  };
  const cleared = applyReview(leechRecover, 'GOOD', t1, cfg, { assistMode: 'BLIND', peekCount: 0 });
  assert.equal(cleared.nextState.isLeech, false);
});

test('边界防护：stability <= 0 防除零与往日补录事件序重放 replayEventsFrom', () => {
  const cfg = { ...DEFAULT_ALGO_CONFIG, targetRetention: 0.93 };
  const t0 = new Date('2026-01-01T10:00:00+08:00');
  const weird = {
    ...createInitialLearningState(),
    status: 'ACTIVE',
    subPhase: 'NORMAL',
    difficulty: 5.0,
    stability: 0.0,
    firstRecitedAt: t0,
    lastReviewedAt: t0,
    nextDueAt: addNaturalDays(t0, 1, cfg.dayCutoffHour),
  };
  const res = applyReview(weird, 'GOOD', addNaturalDays(t0, 2, cfg.dayCutoffHour), cfg);
  assert.ok(Number.isFinite(res.nextState.stability));
  assert.ok(res.nextState.stability > 0.5);

  // 重放测试
  const anchor = createInitialLearningState();
  const events = [
    { id: 'e1', rating: 'READ_PRACTICE', reviewedAt: new Date('2026-01-01T18:00:00+08:00'), peekCount: 0 },
    { id: 'e2', rating: 'FIRST_RECITED', reviewedAt: new Date('2026-01-01T19:00:00+08:00') },
    { id: 'e3', rating: 'GOOD', reviewedAt: new Date('2026-01-02T19:00:00+08:00'), assistMode: 'BLIND', peekCount: 0 },
  ];
  const replayed = replayEventsFrom(anchor, events, { contentLines: LINES_20, tags: [], presetCode: 'DBJ-001' }, cfg);
  assert.equal(replayed.finalState.status, 'ACTIVE');
  assert.equal(replayed.finalState.subPhase, 'EARLY_2');
  assert.equal(replayed.updatedLogs.length, 3);
  assert.equal(replayed.updatedLogs[2].effectiveRating, 'GOOD');
});

test('三层跨版本撤销快照还原 parseSnapshotForUndo & 队列/预报/成长树', () => {
  // 旧版 JS ISO 快照（REVIEWING stage=6, MASTERED）
  const legacyReviewing = {
    status: 'REVIEWING',
    stage: 6,
    easeFactor: 2.25,
    firstRecitedAt: '2026-01-01T10:00:00.000Z',
    lastReviewedAt: '2026-01-20T10:00:00.000Z',
    nextDueAt: '2026-02-04T07:00:00.000+08:00',
    lapseStreak: 0,
    totalLapses: 1,
    isLeech: false,
  };
  const restored = parseSnapshotForUndo(JSON.stringify(legacyReviewing));
  assert.equal(restored.status, 'ACTIVE');
  assert.equal(restored.subPhase, 'NORMAL');
  assert.equal(restored.stability, 22.0);
  assert.equal(restored.difficulty, 4.0);

  const legacyMastered = {
    status: 'MASTERED',
    stage: 9,
    easeFactor: 2.0,
    masteredCheckCount: 1,
    firstRecitedAt: '2025-10-01T10:00:00.000Z',
    lastReviewedAt: '2026-01-01T10:00:00.000Z',
    nextDueAt: '2026-07-01T07:00:00.000+08:00',
  };
  const restoredMastered = parseSnapshotForUndo(legacyMastered);
  assert.equal(restoredMastered.status, 'ACTIVE');
  assert.equal(restoredMastered.stability, 180.0);
  assert.ok(restoredMastered.graduatedAt instanceof Date);

  // 新版 v2 快照 round-trip
  const v2Snap = extractSnapshot(restoredMastered, { retrievabilityAtReview: 0.91 });
  const restoredV2 = parseSnapshotForUndo(v2Snap);
  assert.equal(restoredV2.stability, 180.0);
  assert.equal(deriveGrowthTier(restoredV2).tier, 5);

  // 队列与预报
  const now = new Date('2026-02-05T10:00:00+08:00');
  assert.equal(isDueToday(restored, now), true);
  assert.ok(computePriorityScore(restored, now) > 0);
  assert.ok(estimateRetentionPercent(restored, now) > 0);
  const forecast = buildForecast([restored, restoredMastered], 7, now);
  assert.equal(forecast.length, 7);
  assert.equal(forecast[0].count, 1);
});
