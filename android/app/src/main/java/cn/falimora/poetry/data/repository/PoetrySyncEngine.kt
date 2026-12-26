package cn.falimora.poetry.data.repository

import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.AvatarStorage
import cn.falimora.poetry.data.local.ChildProfileValidator
import cn.falimora.poetry.data.local.IllustrationStorage
import cn.falimora.poetry.data.local.NicknameValidation
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PoemIllustrationEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.local.SavedAvatar
import cn.falimora.poetry.data.remote.AvatarDownloadResult
import cn.falimora.poetry.data.remote.CloudSyncClient
import cn.falimora.poetry.data.remote.IllustrationManifestResult
import cn.falimora.poetry.data.remote.SyncResult
import kotlin.math.abs
import kotlin.math.roundToInt

internal interface SyncLocalStore {
    suspend fun getSettings(): AppSettingsEntity
    suspend fun saveSettings(settings: AppSettingsEntity)
    suspend fun getAllActivePoems(): List<PoemEntity>
    suspend fun getUnsyncedLogs(): List<ReviewLogEntity>
    suspend fun markLogsSynced(clientEventIds: List<String>)
    suspend fun getPendingPoemIds(): List<String>
    suspend fun upsertPoems(poems: List<PoemEntity>)
    suspend fun getAllClientEventIds(): List<String>
    suspend fun upsertLogs(logs: List<ReviewLogEntity>)
    suspend fun markLogReverted(clientEventId: String, revertedAtMs: Long)
    suspend fun <T> inTransaction(block: suspend () -> T): T

    // 古诗绘本清单本地存储操作（默认空实现以保持非绘本单测精简）
    suspend fun getAllIllustrations(): List<PoemIllustrationEntity> = emptyList()
    suspend fun upsertIllustrations(items: List<PoemIllustrationEntity>) {}
    suspend fun deleteExcessIllustrationFrames(presetCode: String, frameCount: Int) {}
    suspend fun deleteIllustrationsOutsidePresetCodes(activePresetCodes: List<String>) {}
    suspend fun deleteAllIllustrations() {}
}

internal class PoetrySyncEngine(
    private val store: SyncLocalStore,
    private val cloudClient: CloudSyncClient,
    private val avatarStorage: AvatarStorage,
    private val illustrationStorage: IllustrationStorage? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private fun monotonicNow(prevMs: Long): Long = maxOf(clockMs(), prevMs + 1L)

    private fun clampSyncFields(raw: AppSettingsEntity, fallback: AppSettingsEntity): AppSettingsEntity {
        val normalizedRetention = if (abs(raw.targetRetention - 0.90) < 0.01) 0.90 else 0.93
        val normalizedTts = (raw.ttsSpeed.coerceIn(0.5f, 1.3f) * 100f).roundToInt() / 100f
        return fallback.copy(
            dailyReviewCap = raw.dailyReviewCap.coerceIn(3, 15),
            dayCutoffHour = raw.dayCutoffHour.coerceIn(0, 6),
            targetRetention = normalizedRetention,
            maxIntervalDays = raw.maxIntervalDays.coerceIn(60, 365),
            showPinyinByDefault = raw.showPinyinByDefault,
            parentLockEnabled = raw.parentLockEnabled,
            ttsSpeed = normalizedTts
        )
    }

    private fun hasSyncedSettingsChanged(a: AppSettingsEntity, b: AppSettingsEntity): Boolean =
        a.dailyReviewCap != b.dailyReviewCap ||
            a.dayCutoffHour != b.dayCutoffHour ||
            abs(a.targetRetention - b.targetRetention) > 1e-6 ||
            a.maxIntervalDays != b.maxIntervalDays ||
            a.showPinyinByDefault != b.showPinyinByDefault ||
            a.parentLockEnabled != b.parentLockEnabled ||
            abs(a.ttsSpeed - b.ttsSpeed) > 1e-4f

    suspend fun updateSyncedSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        store.inTransaction {
            val current = store.getSettings()
            val transformed = transform(current)
            val clamped = clampSyncFields(transformed, current)
            if (hasSyncedSettingsChanged(current, clamped)) {
                store.saveSettings(
                    clamped.copy(
                        settingsDirty = true,
                        settingsUpdatedAtMs = monotonicNow(current.settingsUpdatedAtMs)
                    )
                )
            }
        }
    }

    suspend fun updateChildNickname(rawNickname: String): NicknameValidation {
        val validation = ChildProfileValidator.validate(rawNickname)
        if (validation !is NicknameValidation.Valid) return validation
        store.inTransaction {
            val current = store.getSettings()
            if (validation.normalized != current.childNickname) {
                store.saveSettings(
                    current.copy(
                        childNickname = validation.normalized,
                        profileDirty = true,
                        profileUpdatedAtMs = monotonicNow(current.profileUpdatedAtMs)
                    )
                )
            }
        }
        return validation
    }

    suspend fun applySavedAvatar(saved: SavedAvatar) {
        store.inTransaction {
            val current = store.getSettings()
            store.saveSettings(
                current.copy(
                    avatarLocalPath = saved.relativePath,
                    avatarSha256 = saved.sha256,
                    avatarDirty = true,
                    avatarUpdatedAtMs = monotonicNow(current.avatarUpdatedAtMs)
                )
            )
        }
        avatarStorage.cleanupUnusedFiles(saved.relativePath)
    }

    suspend fun resetChildAvatarToDefault() {
        store.inTransaction {
            val current = store.getSettings()
            if (current.avatarLocalPath != null || current.avatarSha256 != null) {
                store.saveSettings(
                    current.copy(
                        avatarLocalPath = null,
                        avatarSha256 = null,
                        avatarDirty = true,
                        avatarUpdatedAtMs = monotonicNow(current.avatarUpdatedAtMs)
                    )
                )
            }
        }
        avatarStorage.cleanupUnusedFiles(null)
    }

    suspend fun updateServerBaseUrl(url: String) {
        val trimmed = url.trim().trimEnd('/')
        store.inTransaction {
            val current = store.getSettings()
            if (current.serverBaseUrl != trimmed) {
                store.saveSettings(
                    current.copy(
                        serverBaseUrl = trimmed,
                        illustrationManifestEtag = null
                    )
                )
                store.deleteAllIllustrations()
            }
        }
    }

    suspend fun logoutCloud() {
        cloudClient.logout()
        store.inTransaction {
            val current = store.getSettings()
            store.saveSettings(
                current.copy(
                    lastSyncAtMs = null,
                    settingsBaseRevision = 0,
                    profileBaseRevision = 0,
                    avatarBaseRevision = 0,
                    illustrationManifestEtag = null
                )
            )
            store.deleteAllIllustrations()
        }
    }

    suspend fun syncNow(): SyncResult {
        val s0 = store.getSettings()
        val poems = store.getAllActivePoems()
        val unsynced = store.getUnsyncedLogs()

        val pushRes = cloudClient.pushSync(
            baseUrl = s0.serverBaseUrl,
            poems = poems,
            unsyncedLogs = unsynced,
            settings = s0,
            pushSettings = s0.settingsDirty,
            pushProfile = s0.profileDirty
        )
        if (!pushRes.ok) return pushRes

        if (unsynced.isNotEmpty()) {
            store.markLogsSynced(unsynced.map { it.clientEventId })
        }

        // 兼容未升级的旧版服务端：若推送了设置但服务端未回传 settingsResult，则降级调用 PATCH /api/v1/settings
        val effectiveSettingsResult = if (s0.settingsDirty) {
            pushRes.settingsResult ?: cloudClient.patchSettingsFallback(s0.serverBaseUrl, s0)
        } else {
            pushRes.settingsResult
        }

        if ((s0.settingsDirty && effectiveSettingsResult != null) ||
            (s0.profileDirty && pushRes.profileResult != null)
        ) {
            store.inTransaction {
                var cur = store.getSettings()
                if (s0.settingsDirty && effectiveSettingsResult != null &&
                    cur.settingsUpdatedAtMs == s0.settingsUpdatedAtMs
                ) {
                    cur = cur.copy(
                        settingsDirty = false,
                        settingsBaseRevision = effectiveSettingsResult.revision ?: cur.settingsBaseRevision
                    )
                }
                if (s0.profileDirty && pushRes.profileResult != null &&
                    cur.profileUpdatedAtMs == s0.profileUpdatedAtMs
                ) {
                    cur = cur.copy(
                        profileDirty = false,
                        profileBaseRevision = pushRes.profileResult.revision ?: cur.profileBaseRevision
                    )
                }
                store.saveSettings(cur)
            }
        }

        // 头像域推送及冲突收敛（严格保持在 Room 事务外执行网络 IO）
        if (s0.avatarDirty) {
            val avatarSyncError = syncDirtyAvatar(s0)
            if (avatarSyncError != null) {
                return SyncResult(
                    ok = false,
                    message = avatarSyncError,
                    pushedPoems = pushRes.pushedPoems,
                    pushedEvents = pushRes.pushedEvents
                )
            }
        }

        val pullRes = cloudClient.pullSync(s0.serverBaseUrl, s0.lastSyncAtMs)
        if (!pullRes.ok) {
            return SyncResult(
                ok = true,
                message = "已推送 ${pushRes.pushedEvents} 条记录（拉取暂未完成：${pullRes.message}）",
                pushedPoems = pushRes.pushedPoems,
                pushedEvents = pushRes.pushedEvents
            )
        }

        // pull 阶段前置头像处理（事务外下载或判定远端清空）
        val prePull = store.getSettings()
        var downloadedAvatar: SavedAvatar? = null
        var shouldClearAvatarFromPull = false
        if (!prePull.avatarDirty) {
            val remoteSha = pullRes.profile?.avatarSha256
            if (remoteSha == null) {
                if (prePull.avatarSha256 != null || prePull.avatarLocalPath != null) {
                    shouldClearAvatarFromPull = true
                }
            } else {
                val hasValidLocalFile = prePull.avatarSha256 == remoteSha &&
                    avatarStorage.resolveFile(prePull.avatarLocalPath) != null
                if (!hasValidLocalFile) {
                    val etag = prePull.avatarSha256?.takeIf {
                        avatarStorage.resolveFile(prePull.avatarLocalPath) != null
                    }
                    when (val dl = cloudClient.downloadAvatar(s0.serverBaseUrl, etag)) {
                        is AvatarDownloadResult.Downloaded -> {
                            downloadedAvatar = avatarStorage.saveRemoteBytes(dl.bytes, remoteSha)
                        }
                        AvatarDownloadResult.NotFound -> {
                            shouldClearAvatarFromPull = true
                        }
                        AvatarDownloadResult.NotModified,
                        is AvatarDownloadResult.Failure -> Unit
                    }
                }
            }
        }

        val pulledPoemsCount = store.inTransaction {
            val pendingPoemIds = store.getPendingPoemIds().toSet()
            val toUpsert = pullRes.poems.filter { it.id !in pendingPoemIds }
            if (toUpsert.isNotEmpty()) {
                store.upsertPoems(toUpsert)
            }
            if (pullRes.reviewLogs.isNotEmpty()) {
                val existingEventIds = store.getAllClientEventIds().toSet()
                val newLogs = pullRes.reviewLogs.filter { it.clientEventId !in existingEventIds }
                if (newLogs.isNotEmpty()) {
                    store.upsertLogs(newLogs)
                }
                for (remoteLog in pullRes.reviewLogs) {
                    if (remoteLog.clientEventId in existingEventIds && remoteLog.revertedAtMs != null) {
                        store.markLogReverted(remoteLog.clientEventId, remoteLog.revertedAtMs)
                    }
                }
            }

            val latest = store.getSettings()
            val ps = pullRes.settings
            val pp = pullRes.profile

            var merged = latest.copy(
                totalStars = pp?.totalStars ?: pullRes.totalStars ?: latest.totalStars,
                streakDays = pp?.streakDays ?: pullRes.streakDays ?: latest.streakDays,
                lastActiveYmd = pp?.lastActiveOn ?: pullRes.lastActiveOn ?: latest.lastActiveYmd,
                lastSyncAtMs = pullRes.serverTimeMs ?: clockMs()
            )

            if (!latest.settingsDirty && ps != null) {
                merged = merged.copy(
                    dailyReviewCap = ps.dailyReviewCap ?: merged.dailyReviewCap,
                    dayCutoffHour = ps.dayCutoffHour ?: merged.dayCutoffHour,
                    targetRetention = ps.targetRetention ?: merged.targetRetention,
                    maxIntervalDays = ps.maxIntervalDays ?: merged.maxIntervalDays,
                    showPinyinByDefault = ps.showPinyinByDefault ?: merged.showPinyinByDefault,
                    parentLockEnabled = ps.parentLockEnabled ?: merged.parentLockEnabled,
                    ttsSpeed = ps.ttsSpeed ?: merged.ttsSpeed,
                    settingsBaseRevision = ps.revision ?: merged.settingsBaseRevision
                )
            }

            if (!latest.profileDirty && pp != null) {
                merged = merged.copy(
                    childNickname = pp.nickname?.takeIf { it.isNotBlank() } ?: merged.childNickname,
                    profileBaseRevision = pp.profileRevision ?: merged.profileBaseRevision
                )
            }

            if (!latest.avatarDirty) {
                when {
                    shouldClearAvatarFromPull -> {
                        merged = merged.copy(
                            avatarLocalPath = null,
                            avatarSha256 = null,
                            avatarBaseRevision = pp?.avatarRevision ?: merged.avatarBaseRevision
                        )
                    }
                    downloadedAvatar != null -> {
                        merged = merged.copy(
                            avatarLocalPath = downloadedAvatar.relativePath,
                            avatarSha256 = downloadedAvatar.sha256,
                            avatarBaseRevision = pp?.avatarRevision ?: merged.avatarBaseRevision
                        )
                    }
                    pp?.avatarRevision != null -> {
                        merged = merged.copy(avatarBaseRevision = pp.avatarRevision)
                    }
                }
            }

            store.saveSettings(merged)
            toUpsert.size
        }

        val finalSettings = store.getSettings()
        avatarStorage.cleanupUnusedFiles(finalSettings.avatarLocalPath)

        syncIllustrationManifest(finalSettings)

        return SyncResult(
            ok = true,
            message = "同步完成：推送 ${pushRes.pushedEvents} 条，拉取 $pulledPoemsCount 首诗",
            pushedPoems = pushRes.pushedPoems,
            pushedEvents = pushRes.pushedEvents,
            pulledPoems = pulledPoemsCount,
            pulledLogs = pullRes.reviewLogs.size,
            settingsResult = effectiveSettingsResult,
            profileResult = pushRes.profileResult
        )
    }

    private suspend fun syncIllustrationManifest(settings: AppSettingsEntity) {
        val storage = illustrationStorage ?: return
        when (val res = cloudClient.fetchIllustrationManifest(settings.serverBaseUrl, settings.illustrationManifestEtag)) {
            IllustrationManifestResult.NotModified -> Unit
            IllustrationManifestResult.NotFound -> {
                store.inTransaction {
                    val cur = store.getSettings()
                    if (cur.illustrationManifestEtag != null) {
                        store.saveSettings(cur.copy(illustrationManifestEtag = null))
                    }
                    store.deleteAllIllustrations()
                }
            }
            is IllustrationManifestResult.Failure -> Unit
            is IllustrationManifestResult.Success -> {
                val validLocalPaths = store.inTransaction {
                    val existingMap = store.getAllIllustrations()
                        .associateBy { it.presetCode to it.sceneIndex }

                    if (res.sets.isEmpty()) {
                        store.deleteAllIllustrations()
                        val cur = store.getSettings()
                        store.saveSettings(cur.copy(illustrationManifestEtag = res.etag))
                        emptySet()
                    } else {
                        val toUpsert = ArrayList<PoemIllustrationEntity>()
                        val validPaths = HashSet<String>()
                        val activeCodes = ArrayList<String>(res.sets.size)

                        for (set in res.sets) {
                            activeCodes.add(set.presetCode)
                            for (frame in set.frames) {
                                val old = existingMap[set.presetCode to frame.sceneIndex]
                                val keptLocalPath = if (old != null && old.sha256 == frame.sha256 && old.localPath != null) {
                                    validPaths.add(old.localPath)
                                    old.localPath
                                } else {
                                    null
                                }
                                toUpsert.add(
                                    PoemIllustrationEntity(
                                        presetCode = set.presetCode,
                                        sceneIndex = frame.sceneIndex,
                                        lineIndex = frame.lineIndex,
                                        captionText = frame.captionText,
                                        sha256 = frame.sha256,
                                        mimeType = frame.mimeType,
                                        sizeBytes = frame.sizeBytes,
                                        width = frame.width,
                                        height = frame.height,
                                        manifestVersion = set.manifestVersion,
                                        localPath = keptLocalPath
                                    )
                                )
                            }
                            store.deleteExcessIllustrationFrames(set.presetCode, set.frames.size)
                        }
                        if (toUpsert.isNotEmpty()) {
                            store.upsertIllustrations(toUpsert)
                        }
                        if (activeCodes.isNotEmpty()) {
                            store.deleteIllustrationsOutsidePresetCodes(activeCodes)
                        }
                        val cur = store.getSettings()
                        store.saveSettings(cur.copy(illustrationManifestEtag = res.etag))
                        validPaths
                    }
                }
                storage.cleanupUnusedFiles(validLocalPaths)
            }
        }
    }

    /**
     * 推送本地头像变更并处理服务端冲突收敛；返回 null 表示已收敛，非 null 为失败提示。
     */
    private suspend fun syncDirtyAvatar(s0: AppSettingsEntity): String? {
        val mutationRes = if (s0.avatarLocalPath != null) {
            val bytes = avatarStorage.readBytes(s0.avatarLocalPath)
                ?: return "本地头像文件缺失，请重新从相册选择头像"
            cloudClient.uploadAvatar(
                baseUrl = s0.serverBaseUrl,
                jpegBytes = bytes,
                baseRevision = s0.avatarBaseRevision,
                updatedAtMs = s0.avatarUpdatedAtMs
            )
        } else {
            cloudClient.deleteAvatar(
                baseUrl = s0.serverBaseUrl,
                baseRevision = s0.avatarBaseRevision,
                updatedAtMs = s0.avatarUpdatedAtMs
            )
        }

        if (!mutationRes.ok) {
            return mutationRes.message
        }

        if (mutationRes.applied) {
            store.inTransaction {
                val cur = store.getSettings()
                if (cur.avatarUpdatedAtMs == s0.avatarUpdatedAtMs) {
                    store.saveSettings(
                        cur.copy(
                            avatarDirty = false,
                            avatarSha256 = mutationRes.avatarSha256 ?: cur.avatarSha256.takeIf { cur.avatarLocalPath != null },
                            avatarBaseRevision = mutationRes.avatarRevision ?: cur.avatarBaseRevision
                        )
                    )
                }
            }
            return null
        }

        // CONFLICT_SERVER_NEWER：确认飞行中无新修改后，按「以服务端为准」收敛
        val curBeforeDl = store.getSettings()
        if (curBeforeDl.avatarUpdatedAtMs != s0.avatarUpdatedAtMs) {
            return null
        }

        val serverSha = mutationRes.avatarSha256
        if (serverSha == null) {
            clearLocalAvatarIfUnchanged(s0.avatarUpdatedAtMs, mutationRes.avatarRevision)
            return null
        }

        if (curBeforeDl.avatarSha256 == serverSha && avatarStorage.resolveFile(curBeforeDl.avatarLocalPath) != null) {
            store.inTransaction {
                val cur = store.getSettings()
                if (cur.avatarUpdatedAtMs == s0.avatarUpdatedAtMs) {
                    store.saveSettings(
                        cur.copy(
                            avatarDirty = false,
                            avatarBaseRevision = mutationRes.avatarRevision ?: cur.avatarBaseRevision
                        )
                    )
                }
            }
            return null
        }

        return when (val dl = cloudClient.downloadAvatar(s0.serverBaseUrl, ifNoneMatchSha256 = null)) {
            is AvatarDownloadResult.Downloaded -> {
                val saved = avatarStorage.saveRemoteBytes(dl.bytes, serverSha)
                    ?: return "云端头像数据校验失败"
                store.inTransaction {
                    val cur = store.getSettings()
                    if (cur.avatarUpdatedAtMs == s0.avatarUpdatedAtMs) {
                        store.saveSettings(
                            cur.copy(
                                avatarLocalPath = saved.relativePath,
                                avatarSha256 = saved.sha256,
                                avatarDirty = false,
                                avatarBaseRevision = mutationRes.avatarRevision ?: cur.avatarBaseRevision
                            )
                        )
                    }
                }
                avatarStorage.cleanupUnusedFiles(store.getSettings().avatarLocalPath)
                null
            }
            AvatarDownloadResult.NotFound -> {
                clearLocalAvatarIfUnchanged(s0.avatarUpdatedAtMs, mutationRes.avatarRevision)
                null
            }
            AvatarDownloadResult.NotModified -> {
                store.inTransaction {
                    val cur = store.getSettings()
                    if (cur.avatarUpdatedAtMs == s0.avatarUpdatedAtMs) {
                        store.saveSettings(
                            cur.copy(
                                avatarDirty = false,
                                avatarBaseRevision = mutationRes.avatarRevision ?: cur.avatarBaseRevision
                            )
                        )
                    }
                }
                null
            }
            is AvatarDownloadResult.Failure -> dl.message
        }
    }

    private suspend fun clearLocalAvatarIfUnchanged(expectedUpdatedAtMs: Long, serverRevision: Int?) {
        store.inTransaction {
            val cur = store.getSettings()
            if (cur.avatarUpdatedAtMs == expectedUpdatedAtMs) {
                store.saveSettings(
                    cur.copy(
                        avatarLocalPath = null,
                        avatarSha256 = null,
                        avatarDirty = false,
                        avatarBaseRevision = serverRevision ?: cur.avatarBaseRevision
                    )
                )
            }
        }
        avatarStorage.cleanupUnusedFiles(store.getSettings().avatarLocalPath)
    }
}
