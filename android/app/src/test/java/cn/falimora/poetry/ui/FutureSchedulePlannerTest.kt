package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.schedule.FutureSchedulePlanner
import cn.falimora.poetry.ui.schedule.ScheduleArrangeKind
import cn.falimora.poetry.ui.schedule.ScheduleHorizon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class FutureSchedulePlannerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 10, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun activePoem(
        id: String,
        dueMs: Long,
        subPhase: ActiveSubPhase = ActiveSubPhase.NORMAL,
        stability: Double = 10.0,
        difficulty: Double = 5.0,
        graduatedAtMs: Long? = null,
        updatedAtMs: Long = 1000L
    ): PoemEntity = PoemEntity(
        id = id,
        title = "诗_$id",
        contentLines = listOf("一二三四五"),
        pinyinLines = listOf(listOf("yi", "er", "san", "si", "wu")),
        status = PoemStatus.ACTIVE.name,
        subPhase = subPhase.name,
        stability = stability,
        difficulty = difficulty,
        lastReviewedAtMs = dueMs - 10 * 86_400_000L,
        nextDueAtMs = dueMs,
        graduatedAtMs = graduatedAtMs,
        updatedAtMs = updatedAtMs
    )

    @Test
    fun `empty library returns empty schedule across selected horizon`() {
        val plan = FutureSchedulePlanner.buildPlan(
            poems = emptyList(),
            todayReviewCount = 0,
            todayReadPracticedIds = emptySet(),
            settings = AppSettingsEntity(),
            horizon = ScheduleHorizon.DAYS_7,
            nowMs = ms(2026, 12, 25, 10),
            zone = zone
        )
        assertEquals(7, plan.days.size)
        assertEquals(0, plan.totalScheduledReviews)
        assertTrue(plan.dailyLearningPoems.isEmpty())
        assertTrue(plan.pausedPoems.isEmpty())
    }

    @Test
    fun `day 0 tie-breaker matches computeUiState visibleDuePoems 100 percent`() {
        val now = ms(2026, 12, 25, 10, 0)
        // 两首同阶位、同难度、同上次复习时间（priorityScore 完全相同的真同分场景），仅到期日与入列序不同
        val sameLastReviewed = ms(2026, 12, 1, 7, 0)
        val due1 = ms(2026, 12, 18, 7, 0)
        val due2 = ms(2026, 12, 20, 7, 0)
        val pFirst = activePoem("p_first", dueMs = due2, stability = 1.0, difficulty = 5.0, updatedAtMs = 5000L)
            .copy(lastReviewedAtMs = sameLastReviewed)
        val pSecond = activePoem("p_second", dueMs = due1, stability = 1.0, difficulty = 5.0, updatedAtMs = 3000L)
            .copy(lastReviewedAtMs = sameLastReviewed)
        val inputOrder = listOf(pFirst, pSecond)
        val settings = AppSettingsEntity(dailyReviewCap = 3)

        // 模拟今日已有 2 首其他诗完成正式复习 -> 剩余配额 remainingReviewQuota = 1
        val doneLogs = listOf(
            cn.falimora.poetry.data.local.ReviewLogEntity(
                id = "ld1", clientEventId = "cd1", poemId = "other_1", rating = "GOOD",
                reviewedAtMs = now, beforeSnapshotJson = "{}", afterSnapshotJson = "{}"
            ),
            cn.falimora.poetry.data.local.ReviewLogEntity(
                id = "ld2", clientEventId = "cd2", poemId = "other_2", rating = "GOOD",
                reviewedAtMs = now, beforeSnapshotJson = "{}", afterSnapshotJson = "{}"
            )
        )
        val uiState = computeUiState(inputOrder, doneLogs, settings, now = now, zone = zone)
        assertEquals(1, uiState.visibleDuePoems.size)

        val plan = FutureSchedulePlanner.buildPlan(
            poems = inputOrder,
            todayReviewCount = uiState.todayReviewCount,
            todayReadPracticedIds = emptySet(),
            settings = settings,
            horizon = ScheduleHorizon.DAYS_7,
            nowMs = now,
            zone = zone
        )
        assertEquals(1, plan.days[0].plannedEntries.size)
        assertEquals(
            uiState.visibleDuePoems.map { it.poem.id },
            plan.days[0].plannedEntries.map { it.poem.id }
        )
        assertEquals("p_first", plan.days[0].plannedEntries.first().poem.id)
        assertEquals(1, plan.days[0].rolledOutCount)
        assertEquals(1, plan.days[1].plannedEntries.size)
        assertEquals("p_second", plan.days[1].plannedEntries.first().poem.id)
        assertTrue(plan.days[1].plannedEntries.first().isRolledOver)
        assertEquals(LocalDate.of(2026, 12, 18), plan.days[1].plannedEntries.first().originalDueDate)
    }

    @Test
    fun `rollover across days, arrange kinds, learning and paused isolation, and retention switch`() {
        val now = ms(2026, 12, 25, 10, 0)
        val today7am = ms(2026, 12, 25, 7, 0)
        val tomorrow7am = ms(2026, 12, 26, 7, 0)

        val pRescue = activePoem("p_res", today7am, subPhase = ActiveSubPhase.RECOVER, stability = 1.0)
        val pEarly = activePoem("p_early", today7am, subPhase = ActiveSubPhase.EARLY_1, stability = 1.5)
        val pGrad = activePoem("p_grad", today7am, subPhase = ActiveSubPhase.NORMAL, stability = 100.0, graduatedAtMs = today7am - 86_400_000L)
        val pNorm = activePoem("p_norm", tomorrow7am, subPhase = ActiveSubPhase.NORMAL, stability = 20.0)
        val pFar = activePoem("p_far", ms(2027, 3, 1, 7, 0), subPhase = ActiveSubPhase.NORMAL, stability = 40.0)
        val pLearn = PoemEntity(
            id = "p_learn",
            title = "咏鹅",
            contentLines = listOf("鹅鹅鹅"),
            pinyinLines = listOf(listOf("é", "é", "é")),
            status = PoemStatus.LEARNING.name
        )
        val pPaused = activePoem("p_paused", today7am).copy(status = PoemStatus.PAUSED.name)

        val poems = listOf(pRescue, pEarly, pGrad, pNorm, pFar, pLearn, pPaused)
        val solidPlan = FutureSchedulePlanner.buildPlan(
            poems = poems,
            todayReviewCount = 0,
            todayReadPracticedIds = setOf("p_learn"),
            settings = AppSettingsEntity(dailyReviewCap = 3, targetRetention = 0.93),
            horizon = ScheduleHorizon.DAYS_14,
            nowMs = now,
            zone = zone
        )
        assertEquals(14, solidPlan.days.size)
        assertEquals(listOf("p_learn"), solidPlan.dailyLearningPoems.map { it.id })
        assertEquals(listOf("p_paused"), solidPlan.pausedPoems.map { it.id })
        assertEquals(1, solidPlan.beyondHorizonActiveCount)
        assertEquals(3, solidPlan.days[0].plannedEntries.size)
        assertEquals(
            setOf(ScheduleArrangeKind.RESCUE, ScheduleArrangeKind.EARLY_CONSOLIDATION, ScheduleArrangeKind.LONG_TERM_REVIEW),
            solidPlan.days[0].plannedEntries.map { it.arrangeKind }.toSet()
        )
        assertEquals(ScheduleArrangeKind.NORMAL_REVIEW, solidPlan.days[1].plannedEntries.single().arrangeKind)

        // 切换为轻松模式 90% 后，常规/长期回顾的下轮预计间隔应大于或等于稳固模式 93%
        val easyPlan = FutureSchedulePlanner.buildPlan(
            poems = poems,
            todayReviewCount = 0,
            todayReadPracticedIds = emptySet(),
            settings = AppSettingsEntity(dailyReviewCap = 3, targetRetention = 0.90),
            horizon = ScheduleHorizon.DAYS_30,
            nowMs = now,
            zone = zone
        )
        assertEquals(30, easyPlan.days.size)
        val solidNormGap = solidPlan.days[1].plannedEntries.single().nextGapIfGoodDays
        val easyNormGap = easyPlan.days[1].plannedEntries.single().nextGapIfGoodDays
        assertTrue(easyNormGap > solidNormGap)
        assertFalse(easyPlan.days[1].isOverloaded)
    }
}
