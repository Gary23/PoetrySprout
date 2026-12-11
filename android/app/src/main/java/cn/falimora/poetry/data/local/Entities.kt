package cn.falimora.poetry.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ScheduleState
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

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
    val stage: Int = 0,
    val easeFactor: Double = 2.0,
    val startedAtMs: Long = System.currentTimeMillis(),
    val firstRecitedAtMs: Long? = null,
    val lastReviewedAtMs: Long? = null,
    val nextDueAtMs: Long? = null,
    val masteredCheckCount: Int = 0,

    val relearnSteps: List<Int> = emptyList(),
    val relearnStepIndex: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val relearnFuzzyStreak: Int = 0,
    val resumeStage: Int? = null,
    val lapseStreak: Int = 0,
    val totalLapses: Int = 0,
    val isLeech: Boolean = false,

    val version: Int = 1,
    val deletedAtMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toScheduleState(): ScheduleState = ScheduleState(
        status = runCatching { PoemStatus.valueOf(status) }.getOrDefault(PoemStatus.LEARNING),
        stage = stage,
        easeFactor = easeFactor,
        firstRecitedAtMs = firstRecitedAtMs,
        lastReviewedAtMs = lastReviewedAtMs,
        nextDueAtMs = nextDueAtMs,
        relearnSteps = relearnSteps,
        relearnStepIndex = relearnStepIndex,
        relearnFuzzyStreak = relearnFuzzyStreak,
        resumeStage = resumeStage,
        masteredCheckCount = masteredCheckCount,
        lapseStreak = lapseStreak,
        totalLapses = totalLapses,
        isLeech = isLeech
    )

    fun withScheduleState(st: ScheduleState, nowMs: Long = System.currentTimeMillis()): PoemEntity = copy(
        status = st.status.name,
        stage = st.stage,
        easeFactor = st.easeFactor,
        firstRecitedAtMs = st.firstRecitedAtMs ?: firstRecitedAtMs,
        lastReviewedAtMs = st.lastReviewedAtMs,
        nextDueAtMs = st.nextDueAtMs,
        masteredCheckCount = st.masteredCheckCount,
        relearnSteps = st.relearnSteps,
        relearnStepIndex = st.relearnStepIndex,
        relearnFuzzyStreak = st.relearnFuzzyStreak,
        resumeStage = st.resumeStage,
        lapseStreak = st.lapseStreak,
        totalLapses = st.totalLapses,
        isLeech = st.isLeech,
        version = version + 1,
        updatedAtMs = nowMs
    )
}

@Entity(tableName = "review_logs")
data class ReviewLogEntity(
    @PrimaryKey val id: String,
    val clientEventId: String,
    val poemId: String,
    val rating: String,
    val reviewedAtMs: Long,
    val assistMode: String? = null,
    val weakLineIndices: List<Int> = emptyList(),
    val beforeSnapshotJson: String,
    val afterSnapshotJson: String,
    val revertedAtMs: Long? = null,
    val synced: Boolean = false
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val childNickname: String = "乐乐",
    val totalStars: Int = 0,
    val streakDays: Int = 0,
    val lastActiveYmd: String? = null,
    val dailyReviewCap: Int = 6,
    val dayCutoffHour: Int = 4,
    val spotCheckFirstDays: Int = 120,
    val spotCheckLaterDays: Int = 180,
    val showPinyinByDefault: Boolean = true,
    val parentLockEnabled: Boolean = false,
    val ttsSpeed: Float = 0.85f,
    val serverBaseUrl: String = "https://poetry.falimora.cn",
    val lastSyncAtMs: Long? = null
)

class PoetryTypeConverters {
    private val gson = Gson()

    @TypeConverter
    fun fromStringList(value: List<String>): String = gson.toJson(value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        gson.fromJson(value, object : TypeToken<List<String>>() {}.type) ?: emptyList()

    @TypeConverter
    fun fromNestedStringList(value: List<List<String>>): String = gson.toJson(value)

    @TypeConverter
    fun toNestedStringList(value: String): List<List<String>> =
        gson.fromJson(value, object : TypeToken<List<List<String>>>() {}.type) ?: emptyList()

    @TypeConverter
    fun fromIntList(value: List<Int>): String = gson.toJson(value)

    @TypeConverter
    fun toIntList(value: String): List<Int> =
        gson.fromJson(value, object : TypeToken<List<Int>>() {}.type) ?: emptyList()
}
