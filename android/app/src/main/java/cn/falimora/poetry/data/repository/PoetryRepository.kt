package cn.falimora.poetry.data.repository

import android.content.Context
import androidx.room.withTransaction
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemMeta
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReplayEvent
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.algorithm.ScheduleState
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.AppDatabase
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.IndexedPresetPoem
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PresetCatalogLoader
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.remote.AuthResult
import cn.falimora.poetry.data.remote.CloudSyncClient
import cn.falimora.poetry.data.remote.SyncResult
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class PoetryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.getInstance(appContext)
    private val poemDao = db.poemDao()
    private val logDao = db.reviewLogDao()
    private val settingsDao = db.appSettingsDao()
    private val cloudClient = CloudSyncClient(appContext)
    private val gson = Gson()

    suspend fun loadPresetCatalog(): List<IndexedPresetPoem> = withContext(Dispatchers.IO) {
        PresetCatalogLoader.loadIndexed(appContext).also { list ->
            PinyinHelper.indexFromPresets(list.map { it.poem })
        }
    }

    val poemsFlow: Flow<List<PoemEntity>> = poemDao.observeActivePoems()
    val validLogsFlow: Flow<List<ReviewLogEntity>> = logDao.observeAllValidLogs()
    val settingsFlow: Flow<AppSettingsEntity> = settingsDao.observeSettings().map { it ?: AppSettingsEntity() }

    suspend fun ensureInitialized() {
        if (settingsDao.getSettings() == null) {
            settingsDao.save(AppSettingsEntity())
        }
    }

    suspend fun getSettings(): AppSettingsEntity = settingsDao.getSettings() ?: AppSettingsEntity()

    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        val current = getSettings()
        settingsDao.save(transform(current))
    }

    private suspend fun getAlgoConfig(): AlgoConfig {
        val s = getSettings()
        return AlgoConfig(
            dayCutoffHour = s.dayCutoffHour,
            targetRetention = s.targetRetention,
            maxIntervalDays = s.maxIntervalDays
        )
    }

    /** 从斗半匠 75+80 预置词库一键加入初学 */
    suspend fun importPresetPoem(preset: PresetPoem): PoemEntity {
        val existing = poemDao.getByPresetCode(preset.presetCode)
        if (existing != null && existing.deletedAtMs == null) return existing

        val now = System.currentTimeMillis()
        val entity = existing?.copy(deletedAtMs = null, updatedAtMs = now, version = existing.version + 1)
            ?: PoemEntity(
                id = "p_${UUID.randomUUID().toString().take(12)}",
                presetCode = preset.presetCode,
                title = preset.title,
                dynasty = preset.dynasty,
                author = preset.author,
                contentLines = preset.contentLines,
                pinyinLines = preset.pinyinLines,
                translation = preset.translation,
                tags = preset.tags,
                status = PoemStatus.LEARNING.name,
                subPhase = ActiveSubPhase.NONE.name,
                startedAtMs = now,
                updatedAtMs = now
            )
        poemDao.upsert(entity)
        return entity
    }

    /** 自由录入新古诗（带自动/人工校正拼音） */
    suspend fun createCustomPoem(
        title: String,
        dynasty: String?,
        author: String?,
        contentLines: List<String>,
        pinyinLines: List<List<String>>,
        translation: String?,
        tags: List<String>
    ): PoemEntity {
        val now = System.currentTimeMillis()
        val entity = PoemEntity(
            id = "p_${UUID.randomUUID().toString().take(12)}",
            presetCode = null,
            title = title.trim(),
            dynasty = dynasty?.trim()?.ifBlank { null },
            author = author?.trim()?.ifBlank { null },
            contentLines = contentLines,
            pinyinLines = pinyinLines,
            translation = translation?.trim()?.ifBlank { null },
            tags = tags,
            status = PoemStatus.LEARNING.name,
            subPhase = ActiveSubPhase.NONE.name,
            startedAtMs = now,
            updatedAtMs = now
        )
        poemDao.upsert(entity)
        return entity
    }

    suspend fun togglePause(poemId: String) {
        val poem = poemDao.getById(poemId) ?: return
        val now = System.currentTimeMillis()
        val updated = if (poem.status == PoemStatus.PAUSED.name) {
            poem.copy(
                status = poem.pausedPrevStatus ?: PoemStatus.ACTIVE.name,
                pausedPrevStatus = null,
                version = poem.version + 1,
                updatedAtMs = now
            )
        } else {
            poem.copy(
                pausedPrevStatus = poem.status,
                status = PoemStatus.PAUSED.name,
                version = poem.version + 1,
                updatedAtMs = now
            )
        }
        poemDao.upsert(updated)
    }

    suspend fun softDeletePoem(poemId: String) {
        val poem = poemDao.getById(poemId) ?: return
        val now = System.currentTimeMillis()
        poemDao.upsert(poem.copy(deletedAtMs = now, version = poem.version + 1, updatedAtMs = now))
    }

    /** 初学每日跟读打卡（不推进间隔，仅累计天数与偷看信号，奖励 +1 星） */
    suspend fun recordReadPractice(
        poemId: String,
        peekCount: Int = 0,
        assistMode: String = AssistMode.FULL.name,
        nowMs: Long = System.currentTimeMillis()
    ): PoemEntity? = db.withTransaction {
        val poem = poemDao.getById(poemId) ?: return@withTransaction null
        if (poem.status != PoemStatus.LEARNING.name) return@withTransaction poem

        val cfg = getAlgoConfig()
        val before = poem.toScheduleState()
        val after = PoetryScheduler.onReadPractice(before, nowMs, peekCount, cfg)
        val updated = poem.withScheduleState(after, nowMs)
        poemDao.upsert(updated)

        logDao.insert(
            ReviewLogEntity(
                id = "l_${UUID.randomUUID().toString().take(12)}",
                clientEventId = UUID.randomUUID().toString(),
                poemId = poem.id,
                rating = ReviewRating.READ_PRACTICE.name,
                reviewedAtMs = nowMs,
                assistMode = assistMode,
                peekCount = peekCount,
                effectiveRating = ReviewRating.READ_PRACTICE.name,
                cfgSnapshotJson = gson.toJson(cfg),
                starsAwarded = 1,
                beforeSnapshotJson = PoetryScheduler.extractSnapshotJson(before),
                afterSnapshotJson = PoetryScheduler.extractSnapshotJson(after)
            )
        )
        awardStarsAndStreak(1, nowMs)
        updated
    }

    /** 首次独立背诵通关 → 自动计算 D0 并启动 FSRS 曲线（EARLY_1） */
    suspend fun markFirstRecited(
        poemId: String,
        assistMode: String = AssistMode.BLIND.name,
        peekCount: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): PoemEntity? = db.withTransaction {
        val poem = poemDao.getById(poemId) ?: return@withTransaction null
        if (poem.status != PoemStatus.LEARNING.name) return@withTransaction poem

        val cfg = getAlgoConfig()
        val before = poem.toScheduleState()
        val meta = PoemMeta(poem.contentLines, poem.tags, poem.presetCode)
        val after = PoetryScheduler.onFirstRecited(before, meta, nowMs, cfg)
        val updated = poem.withScheduleState(after, nowMs)
        poemDao.upsert(updated)

        logDao.insert(
            ReviewLogEntity(
                id = "l_${UUID.randomUUID().toString().take(12)}",
                clientEventId = UUID.randomUUID().toString(),
                poemId = poem.id,
                rating = ReviewRating.FIRST_RECITED.name,
                reviewedAtMs = nowMs,
                assistMode = assistMode,
                peekCount = peekCount,
                effectiveRating = ReviewRating.FIRST_RECITED.name,
                cfgSnapshotJson = gson.toJson(cfg),
                starsAwarded = 5,
                beforeSnapshotJson = PoetryScheduler.extractSnapshotJson(before),
                afterSnapshotJson = PoetryScheduler.extractSnapshotJson(after)
            )
        )
        awardStarsAndStreak(5, nowMs)
        updated
    }

    /** 提交 4 级复习评价（支持门控降档与往日补录事件序重放） */
    suspend fun submitReview(
        poemId: String,
        rating: ReviewRating,
        assistMode: String,
        peekCount: Int = 0,
        weakLines: List<Int> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): PoemEntity? = db.withTransaction {
        val poem = poemDao.getById(poemId) ?: return@withTransaction null
        if (poem.status != PoemStatus.ACTIVE.name) return@withTransaction null

        val cfg = getAlgoConfig()
        val modeEnum = runCatching { AssistMode.valueOf(assistMode) }.getOrDefault(AssistMode.BLIND)
        val existingLogs = logDao.getLogsForPoem(poemId)
        val latestLog = existingLogs.lastOrNull()
        val isBackfill = latestLog != null && nowMs < latestLog.reviewedAtMs
        val mergedWeak = (poem.weakLineIndices + weakLines).distinct().sorted()
        val starDelta = when (rating) {
            ReviewRating.PERFECT -> 3
            ReviewRating.GOOD -> 2
            else -> 1
        }

        if (!isBackfill) {
            val before = poem.toScheduleState()
            val res = PoetryScheduler.applyReview(before, rating, nowMs, cfg, modeEnum, peekCount)
            val updated = poem.withScheduleState(res.nextState, nowMs).copy(weakLineIndices = mergedWeak)
            poemDao.upsert(updated)

            logDao.insert(
                ReviewLogEntity(
                    id = "l_${UUID.randomUUID().toString().take(12)}",
                    clientEventId = UUID.randomUUID().toString(),
                    poemId = poem.id,
                    rating = rating.name,
                    reviewedAtMs = nowMs,
                    assistMode = modeEnum.name,
                    peekCount = peekCount,
                    effectiveRating = res.effectiveRating.name,
                    cfgSnapshotJson = gson.toJson(cfg),
                    starsAwarded = starDelta,
                    weakLineIndices = weakLines,
                    beforeSnapshotJson = PoetryScheduler.extractSnapshotJson(before),
                    afterSnapshotJson = PoetryScheduler.extractSnapshotJson(res.nextState, res.retrievability)
                )
            )
            awardStarsAndStreak(starDelta, nowMs)
            return@withTransaction updated
        }

        // 往日补录分支
        val anchorLog = existingLogs.lastOrNull { it.reviewedAtMs <= nowMs }
        val laterLogs = existingLogs.filter { it.reviewedAtMs > nowMs }
        val anchorState = anchorLog?.let { PoetryScheduler.parseSnapshotForUndo(it.afterSnapshotJson) }
            ?: ScheduleState()

        val newEvent = ReplayEvent(
            id = "__new__",
            rating = rating,
            reviewedAtMs = nowMs,
            assistMode = modeEnum,
            peekCount = peekCount,
            cfgSnapshot = cfg
        )
        val replayList = (listOf(newEvent) + laterLogs.map { l ->
            ReplayEvent(
                id = l.id,
                rating = runCatching { ReviewRating.valueOf(l.rating) }.getOrDefault(ReviewRating.GOOD),
                reviewedAtMs = l.reviewedAtMs,
                assistMode = l.assistMode?.let { runCatching { AssistMode.valueOf(it) }.getOrNull() } ?: AssistMode.BLIND,
                peekCount = l.peekCount,
                cfgSnapshot = l.cfgSnapshotJson?.let { runCatching { gson.fromJson(it, AlgoConfig::class.java) }.getOrNull() }
            )
        }).sortedWith(compareBy<ReplayEvent> { it.reviewedAtMs }.thenBy {
            when (it.rating) {
                ReviewRating.READ_PRACTICE -> 0
                ReviewRating.FIRST_RECITED -> 1
                else -> 2
            }
        })

        val meta = PoemMeta(poem.contentLines, poem.tags, poem.presetCode)
        val replayed = PoetryScheduler.replayEventsFrom(anchorState, replayList, meta, cfg)
        val newPatch = replayed.updatedLogs.first { it.eventId == "__new__" }

        logDao.insert(
            ReviewLogEntity(
                id = "l_${UUID.randomUUID().toString().take(12)}",
                clientEventId = UUID.randomUUID().toString(),
                poemId = poem.id,
                rating = rating.name,
                reviewedAtMs = nowMs,
                assistMode = modeEnum.name,
                peekCount = peekCount,
                effectiveRating = newPatch.effectiveRating.name,
                cfgSnapshotJson = gson.toJson(cfg),
                starsAwarded = starDelta,
                weakLineIndices = weakLines,
                beforeSnapshotJson = PoetryScheduler.extractSnapshotJson(newPatch.beforeSnapshot),
                afterSnapshotJson = PoetryScheduler.extractSnapshotJson(newPatch.afterSnapshot, newPatch.retrievability)
            )
        )
        for (patch in replayed.updatedLogs) {
            if (patch.eventId == "__new__") continue
            logDao.updateLogSnapshots(
                logId = patch.eventId,
                effectiveRating = patch.effectiveRating.name,
                beforeJson = PoetryScheduler.extractSnapshotJson(patch.beforeSnapshot),
                afterJson = PoetryScheduler.extractSnapshotJson(patch.afterSnapshot, patch.retrievability)
            )
        }
        val updated = poem.withScheduleState(replayed.finalState, System.currentTimeMillis())
            .copy(weakLineIndices = mergedWeak)
        poemDao.upsert(updated)
        awardStarsAndStreak(starDelta, nowMs)
        updated
    }

    /** 无损撤销最近一次打卡（支持三层旧快照兼容与星星回滚），返回还原后的古诗实体 */
    suspend fun undoLastReview(poemId: String): PoemEntity? = db.withTransaction {
        val poem = poemDao.getById(poemId) ?: return@withTransaction null
        val lastLog = logDao.getLatestValidLog(poemId) ?: return@withTransaction null
        val before = PoetryScheduler.parseSnapshotForUndo(lastLog.beforeSnapshotJson) ?: return@withTransaction null

        val now = System.currentTimeMillis()
        val restored = poem.copy(
            status = before.status.name,
            subPhase = before.subPhase.name,
            difficulty = before.difficulty,
            stability = before.stability,
            recoveryTargetS = before.recoveryTargetS,
            firstRecitedAtMs = before.firstRecitedAtMs,
            lastReviewedAtMs = before.lastReviewedAtMs,
            nextDueAtMs = before.nextDueAtMs,
            graduatedAtMs = before.graduatedAtMs,
            learningReadDays = before.learningReadDays,
            learningReadCount = before.learningReadCount,
            learningPeekCount = before.learningPeekCount,
            lastReadAtMs = before.lastReadAtMs,
            lapseStreak = before.lapseStreak,
            totalLapses = before.totalLapses,
            isLeech = before.isLeech,
            version = poem.version + 1,
            updatedAtMs = now
        )
        poemDao.upsert(restored)
        logDao.markReverted(lastLog.id, now)

        if (lastLog.starsAwarded > 0) {
            updateSettings { it.copy(totalStars = (it.totalStars - lastLog.starsAwarded).coerceAtLeast(0)) }
        }
        restored
    }

    suspend fun getLogsForPoem(poemId: String): List<ReviewLogEntity> = logDao.getLogsForPoem(poemId)

    private suspend fun awardStarsAndStreak(starDelta: Int, nowMs: Long) {
        val s = getSettings()
        val today = PoetryScheduler.toLogicalDate(nowMs, s.dayCutoffHour)
        val todayStr = today.toString()
        val yesterdayStr = today.minusDays(1).toString()

        val nextStreak = when (s.lastActiveYmd) {
            todayStr -> maxOf(1, s.streakDays)
            yesterdayStr -> s.streakDays + 1
            else -> 1
        }
        settingsDao.save(
            s.copy(
                totalStars = s.totalStars + starDelta,
                streakDays = nextStreak,
                lastActiveYmd = todayStr
            )
        )
    }

    // 云端认证与同步
    fun getLoggedInEmail(): String? = cloudClient.getLoggedInEmail()
    fun isCloudLoggedIn(): Boolean = cloudClient.isLoggedIn()
    fun logoutCloud() = cloudClient.logout()

    suspend fun loginOrRegisterCloud(email: String, password: String, register: Boolean): AuthResult {
        val s = getSettings()
        return cloudClient.loginOrRegister(s.serverBaseUrl, email, password, register, s.childNickname)
    }

    /** 先推后拉双端同步闭环 */
    suspend fun syncNow(): SyncResult {
        val s = getSettings()
        val poems = poemDao.getAllActivePoems()
        val unsynced = logDao.getUnsyncedLogs()
        val pushRes = cloudClient.pushSync(s.serverBaseUrl, poems, unsynced)
        if (!pushRes.ok) return pushRes

        if (unsynced.isNotEmpty()) {
            logDao.markSynced(unsynced.map { it.clientEventId })
        }

        val pullRes = cloudClient.pullSync(s.serverBaseUrl, s.lastSyncAtMs)
        if (!pullRes.ok) {
            return SyncResult(
                ok = true,
                message = "已推送 ${pushRes.pushedEvents} 条记录（拉取暂未完成：${pullRes.message}）",
                pushedPoems = pushRes.pushedPoems,
                pushedEvents = pushRes.pushedEvents
            )
        }

        val pulledPoemsCount = db.withTransaction {
            val pendingPoemIds = logDao.getPendingPoemIds().toSet()
            val toUpsert = pullRes.poems.filter { it.id !in pendingPoemIds }
            if (toUpsert.isNotEmpty()) {
                poemDao.upsertAll(toUpsert)
            }
            if (pullRes.reviewLogs.isNotEmpty()) {
                val existingEventIds = logDao.getAllClientEventIds().toSet()
                val newLogs = pullRes.reviewLogs.filter { it.clientEventId !in existingEventIds }
                if (newLogs.isNotEmpty()) {
                    logDao.upsertAll(newLogs)
                }
                for (remoteLog in pullRes.reviewLogs) {
                    if (remoteLog.clientEventId in existingEventIds && remoteLog.revertedAtMs != null) {
                        logDao.markRevertedByClientEventId(remoteLog.clientEventId, remoteLog.revertedAtMs)
                    }
                }
            }

            val latestSettings = getSettings()
            val ps = pullRes.settings
            settingsDao.save(
                latestSettings.copy(
                    totalStars = pullRes.totalStars ?: latestSettings.totalStars,
                    streakDays = pullRes.streakDays ?: latestSettings.streakDays,
                    lastActiveYmd = pullRes.lastActiveOn ?: latestSettings.lastActiveYmd,
                    dailyReviewCap = ps?.dailyReviewCap ?: latestSettings.dailyReviewCap,
                    dayCutoffHour = ps?.dayCutoffHour ?: latestSettings.dayCutoffHour,
                    targetRetention = ps?.targetRetention ?: latestSettings.targetRetention,
                    maxIntervalDays = ps?.maxIntervalDays ?: latestSettings.maxIntervalDays,
                    showPinyinByDefault = ps?.showPinyinByDefault ?: latestSettings.showPinyinByDefault,
                    parentLockEnabled = ps?.parentLockEnabled ?: latestSettings.parentLockEnabled,
                    ttsSpeed = ps?.ttsSpeed ?: latestSettings.ttsSpeed,
                    lastSyncAtMs = pullRes.serverTimeMs ?: System.currentTimeMillis()
                )
            )
            toUpsert.size
        }

        return SyncResult(
            ok = true,
            message = "同步完成：推送 ${pushRes.pushedEvents} 条，拉取 $pulledPoemsCount 首诗",
            pushedPoems = pushRes.pushedPoems,
            pushedEvents = pushRes.pushedEvents,
            pulledPoems = pulledPoemsCount,
            pulledLogs = pullRes.reviewLogs.size
        )
    }
}
