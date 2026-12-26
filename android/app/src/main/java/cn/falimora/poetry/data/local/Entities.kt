package cn.falimora.poetry.data.local

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import cn.falimora.poetry.BuildConfig
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ScheduleState
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

@Immutable
@Entity(tableName = "poems")
data class PoemEntity(
    @PrimaryKey val id: String,
    val presetCode: String? = null,
    val title: String,
    val dynasty: String? = null,
    val author: String? = null,
    val contentLines: List<String>,
    val pinyinLines: List<List<String>>,
    val translation: String? = null,
    val tags: List<String> = emptyList(),
    val weakLineIndices: List<Int> = emptyList(),

    val status: String = PoemStatus.LEARNING.name,
    val pausedPrevStatus: String? = null,
    val subPhase: String = ActiveSubPhase.NONE.name,
    val difficulty: Double = 5.0,
    val stability: Double = 0.0,
    val recoveryTargetS: Double? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val firstRecitedAtMs: Long? = null,
    val lastReviewedAtMs: Long? = null,
    val nextDueAtMs: Long? = null,
    val graduatedAtMs: Long? = null,

    val learningReadDays: Int = 0,
    val learningReadCount: Int = 0,
    val learningPeekCount: Int = 0,
    val lastReadAtMs: Long? = null,

    val lapseStreak: Int = 0,
    val totalLapses: Int = 0,
    val isLeech: Boolean = false,

    val version: Int = 1,
    val deletedAtMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toScheduleState(): ScheduleState = ScheduleState(
        status = runCatching { PoemStatus.valueOf(status) }.getOrDefault(PoemStatus.LEARNING),
        subPhase = runCatching { ActiveSubPhase.valueOf(subPhase) }.getOrDefault(ActiveSubPhase.NONE),
        difficulty = difficulty,
        stability = stability,
        recoveryTargetS = recoveryTargetS,
        firstRecitedAtMs = firstRecitedAtMs,
        lastReviewedAtMs = lastReviewedAtMs,
        nextDueAtMs = nextDueAtMs,
        graduatedAtMs = graduatedAtMs,
        learningReadDays = learningReadDays,
        learningReadCount = learningReadCount,
        learningPeekCount = learningPeekCount,
        lastReadAtMs = lastReadAtMs,
        lapseStreak = lapseStreak,
        totalLapses = totalLapses,
        isLeech = isLeech
    )

    fun withScheduleState(st: ScheduleState, nowMs: Long = System.currentTimeMillis()): PoemEntity = copy(
        status = st.status.name,
        subPhase = st.subPhase.name,
        difficulty = st.difficulty,
        stability = st.stability,
        recoveryTargetS = st.recoveryTargetS,
        firstRecitedAtMs = st.firstRecitedAtMs ?: firstRecitedAtMs,
        lastReviewedAtMs = st.lastReviewedAtMs,
        nextDueAtMs = st.nextDueAtMs,
        graduatedAtMs = st.graduatedAtMs ?: graduatedAtMs,
        learningReadDays = st.learningReadDays,
        learningReadCount = st.learningReadCount,
        learningPeekCount = st.learningPeekCount,
        lastReadAtMs = st.lastReadAtMs ?: lastReadAtMs,
        lapseStreak = st.lapseStreak,
        totalLapses = st.totalLapses,
        isLeech = st.isLeech,
        version = version + 1,
        updatedAtMs = nowMs
    )
}

@Immutable
@Entity(tableName = "review_logs")
data class ReviewLogEntity(
    @PrimaryKey val id: String,
    val clientEventId: String,
    val poemId: String,
    val rating: String,
    val reviewedAtMs: Long,
    val assistMode: String? = null,
    val peekCount: Int = 0,
    val effectiveRating: String? = null,
    val cfgSnapshotJson: String? = null,
    val starsAwarded: Int = 0,
    val weakLineIndices: List<Int> = emptyList(),
    val beforeSnapshotJson: String,
    val afterSnapshotJson: String,
    val revertedAtMs: Long? = null,
    val synced: Boolean = false
)

@Immutable
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val childNickname: String = "乐乐",
    val totalStars: Int = 0,
    val streakDays: Int = 0,
    val lastActiveYmd: String? = null,
    val dailyReviewCap: Int = 6,
    val dayCutoffHour: Int = 4,
    val targetRetention: Double = 0.93,
    val maxIntervalDays: Int = 180,
    val showPinyinByDefault: Boolean = true,
    val parentLockEnabled: Boolean = false,
    @Deprecated("已取消家长空间口算门禁，仅保留存量表结构兼容")
    val parentGateEnabled: Boolean = false,
    val ttsSpeed: Float = 0.85f,
    val serverBaseUrl: String = BuildConfig.DEFAULT_SERVER_BASE_URL,
    val lastSyncAtMs: Long? = null,

    // v5 新增：家长算法与显示设置双向同步追踪
    val settingsDirty: Boolean = false,
    val settingsUpdatedAtMs: Long = 0L,
    val settingsBaseRevision: Int = 0,

    // v5 新增：孩子昵称双向同步追踪
    val profileDirty: Boolean = false,
    val profileUpdatedAtMs: Long = 0L,
    val profileBaseRevision: Int = 0,

    // v5 新增：孩子本地头像与云端同步追踪
    val avatarLocalPath: String? = null,
    val avatarSha256: String? = null,
    val avatarDirty: Boolean = false,
    val avatarUpdatedAtMs: Long = 0L,
    val avatarBaseRevision: Int = 0,

    // v6 新增：古诗绘本清单 ETag（纯本机同步游标）
    val illustrationManifestEtag: String? = null
)

@Keep
@Immutable
@Entity(
    tableName = "poem_illustrations",
    primaryKeys = ["presetCode", "sceneIndex"],
    indices = [Index(value = ["presetCode"])]
)
data class PoemIllustrationEntity(
    val presetCode: String,
    val sceneIndex: Int,
    val lineIndex: Int,
    val captionText: String,
    val sha256: String,
    val mimeType: String,
    val sizeBytes: Int,
    val width: Int,
    val height: Int,
    val manifestVersion: Int,
    val localPath: String? = null
)

class PoetryTypeConverters {
    @TypeConverter
    fun fromStringList(value: List<String>): String = gson.toJson(value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        gson.fromJson(value, STRING_LIST_TYPE) ?: emptyList()

    @TypeConverter
    fun fromNestedStringList(value: List<List<String>>): String = gson.toJson(value)

    @TypeConverter
    fun toNestedStringList(value: String): List<List<String>> =
        gson.fromJson(value, NESTED_STRING_LIST_TYPE) ?: emptyList()

    @TypeConverter
    fun fromIntList(value: List<Int>): String = gson.toJson(value)

    @TypeConverter
    fun toIntList(value: String): List<Int> =
        gson.fromJson(value, INT_LIST_TYPE) ?: emptyList()

    companion object {
        private val gson = Gson()
        private val STRING_LIST_TYPE = object : TypeToken<List<String>>() {}.type
        private val NESTED_STRING_LIST_TYPE = object : TypeToken<List<List<String>>>() {}.type
        private val INT_LIST_TYPE = object : TypeToken<List<Int>>() {}.type
    }
}
