import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_ALGO_CONFIG,
  addNaturalDays,
  applyReview,
  buildForecast,
  calcStageGapDays,
  computePriorityScore,
  diffNaturalDays,
  estimateRetentionPercent,
  extractSnapshot,
  isDueToday,
  onFirstRecited,
  remainingReviewQuota,
} from '../src/domain/ebbinghaus.js';
import { buildApp } from '../src/server.js';

function dt(ymd, hour = 19) {
  const [y, m, d] = ymd.split('-').map(Number);
  return new Date(y, m - 1, d, hour, 0, 0, 0);
}

describe('艾宾浩斯纯自然日 8 阶段核心算法', () => {
  it('正常 8 轮 GOOD 通关：累计正好 105 天毕业，毕业后首抽 +120 天，后续 +180 天', () => {
    const start = dt('2026-01-01');
    let state = onFirstRecited(start);
    assert.equal(state.status, 'REVIEWING');
    assert.equal(state.stage, 1);
    assert.equal(diffNaturalDays(start, state.nextDueAt), 1);

    const expectedGaps = [1, 1, 2, 4, 7, 15, 30, 45];
    let cursor = start;
    for (let i = 0; i < expectedGaps.length; i++) {
      assert.equal(diffNaturalDays(cursor, state.nextDueAt), expectedGaps[i], `Stage ${i + 1} gap mismatch`);
      cursor = new Date(state.nextDueAt);
      state = applyReview(state, 'GOOD', cursor);
    }

    assert.equal(diffNaturalDays(start, cursor), 105);
    assert.equal(state.status, 'MASTERED');
    assert.equal(state.stage, 9);
    assert.equal(diffNaturalDays(cursor, state.nextDueAt), 120);

    // 首次保鲜抽查通过后，后续拉长至 180 天
    const firstSpotCheck = new Date(state.nextDueAt);
    state = applyReview(state, 'GOOD', firstSpotCheck);
    assert.equal(state.status, 'MASTERED');
    assert.equal(state.masteredCheckCount, 1);
    assert.equal(diffNaturalDays(firstSpotCheck, state.nextDueAt), 180);
  });

  it('早期阶段（Stage 1~3）遗忘处理：模糊原地/小退，忘记重置回 Stage 1 重走连背 3 天', () => {
    let s = onFirstRecited(dt('2026-03-01'));
    // Stage 1 模糊 → 留 Stage 1, +1天
    const s1Fuzzy = applyReview(s, 'FUZZY', dt('2026-03-02'));
    assert.equal(s1Fuzzy.status, 'REVIEWING');
    assert.equal(s1Fuzzy.stage, 1);
    assert.equal(diffNaturalDays(dt('2026-03-02'), s1Fuzzy.nextDueAt), 1);

    // 推进到 Stage 3
    let s3 = applyReview(s, 'GOOD', dt('2026-03-02')); // -> Stage 2
    s3 = applyReview(s3, 'GOOD', dt('2026-03-03')); // -> Stage 3
    assert.equal(s3.stage, 3);

    // Stage 3 模糊 → 退回 Stage 2 (+1天)
    const s3Fuzzy = applyReview(s3, 'FUZZY', dt('2026-03-05'));
    assert.equal(s3Fuzzy.stage, 2);
    assert.equal(diffNaturalDays(dt('2026-03-05'), s3Fuzzy.nextDueAt), 1);

    // Stage 3 忘记 → 重置回 Stage 1 (+1天)
    const s3Forgot = applyReview(s3, 'FORGOT', dt('2026-03-05'));
    assert.equal(s3Forgot.status, 'REVIEWING');
    assert.equal(s3Forgot.stage, 1);
    assert.equal(s3Forgot.lapseStreak, 1);
    assert.equal(diffNaturalDays(dt('2026-03-05'), s3Forgot.nextDueAt), 1);
  });

  it('后期阶段（Stage 7 +30天）突然忘记：不打回原点，走 [1,3,7] 抢救后回归 Stage 6', () => {
    const s7 = {
      status: 'REVIEWING',
      stage: 7,
      easeFactor: 2.1,
      firstRecitedAt: dt('2026-01-01'),
      lastReviewedAt: dt('2026-01-31'),
      nextDueAt: dt('2026-03-02'),
      relearnSteps: [],
      relearnStepIndex: 0,
      resumeStage: null,
      masteredCheckCount: 0,
      lapseStreak: 0,
      totalLapses: 0,
      isLeech: false,
    };

    const forgotDay = dt('2026-03-02');
    let r = applyReview(s7, 'FORGOT', forgotDay);
    assert.equal(r.status, 'RELEARNING');
    assert.deepEqual(r.relearnSteps, [1, 3, 7]);
    assert.equal(r.relearnStepIndex, 0);
    assert.equal(r.resumeStage, 6);
    assert.equal(r.easeFactor, 1.85);
    assert.equal(diffNaturalDays(forgotDay, r.nextDueAt), 1);

    // 第1步 (+1d) 通过 → 下一步 +3d
    const d1 = dt('2026-03-03');
    r = applyReview(r, 'GOOD', d1);
    assert.equal(r.status, 'RELEARNING');
    assert.equal(r.relearnStepIndex, 1);
    assert.equal(diffNaturalDays(d1, r.nextDueAt), 3);

    // 第2步 (+3d) 通过 → 下一步 +7d
    const d2 = dt('2026-03-06');
    r = applyReview(r, 'GOOD', d2);
    assert.equal(r.status, 'RELEARNING');
    assert.equal(r.relearnStepIndex, 2);
    assert.equal(diffNaturalDays(d2, r.nextDueAt), 7);

    // 第3步 (+7d) 通过 → 退出抢救，回归 Stage 6，按 ef=1.85 收紧为 round(15 * 0.925) = 14 天
    const d3 = dt('2026-03-13');
    r = applyReview(r, 'GOOD', d3);
    assert.equal(r.status, 'REVIEWING');
    assert.equal(r.stage, 6);
    assert.equal(r.lapseStreak, 0);
    assert.equal(diffNaturalDays(d3, r.nextDueAt), calcStageGapDays(6, 1.85));
    assert.equal(diffNaturalDays(d3, r.nextDueAt), 14);
  });

  it('抢救中再次忘记触发钉子户保护（isLeech=true）且 ef 下限锁定 1.30', () => {
    let r = {
      status: 'RELEARNING',
      stage: 7,
      easeFactor: 1.4,
      lastReviewedAt: dt('2026-03-02'),
      nextDueAt: dt('2026-03-03'),
      relearnSteps: [1, 3, 7],
      relearnStepIndex: 1,
      resumeStage: 6,
      masteredCheckCount: 0,
      lapseStreak: 1,
      totalLapses: 2,
      isLeech: false,
    };

    r = applyReview(r, 'FORGOT', dt('2026-03-06'));
    assert.equal(r.status, 'RELEARNING');
    assert.equal(r.relearnStepIndex, 0);
    assert.equal(r.resumeStage, 5); // 降一档确保稳固
    assert.equal(r.easeFactor, 1.3); // 不低于 1.30
    assert.equal(r.isLeech, true);
    assert.equal(calcStageGapDays(8, 1.3), 29); // +45d 难诗自动收紧至 29d
  });

  it('毕业抽查遗忘：转入抢救队列 [1,3,7,15]，通过后无缝恢复 MASTERED', () => {
    const mastered = {
      status: 'MASTERED',
      stage: 9,
      easeFactor: 2.2,
      lastReviewedAt: dt('2026-01-01'),
      nextDueAt: dt('2026-05-01'),
      relearnSteps: [],
      relearnStepIndex: 0,
      resumeStage: null,
      masteredCheckCount: 1,
      lapseStreak: 0,
      totalLapses: 0,
      isLeech: false,
    };

    let r = applyReview(mastered, 'FORGOT', dt('2026-05-01'));
    assert.equal(r.status, 'RELEARNING');
    assert.deepEqual(r.relearnSteps, [1, 3, 7, 15]);
    assert.equal(r.resumeStage, 9);

    let d = dt('2026-05-01');
    for (const step of [1, 3, 7, 15]) {
      d = new Date(d.getTime() + step * 86_400_000);
      r = applyReview(r, 'GOOD', d);
    }
    assert.equal(r.status, 'MASTERED');
    assert.equal(r.stage, 9);
  });

  it('旅游逾期 5 天后打卡：以实际打卡日动态顺延，且优先级排序正确', () => {
    const overduePoem = {
      status: 'REVIEWING',
      stage: 5,
      easeFactor: 2.0,
      lastReviewedAt: dt('2026-04-01'),
      nextDueAt: dt('2026-04-08'), // 原定 +7天
      relearnSteps: [],
      relearnStepIndex: 0,
      resumeStage: null,
      masteredCheckCount: 0,
      lapseStreak: 0,
      totalLapses: 0,
      isLeech: false,
    };

    const actualDone = dt('2026-04-13'); // 超期 5 天
    assert.equal(isDueToday(overduePoem, actualDone), true);
    assert.ok(estimateRetentionPercent(overduePoem, actualDone) < 80);

    const after = applyReview(overduePoem, 'GOOD', actualDone);
    // Stage 6 (+15d) 应从 2026-04-13 起算 -> 2026-04-28
    assert.equal(diffNaturalDays(actualDone, after.nextDueAt), 15);

    const rescuePoem = { ...overduePoem, status: 'RELEARNING', relearnSteps: [1, 3, 7], relearnStepIndex: 0 };
    assert.ok(computePriorityScore(rescuePoem, actualDone) > computePriorityScore(overduePoem, actualDone));

    const forecast = buildForecast([overduePoem, rescuePoem], 7, actualDone, DEFAULT_ALGO_CONFIG);
    assert.equal(forecast[0].count, 2);
  });

  it('已毕业(MASTERED) 120天/180天荣誉抽查可正常触发 isDueToday、computePriorityScore 与 buildForecast', () => {
    const gradDay = dt('2026-01-01');
    const due120 = addNaturalDays(gradDay, 120);
    const day119 = addNaturalDays(gradDay, 119);
    const mastered = {
      status: 'MASTERED',
      stage: 9,
      easeFactor: 2.0,
      lastReviewedAt: gradDay,
      nextDueAt: due120,
      relearnSteps: [],
      relearnStepIndex: 0,
      relearnFuzzyStreak: 0,
      resumeStage: null,
      masteredCheckCount: 0,
      lapseStreak: 0,
      totalLapses: 0,
      isLeech: false,
    };

    assert.equal(isDueToday(mastered, day119), false);
    assert.equal(isDueToday(mastered, due120), true);
    assert.equal(computePriorityScore(mastered, due120), 60);

    const relearning = {
      ...mastered,
      status: 'RELEARNING',
      stage: 5,
      lastReviewedAt: addNaturalDays(due120, -1),
      nextDueAt: due120,
      relearnSteps: [1, 3],
      relearnStepIndex: 0,
    };
    const earlyReview = {
      ...mastered,
      status: 'REVIEWING',
      stage: 2,
      lastReviewedAt: addNaturalDays(due120, -1),
      nextDueAt: due120,
    };
    assert.ok(computePriorityScore(relearning, due120) > computePriorityScore(mastered, due120));
    assert.ok(computePriorityScore(earlyReview, due120) > computePriorityScore(mastered, due120));

    const fiveDaysBefore = addNaturalDays(due120, -5);
    const farMastered = {
      ...mastered,
      lastReviewedAt: fiveDaysBefore,
      nextDueAt: addNaturalDays(fiveDaysBefore, 120),
    };
    const upcomingForecast = buildForecast([mastered, farMastered], 7, fiveDaysBefore, DEFAULT_ALGO_CONFIG);
    assert.equal(upcomingForecast[0].count, 0);
    assert.equal(upcomingForecast[5].count, 1);

    const dueForecast = buildForecast([mastered], 7, due120, DEFAULT_ALGO_CONFIG);
    assert.equal(dueForecast[0].count, 1);

    const afterFirstCheck = applyReview(mastered, 'GOOD', due120);
    assert.equal(afterFirstCheck.masteredCheckCount, 1);
    assert.equal(isDueToday(afterFirstCheck, addNaturalDays(due120, 179)), false);
    assert.equal(isDueToday(afterFirstCheck, addNaturalDays(due120, 180)), true);
  });

  it('remainingReviewQuota 扣减今日已完成复习数以锁定当日总任务量', () => {
    const backlogDue = 10;
    const cap = 6;
    assert.equal(remainingReviewQuota(cap, 0), 6);
    assert.equal(remainingReviewQuota(cap, 1), 5);
    assert.equal(remainingReviewQuota(cap, 6), 0);
    assert.equal(remainingReviewQuota(cap, 7), 0);

    for (let doneToday = 0; doneToday <= cap; doneToday++) {
      const quota = remainingReviewQuota(cap, doneToday);
      const visibleCount = Math.min(backlogDue - doneToday, quota);
      assert.equal(doneToday + visibleCount, cap);
    }
  });

  it('RELEARNING 连续两次 FUZZY 视同 FORGOT，中间 GOOD 清零连续模糊计数且快照保留该字段', () => {
    const rescue = {
      status: 'RELEARNING',
      stage: 7,
      easeFactor: 2.0,
      lastReviewedAt: dt('2026-02-28'),
      nextDueAt: dt('2026-03-01'),
      relearnSteps: [1, 3, 7],
      relearnStepIndex: 1,
      relearnFuzzyStreak: 0,
      resumeStage: 6,
      masteredCheckCount: 0,
      lapseStreak: 1,
      totalLapses: 1,
      isLeech: false,
    };

    const d1 = dt('2026-03-01');
    const fuzzy1 = applyReview(rescue, 'FUZZY', d1);
    assert.equal(fuzzy1.status, 'RELEARNING');
    assert.equal(fuzzy1.relearnStepIndex, 1);
    assert.equal(fuzzy1.relearnFuzzyStreak, 1);
    assert.equal(fuzzy1.resumeStage, 6);
    assert.equal(fuzzy1.lapseStreak, 1);
    assert.equal(fuzzy1.totalLapses, 2);
    assert.equal(fuzzy1.easeFactor, 1.9);
    assert.equal(diffNaturalDays(d1, fuzzy1.nextDueAt), 1);
    assert.equal(extractSnapshot(fuzzy1).relearnFuzzyStreak, 1);

    const d2 = dt('2026-03-02');
    const fuzzy2 = applyReview(fuzzy1, 'FUZZY', d2);
    assert.equal(fuzzy2.status, 'RELEARNING');
    assert.equal(fuzzy2.relearnStepIndex, 0);
    assert.equal(fuzzy2.relearnFuzzyStreak, 0);
    assert.equal(fuzzy2.resumeStage, 5);
    assert.equal(fuzzy2.lapseStreak, 2);
    assert.equal(fuzzy2.totalLapses, 3);
    assert.equal(fuzzy2.isLeech, true);
    assert.equal(fuzzy2.easeFactor, 1.7);
    assert.equal(diffNaturalDays(d2, fuzzy2.nextDueAt), 1);

    // 中间出现 GOOD 时清零 relearnFuzzyStreak
    const step0 = { ...rescue, relearnStepIndex: 0, relearnFuzzyStreak: 0, lapseStreak: 1 };
    const afterFirstFuzzy = applyReview(step0, 'FUZZY', d1);
    assert.equal(afterFirstFuzzy.relearnFuzzyStreak, 1);
    const afterGood = applyReview(afterFirstFuzzy, 'GOOD', d2);
    assert.equal(afterGood.relearnStepIndex, 1);
    assert.equal(afterGood.relearnFuzzyStreak, 0);
    const fuzzyAfterGood = applyReview(afterGood, 'FUZZY', dt('2026-03-05'));
    assert.equal(fuzzyAfterGood.relearnStepIndex, 1);
    assert.equal(fuzzyAfterGood.relearnFuzzyStreak, 1);
    assert.equal(fuzzyAfterGood.resumeStage, 6);

    // 毕业抽查抢救中连续两次 FUZZY 将 resumeStage 从 9 降至 6
    const masteredRescue = {
      status: 'RELEARNING',
      stage: 9,
      easeFactor: 2.0,
      lastReviewedAt: d1,
      nextDueAt: d2,
      relearnSteps: [1, 7],
      relearnStepIndex: 0,
      relearnFuzzyStreak: 1,
      resumeStage: 9,
      masteredCheckCount: 0,
      lapseStreak: 1,
      totalLapses: 1,
      isLeech: false,
    };
    const masteredEscalated = applyReview(masteredRescue, 'FUZZY', d2);
    assert.equal(masteredEscalated.relearnStepIndex, 0);
    assert.equal(masteredEscalated.relearnFuzzyStreak, 0);
    assert.equal(masteredEscalated.resumeStage, 6);
    assert.equal(masteredEscalated.easeFactor, 1.8);
  });
});

describe('Fastify API 与 155 首预置词库冒烟测试', () => {
  it('GET /health、鉴权拦截与 155 首预置词库查询正常', async () => {
    const mockPrisma = {
      $queryRaw: async () => [{ '?column?': 1 }],
    };
    const app = await buildApp({ prisma: mockPrisma, logger: false });

    const rootRes = await app.inject({ method: 'GET', url: '/' });
    assert.equal(rootRes.statusCode, 200);
    assert.equal(rootRes.json().service, 'poetry-api');

    const healthRes = await app.inject({ method: 'GET', url: '/health' });
    assert.equal(healthRes.statusCode, 200);
    assert.equal(healthRes.json().ok, true);

    // 未登录访问词库应返回 401
    const unauthRes = await app.inject({ method: 'GET', url: '/api/v1/presets' });
    assert.equal(unauthRes.statusCode, 401);

    // 带合法 JWT 访问 155 首预置词库
    const token = app.jwt.sign({ sub: 'u_test', email: 'test@example.com' });
    const allRes = await app.inject({
      method: 'GET',
      url: '/api/v1/presets',
      headers: { authorization: `Bearer ${token}` },
    });
    assert.equal(allRes.statusCode, 200);
    assert.equal(allRes.json().total, 155);

    const tbRes = await app.inject({
      method: 'GET',
      url: '/api/v1/presets?textbook113=true',
      headers: { authorization: `Bearer ${token}` },
    });
    assert.equal(tbRes.statusCode, 200);
    assert.equal(tbRes.json().total, 113);

    await app.close();
  });

  it('GET /api/v1/poems 返回到期的 MASTERED 抽查任务及今日复习配额扣减', async () => {
    const now = new Date();
    const lastReviewed120dAgo = addNaturalDays(now, -120);
    const dueTodayDate = addNaturalDays(now, 0);
    const yesterdayLog = new Date(now.getTime() - 28 * 3600_000);
    let capturedLogWhere = null;

    const mockPrisma = {
      $queryRaw: async () => [{ '?column?': 1 }],
      childProfile: {
        findFirst: async () => ({ id: 'prof_1', userId: 'u_test' }),
      },
      userSetting: {
        findUnique: async () => ({
          dailyReviewCap: 6,
          dayCutoffHour: 4,
          spotCheckFirstDays: 120,
          spotCheckLaterDays: 180,
        }),
      },
      poem: {
        findMany: async () => [
          {
            id: 'p_mastered',
            title: '静夜思',
            author: '李白',
            contentLines: ['床前明月光', '疑是地上霜'],
            status: 'MASTERED',
            stage: 9,
            easeFactor: 2.0,
            lastReviewedAt: lastReviewed120dAgo,
            nextDueAt: dueTodayDate,
            relearnSteps: [],
            relearnStepIndex: 0,
            relearnFuzzyStreak: 0,
            masteredCheckCount: 0,
          },
        ],
      },
      poemReviewLog: {
        findMany: async ({ where }) => {
          capturedLogWhere = where;
          return [
            { reviewedAt: now },
            { reviewedAt: now },
            { reviewedAt: yesterdayLog },
          ];
        },
      },
    };

    const app = await buildApp({ prisma: mockPrisma, logger: false });
    const token = app.jwt.sign({ sub: 'u_test', email: 'test@example.com' });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/poems',
      headers: { authorization: `Bearer ${token}` },
    });

    assert.equal(res.statusCode, 200);
    const body = res.json();
    assert.deepEqual(capturedLogWhere.rating, { not: 'FIRST_RECITED' });
    assert.equal(body.dailyReviewCap, 6);
    assert.equal(body.todayReviewCount, 2);
    assert.equal(body.remainingReviewQuota, 4);
    assert.equal(body.poems.length, 1);
    assert.equal(body.poems[0].dueToday, true);
    assert.equal(body.poems[0].priorityScore, 60);

    await app.close();
  });
});
