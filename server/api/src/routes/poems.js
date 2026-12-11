import { pinyin } from 'pinyin-pro';
import {
  DEFAULT_ALGO_CONFIG,
  computePriorityScore,
  deriveGrowthTier,
  diffNaturalDays,
  estimateRetentionPercent,
  isDueToday,
  remainingReviewQuota,
} from '../domain/scheduler.js';

const PUNCT_RE = /[，。！？、；：“”‘’（）《》·\s]/;
const FORMAL_REVIEW_RATINGS = ['PERFECT', 'GOOD', 'FUZZY', 'FORGOT'];

function autoGeneratePinyinLines(contentLines) {
  return contentLines.map((line) => {
    const chars = Array.from(line);
    const zhOnly = chars.filter((c) => !PUNCT_RE.test(c)).join('');
    const zhPinyins = zhOnly ? pinyin(zhOnly, { type: 'array' }) : [];
    let idx = 0;
    return chars.map((ch) => (PUNCT_RE.test(ch) ? '' : zhPinyins[idx++] || ''));
  });
}

async function resolveProfile(app, userId, profileId) {
  return app.prisma.childProfile.findFirst({
    where: { userId, ...(profileId ? { id: profileId } : {}) },
  });
}

async function resolveAlgoConfig(app, userId) {
  const setting = await app.prisma.userSetting.findUnique({ where: { userId } });
  return {
    dayCutoffHour: setting?.dayCutoffHour ?? DEFAULT_ALGO_CONFIG.dayCutoffHour,
    targetRetention: setting?.targetRetention ?? DEFAULT_ALGO_CONFIG.targetRetention,
    maxIntervalDays: setting?.maxIntervalDays ?? DEFAULT_ALGO_CONFIG.maxIntervalDays,
    dailyReviewCap: setting?.dailyReviewCap ?? 6,
  };
}

export async function poemRoutes(app) {
  // 获取古诗列表（附加实时保留率、是否到期、优先级分、成长阶段与去重今日复习配额）
  app.get('/api/v1/poems', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId, status, q } = request.query || {};
    const profile = await resolveProfile(app, request.user.sub, profileId);
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const cfg = await resolveAlgoConfig(app, request.user.sub);
    const now = new Date();
    const logSince = new Date(now.getTime() - 48 * 3600_000);

    const [poems, recentLogs] = await Promise.all([
      app.prisma.poem.findMany({
        where: {
          profileId: profile.id,
          deletedAt: null,
          ...(status ? { status } : {}),
        },
        orderBy: [{ updatedAt: 'desc' }],
      }),
      app.prisma.poemReviewLog.findMany({
        where: {
          profileId: profile.id,
          revertedAt: null,
          rating: { in: FORMAL_REVIEW_RATINGS },
          reviewedAt: { gte: logSince },
        },
        select: { poemId: true, reviewedAt: true },
      }),
    ]);

    const todayReviewedPoemIds = new Set(
      recentLogs
        .filter((log) => diffNaturalDays(log.reviewedAt, now, cfg.dayCutoffHour) === 0)
        .map((log) => log.poemId)
    );
    const todayReviewCount = todayReviewedPoemIds.size;
    const remainingQuota = remainingReviewQuota(cfg.dailyReviewCap, todayReviewCount);

    let enriched = poems.map((p) => {
      const growth = deriveGrowthTier(p);
      return {
        ...p,
        retentionPercent: estimateRetentionPercent(p, now, cfg),
        dueToday: isDueToday(p, now, cfg),
        priorityScore: computePriorityScore(p, now, cfg),
        growthTier: growth.tier,
        growthBadge: growth,
        isGraduated: Boolean(p.graduatedAt),
      };
    });

    if (q) {
      const kw = String(q).trim().toLowerCase();
      enriched = enriched.filter(
        (p) =>
          p.title.toLowerCase().includes(kw) ||
          (p.author || '').toLowerCase().includes(kw) ||
          (Array.isArray(p.contentLines) ? p.contentLines.join('') : '').toLowerCase().includes(kw)
      );
    }

    return {
      profileId: profile.id,
      dailyReviewCap: cfg.dailyReviewCap,
      todayReviewCount,
      remainingReviewQuota: remainingQuota,
      poems: enriched,
    };
  });

  // 自由录入新古诗（默认进入 LEARNING 初学态；未传 pinyinLines 时自动注音）
  app.post('/api/v1/poems', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId, title, dynasty, author, contentLines, pinyinLines, translation, tags } = request.body || {};
    if (!title || !Array.isArray(contentLines) || contentLines.length === 0) {
      return reply.code(400).send({ error: 'INVALID_INPUT', message: '诗名和正文不能为空' });
    }

    const profile = await resolveProfile(app, request.user.sub, profileId);
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const cleanLines = contentLines.map((l) => String(l).trim()).filter(Boolean);
    const resolvedPinyin =
      Array.isArray(pinyinLines) && pinyinLines.length === cleanLines.length
        ? pinyinLines
        : autoGeneratePinyinLines(cleanLines);

    const poem = await app.prisma.poem.create({
      data: {
        profileId: profile.id,
        title: String(title).trim(),
        dynasty: dynasty ? String(dynasty).trim() : null,
        author: author ? String(author).trim() : null,
        contentLines: cleanLines,
        pinyinLines: resolvedPinyin,
        translation: translation ? String(translation).trim() : null,
        tags: Array.isArray(tags) ? tags.map(String) : [],
        status: 'LEARNING',
        subPhase: 'NONE',
      },
    });
    return reply.code(201).send(poem);
  });

  // 更新古诗内容 / 多音字拼音 / 暂停恢复
  app.patch('/api/v1/poems/:id', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const existing = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!existing) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });

    const body = request.body || {};
    const data = { version: { increment: 1 } };

    if (body.title !== undefined) data.title = String(body.title).trim();
    if (body.dynasty !== undefined) data.dynasty = body.dynasty ? String(body.dynasty).trim() : null;
    if (body.author !== undefined) data.author = body.author ? String(body.author).trim() : null;
    if (body.translation !== undefined) data.translation = body.translation ? String(body.translation).trim() : null;
    if (Array.isArray(body.tags)) data.tags = body.tags.map(String);
    if (Array.isArray(body.weakLineIndices)) data.weakLineIndices = body.weakLineIndices.map(Number);

    if (Array.isArray(body.contentLines) && body.contentLines.length > 0) {
      const cleanLines = body.contentLines.map((l) => String(l).trim()).filter(Boolean);
      data.contentLines = cleanLines;
      data.pinyinLines =
        Array.isArray(body.pinyinLines) && body.pinyinLines.length === cleanLines.length
          ? body.pinyinLines
          : autoGeneratePinyinLines(cleanLines);
    } else if (Array.isArray(body.pinyinLines)) {
      data.pinyinLines = body.pinyinLines;
    }

    if (body.action === 'PAUSE' && existing.status !== 'PAUSED') {
      data.pausedPrevStatus = existing.status;
      data.status = 'PAUSED';
    } else if (body.action === 'RESUME' && existing.status === 'PAUSED') {
      data.status = existing.pausedPrevStatus || 'ACTIVE';
      data.pausedPrevStatus = null;
    }

    const updated = await app.prisma.poem.update({ where: { id }, data });
    return updated;
  });

  // 软删除古诗
  app.delete('/api/v1/poems/:id', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const existing = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
    });
    if (!existing) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });

    await app.prisma.poem.update({
      where: { id },
      data: { deletedAt: new Date(), version: { increment: 1 } },
    });
    return { ok: true, id };
  });

  // 获取单诗复习轨迹与记忆曲线数据
  app.get('/api/v1/poems/:id/curve', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { id } = request.params;
    const poem = await app.prisma.poem.findFirst({
      where: { id, deletedAt: null, profile: { userId: request.user.sub } },
      include: {
        reviewLogs: {
          where: { revertedAt: null },
          orderBy: { reviewedAt: 'asc' },
        },
      },
    });
    if (!poem) return reply.code(404).send({ error: 'POEM_NOT_FOUND' });

    const cfg = await resolveAlgoConfig(app, request.user.sub);
    const growth = deriveGrowthTier(poem);
    return {
      poem,
      retentionPercent: estimateRetentionPercent(poem, new Date(), cfg),
      growthTier: growth.tier,
      growthBadge: growth,
      isGraduated: Boolean(poem.graduatedAt),
      logs: poem.reviewLogs,
    };
  });
}
