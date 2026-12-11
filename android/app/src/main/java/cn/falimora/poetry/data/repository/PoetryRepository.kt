package cn.falimora.poetry.data.repository

import android.content.Context
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.EbbinghausScheduler
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.algorithm.ScheduleState
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.AppDatabase
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PresetCatalogLoader
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.remote.AuthResult
import cn.falimora.poetry.data.remote.CloudSyncClient
import cn.falimora.poetry.data.remote.SyncResult
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PoetryRepository(context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val poemDao = db.poemDao()
    private val logDao = db.reviewLogDao()
    private val settingsDao = db.appSettingsDao()
    private val cloudClient = CloudSyncClient(context)
    private val gson = Gson()

    val presetCatalog = PresetCatalogLoader.load(context).also {
        PinyinHelper.indexFromPresets(it.poems)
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
            spotCheckFirstDays = s.spotCheckFirstDays,
            spotCheckLaterDays = s.spotCheckLaterDays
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
                status = poem.pausedPrevStatus ?: PoemStatus.REVIEWING.name,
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

    /** 首次独立背诵通关 → 启动 8 轮纯自然日艾宾浩斯曲线 */
    suspend fun markFirstRecited(poemId: String, nowMs: Long = System.currentTimeMillis()): PoemEntity? {
        val poem = poemDao.getById(poemId) ?: return null
        if (poem.status != PoemStatus.LEARNING.name) return poem

        val cfg = getAlgoConfig()
        val before = poem.toScheduleState()
        val after = EbbinghausScheduler.onFirstRecited(nowMs, cfg)
        val updated = poem.withScheduleState(after, nowMs)
        poemDao.upsert(updated)

        logDao.insert(
            ReviewLogEntity(
                id = "l_${UUID.randomUUID().toString().take(12)}",
                clientEventId = UUID.randomUUID().toString(),
                poemId = poem.id,
                rating = ReviewRating.FIRST_RECITED.name,
                reviewedAtMs = nowMs,
                assistMode = "BLIND",
                beforeSnapshotJson = gson.toJson(before),
                afterSnapshotJson = gson.toJson(after)
            )
        )
        awardStarsAndStreak(5, nowMs)
        return updated
    }

    /** 提交 4 级复习评价（脱口而出 / 想了一下 / 有点模糊 / 忘记了） */
    suspend fun submitReview(
        poemId: String,
        rating: ReviewRating,
        assistMode: String,
        weakLines: List<Int> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): PoemEntity? {
        val poem = poemDao.getById(poemId) ?: return null
        val cfg = getAlgoConfig()
        val before = poem.toScheduleState()
        val after = EbbinghausScheduler.applyReview(before, rating, nowMs, cfg)

        val mergedWeak = (poem.weakLineIndices + weakLines).distinct().sorted()
        val updated = poem.withScheduleState(after, nowMs).copy(weakLineIndices = mergedWeak)
        poemDao.upsert(updated)

        logDao.insert(
            ReviewLogEntity(
                id = "l_${UUID.randomUUID().toString().take(12)}",
                clientEventId = UUID.randomUUID().toString(),
                poemId = poem.id,
                rating = rating.name,
                reviewedAtMs = nowMs,
                assistMode = assistMode,
                weakLineIndices = weakLines,
                beforeSnapshotJson = gson.toJson(before),
                afterSnapshotJson = gson.toJson(after)
            )
        )
        val starDelta = when (rating) {
            ReviewRating.PERFECT -> 3
            ReviewRating.GOOD -> 2
            else -> 1
        }
        awardStarsAndStreak(starDelta, nowMs)
        return updated
    }

    /** 无损撤销最近一次打卡 */
    suspend fun undoLastReview(poemId: String): Boolean {
        val poem = poemDao.getById(poemId) ?: return false
        val lastLog = logDao.getLatestValidLog(poemId) ?: return false
        val before = gson.fromJson(lastLog.beforeSnapshotJson, ScheduleState::class.java) ?: return false

        val now = System.currentTimeMillis()
        val restored = poem.withScheduleState(before, now).copy(
            firstRecitedAtMs = before.firstRecitedAtMs
        )
        poemDao.upsert(restored)
        logDao.markReverted(lastLog.id, now)
        return true
    }

    suspend fun getLogsForPoem(poemId: String): List<ReviewLogEntity> = logDao.getLogsForPoem(poemId)

    private suspend fun awardStarsAndStreak(starDelta: Int, nowMs: Long) {
        val s = getSettings()
        val today = EbbinghausScheduler.toLogicalDate(nowMs, s.dayCutoffHour)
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

    suspend fun syncNow(): SyncResult {
        val s = getSettings()
        val poems = poemDao.getAllActivePoems()
        val unsynced = logDao.getUnsyncedLogs()
        val result = cloudClient.pushSync(s.serverBaseUrl, poems, unsynced)
        if (result.ok) {
            if (unsynced.isNotEmpty()) {
                logDao.markSynced(unsynced.map { it.clientEventId })
            }
            settingsDao.save(s.copy(lastSyncAtMs = System.currentTimeMillis()))
        }
        return result
    }
}
