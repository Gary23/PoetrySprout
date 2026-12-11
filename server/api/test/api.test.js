import test from 'node:test';
import assert from 'node:assert/strict';
import { buildApp } from '../src/server.js';

function createMockPrisma() {
  const user = { id: 'user_1', email: 'parent@example.com' };
  const profile = {
    id: 'prof_1',
    userId: 'user_1',
    nickname: '小诗童',
    totalStars: 0,
    streakDays: 0,
    lastActiveOn: null,
  };
  let setting = {
    id: 'set_1',
    userId: 'user_1',
    dailyReviewCap: 6,
    dayCutoffHour: 4,
    targetRetention: 0.93,
    maxIntervalDays: 180,
    showPinyinByDefault: true,
    parentLockEnabled: false,
    ttsSpeed: 0.85,
  };
  const poems = [
    {
      id: 'poem_1',
      profileId: 'prof_1',
      presetCode: 'DBJ-001',
      title: '静夜思',
      dynasty: '唐',
      author: '李白',
      contentLines: ['床前明月光', '疑是地上霜', '举头望明月', '低头思故乡'],
      pinyinLines: [],
      translation: null,
      tags: ['必背75首'],
      weakLineIndices: [],
      status: 'LEARNING',
      pausedPrevStatus: null,
      subPhase: 'NONE',
      difficulty: 5.0,
      stability: 0.0,
      recoveryTargetS: null,
      startedAt: new Date('2026-01-01T10:00:00+08:00'),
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
      version: 1,
      deletedAt: null,
      createdAt: new Date('2026-01-01T10:00:00+08:00'),
      updatedAt: new Date('2026-01-01T10:00:00+08:00'),
    },
  ];
  const logs = [];
  let logSeq = 1;

  function applyUpdate(obj, data) {
    for (const [k, v] of Object.entries(data)) {
      if (v && typeof v === 'object' && 'increment' in v) {
        obj[k] = (obj[k] ?? 0) + v.increment;
      } else {
        obj[k] = v;
      }
    }
    obj.updatedAt = new Date();
  }

  const prisma = {
    childProfile: {
      findFirst: async ({ where }) => (where.userId === user.id ? profile : null),
      findUnique: async ({ where }) => (where.id === profile.id ? profile : null),
      update: async ({ where, data }) => {
        if (where.id === profile.id) applyUpdate(profile, data);
        return profile;
      },
    },
    userSetting: {
      findUnique: async ({ where }) => (where.userId === user.id ? setting : null),
      upsert: async ({ update }) => {
        setting = { ...setting, ...update };
        return setting;
      },
    },
    poem: {
      findMany: async ({ where }) =>
        poems.filter(
          (p) =>
            p.profileId === where.profileId &&
            (where.deletedAt === undefined || p.deletedAt === where.deletedAt) &&
            (!where.status || p.status === where.status)
        ),
      findFirst: async ({ where }) =>
        poems.find(
          (p) =>
            p.id === where.id &&
            (where.deletedAt === undefined || p.deletedAt === where.deletedAt) &&
            (!where.profileId || p.profileId === where.profileId) &&
            (!where.profile || where.profile.userId === user.id)
        ) || null,
      findUnique: async ({ where }) => poems.find((p) => p.id === where.id) || null,
      create: async ({ data }) => {
        const created = {
          ...data,
          createdAt: new Date(),
          updatedAt: new Date(),
        };
        poems.push(created);
        return created;
      },
      update: async ({ where, data }) => {
        const p = poems.find((x) => x.id === where.id);
        if (p) applyUpdate(p, data);
        return p;
      },
    },
    poemReviewLog: {
      findUnique: async ({ where }) => logs.find((l) => l.clientEventId === where.clientEventId) || null,
      findFirst: async ({ where, orderBy }) => {
        let list = logs.filter(
          (l) => l.poemId === where.poemId && (where.revertedAt === undefined || l.revertedAt === where.revertedAt)
        );
        if (orderBy) {
          list = [...list].sort((a, b) => new Date(b.reviewedAt).getTime() - new Date(a.reviewedAt).getTime());
        }
        return list[0] || null;
      },
      findMany: async ({ where }) =>
        logs
          .filter((l) => {
            if (where.poemId && l.poemId !== where.poemId) return false;
            if (where.profileId && l.profileId !== where.profileId) return false;
            if (where.revertedAt === null && l.revertedAt !== null) return false;
            if (where.rating?.in && !where.rating.in.includes(l.rating)) return false;
            return true;
          })
          .sort((a, b) => new Date(a.reviewedAt).getTime() - new Date(b.reviewedAt).getTime()),
      create: async ({ data }) => {
        const created = {
          id: `log_${logSeq++}`,
          revertedAt: null,
          createdAt: new Date(),
          ...data,
        };
        logs.push(created);
        return created;
      },
      update: async ({ where, data }) => {
        const l = logs.find((x) => x.id === where.id);
        if (l) Object.assign(l, data);
        return l;
      },
    },
    $transaction: async (arg) => {
      if (typeof arg === 'function') return arg(prisma);
      return Promise.all(arg);
    },
    $queryRaw: async () => [1],
    $disconnect: async () => {},
  };
  return { prisma, profile, poems, logs };
}

test('API 与 Sync 集成测试：read-practice -> first-recite -> review(补录) -> undo -> sync(409/push/pull)', async () => {
  const { prisma, profile, logs } = createMockPrisma();
  const app = await buildApp({ prisma, logger: false });
  const token = app.jwt.sign({ sub: 'user_1', email: 'parent@example.com' });
  const authHeader = { authorization: `Bearer ${token}` };

  // 1. 鉴权拦截 & 健康检查
  const health = await app.inject({ method: 'GET', url: '/health' });
  assert.equal(health.statusCode, 200);
  const unauth = await app.inject({ method: 'GET', url: '/api/v1/poems' });
  assert.equal(unauth.statusCode, 401);

  // 2. read-practice 奖励 +1 星
  const rpRes = await app.inject({
    method: 'POST',
    url: '/api/v1/poems/poem_1/read-practice',
    headers: authHeader,
    payload: { clientEventId: 'ev_rp_1', reviewedAt: '2026-01-01T18:00:00+08:00', peekCount: 0 },
  });
  assert.equal(rpRes.statusCode, 200);
  assert.equal(rpRes.json().poem.learningReadDays, 1);
  assert.equal(profile.totalStars, 1);

  // 3. first-recite 自动计算 D0 并进入 ACTIVE / EARLY_1
  const frRes = await app.inject({
    method: 'POST',
    url: '/api/v1/poems/poem_1/first-recite',
    headers: authHeader,
    payload: { clientEventId: 'ev_fr_1', reviewedAt: '2026-01-01T19:00:00+08:00' },
  });
  assert.equal(frRes.statusCode, 200);
  assert.equal(frRes.json().poem.status, 'ACTIVE');
  assert.equal(frRes.json().poem.subPhase, 'EARLY_1');
  assert.equal(frRes.json().poem.difficulty, 3.1);
  assert.equal(profile.totalStars, 6);

  // 4. 正常复习：Day 2 GOOD -> EARLY_2, Day 3 GOOD -> NORMAL (S=3.0)
  const r1 = await app.inject({
    method: 'POST',
    url: '/api/v1/poems/poem_1/review',
    headers: authHeader,
    payload: { clientEventId: 'ev_r1', rating: 'GOOD', reviewedAt: '2026-01-02T19:00:00+08:00', assistMode: 'BLIND', peekCount: 0 },
  });
  assert.equal(r1.statusCode, 200);
  assert.equal(r1.json().poem.subPhase, 'EARLY_2');

  // 5. 往日补录（插入一条 2026-01-02 之前的同日事件? 用 2026-01-01T20:00 测试重放）
  const backfill = await app.inject({
    method: 'POST',
    url: '/api/v1/poems/poem_1/review',
    headers: authHeader,
    payload: { clientEventId: 'ev_bf', rating: 'FUZZY', reviewedAt: '2026-01-01T20:00:00+08:00', assistMode: 'BLIND', peekCount: 0 },
  });
  assert.equal(backfill.statusCode, 200);
  assert.equal(logs.length, 4);

  // 6. undo 回滚最近一条并扣减星星
  const starsBeforeUndo = profile.totalStars;
  const undoRes = await app.inject({
    method: 'POST',
    url: '/api/v1/poems/poem_1/undo',
    headers: authHeader,
  });
  assert.equal(undoRes.statusCode, 200);
  assert.ok(profile.totalStars < starsBeforeUndo);
  assert.ok(profile.totalStars >= 0);

  // 7. PATCH settings 校验白名单
  const badSet = await app.inject({
    method: 'PATCH',
    url: '/api/v1/settings',
    headers: authHeader,
    payload: { targetRetention: 0.85 },
  });
  assert.equal(badSet.statusCode, 400);

  const okSet = await app.inject({
    method: 'PATCH',
    url: '/api/v1/settings',
    headers: authHeader,
    payload: { targetRetention: 0.90, maxIntervalDays: 120 },
  });
  assert.equal(okSet.statusCode, 200);
  assert.equal(okSet.json().targetRetention, 0.9);

  // 8. GET /api/v1/poems & /api/v1/stats/overview
  const poemsRes = await app.inject({ method: 'GET', url: '/api/v1/poems', headers: authHeader });
  assert.equal(poemsRes.statusCode, 200);
  assert.equal(typeof poemsRes.json().todayReviewCount, 'number');
  assert.equal(typeof poemsRes.json().poems[0].growthTier, 'number');

  const statsRes = await app.inject({ method: 'GET', url: '/api/v1/stats/overview', headers: authHeader });
  assert.equal(statsRes.statusCode, 200);
  assert.ok('GRADUATED' in statsRes.json().statusCounts);
  assert.equal(typeof statsRes.json().avgNext3Days, 'number');

  // 9. sync/push 缺少 schemaVersion -> 409
  const oldSync = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: { poems: [], reviewEvents: [] },
  });
  assert.equal(oldSync.statusCode, 409);

  // 10. sync/push schemaVersion=2 乱序事件重放 + sync/pull
  const pushRes = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: {
      schemaVersion: 2,
      poems: [
        {
          id: 'poem_2',
          title: '春晓',
          contentLines: ['春眠不觉晓', '处处闻啼鸟', '夜来风雨声', '花落知多少'],
          status: 'LEARNING',
          subPhase: 'NONE',
        },
      ],
      reviewEvents: [
        {
          clientEventId: 'sync_ev_2',
          poemId: 'poem_2',
          rating: 'FIRST_RECITED',
          reviewedAt: '2026-01-05T19:00:00+08:00',
          cfgSnapshot: { targetRetention: 0.93, dayCutoffHour: 4, maxIntervalDays: 180 },
        },
        {
          clientEventId: 'sync_ev_1',
          poemId: 'poem_2',
          rating: 'READ_PRACTICE',
          reviewedAt: '2026-01-05T19:00:00+08:00',
          peekCount: 0,
          cfgSnapshot: { targetRetention: 0.93, dayCutoffHour: 4, maxIntervalDays: 180 },
        },
      ],
    },
  });
  assert.equal(pushRes.statusCode, 200);
  assert.equal(pushRes.json().appliedPoemsCount, 1);
  assert.equal(pushRes.json().appliedEventsCount, 2);

  const pullRes = await app.inject({ method: 'GET', url: '/api/v1/sync/pull', headers: authHeader });
  assert.equal(pullRes.statusCode, 200);
  assert.ok(pullRes.json().poems.length >= 2);
  assert.ok(pullRes.json().reviewLogs.some((l) => l.revertedAt !== null));

  // 11. P1-1 回归：离线复习 + PAUSED 同批 sync/push 不应 500 死锁
  const pauseSyncRes = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: {
      schemaVersion: 2,
      poems: [
        {
          id: 'poem_2',
          title: '春晓',
          contentLines: ['春眠不觉晓', '处处闻啼鸟', '夜来风雨声', '花落知多少'],
          status: 'PAUSED',
          version: 10,
        },
      ],
      reviewEvents: [
        {
          clientEventId: 'sync_ev_3_before_pause',
          poemId: 'poem_2',
          rating: 'GOOD',
          reviewedAt: '2026-01-06T19:00:00+08:00',
          assistMode: 'BLIND',
          peekCount: 0,
          cfgSnapshot: { targetRetention: 0.93, dayCutoffHour: 4, maxIntervalDays: 180 },
        },
      ],
    },
  });
  assert.equal(pauseSyncRes.statusCode, 200);
  assert.equal(pauseSyncRes.json().appliedEventsCount, 1);
  const poem2After = await prisma.poem.findUnique({ where: { id: 'poem_2' } });
  assert.equal(poem2After.status, 'PAUSED');
  assert.equal(poem2After.pausedPrevStatus, 'ACTIVE');
  assert.equal(poem2After.subPhase, 'EARLY_2');

  await app.close();
});
