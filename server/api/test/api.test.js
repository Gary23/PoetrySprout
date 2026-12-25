import test from 'node:test';
import assert from 'node:assert/strict';
import { buildApp } from '../src/server.js';

function createMockPrisma() {
  const users = [{ id: 'user_1', email: 'parent@example.com', passwordHash: 'hash', displayName: 'parent' }];
  const user = users[0];
  const profile = {
    id: 'prof_1',
    userId: 'user_1',
    nickname: '小诗童',
    profileRevision: 0,
    profileClientUpdatedAt: null,
    avatarSha256: null,
    avatarMime: null,
    avatarRevision: 0,
    avatarUpdatedAt: null,
    totalStars: 0,
    streakDays: 0,
    lastActiveOn: null,
  };
  let avatarRow = null;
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
    revision: 0,
    clientUpdatedAt: null,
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
    user: {
      findUnique: async ({ where }) =>
        users.find((u) => (where.email ? u.email === where.email : u.id === where.id)) || null,
      create: async ({ data }) => {
        const created = {
          id: `user_${users.length + 1}`,
          email: data.email,
          passwordHash: data.passwordHash,
          displayName: data.displayName,
          profiles: [{ id: `prof_${users.length + 1}`, nickname: data.profiles.create.nickname }],
          settings: { ...setting, id: `set_${users.length + 1}` },
        };
        users.push(created);
        return created;
      },
    },
    refreshToken: {
      create: async ({ data }) => ({ id: 'rt_1', ...data }),
    },
    childProfile: {
      findFirst: async ({ where }) => (where.userId === user.id ? profile : null),
      findUnique: async ({ where }) => (where.id === profile.id ? profile : null),
      update: async ({ where, data }) => {
        if (where.id === profile.id) applyUpdate(profile, data);
        return profile;
      },
    },
    childProfileAvatar: {
      findUnique: async ({ where }) => (avatarRow && avatarRow.profileId === where.profileId ? avatarRow : null),
      upsert: async ({ where, create, update }) => {
        if (avatarRow && avatarRow.profileId === where.profileId) {
          avatarRow = { ...avatarRow, ...update, updatedAt: new Date() };
        } else {
          avatarRow = { ...create, updatedAt: new Date() };
        }
        return avatarRow;
      },
      deleteMany: async ({ where }) => {
        if (avatarRow && avatarRow.profileId === where.profileId) {
          avatarRow = null;
          return { count: 1 };
        }
        return { count: 0 };
      },
    },
    userSetting: {
      findUnique: async ({ where }) => (where.userId === user.id ? setting : null),
      upsert: async ({ create, update }) => {
        if (!setting) {
          setting = { id: 'set_1', revision: 0, clientUpdatedAt: null, ...create };
        } else {
          setting = { ...setting, ...update };
        }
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

test('设置/昵称双向同步、越界校验、头像上传下载删除与 JWT_SECRET 守卫', async () => {
  const { prisma } = createMockPrisma();
  const app = await buildApp({ prisma, logger: false });
  const token = app.jwt.sign({ sub: 'user_1', email: 'parent@example.com' });
  const otherToken = app.jwt.sign({ sub: 'user_other', email: 'other@example.com' });
  const authHeader = { authorization: `Bearer ${token}` };

  // 1. sync/push 携带 settings & profile 快进更新并被 sync/pull 回显
  const now = Date.now();
  const t1 = new Date(now - 600_000).toISOString();
  const tOlder = new Date(now - 1_200_000).toISOString();
  const tNewer = new Date(now - 300_000).toISOString();
  const tAvatar1 = new Date(now - 400_000).toISOString();
  const tAvatarOlder = new Date(now - 800_000).toISOString();
  const tAvatarDel = new Date(now - 100_000).toISOString();
  const pushCfgRes = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: {
      schemaVersion: 2,
      settings: {
        baseRevision: 0,
        clientUpdatedAt: t1,
        dailyReviewCap: 9,
        targetRetention: 0.9,
        showPinyinByDefault: false,
        parentLockEnabled: true,
        ttsSpeed: 0.8,
      },
      profile: {
        baseRevision: 0,
        clientUpdatedAt: t1,
        nickname: '小哪吒',
      },
    },
  });
  assert.equal(pushCfgRes.statusCode, 200);
  assert.equal(pushCfgRes.json().settingsResult.applied, true);
  assert.equal(pushCfgRes.json().settingsResult.revision, 1);
  assert.equal(pushCfgRes.json().profileResult.applied, true);
  assert.equal(pushCfgRes.json().profileResult.revision, 1);

  const pullAfter = await app.inject({ method: 'GET', url: '/api/v1/sync/pull', headers: authHeader });
  assert.equal(pullAfter.statusCode, 200);
  assert.equal(pullAfter.json().settings.dailyReviewCap, 9);
  assert.equal(pullAfter.json().settings.targetRetention, 0.9);
  assert.equal(pullAfter.json().settings.revision, 1);
  assert.equal(pullAfter.json().profile.nickname, '小哪吒');
  assert.equal(pullAfter.json().profile.profileRevision, 1);

  // 2. 并发冲突 LWW：较旧时间戳被拒绝，较新时间戳胜出
  const stalePush = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: {
      schemaVersion: 2,
      settings: {
        baseRevision: 0,
        clientUpdatedAt: tOlder,
        dailyReviewCap: 4,
      },
      profile: {
        baseRevision: 0,
        clientUpdatedAt: tOlder,
        nickname: '旧昵称',
      },
    },
  });
  assert.equal(stalePush.statusCode, 200);
  assert.equal(stalePush.json().settingsResult.applied, false);
  assert.equal(stalePush.json().settingsResult.reason, 'CONFLICT_SERVER_NEWER');
  assert.equal(stalePush.json().profileResult.applied, false);
  assert.equal(stalePush.json().profileResult.reason, 'CONFLICT_SERVER_NEWER');

  const newerPush = await app.inject({
    method: 'POST',
    url: '/api/v1/sync/push',
    headers: authHeader,
    payload: {
      schemaVersion: 2,
      settings: {
        baseRevision: 0,
        clientUpdatedAt: tNewer,
        dailyReviewCap: 11,
      },
    },
  });
  assert.equal(newerPush.statusCode, 200);
  assert.equal(newerPush.json().settingsResult.applied, true);
  assert.equal(newerPush.json().settingsResult.revision, 2);

  // 3. sync/push 与 PATCH /api/v1/settings 越界校验完全对称（均返回 400 且不写库）
  const invalidCases = [
    { dailyReviewCap: 0 },
    { dailyReviewCap: 999 },
    { ttsSpeed: 9 },
    { targetRetention: 0.5 },
    { dayCutoffHour: 25 },
    { showPinyinByDefault: 'yes' },
  ];
  for (const invalidPayload of invalidCases) {
    const rPatch = await app.inject({
      method: 'PATCH',
      url: '/api/v1/settings',
      headers: authHeader,
      payload: invalidPayload,
    });
    assert.equal(rPatch.statusCode, 400);

    const rPush = await app.inject({
      method: 'POST',
      url: '/api/v1/sync/push',
      headers: authHeader,
      payload: { schemaVersion: 2, settings: { baseRevision: 2, ...invalidPayload } },
    });
    assert.equal(rPush.statusCode, 400);
  }
  const verifySetting = await prisma.userSetting.findUnique({ where: { userId: 'user_1' } });
  assert.equal(verifySetting.dailyReviewCap, 11);

  // 4. 三入口昵称校验一致（含 NUL \u0000 净化与超长/空白拒绝）
  const nulRegister = await app.inject({
    method: 'POST',
    url: '/api/v1/auth/register',
    payload: { email: 'newp@example.com', password: 'password123', childNickname: ' \u0000\r\n ' },
  });
  assert.equal(nulRegister.statusCode, 400);

  const longNickname = '一二三四五六七八九十甲乙丙丁戊己庚';
  for (const endpoint of [
    { method: 'PATCH', url: '/api/v1/profile', headers: authHeader, payload: { nickname: longNickname } },
    {
      method: 'POST',
      url: '/api/v1/sync/push',
      headers: authHeader,
      payload: { schemaVersion: 2, profile: { nickname: longNickname } },
    },
  ]) {
    const res = await app.inject(endpoint);
    assert.equal(res.statusCode, 400);
  }

  const nulCleanPatch = await app.inject({
    method: 'PATCH',
    url: '/api/v1/profile',
    headers: authHeader,
    payload: { nickname: '小\u0000敖丙', baseRevision: 1 },
  });
  assert.equal(nulCleanPatch.statusCode, 200);
  assert.equal(nulCleanPatch.json().profile.nickname, '小敖丙');

  // 5. 头像上传、魔数/体积/媒体类型校验、跨账号隔离、并发冲突、ETag 304 与 DELETE -> 404
  const fakeJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 16, 74, 70, 73, 70, 0, 1, 1, 0, 0, 1]);
  const spoofedBuf = Buffer.from('not-a-real-image-1234567890');
  const oversizedBuf = Buffer.concat([fakeJpeg, Buffer.alloc(260 * 1024)]);

  const badMime = await app.inject({
    method: 'PUT',
    url: '/api/v1/profile/avatar',
    headers: { ...authHeader, 'content-type': 'text/plain' },
    payload: fakeJpeg,
  });
  assert.equal(badMime.statusCode, 415);

  const badMagic = await app.inject({
    method: 'PUT',
    url: '/api/v1/profile/avatar',
    headers: { ...authHeader, 'content-type': 'image/jpeg' },
    payload: spoofedBuf,
  });
  assert.equal(badMagic.statusCode, 400);

  const tooLarge = await app.inject({
    method: 'PUT',
    url: '/api/v1/profile/avatar',
    headers: { ...authHeader, 'content-type': 'image/jpeg' },
    payload: oversizedBuf,
  });
  assert.equal(tooLarge.statusCode, 413);

  const unauthAvatar = await app.inject({
    method: 'GET',
    url: '/api/v1/profile/avatar',
  });
  assert.equal(unauthAvatar.statusCode, 401);

  const otherAvatar = await app.inject({
    method: 'GET',
    url: '/api/v1/profile/avatar',
    headers: { authorization: `Bearer ${otherToken}` },
  });
  assert.equal(otherAvatar.statusCode, 404);

  // 带 ; charset=binary 的 Content-Type 上传成功
  const putAvatar1 = await app.inject({
    method: 'PUT',
    url: '/api/v1/profile/avatar',
    headers: {
      ...authHeader,
      'content-type': 'image/jpeg; charset=binary',
      'x-base-revision': '0',
      'x-client-updated-at': tAvatar1,
    },
    payload: fakeJpeg,
  });
  assert.equal(putAvatar1.statusCode, 200);
  assert.equal(putAvatar1.json().applied, true);
  assert.equal(putAvatar1.json().avatarRevision, 1);
  const sha1 = putAvatar1.json().avatarSha256;

  // 较旧时间戳头像并发冲突（返回服务端最新元数据）
  const pngMagic = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13]);
  const staleAvatarPut = await app.inject({
    method: 'PUT',
    url: '/api/v1/profile/avatar',
    headers: {
      ...authHeader,
      'content-type': 'image/png',
      'x-base-revision': '0',
      'x-client-updated-at': tAvatarOlder,
    },
    payload: pngMagic,
  });
  assert.equal(staleAvatarPut.statusCode, 200);
  assert.equal(staleAvatarPut.json().applied, false);
  assert.equal(staleAvatarPut.json().reason, 'CONFLICT_SERVER_NEWER');
  assert.equal(staleAvatarPut.json().avatarSha256, sha1);

  // GET 头像 + ETag 304
  const getAvatar = await app.inject({ method: 'GET', url: '/api/v1/profile/avatar', headers: authHeader });
  assert.equal(getAvatar.statusCode, 200);
  assert.equal(getAvatar.headers['x-content-type-options'], 'nosniff');
  assert.equal(getAvatar.headers['content-type'], 'image/jpeg');
  const etag = getAvatar.headers.etag;
  assert.ok(etag);

  const get304 = await app.inject({
    method: 'GET',
    url: '/api/v1/profile/avatar',
    headers: { ...authHeader, 'if-none-match': etag },
  });
  assert.equal(get304.statusCode, 304);

  // DELETE 恢复默认头像 -> 幂等且 GET 变 404
  const delRes = await app.inject({
    method: 'DELETE',
    url: '/api/v1/profile/avatar',
    headers: {
      ...authHeader,
      'x-base-revision': '1',
      'x-client-updated-at': tAvatarDel,
    },
  });
  assert.equal(delRes.statusCode, 200);
  assert.equal(delRes.json().applied, true);
  assert.equal(delRes.json().avatarSha256, null);

  const get404 = await app.inject({ method: 'GET', url: '/api/v1/profile/avatar', headers: authHeader });
  assert.equal(get404.statusCode, 404);

  await app.close();

  // 6. 非测试环境未配置 JWT_SECRET 必须拒绝启动
  const prevNodeEnv = process.env.NODE_ENV;
  const prevTestCtx = process.env.NODE_TEST_CONTEXT;
  const prevJwt = process.env.JWT_SECRET;
  try {
    process.env.NODE_ENV = 'production';
    delete process.env.NODE_TEST_CONTEXT;
    delete process.env.JWT_SECRET;
    await assert.rejects(() => buildApp({ prisma, logger: false }), /JWT_SECRET/);
  } finally {
    if (prevNodeEnv === undefined) delete process.env.NODE_ENV;
    else process.env.NODE_ENV = prevNodeEnv;
    if (prevTestCtx !== undefined) process.env.NODE_TEST_CONTEXT = prevTestCtx;
    if (prevJwt !== undefined) process.env.JWT_SECRET = prevJwt;
  }
});
