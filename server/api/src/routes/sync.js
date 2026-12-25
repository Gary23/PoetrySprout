import { DEFAULT_ALGO_CONFIG } from '../domain/scheduler.js';
import { applyPoemEventWithReplay, awardStarsAndStreak, sortEventsAsc } from '../domain/reviewService.js';
import {
  ValidationError,
  clampClientTimestamp,
  normalizeNickname,
  sanitizeSettingsPayload,
  shouldAcceptClientMutation,
} from '../domain/validators.js';

export async function syncRoutes(app) {
  // 离线增量推送：强校验 schemaVersion === 2 + 可选设置/资料 LWW 合并 + 古诗 upsert + 事件流幂等重放
  app.post('/api/v1/sync/push', { preHandler: [app.authenticate] }, async (request, reply) => {
    const {
      schemaVersion,
      profileId,
      settings: incomingSettings,
      profile: incomingProfile,
      poems = [],
      reviewEvents = [],
    } = request.body || {};

    if (schemaVersion !== 2) {
      return reply.code(409).send({
        error: 'UPGRADE_REQUIRED',
        message: '当前客户端同步协议版本过旧，请升级 App 后再同步',
      });
    }

    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(profileId ? { id: profileId } : {}) },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    // 前置校验 settings 与 profile（先校验后写库，防止局部成功）
    let sanitizedSettings = null;
    let normalizedNickname = null;
    try {
      if (incomingSettings && typeof incomingSettings === 'object') {
        sanitizedSettings = sanitizeSettingsPayload(incomingSettings);
      }
      if (incomingProfile && typeof incomingProfile === 'object' && incomingProfile.nickname !== undefined) {
        normalizedNickname = normalizeNickname(incomingProfile.nickname);
      }
    } catch (err) {
      if (err instanceof ValidationError) {
        return reply.code(err.statusCode).send({ error: err.error, message: err.message });
      }
      throw err;
    }

    const nowMs = Date.now();
    let setting = await app.prisma.userSetting.findUnique({ where: { userId: request.user.sub } });
    let settingsResult = null;
    if (sanitizedSettings) {
      const baseRevision = Number.isInteger(incomingSettings.baseRevision) ? incomingSettings.baseRevision : -1;
      const clientUpdatedAtMs = clampClientTimestamp(incomingSettings.clientUpdatedAt, nowMs);
      const serverRevision = setting?.revision ?? 0;
      const serverCompareMs = setting?.clientUpdatedAt?.getTime() ?? setting?.updatedAt?.getTime() ?? 0;

      if (
        shouldAcceptClientMutation({
          serverExists: Boolean(setting),
          serverRevision,
          serverCompareMs,
          baseRevision,
          clientUpdatedAtMs,
        })
      ) {
        const nextRev = serverRevision + 1;
        const clientUpdatedAtDate = new Date(clientUpdatedAtMs);
        setting = await app.prisma.userSetting.upsert({
          where: { userId: request.user.sub },
          create: {
            userId: request.user.sub,
            ...sanitizedSettings,
            revision: 1,
            clientUpdatedAt: clientUpdatedAtDate,
          },
          update: {
            ...sanitizedSettings,
            revision: nextRev,
            clientUpdatedAt: clientUpdatedAtDate,
          },
        });
        settingsResult = {
          applied: true,
          reason: 'APPLIED',
          revision: setting.revision,
          updatedAt: (setting.clientUpdatedAt ?? setting.updatedAt ?? clientUpdatedAtDate).toISOString(),
        };
      } else {
        settingsResult = {
          applied: false,
          reason: 'CONFLICT_SERVER_NEWER',
          revision: setting.revision,
          updatedAt: (setting.clientUpdatedAt ?? setting.updatedAt)?.toISOString() ?? null,
        };
      }
    }

    let profileResult = null;
    if (normalizedNickname !== null) {
      const baseRevision = Number.isInteger(incomingProfile.baseRevision) ? incomingProfile.baseRevision : -1;
      const clientUpdatedAtMs = clampClientTimestamp(incomingProfile.clientUpdatedAt, nowMs);
      const serverRevision = profile.profileRevision ?? 0;
      const serverCompareMs = profile.profileClientUpdatedAt?.getTime() ?? 0;

      if (
        shouldAcceptClientMutation({
          serverExists: true,
          serverRevision,
          serverCompareMs,
          baseRevision,
          clientUpdatedAtMs,
        })
      ) {
        const updatedProfile = await app.prisma.childProfile.update({
          where: { id: profile.id },
          data: {
            nickname: normalizedNickname,
            profileRevision: serverRevision + 1,
            profileClientUpdatedAt: new Date(clientUpdatedAtMs),
          },
        });
        profileResult = {
          applied: true,
          reason: 'APPLIED',
          revision: updatedProfile.profileRevision,
          updatedAt: updatedProfile.profileClientUpdatedAt?.toISOString() ?? null,
        };
      } else {
        profileResult = {
          applied: false,
          reason: 'CONFLICT_SERVER_NEWER',
          revision: serverRevision,
          updatedAt: profile.profileClientUpdatedAt?.toISOString() ?? null,
        };
      }
    }

    const cfg = {
      dayCutoffHour: setting?.dayCutoffHour ?? DEFAULT_ALGO_CONFIG.dayCutoffHour,
      targetRetention: setting?.targetRetention ?? DEFAULT_ALGO_CONFIG.targetRetention,
      maxIntervalDays: setting?.maxIntervalDays ?? DEFAULT_ALGO_CONFIG.maxIntervalDays,
    };

    const appliedPoems = [];
    const deferredStatusPatches = [];
    for (const item of poems) {
      if (!item.id || !item.title || !Array.isArray(item.contentLines)) continue;
      const existing = await app.prisma.poem.findUnique({ where: { id: item.id } });
      if (!existing) {
        const created = await app.prisma.poem.create({
          data: {
            id: item.id,
            profileId: profile.id,
            presetCode: item.presetCode ?? null,
            title: item.title,
            dynasty: item.dynasty ?? null,
            author: item.author ?? null,
            contentLines: item.contentLines,
            pinyinLines: item.pinyinLines ?? [],
            translation: item.translation ?? null,
            tags: item.tags ?? [],
            weakLineIndices: item.weakLineIndices ?? [],
            status: item.status ?? 'LEARNING',
            pausedPrevStatus: item.pausedPrevStatus ?? null,
            subPhase: item.subPhase ?? 'NONE',
            difficulty: item.difficulty ?? 5.0,
            stability: item.stability ?? 0.0,
            recoveryTargetS: item.recoveryTargetS ?? null,
            startedAt: item.startedAt ? new Date(item.startedAt) : new Date(),
            firstRecitedAt: item.firstRecitedAt ? new Date(item.firstRecitedAt) : null,
            lastReviewedAt: item.lastReviewedAt ? new Date(item.lastReviewedAt) : null,
            nextDueAt: item.nextDueAt ? new Date(item.nextDueAt) : null,
            graduatedAt: item.graduatedAt ? new Date(item.graduatedAt) : null,
            learningReadDays: item.learningReadDays ?? 0,
            learningReadCount: item.learningReadCount ?? 0,
            learningPeekCount: item.learningPeekCount ?? 0,
            lastReadAt: item.lastReadAt ? new Date(item.lastReadAt) : null,
            lapseStreak: item.lapseStreak ?? 0,
            totalLapses: item.totalLapses ?? 0,
            isLeech: Boolean(item.isLeech),
            version: item.version ?? 1,
            deletedAt: item.deletedAt ? new Date(item.deletedAt) : null,
          },
        });
        appliedPoems.push(created.id);
      } else if (existing.profileId === profile.id && (item.version ?? 1) >= existing.version) {
        // 延迟 PAUSED/RESUME 状态切换至事件流重放之后，避免离线复习+暂停同批推送触发 500 死锁
        if (item.status === 'PAUSED' || (item.status && item.status !== 'PAUSED' && existing.status === 'PAUSED')) {
          deferredStatusPatches.push({ poemId: existing.id, targetStatus: item.status });
        }

        await app.prisma.poem.update({
          where: { id: existing.id },
          data: {
            title: item.title,
            dynasty: item.dynasty ?? existing.dynasty,
            author: item.author ?? existing.author,
            contentLines: item.contentLines,
            pinyinLines: item.pinyinLines ?? existing.pinyinLines,
            translation: item.translation ?? existing.translation,
            tags: item.tags ?? existing.tags,
            weakLineIndices: item.weakLineIndices ?? existing.weakLineIndices,
            ...(item.deletedAt ? { deletedAt: new Date(item.deletedAt) } : {}),
            version: { increment: 1 },
          },
        });
        appliedPoems.push(existing.id);
      }
    }

    // 打卡事件按发生时间升序（同时间戳按 READ_PRACTICE -> FIRST_RECITED -> 复习评级）幂等重放
    const sortedEvents = sortEventsAsc(reviewEvents);
    const appliedEventIds = [];
    const skippedEventIds = [];

    for (const ev of sortedEvents) {
      if (!ev.clientEventId || !ev.poemId || !ev.rating) continue;
      const dup = await app.prisma.poemReviewLog.findUnique({ where: { clientEventId: ev.clientEventId } });
      if (dup) continue;

      const poem = await app.prisma.poem.findFirst({
        where: { id: ev.poemId, profileId: profile.id },
      });
      if (!poem) {
        skippedEventIds.push(ev.clientEventId);
        continue;
      }

      const at = ev.reviewedAt ? new Date(ev.reviewedAt) : new Date();
      const evCfg = ev.cfgSnapshot ?? cfg;

      try {
        const result = await applyPoemEventWithReplay(
          app.prisma,
          poem,
          {
            clientEventId: ev.clientEventId,
            rating: ev.rating,
            reviewedAt: at,
            durationSec: ev.durationSec ?? null,
            assistMode: ev.assistMode ?? 'BLIND',
            peekCount: ev.peekCount ?? 0,
            learningReadDays: ev.learningReadDays,
            learningPeekCount: ev.learningPeekCount,
            weakLineIndices: ev.weakLineIndices ?? [],
            note: ev.note ?? null,
            cfgSnapshot: evCfg,
          },
          cfg
        );

        await awardStarsAndStreak(app.prisma, profile.id, result.starsAwarded, at);
        appliedEventIds.push(ev.clientEventId);
      } catch (err) {
        request.log?.warn?.({ err, clientEventId: ev.clientEventId }, 'sync/push skipped conflicting event');
        skippedEventIds.push(ev.clientEventId);
      }
    }

    // 事件重放完毕后，再应用延迟的 PAUSED/RESUME 状态切换
    for (const patch of deferredStatusPatches) {
      const latest = await app.prisma.poem.findUnique({ where: { id: patch.poemId } });
      if (!latest) continue;
      if (patch.targetStatus === 'PAUSED' && latest.status !== 'PAUSED') {
        await app.prisma.poem.update({
          where: { id: latest.id },
          data: { pausedPrevStatus: latest.status, status: 'PAUSED', version: { increment: 1 } },
        });
      } else if (patch.targetStatus !== 'PAUSED' && latest.status === 'PAUSED') {
        await app.prisma.poem.update({
          where: { id: latest.id },
          data: { status: latest.pausedPrevStatus || 'ACTIVE', pausedPrevStatus: null, version: { increment: 1 } },
        });
      }
    }

    return {
      ok: true,
      serverTime: new Date().toISOString(),
      appliedPoemsCount: appliedPoems.length,
      appliedEventsCount: appliedEventIds.length,
      skippedEventsCount: skippedEventIds.length,
      ...(settingsResult ? { settingsResult } : {}),
      ...(profileResult ? { profileResult } : {}),
    };
  });

  // 离线增量拉取（含新增及已撤销日志）
  app.get('/api/v1/sync/pull', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { profileId, since } = request.query || {};
    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(profileId ? { id: profileId } : {}) },
    });
    if (!profile) return reply.code(404).send({ error: 'PROFILE_NOT_FOUND' });

    const sinceDate = since ? new Date(String(since)) : new Date(0);
    const [poems, reviewLogs, settings] = await Promise.all([
      app.prisma.poem.findMany({
        where: { profileId: profile.id, updatedAt: { gt: sinceDate } },
        orderBy: { updatedAt: 'asc' },
      }),
      app.prisma.poemReviewLog.findMany({
        where: {
          profileId: profile.id,
          OR: [{ createdAt: { gt: sinceDate } }, { revertedAt: { gt: sinceDate } }],
        },
        orderBy: { reviewedAt: 'asc' },
      }),
      app.prisma.userSetting.findUnique({ where: { userId: request.user.sub } }),
    ]);

    return {
      serverTime: new Date().toISOString(),
      profile,
      settings,
      poems,
      reviewLogs,
    };
  });
}
