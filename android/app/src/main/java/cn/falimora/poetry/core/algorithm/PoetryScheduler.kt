package cn.falimora.poetry.core.algorithm

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class PoemStatus {
    LEARNING,
    ACTIVE,
    PAUSED
}

enum class ActiveSubPhase {
    NONE,
    EARLY_1,
    EARLY_2,
    NORMAL,
    RECOVER
}

enum class ReviewRating {
    READ_PRACTICE,
    FIRST_RECITED,
    PERFECT,
    GOOD,
    FUZZY,
    FORGOT
}

enum class AssistMode {
    FULL,
    FIRST_CHAR,
    CLOZE,
    BLIND
}

@Keep
data class AlgoConfig(
    val dayCutoffHour: Int = 4,
    val targetRetention: Double = 0.93, // 稳固模式（默认）；轻松模式为 0.90
    val maxIntervalDays: Int = 180
)

data class PoemMeta(
    val contentLines: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val presetCode: String? = null
)

data class ScheduleState(
    val status: PoemStatus = PoemStatus.LEARNING,
    val subPhase: ActiveSubPhase = ActiveSubPhase.NONE,
    val difficulty: Double = 5.0,
    val stability: Double = 0.0,
    val recoveryTargetS: Double? = null,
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
    val isLeech: Boolean = false
)

data class ReviewResult(
    val nextState: ScheduleState,
    val effectiveRating: ReviewRating,
    val retrievability: Double,
    val nextGapDays: Int
)

data class ReplayEvent(
    val id: String,
    val rating: ReviewRating,
    val reviewedAtMs: Long,
    val assistMode: AssistMode = AssistMode.BLIND,
    val peekCount: Int = 0,
    val cfgSnapshot: AlgoConfig? = null
)

data class ReplayedLogPatch(
    val eventId: String,
    val beforeSnapshot: ScheduleState,
    val afterSnapshot: ScheduleState,
    val effectiveRating: ReviewRating,
    val retrievability: Double? = null
)

data class ReplayResult(
    val finalState: ScheduleState,
    val updatedLogs: List<ReplayedLogPatch>
)

@Immutable
data class GrowthTier(
    val tier: Int,
    val code: String,
    val label: String,
    val icon: String
)

@Immutable
data class ForecastDay(
    val offset: Int,
    val date: LocalDate,
    val count: Int
)

object FsrsParams {
    const val F = 19.0 / 81.0
    const val C = -0.5
    const val W8 = 0.92
    const val W9 = 0.22
    const val W10 = 1.05
    const val EASY_MULT = 1.30
    const val W11 = 2.10
    const val W12 = 0.25
    const val W13 = 0.42
    const val W14 = 0.65
    const val GRADUATION_S = 90.0
    const val LEECH_CLEAR_S = 30.0
    const val MAX_STABILITY = 365.0
}

/**
 * 诗芽 PoetrySprout · 儿童定制版 FSRS（DSR）记忆调度引擎
 * 与后端 server/api/src/domain/scheduler.js 100% 数值同构
 */
object PoetryScheduler {

    private val PUNCT_REGEX = Regex("[\\s\\p{P}\\p{S}]")
    private val gson = Gson()

    fun clamp(value: Double, minVal: Double, maxVal: Double): Double =
        min(maxVal, max(minVal, value))

    fun round2(value: Double): Double =
        (value * 100.0).roundToLong() / 100.0

    fun round3(value: Double): Double =
        (value * 1000.0).roundToLong() / 1000.0

    fun toLogicalDate(
        epochMs: Long,
        cutoffHour: Int = 4,
        zone: ZoneId = ZoneId.systemDefault()
    ): LocalDate {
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

    /**
     * 幂律遗忘曲线 R(t, S) = (1 + F * t / S)^C
     */
    fun computeRetrievability(elapsedDays: Int, stability: Double): Double {
        if (stability <= 0.0) return 0.0
        val t = max(0, elapsedDays).toDouble()
        return (1.0 + FsrsParams.F * (t / stability)).pow(FsrsParams.C)
    }

    /**
     * 稳定性 S 到计划间隔 I（纯自然日）的换算
     */
    fun calcIntervalDays(stability: Double, cfg: AlgoConfig = AlgoConfig()): Int {
        val r = clamp(cfg.targetRetention, 0.80, 0.97)
        val maxDays = max(30, cfg.maxIntervalDays).toDouble()
        val raw = stability * (1.0 / FsrsParams.F) * (r.pow(1.0 / FsrsParams.C) - 1.0)
        return clamp(raw, 1.0, maxDays).roundToInt()
    }

    /**
     * 初始难度 D0 自动计算
     */
    fun computeInitialDifficulty(
        contentLines: List<String>,
        tags: List<String> = emptyList(),
        presetCode: String? = null,
        learningReadDays: Int = 0,
        learningPeekCount: Int = 0
    ): Double {
        val charCount = contentLines.joinToString("").replace(PUNCT_REGEX, "").length
        val baseD = when {
            charCount <= 22 -> 3.5
            charCount <= 32 -> 4.8
            charCount <= 48 -> 6.0
            else -> 7.2
        }
        val isExtension = tags.contains("拓展80首") || (presetCode != null && presetCode >= "DBJ-076")
        val extensionBias = if (isExtension) 0.4 else 0.0

        var learningBias = 0.0
        if (learningReadDays <= 1 && learningPeekCount == 0) {
            learningBias = -0.4
        } else {
            if (learningReadDays >= 4) {
                learningBias += min(1.0, (learningReadDays - 3) * 0.3)
            }
            if (learningPeekCount >= 4) {
                learningBias += min(0.8, (learningPeekCount - 3) * 0.15)
            }
        }
        return clamp(round2(baseD + extensionBias + learningBias), 1.0, 9.5)
    }

    /**
     * 辅助模式与偷看字格门控规则
     */
    fun resolveEffectiveRating(
        rawRating: ReviewRating,
        assistMode: AssistMode = AssistMode.BLIND,
        peekCount: Int = 0
    ): ReviewRating {
        if (rawRating == ReviewRating.FORGOT) return ReviewRating.FORGOT
        if (assistMode != AssistMode.BLIND) return ReviewRating.FUZZY
        if (peekCount >= 1) return ReviewRating.FUZZY
        return rawRating
    }

    /**
     * 初学跟读打卡
     */
    fun onReadPractice(
        prev: ScheduleState,
        nowMs: Long = System.currentTimeMillis(),
        peekCount: Int = 0,
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ScheduleState {
        require(prev.status == PoemStatus.LEARNING) { "仅初学中的古诗可记录跟读打卡" }
        val isNewDay = prev.lastReadAtMs == null ||
            diffNaturalDays(prev.lastReadAtMs, nowMs, cfg.dayCutoffHour, zone) > 0
        return prev.copy(
            learningReadDays = prev.learningReadDays + if (isNewDay) 1 else 0,
            learningReadCount = prev.learningReadCount + 1,
            learningPeekCount = prev.learningPeekCount + max(0, peekCount),
            lastReadAtMs = nowMs
        )
    }

    /**
     * 首次独立完整背诵通关 -> 正式进入 EARLY_1（S=1.0, +1天）
     */
    fun onFirstRecited(
        prev: ScheduleState,
        meta: PoemMeta = PoemMeta(),
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ScheduleState {
        require(prev.status == PoemStatus.LEARNING) { "仅初学中的古诗可记录首次独立背诵通关" }
        val d0 = computeInitialDifficulty(
            meta.contentLines,
            meta.tags,
            meta.presetCode,
            prev.learningReadDays,
            prev.learningPeekCount
        )
        return prev.copy(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.EARLY_1,
            difficulty = d0,
            stability = 1.0,
            recoveryTargetS = null,
            firstRecitedAtMs = nowMs,
            lastReviewedAtMs = nowMs,
            nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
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
        rawRating: ReviewRating,
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        assistMode: AssistMode = AssistMode.BLIND,
        peekCount: Int = 0,
        zone: ZoneId = ZoneId.systemDefault()
    ): ReviewResult {
        require(prev.status == PoemStatus.ACTIVE) { "仅 ACTIVE 状态古诗可提交正式复习评价" }

        val eff = resolveEffectiveRating(rawRating, assistMode, peekCount)
        val elapsed = if (prev.lastReviewedAtMs != null) {
            max(0, diffNaturalDays(prev.lastReviewedAtMs, nowMs, cfg.dayCutoffHour, zone))
        } else {
            1
        }
        val r = computeRetrievability(elapsed, prev.stability)

        // 同日重复正反馈保护
        if (elapsed == 0 && (eff == ReviewRating.GOOD || eff == ReviewRating.PERFECT)) {
            val keepGap = if (prev.nextDueAtMs != null) {
                max(1, diffNaturalDays(nowMs, prev.nextDueAtMs, cfg.dayCutoffHour, zone))
            } else {
                calcIntervalDays(prev.stability, cfg)
            }
            return ReviewResult(
                nextState = prev.copy(lastReviewedAtMs = nowMs),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = keepGap
            )
        }

        val deltaD = when (eff) {
            ReviewRating.FORGOT -> 1.30
            ReviewRating.FUZZY -> 0.55
            ReviewRating.GOOD -> -0.15
            ReviewRating.PERFECT -> -0.50
            else -> 0.0
        }
        val dNext = round2(clamp(prev.difficulty + deltaD, 1.0, 10.0))

        // 1. 重度遗忘分支（先判 RECOVER，再判 EARLY / 低 S）
        if (eff == ReviewRating.FORGOT) {
            val lapseStreak = prev.lapseStreak + 1
            val totalLapses = prev.totalLapses + 1
            val isLeech = prev.isLeech || lapseStreak >= 2 || totalLapses >= 4

            if (prev.subPhase == ActiveSubPhase.RECOVER) {
                val halved = round2(max(1.0, (prev.recoveryTargetS ?: 2.0) * 0.5))
                val backToEarly = halved <= 1.5
                return ReviewResult(
                    nextState = prev.copy(
                        subPhase = if (backToEarly) ActiveSubPhase.EARLY_1 else ActiveSubPhase.RECOVER,
                        difficulty = dNext,
                        stability = 1.0,
                        recoveryTargetS = if (backToEarly) null else halved,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                        lapseStreak = lapseStreak,
                        totalLapses = totalLapses,
                        isLeech = isLeech
                    ),
                    effectiveRating = eff,
                    retrievability = round3(r),
                    nextGapDays = 1
                )
            }

            if (prev.subPhase == ActiveSubPhase.EARLY_1 ||
                prev.subPhase == ActiveSubPhase.EARLY_2 ||
                prev.stability < 4.0
            ) {
                return ReviewResult(
                    nextState = prev.copy(
                        subPhase = ActiveSubPhase.EARLY_1,
                        difficulty = dNext,
                        stability = 1.0,
                        recoveryTargetS = null,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                        lapseStreak = lapseStreak,
                        totalLapses = totalLapses,
                        isLeech = isLeech
                    ),
                    effectiveRating = eff,
                    retrievability = round3(r),
                    nextGapDays = 1
                )
            }

            val sForget = round2(
                clamp(
                    FsrsParams.W11 *
                        dNext.pow(-FsrsParams.W12) *
                        ((prev.stability + 1.0).pow(FsrsParams.W13) - 1.0) *
                        exp(FsrsParams.W14 * (1.0 - r)),
                    2.0,
                    max(2.0, prev.stability * 0.45)
                )
            )
            return ReviewResult(
                nextState = prev.copy(
                    subPhase = ActiveSubPhase.RECOVER,
                    difficulty = dNext,
                    stability = 1.0,
                    recoveryTargetS = sForget,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                    lapseStreak = lapseStreak,
                    totalLapses = totalLapses,
                    isLeech = isLeech
                ),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = 1
            )
        }

        // 2. 早期跨睡眠巩固（EARLY_1 / EARLY_2）
        if (prev.subPhase == ActiveSubPhase.EARLY_1) {
            if (eff == ReviewRating.FUZZY) {
                val totalLapses = prev.totalLapses + 1
                return ReviewResult(
                    nextState = prev.copy(
                        difficulty = dNext,
                        stability = 1.0,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                        totalLapses = totalLapses,
                        isLeech = prev.isLeech || totalLapses >= 4
                    ),
                    effectiveRating = eff,
                    retrievability = round3(r),
                    nextGapDays = 1
                )
            }
            val gap = if (eff == ReviewRating.PERFECT) 2 else 1
            val sNext = if (eff == ReviewRating.PERFECT) 2.0 else 1.5
            return ReviewResult(
                nextState = prev.copy(
                    subPhase = ActiveSubPhase.EARLY_2,
                    difficulty = dNext,
                    stability = sNext,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, gap, cfg.dayCutoffHour, zone),
                    lapseStreak = 0
                ),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = gap
            )
        }

        if (prev.subPhase == ActiveSubPhase.EARLY_2) {
            if (eff == ReviewRating.FUZZY) {
                val totalLapses = prev.totalLapses + 1
                return ReviewResult(
                    nextState = prev.copy(
                        difficulty = dNext,
                        stability = 1.5,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                        totalLapses = totalLapses,
                        isLeech = prev.isLeech || totalLapses >= 4
                    ),
                    effectiveRating = eff,
                    retrievability = round3(r),
                    nextGapDays = 1
                )
            }
            val sNext = if (eff == ReviewRating.PERFECT) 4.0 else 3.0
            val gap = calcIntervalDays(sNext, cfg)
            return ReviewResult(
                nextState = prev.copy(
                    subPhase = ActiveSubPhase.NORMAL,
                    difficulty = dNext,
                    stability = sNext,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, gap, cfg.dayCutoffHour, zone),
                    lapseStreak = 0
                ),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = gap
            )
        }

        // 3. 次日唤醒确认（RECOVER）
        if (prev.subPhase == ActiveSubPhase.RECOVER) {
            if (eff == ReviewRating.FUZZY) {
                val totalLapses = prev.totalLapses + 1
                val tightened = round2(max(1.5, (prev.recoveryTargetS ?: 2.0) * 0.75))
                return ReviewResult(
                    nextState = prev.copy(
                        difficulty = dNext,
                        stability = 1.0,
                        recoveryTargetS = tightened,
                        lastReviewedAtMs = nowMs,
                        nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                        totalLapses = totalLapses,
                        isLeech = prev.isLeech || totalLapses >= 4
                    ),
                    effectiveRating = eff,
                    retrievability = round3(r),
                    nextGapDays = 1
                )
            }
            val sNext = round2(max(2.0, prev.recoveryTargetS ?: 3.0))
            val gap = calcIntervalDays(sNext, cfg)
            val isLeech = if (sNext >= FsrsParams.LEECH_CLEAR_S) false else prev.isLeech
            return ReviewResult(
                nextState = prev.copy(
                    subPhase = ActiveSubPhase.NORMAL,
                    difficulty = dNext,
                    stability = sNext,
                    recoveryTargetS = null,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, gap, cfg.dayCutoffHour, zone),
                    graduatedAtMs = prev.graduatedAtMs ?: if (sNext >= FsrsParams.GRADUATION_S) nowMs else null,
                    lapseStreak = 0,
                    isLeech = isLeech
                ),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = gap
            )
        }

        // 4. 常规 DSR 区间（NORMAL）
        if (eff == ReviewRating.FUZZY) {
            val totalLapses = prev.totalLapses + 1
            val targetS = round2(max(2.0, prev.stability * 0.65))
            return ReviewResult(
                nextState = prev.copy(
                    subPhase = ActiveSubPhase.RECOVER,
                    difficulty = dNext,
                    stability = 1.0,
                    recoveryTargetS = targetS,
                    lastReviewedAtMs = nowMs,
                    nextDueAtMs = addNaturalDays(nowMs, 1, cfg.dayCutoffHour, zone),
                    totalLapses = totalLapses,
                    isLeech = prev.isLeech || totalLapses >= 4
                ),
                effectiveRating = eff,
                retrievability = round3(r),
                nextGapDays = 1
            )
        }

        val mult = if (eff == ReviewRating.PERFECT) FsrsParams.EASY_MULT else 1.0
        val safeS = max(0.5, prev.stability)
        val growth = 1.0 +
            exp(FsrsParams.W8) *
            (11.0 - dNext) *
            safeS.pow(-FsrsParams.W9) *
            (exp(FsrsParams.W10 * (1.0 - r)) - 1.0) *
            mult
        val sNext = round2(min(FsrsParams.MAX_STABILITY, safeS * growth))
        val gap = calcIntervalDays(sNext, cfg)
        val graduatedAtMs = prev.graduatedAtMs ?: if (sNext >= FsrsParams.GRADUATION_S) nowMs else null
        val isLeech = if (sNext >= FsrsParams.LEECH_CLEAR_S) false else prev.isLeech

        return ReviewResult(
            nextState = prev.copy(
                subPhase = ActiveSubPhase.NORMAL,
                difficulty = dNext,
                stability = sNext,
                recoveryTargetS = null,
                lastReviewedAtMs = nowMs,
                nextDueAtMs = addNaturalDays(nowMs, gap, cfg.dayCutoffHour, zone),
                graduatedAtMs = graduatedAtMs,
                lapseStreak = 0,
                isLeech = isLeech
            ),
            effectiveRating = eff,
            retrievability = round3(r),
            nextGapDays = gap
        )
    }

    /**
     * 往日补录事件序重放纯函数
     */
    fun replayEventsFrom(
        anchorState: ScheduleState,
        sortedEvents: List<ReplayEvent>,
        meta: PoemMeta = PoemMeta(),
        fallbackCfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ReplayResult {
        var curr = anchorState
        val patches = mutableListOf<ReplayedLogPatch>()
        for (ev in sortedEvents) {
            val evCfg = ev.cfgSnapshot ?: fallbackCfg
            val beforeSnap = curr
            when (ev.rating) {
                ReviewRating.READ_PRACTICE -> {
                    curr = onReadPractice(curr, ev.reviewedAtMs, ev.peekCount, evCfg, zone)
                    patches.add(ReplayedLogPatch(ev.id, beforeSnap, curr, ReviewRating.READ_PRACTICE, null))
                }
                ReviewRating.FIRST_RECITED -> {
                    curr = onFirstRecited(curr, meta, ev.reviewedAtMs, evCfg, zone)
                    patches.add(ReplayedLogPatch(ev.id, beforeSnap, curr, ReviewRating.FIRST_RECITED, null))
                }
                else -> {
                    val res = applyReview(curr, ev.rating, ev.reviewedAtMs, evCfg, ev.assistMode, ev.peekCount, zone)
                    curr = res.nextState
                    patches.add(ReplayedLogPatch(ev.id, beforeSnap, curr, res.effectiveRating, res.retrievability))
                }
            }
        }
        return ReplayResult(curr, patches)
    }

    fun estimateRetentionPercent(
        state: ScheduleState,
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Int {
        val last = state.lastReviewedAtMs ?: return 0
        if (state.status != PoemStatus.ACTIVE || state.stability <= 0.0) return 0
        val elapsed = max(0, diffNaturalDays(last, nowMs, cfg.dayCutoffHour, zone))
        val r = computeRetrievability(elapsed, state.stability)
        return (r * 100.0).roundToInt().coerceIn(5, 100)
    }

    fun isDueToday(
        state: ScheduleState,
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val due = state.nextDueAtMs ?: return false
        if (state.status != PoemStatus.ACTIVE) return false
        return diffNaturalDays(due, nowMs, cfg.dayCutoffHour, zone) >= 0
    }

    fun computePriorityScore(
        state: ScheduleState,
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Double {
        if (state.status != PoemStatus.ACTIVE || state.nextDueAtMs == null) return -1.0
        val tier = when (state.subPhase) {
            ActiveSubPhase.RECOVER -> 2
            ActiveSubPhase.EARLY_1, ActiveSubPhase.EARLY_2 -> 1
            else -> 0
        }
        val elapsed = state.lastReviewedAtMs?.let {
            max(0, diffNaturalDays(it, nowMs, cfg.dayCutoffHour, zone))
        } ?: 1
        val rPercent = computeRetrievability(elapsed, state.stability) * 100.0
        return round2(tier * 1000.0 + (100.0 - rPercent) * 10.0 + state.difficulty)
    }

    fun remainingReviewQuota(dailyReviewCap: Int, todayReviewCount: Int): Int =
        max(0, dailyReviewCap - max(0, todayReviewCount))

    fun buildForecast(
        states: List<ScheduleState>,
        days: Int = 7,
        nowMs: Long = System.currentTimeMillis(),
        cfg: AlgoConfig = AlgoConfig(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<ForecastDay> {
        val today = toLogicalDate(nowMs, cfg.dayCutoffHour, zone)
        val counts = IntArray(days)
        for (st in states) {
            val due = st.nextDueAtMs ?: continue
            if (st.status != PoemStatus.ACTIVE) continue
            val diff = diffNaturalDays(nowMs, due, cfg.dayCutoffHour, zone)
            if (diff <= 0) counts[0]++ else if (diff < days) counts[diff]++
        }
        return (0 until days).map { offset ->
            ForecastDay(offset, today.plusDays(offset.toLong()), counts[offset])
        }
    }

    /**
     * 5 阶诗芽成长树派生映射
     */
    fun deriveGrowthTier(state: ScheduleState): GrowthTier {
        if (state.status == PoemStatus.LEARNING) {
            return GrowthTier(0, "LEARNING", "初学跟读", "🌱")
        }
        if (state.subPhase == ActiveSubPhase.RECOVER) {
            return GrowthTier(-1, "RECOVER", "露珠唤醒", "💧")
        }
        if (state.stability >= FsrsParams.GRADUATION_S || state.graduatedAtMs != null) {
            return GrowthTier(5, "TIER_5", "硕果毕业", "🍎")
        }
        if (state.stability >= 40.0) {
            return GrowthTier(4, "TIER_4", "繁花盛开", "🌸")
        }
        if (state.stability >= 15.0) {
            return GrowthTier(3, "TIER_3", "含苞待放", "🌷")
        }
        if (state.stability >= 4.0) {
            return GrowthTier(2, "TIER_2", "抽枝展叶", "🌿")
        }
        return GrowthTier(1, "TIER_1", "初生新芽", "🌱")
    }

    @Keep
    internal data class SnapshotV2Dto(
        val schemaVersion: Int = 2,
        val status: String,
        val subPhase: String,
        val difficulty: Double,
        val stability: Double,
        val recoveryTargetS: Double?,
        val firstRecitedAtMs: Long?,
        val lastReviewedAtMs: Long?,
        val nextDueAtMs: Long?,
        val graduatedAtMs: Long?,
        val learningReadDays: Int,
        val learningReadCount: Int,
        val learningPeekCount: Int,
        val lastReadAtMs: Long?,
        val lapseStreak: Int,
        val totalLapses: Int,
        val isLeech: Boolean,
        val retrievabilityAtReview: Double? = null
    )

    fun extractSnapshotJson(state: ScheduleState, retrievabilityAtReview: Double? = null): String {
        val dto = SnapshotV2Dto(
            schemaVersion = 2,
            status = state.status.name,
            subPhase = state.subPhase.name,
            difficulty = state.difficulty,
            stability = state.stability,
            recoveryTargetS = state.recoveryTargetS,
            firstRecitedAtMs = state.firstRecitedAtMs,
            lastReviewedAtMs = state.lastReviewedAtMs,
            nextDueAtMs = state.nextDueAtMs,
            graduatedAtMs = state.graduatedAtMs,
            learningReadDays = state.learningReadDays,
            learningReadCount = state.learningReadCount,
            learningPeekCount = state.learningPeekCount,
            lastReadAtMs = state.lastReadAtMs,
            lapseStreak = state.lapseStreak,
            totalLapses = state.totalLapses,
            isLeech = state.isLeech,
            retrievabilityAtReview = retrievabilityAtReview
        )
        return gson.toJson(dto)
    }

    private fun JsonObject.optLong(key: String): Long? {
        val el = this.get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            if (el.asJsonPrimitive.isNumber) el.asLong
            else Instant.parse(el.asString).toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.optDouble(key: String, default: Double): Double {
        val el = this.get(key) ?: return default
        return if (el.isJsonNull) default else el.asDouble
    }

    private fun JsonObject.optDoubleOrNull(key: String): Double? {
        val el = this.get(key) ?: return null
        return if (el.isJsonNull) null else el.asDouble
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val el = this.get(key) ?: return default
        return if (el.isJsonNull) default else el.asInt
    }

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean {
        val el = this.get(key) ?: return default
        return if (el.isJsonNull) default else el.asBoolean
    }

    private fun JsonObject.optString(key: String): String? {
        val el = this.get(key) ?: return null
        return if (el.isJsonNull) null else el.asString
    }

    /**
     * 三层跨版本无损撤销快照还原
     */
    fun parseSnapshotForUndo(json: String?): ScheduleState? {
        if (json.isNullOrBlank()) return null
        return try {
            val obj = JsonParser.parseString(json).asJsonObject
            val schemaVer = obj.optInt("schemaVersion", 1)
            if (schemaVer == 2) {
                return ScheduleState(
                    status = PoemStatus.valueOf(obj.optString("status") ?: "ACTIVE"),
                    subPhase = ActiveSubPhase.valueOf(obj.optString("subPhase") ?: "NONE"),
                    difficulty = obj.optDouble("difficulty", 5.0),
                    stability = obj.optDouble("stability", 0.0),
                    recoveryTargetS = obj.optDoubleOrNull("recoveryTargetS"),
                    firstRecitedAtMs = obj.optLong("firstRecitedAtMs") ?: obj.optLong("firstRecitedAt"),
                    lastReviewedAtMs = obj.optLong("lastReviewedAtMs") ?: obj.optLong("lastReviewedAt"),
                    nextDueAtMs = obj.optLong("nextDueAtMs") ?: obj.optLong("nextDueAt"),
                    graduatedAtMs = obj.optLong("graduatedAtMs") ?: obj.optLong("graduatedAt"),
                    learningReadDays = obj.optInt("learningReadDays", 0),
                    learningReadCount = obj.optInt("learningReadCount", 0),
                    learningPeekCount = obj.optInt("learningPeekCount", 0),
                    lastReadAtMs = obj.optLong("lastReadAtMs") ?: obj.optLong("lastReadAt"),
                    lapseStreak = obj.optInt("lapseStreak", 0),
                    totalLapses = obj.optInt("totalLapses", 0),
                    isLeech = obj.optBoolean("isLeech", false)
                )
            }

            // Layer 1 & 2: 旧版快照识别（含 stage 或旧状态名）
            val rawStatus = obj.optString("status") ?: "LEARNING"
            val easeFactor = obj.optDouble("easeFactor", 2.0)
            val dMig = clamp(round2(5.0 - (easeFactor - 2.0) * 4.0), 1.5, 8.5)
            val stage = obj.optInt("stage", 0)
            val resumeStage = if (obj.has("resumeStage") && !obj.get("resumeStage").isJsonNull) obj.get("resumeStage").asInt else null
            val masteredCheckCount = obj.optInt("masteredCheckCount", 0)
            val firstRecited = obj.optLong("firstRecitedAtMs") ?: obj.optLong("firstRecitedAt")
            val lastReviewed = obj.optLong("lastReviewedAtMs") ?: obj.optLong("lastReviewedAt")
            val nextDue = obj.optLong("nextDueAtMs") ?: obj.optLong("nextDueAt")

            val stageMap = mapOf(3 to 3.0, 4 to 6.0, 5 to 11.0, 6 to 22.0, 7 to 45.0, 8 to 70.0)
            val resumeMap = mapOf(4 to 5.0, 5 to 8.0, 6 to 15.0, 9 to 30.0)

            val effectiveOldStatus = if (rawStatus == "PAUSED") {
                obj.optString("pausedPrevStatus") ?: "REVIEWING"
            } else {
                rawStatus
            }

            val (subPhase, stability, recoveryTargetS, graduatedAtMs) = when (effectiveOldStatus) {
                "LEARNING" -> Quad(ActiveSubPhase.NONE, 0.0, null, null)
                "REVIEWING" -> when {
                    stage <= 1 -> Quad(ActiveSubPhase.EARLY_1, 1.0, null, null)
                    stage == 2 -> Quad(ActiveSubPhase.EARLY_2, 1.5, null, null)
                    else -> Quad(ActiveSubPhase.NORMAL, stageMap[stage] ?: 70.0, null, null)
                }
                "RELEARNING" -> Quad(
                    ActiveSubPhase.RECOVER,
                    1.0,
                    resumeMap[resumeStage] ?: 6.0,
                    if (resumeStage == 9) (lastReviewed ?: firstRecited ?: System.currentTimeMillis()) else null
                )
                "MASTERED" -> Quad(
                    ActiveSubPhase.NORMAL,
                    if (masteredCheckCount > 0) 180.0 else 110.0,
                    null,
                    lastReviewed ?: firstRecited ?: System.currentTimeMillis()
                )
                else -> Quad(ActiveSubPhase.NONE, 0.0, null, null)
            }

            val newStatus = when (rawStatus) {
                "LEARNING" -> PoemStatus.LEARNING
                "PAUSED" -> PoemStatus.PAUSED
                else -> PoemStatus.ACTIVE
            }

            ScheduleState(
                status = newStatus,
                subPhase = subPhase,
                difficulty = dMig,
                stability = stability,
                recoveryTargetS = recoveryTargetS,
                firstRecitedAtMs = firstRecited,
                lastReviewedAtMs = lastReviewed,
                nextDueAtMs = nextDue,
                graduatedAtMs = graduatedAtMs,
                lapseStreak = obj.optInt("lapseStreak", 0),
                totalLapses = obj.optInt("totalLapses", 0),
                isLeech = obj.optBoolean("isLeech", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class Quad(
        val subPhase: ActiveSubPhase,
        val stability: Double,
        val recoveryTargetS: Double?,
        val graduatedAtMs: Long?
    )
}
