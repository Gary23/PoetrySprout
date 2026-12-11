package cn.falimora.poetry.core.algorithm

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PoemStatus {
    LEARNING,
    REVIEWING,
    RELEARNING,
    MASTERED,
    PAUSED
}

enum class ReviewRating {
    FIRST_RECITED,
    PERFECT,
    GOOD,
    FUZZY,
    FORGOT
}

data class AlgoConfig(
    val dayCutoffHour: Int = 4,
    val spotCheckFirstDays: Int = 120,
    val spotCheckLaterDays: Int = 180
)

data class ScheduleState(
    val status: PoemStatus = PoemStatus.LEARNING,
    val stage: Int = 0, // 0=初学, 1..8=标准轮次, 9=已毕业
    val easeFactor: Double = 2.0,
    val firstRecitedAtMs: Long? = null,
    val lastReviewedAtMs: Long? = null,
    val nextDueAtMs: Long? = null,
    val relearnSteps: List<Int> = emptyList(), // 纯自然天正整数队列
    val relearnStepIndex: Int = 0,
    val relearnFuzzyStreak: Int = 0,
    val resumeStage: Int? = null,
    val masteredCheckCount: Int = 0,
    val lapseStreak: Int = 0,
    val totalLapses: Int = 0,
    val isLeech: Boolean = false
)

data class ForecastDay(
    val offset: Int,
    val date: LocalDate,
    val count: Int
)

/**
 * 诗芽 PoetrySprout · 艾宾浩斯纯自然日 8 阶段 + 任意节点遗忘恢复引擎
 * 与阿里云 Fastify 后端 src/domain/ebbinghaus.js 100% 同构
 */
object EbbinghausScheduler {

    private val baseGapMap = mapOf(
        1 to 1,  // 次日巩固（连背第2天）
        2 to 1,  // 二日连固（连背第3天）
        3 to 2,  // 短期强化
        4 to 4,  // 一周检验
        5 to 7,  // 半月检验
        6 to 15, // 月度检验
        7 to 30, // 双月检验
        8 to 45  // 百日毕业考（累计 105 天）
    )

    private val stageNameMap = mapOf(
        1 to "次日巩固（连背第2天）",
        2 to "二日连固（连背第3天）",
        3 to "短期强化",
        4 to "一周检验",
        5 to "半月检验",
        6 to "月度检验",
        7 to "双月检验",
        8 to "百日毕业考"
    )

    fun getStageName(stage: Int): String = when {
        stage <= 0 -> "初学中"
        stage >= 9 -> "已毕业"
        else -> stageNameMap[stage] ?: "第${stage}轮"
    }

    fun toLogicalDate(epochMs: Long, cutoffHour: Int = 4, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val dt = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDateTime()
        return if (dt.hour < cutoffHour) dt.toLocalDate().minusDays(1) else dt.toLocalDate()
    }

    /**
     * 自然日到期时间统一对齐至目标日早晨 07:00
     */
    fun addNaturalDays(
        anchorMs: Long,
        days: Int,
        cutoffHour: Int = 4,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val targetDate = toLogicalDate(anchorMs, cutoffHour, zone).plusDays(days.toLong())
        val targetDateTime = LocalDateTime.of(targetDate.year, targetDate.month, targetDate.dayOfMonth, 7, 0, 0)
        return targetDateTime.atZone(zone).toInstant().toEpochMilli()
    }

    fun diffNaturalDays(
        fromMs: Long,
        toMs: Long,
        cutoffHour: Int = 4,
        zone: ZoneId = ZoneId.systemDefault()
    ): Int {
        val a = toLogicalDate(fromMs, cutoffHour, zone)
        val b = toLogicalDate(toMs, cutoffHour, zone)
        return ChronoUnit.DAYS.between(a, b).toInt()
    }

    fun clampEf(ef: Double): Double {
        val rounded = (ef * 100.0).roundToInt() / 100.0
        return min(2.5, max(1.3, rounded))
    }

    fun calcStageGapDays(stage: Int, ef: Double = 2.0): Int {
        val base = baseGapMap[stage] ?: 1
        if (stage <= 4) return base
        val factor = min(1.25, max(0.65, ef / 2.0))
        return max(1, (base * factor).roundToInt())
    }

    fun nextSpotCheckDays(masteredCheckCount: Int, cfg: AlgoConfig = AlgoConfig()): Int {
        return if (masteredCheckCount == 0) cfg.spotCheckFirstDays else cfg.spotCheckLaterDays
    }

    /**
     * 首次独立完整背诵通关 → 正式进入 Stage 1（次日巩固 +1 天）
     */
    fun onFirstRecited(
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ScheduleState {
        return ScheduleState(
            status = PoemStatus.REVIEWING,
            stage = 1,
            easeFactor = 2.0,
            firstRecitedAtMs = nowMs,
            lastReviewedAtMs = nowMs,
            nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
            relearnSteps = emptyList(),
            relearnStepIndex = 0,
            relearnFuzzyStreak = 0,
            resumeStage = null,
            masteredCheckCount = 0,
            lapseStreak = 0,
            totalLapses = 0,
            isLeech = false
        )
    }

    /**
     * 任意节点复习打卡核心引擎
     */
    fun applyReview(
        prev: ScheduleState,
        rating: ReviewRating,
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ScheduleState {
        require(rating != ReviewRating.FIRST_RECITED) { "首次通关请调用 onFirstRecited" }
        require(prev.status != PoemStatus.LEARNING) { "初学中不可直接复习打卡" }

        // 1. 毕业荣誉抽查分支（MASTERED）
        if (prev.status == PoemStatus.MASTERED) {
            if (rating == ReviewRating.PERFECT || rating == ReviewRating.GOOD) {
                val nextCount = prev.masteredCheckCount + 1
                val nextEf = if (rating == ReviewRating.PERFECT) clampEf(prev.easeFactor + 0.05) else prev.easeFactor
                return prev.copy(
                    easeFactor = nextEf,
                    lastReviewedAtMs = nowMs,
                    masteredCheckCount = nextCount,
                    relearnFuzzyStreak = 0,
                    lapseStreak = 0,
                    nextDueAtMs = addNaturalDays(nowMs, nextSpotCheckDays(nextCount, cfg), cfg.dayCutoffHour, zone)
                )
            }
            val steps = if (rating == ReviewRating.FUZZY) listOf(1, 7) else listOf(1, 3, 7, 15)
            val efPenalty = if (rating == ReviewRating.FUZZY) 0.15 else 0.25
            val totalLapses = prev.totalLapses + 1
            return prev.copy(
                status = PoemStatus.RELEARNING,
                resumeStage = 9,
                relearnSteps = steps,
                relearnStepIndex = 0,
                relearnFuzzyStreak = 0,
                easeFactor = clampEf(prev.easeFactor - efPenalty),
                lastReviewedAtMs = nowMs,
                lapseStreak = prev.lapseStreak + 1,
                totalLapses = totalLapses,
                isLeech = prev.isLeech || totalLapses >= 4,
                nextDueAtMs = addNaturalDays(nowMs, steps.first(), cfg.dayCutoffHour, zone)
            )
        }

        // 2. 抢救加固中分支（RELEARNING）
        if (prev.status == PoemStatus.RELEARNING) {
            if (rating == ReviewRating.PERFECT || rating == ReviewRating.GOOD) {
                val nextIdx = prev.relearnStepIndex + 1
                if (nextIdx < prev.relearnSteps.size) {
                    return prev.copy(
                        relearnStepIndex = nextIdx,
                        relearnFuzzyStreak = 0,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, prev.relearnSteps[nextIdx], cfg.dayCutoffHour, zone)
                    )
                }
                val targetStage = prev.resumeStage ?: 5
                return if (targetStage >= 9) {
                    prev.copy(
                        status = PoemStatus.MASTERED,
                        stage = 9,
                        relearnSteps = emptyList(),
                        relearnStepIndex = 0,
                        relearnFuzzyStreak = 0,
                        resumeStage = null,
                        lapseStreak = 0,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(
                            nowMs,
                            nextSpotCheckDays(prev.masteredCheckCount, cfg),
                            cfg.dayCutoffHour,
                            zone
                        )
                    )
                } else {
                    prev.copy(
                        status = PoemStatus.REVIEWING,
                        stage = targetStage,
                        relearnSteps = emptyList(),
                        relearnStepIndex = 0,
                        relearnFuzzyStreak = 0,
                        resumeStage = null,
                        lapseStreak = 0,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(
                            nowMs,
                            calcStageGapDays(targetStage, prev.easeFactor),
                            cfg.dayCutoffHour,
                            zone
                        )
                    )
                }
            }

            if (rating == ReviewRating.FUZZY && prev.relearnFuzzyStreak == 0) {
                val totalLapses = prev.totalLapses + 1
                return prev.copy(
                    easeFactor = clampEf(prev.easeFactor - 0.10),
                    relearnFuzzyStreak = 1,
                    totalLapses = totalLapses,
                    isLeech = prev.isLeech || totalLapses >= 4,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
                )
            }

            // 抢救中再次 FORGOT，或连续两次 FUZZY 视同 FORGOT
            val newResume = if (prev.resumeStage == 9) 6 else max(4, (prev.resumeStage ?: 5) - 1)
            val newStreak = prev.lapseStreak + 1
            val newTotal = prev.totalLapses + 1
            return prev.copy(
                relearnStepIndex = 0,
                relearnFuzzyStreak = 0,
                resumeStage = newResume,
                easeFactor = clampEf(prev.easeFactor - 0.20),
                lapseStreak = newStreak,
                totalLapses = newTotal,
                isLeech = prev.isLeech || newStreak >= 2 || newTotal >= 4,
                lastReviewedAtMs = nowMs,
                nextDueAtMs = addNaturalDays(nowMs, prev.relearnSteps.firstOrNull() ?: 1, cfg.dayCutoffHour, zone)
            )
        }

        // 3. 标准复习中分支（REVIEWING, stage 1..8）
        if (rating == ReviewRating.PERFECT || rating == ReviewRating.GOOD) {
            val nextEf = if (rating == ReviewRating.PERFECT) clampEf(prev.easeFactor + 0.05) else prev.easeFactor
            return if (prev.stage >= 8) {
                prev.copy(
                    status = PoemStatus.MASTERED,
                    stage = 9,
                    easeFactor = nextEf,
                    masteredCheckCount = 0,
                    relearnFuzzyStreak = 0,
                    lapseStreak = 0,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, cfg.spotCheckFirstDays, cfg.dayCutoffHour, zone)
                )
            } else {
                val nextStage = prev.stage + 1
                prev.copy(
                    stage = nextStage,
                    easeFactor = nextEf,
                    relearnFuzzyStreak = 0,
                    lapseStreak = 0,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, calcStageGapDays(nextStage, nextEf), cfg.dayCutoffHour, zone)
                )
            }
        }

        if (rating == ReviewRating.FUZZY) {
            val nextEf = clampEf(prev.easeFactor - 0.15)
            val totalLapses = prev.totalLapses + 1
            val leech = prev.isLeech || totalLapses >= 4
            return when {
                prev.stage <= 2 -> prev.copy(
                    easeFactor = nextEf,
                    relearnFuzzyStreak = 0,
                    totalLapses = totalLapses,
                    isLeech = leech,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
                )
                prev.stage == 3 -> prev.copy(
                    stage = 2,
                    easeFactor = nextEf,
                    relearnFuzzyStreak = 0,
                    totalLapses = totalLapses,
                    isLeech = leech,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
                )
                prev.stage <= 5 -> prev.copy(
                    status = PoemStatus.RELEARNING,
                    relearnSteps = listOf(1),
                    relearnStepIndex = 0,
                    relearnFuzzyStreak = 0,
                    resumeStage = 4,
                    easeFactor = nextEf,
                    totalLapses = totalLapses,
                    isLeech = leech,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
                )
                else -> prev.copy(
                    status = PoemStatus.RELEARNING,
                    relearnSteps = listOf(1, 3),
                    relearnStepIndex = 0,
                    relearnFuzzyStreak = 0,
                    resumeStage = prev.stage - 2,
                    easeFactor = nextEf,
                    totalLapses = totalLapses,
                    isLeech = leech,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
                )
            }
        }

        // FORGOT（重度遗忘）
        val nextEf = clampEf(prev.easeFactor - 0.25)
        val newStreak = prev.lapseStreak + 1
        val totalLapses = prev.totalLapses + 1
        val leech = prev.isLeech || newStreak >= 2 || totalLapses >= 4

        if (prev.stage <= 3) {
            return prev.copy(
                stage = 1,
                easeFactor = nextEf,
                relearnFuzzyStreak = 0,
                lapseStreak = newStreak,
                totalLapses = totalLapses,
                isLeech = leech,
                lastReviewedAtMs = nowMs,
                nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone)
            )
        }

        val steps = if (prev.stage <= 5) listOf(1, 3) else listOf(1, 3, 7)
        val resume = when {
            prev.stage <= 4 -> 4
            prev.stage == 5 -> 5
            else -> 6
        }
        return prev.copy(
            status = PoemStatus.RELEARNING,
            relearnSteps = steps,
            relearnStepIndex = 0,
            relearnFuzzyStreak = 0,
            resumeStage = resume,
            easeFactor = nextEf,
            lapseStreak = newStreak,
            totalLapses = totalLapses,
            isLeech = leech,
            lastReviewedAtMs = nowMs,
            nextDueAtMs = addNaturalDays(nowMs, steps.first(), cfg.dayCutoffHour, zone)
        )
    }

    fun estimateRetentionPercent(
        state: ScheduleState,
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Int {
        val lastMs = state.lastReviewedAtMs ?: return 0
        if (state.status == PoemStatus.LEARNING || state.status == PoemStatus.PAUSED) return 0
        val elapsed = max(0, diffNaturalDays(lastMs, nowMs, cfg.dayCutoffHour, zone))
        val scheduledGap = when (state.status) {
            PoemStatus.RELEARNING -> state.relearnSteps.getOrElse(state.relearnStepIndex) { 1 }
            PoemStatus.MASTERED -> nextSpotCheckDays(state.masteredCheckCount, cfg)
            else -> calcStageGapDays(state.stage, state.easeFactor)
        }
        val stabilityS = max(1.0, scheduledGap / -ln(0.8))
        val retention = exp(-elapsed / stabilityS)
        return max(5, min(100, (retention * 100.0).roundToInt()))
    }

    private fun isScheduledStatus(status: PoemStatus): Boolean =
        status == PoemStatus.REVIEWING || status == PoemStatus.RELEARNING || status == PoemStatus.MASTERED

    fun remainingReviewQuota(dailyReviewCap: Int, todayReviewCount: Int): Int {
        return max(0, dailyReviewCap - max(0, todayReviewCount))
    }

    fun isDueToday(
        state: ScheduleState,
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val dueMs = state.nextDueAtMs ?: return false
        if (!isScheduledStatus(state.status)) return false
        return diffNaturalDays(dueMs, nowMs, cfg.dayCutoffHour, zone) >= 0
    }

    fun computePriorityScore(
        state: ScheduleState,
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Double {
        if (state.nextDueAtMs == null || !isScheduledStatus(state.status)) {
            return -1.0
        }
        val scheduledGap = when (state.status) {
            PoemStatus.RELEARNING -> state.relearnSteps.getOrElse(state.relearnStepIndex) { 1 }
            PoemStatus.MASTERED -> nextSpotCheckDays(state.masteredCheckCount, cfg)
            else -> calcStageGapDays(state.stage, state.easeFactor)
        }
        val elapsed = state.lastReviewedAtMs?.let {
            max(0, diffNaturalDays(it, nowMs, cfg.dayCutoffHour, zone))
        } ?: scheduledGap

        val rescueBonus = if (state.status == PoemStatus.RELEARNING) 100.0 else 0.0
        val overdueRatio = min(3.0, elapsed.toDouble() / max(1, scheduledGap).toDouble())
        val earlyBonus = if (state.status != PoemStatus.MASTERED && state.stage <= 3) 25.0 else 0.0
        val efBonus = (2.5 - state.easeFactor) * 20.0
        return ((rescueBonus + overdueRatio * 50.0 + earlyBonus + efBonus) * 100.0).roundToInt() / 100.0
    }

    fun buildForecast(
        states: List<ScheduleState>,
        days: Int = 7,
        nowMs: Long,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<ForecastDay> {
        val today = toLogicalDate(nowMs, cfg.dayCutoffHour, zone)
        val counts = IntArray(days)
        for (st in states) {
            val dueMs = st.nextDueAtMs ?: continue
            if (!isScheduledStatus(st.status)) continue
            val diff = diffNaturalDays(nowMs, dueMs, cfg.dayCutoffHour, zone)
            if (diff <= 0) counts[0]++ else if (diff < days) counts[diff]++
        }
        return (0 until days).map { offset ->
            ForecastDay(offset = offset, date = today.plusDays(offset.toLong()), count = counts[offset])
        }
    }
}
