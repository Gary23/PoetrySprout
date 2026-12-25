package cn.falimora.poetry.ui.schedule

import androidx.compose.runtime.Immutable
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.FsrsParams
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max

enum class ScheduleHorizon(val days: Int, val label: String) {
    DAYS_7(7, "未来 7 天"),
    DAYS_14(14, "未来 14 天"),
    DAYS_30(30, "未来 30 天")
}

enum class ScheduleArrangeKind(val label: String) {
    RESCUE("遗忘唤醒"),
    EARLY_CONSOLIDATION("早期巩固"),
    LONG_TERM_REVIEW("长期回顾"),
    NORMAL_REVIEW("常规复习")
}

@Immutable
data class ScheduledPoemEntry(
    val poem: PoemEntity,
    val arrangeKind: ScheduleArrangeKind,
    val originalDueDate: LocalDate,
    val plannedDate: LocalDate,
    val isRolledOver: Boolean,
    val overdueDays: Int,
    val estimatedRetentionOnDay: Int,
    val nextGapIfGoodDays: Int
)

@Immutable
data class ScheduledDayPlan(
    val offset: Int,
    val date: LocalDate,
    val naturalDueCount: Int,
    val rawCandidateCount: Int,
    val plannedEntries: List<ScheduledPoemEntry>,
    val rolledOutCount: Int,
    val alreadyCompletedTodayCount: Int,
    val isOverloaded: Boolean
)

@Immutable
data class FutureSchedulePlan(
    val horizon: ScheduleHorizon,
    val todayDate: LocalDate,
    val dailyReviewCap: Int,
    val targetRetention: Double,
    val days: List<ScheduledDayPlan>,
    val dailyLearningPoems: List<PoemEntity>,
    val todayReadPracticedIds: Set<String>,
    val pausedPoems: List<PoemEntity>,
    val beyondHorizonActiveCount: Int,
    val overflowBeyondHorizonCount: Int,
    val totalScheduledReviews: Int,
    val peakDayLoad: Int,
    val overloadedDaysCount: Int
)

private data class CandidatePoem(
    val poem: PoemEntity,
    val originalDueDate: LocalDate,
    val overdueDays: Int
)

object FutureSchedulePlanner {

    fun buildPlan(
        poems: List<PoemEntity>,
        todayReviewCount: Int,
        todayReadPracticedIds: Set<String>,
        settings: AppSettingsEntity,
        horizon: ScheduleHorizon = ScheduleHorizon.DAYS_14,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): FutureSchedulePlan {
        val cfg = AlgoConfig(
            dayCutoffHour = settings.dayCutoffHour,
            targetRetention = settings.targetRetention,
            maxIntervalDays = settings.maxIntervalDays
        )
        val todayDate = PoetryScheduler.toLogicalDate(nowMs, cfg.dayCutoffHour, zone)

        val learning = ArrayList<PoemEntity>()
        val paused = ArrayList<PoemEntity>()
        val naturalBuckets = Array(horizon.days) { ArrayList<CandidatePoem>() }
        var beyondHorizonActiveCount = 0

        for (poem in poems) {
            when (poem.status) {
                PoemStatus.LEARNING.name -> learning.add(poem)
                PoemStatus.PAUSED.name -> paused.add(poem)
                PoemStatus.ACTIVE.name -> {
                    val dueMs = poem.nextDueAtMs ?: continue
                    val diff = PoetryScheduler.diffNaturalDays(nowMs, dueMs, cfg.dayCutoffHour, zone)
                    val dueDate = PoetryScheduler.toLogicalDate(dueMs, cfg.dayCutoffHour, zone)
                    if (diff <= 0) {
                        val overdue = max(0, PoetryScheduler.diffNaturalDays(dueMs, nowMs, cfg.dayCutoffHour, zone))
                        naturalBuckets[0].add(
                            CandidatePoem(
                                poem = poem,
                                originalDueDate = dueDate,
                                overdueDays = overdue
                            )
                        )
                    } else if (diff < horizon.days) {
                        naturalBuckets[diff].add(
                            CandidatePoem(
                                poem = poem,
                                originalDueDate = dueDate,
                                overdueDays = 0
                            )
                        )
                    } else {
                        beyondHorizonActiveCount++
                    }
                }
            }
        }

        learning.sortWith(compareBy<PoemEntity> { it.startedAtMs }.thenBy { it.id })
        paused.sortByDescending { it.updatedAtMs }

        val days = ArrayList<ScheduledDayPlan>(horizon.days)
        var carryOver = emptyList<CandidatePoem>()
        var totalScheduledReviews = 0
        var peakDayLoad = 0
        var overloadedDaysCount = 0

        for (offset in 0 until horizon.days) {
            val dayDate = todayDate.plusDays(offset.toLong())
            val dayAnchorMs = if (offset == 0) {
                nowMs
            } else {
                PoetryScheduler.addNaturalDays(nowMs, offset, cfg.dayCutoffHour, zone)
            }

            val capacity = if (offset == 0) {
                PoetryScheduler.remainingReviewQuota(settings.dailyReviewCap, todayReviewCount)
            } else {
                settings.dailyReviewCap
            }

            val naturalForDay = naturalBuckets[offset]
            // 逐字节复刻首页 computeUiState 的稳定降序排序（仅 priorityScore 降序，保留稳定序）
            val sortedCandidates = (carryOver + naturalForDay).sortedByDescending { cand ->
                PoetryScheduler.computePriorityScore(cand.poem.toScheduleState(), dayAnchorMs, cfg, zone)
            }

            val selected = sortedCandidates.take(capacity)
            val remaining = sortedCandidates.drop(capacity)

            val entries = selected.map { cand ->
                val st = cand.poem.toScheduleState()
                val kind = when {
                    st.subPhase == ActiveSubPhase.RECOVER -> ScheduleArrangeKind.RESCUE
                    st.subPhase == ActiveSubPhase.EARLY_1 || st.subPhase == ActiveSubPhase.EARLY_2 ->
                        ScheduleArrangeKind.EARLY_CONSOLIDATION
                    st.graduatedAtMs != null || st.stability >= FsrsParams.GRADUATION_S ->
                        ScheduleArrangeKind.LONG_TERM_REVIEW
                    else -> ScheduleArrangeKind.NORMAL_REVIEW
                }
                val retention = PoetryScheduler.estimateRetentionPercent(st, dayAnchorMs, cfg, zone)
                val nextGap = PoetryScheduler.applyReview(
                    prev = st,
                    rawRating = ReviewRating.GOOD,
                    nowMs = dayAnchorMs,
                    cfg = cfg,
                    assistMode = AssistMode.BLIND,
                    peekCount = 0,
                    zone = zone
                ).nextGapDays

                ScheduledPoemEntry(
                    poem = cand.poem,
                    arrangeKind = kind,
                    originalDueDate = cand.originalDueDate,
                    plannedDate = dayDate,
                    isRolledOver = cand.originalDueDate.isBefore(todayDate.plusDays(offset.toLong())) && offset > 0,
                    overdueDays = if (offset == 0) cand.overdueDays else 0,
                    estimatedRetentionOnDay = retention,
                    nextGapIfGoodDays = nextGap
                )
            }

            val completedTodayForDay = if (offset == 0) todayReviewCount else 0
            val isOverloaded = (sortedCandidates.size + completedTodayForDay) > settings.dailyReviewCap
            if (isOverloaded) overloadedDaysCount++

            totalScheduledReviews += entries.size
            if (entries.size > peakDayLoad) peakDayLoad = entries.size

            days.add(
                ScheduledDayPlan(
                    offset = offset,
                    date = dayDate,
                    naturalDueCount = naturalForDay.size,
                    rawCandidateCount = sortedCandidates.size,
                    plannedEntries = entries,
                    rolledOutCount = remaining.size,
                    alreadyCompletedTodayCount = completedTodayForDay,
                    isOverloaded = isOverloaded
                )
            )
            carryOver = remaining
        }

        return FutureSchedulePlan(
            horizon = horizon,
            todayDate = todayDate,
            dailyReviewCap = settings.dailyReviewCap,
            targetRetention = settings.targetRetention,
            days = days,
            dailyLearningPoems = learning,
            todayReadPracticedIds = todayReadPracticedIds,
            pausedPoems = paused,
            beyondHorizonActiveCount = beyondHorizonActiveCount,
            overflowBeyondHorizonCount = carryOver.size,
            totalScheduledReviews = totalScheduledReviews,
            peakDayLoad = peakDayLoad,
            overloadedDaysCount = overloadedDaysCount
        )
    }
}
