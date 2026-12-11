package cn.falimora.poetry.core.algorithm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class EbbinghausSchedulerTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 19): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `8 stages happy path graduates at exactly 105 days and steps 120d to 180d`() {
        val start = ms(2026, 1, 1)
        var state = EbbinghausScheduler.onFirstRecited(start, zone = zone)
        assertEquals(PoemStatus.REVIEWING, state.status)
        assertEquals(1, state.stage)

        val expectedGaps = listOf(1, 1, 2, 4, 7, 15, 30, 45)
        var cursor = start
        for (gap in expectedGaps) {
            assertEquals(gap, EbbinghausScheduler.diffNaturalDays(cursor, state.nextDueAtMs!!, zone = zone))
            cursor = state.nextDueAtMs!!
            state = EbbinghausScheduler.applyReview(state, ReviewRating.GOOD, cursor, zone = zone)
        }

        assertEquals(105, EbbinghausScheduler.diffNaturalDays(start, cursor, zone = zone))
        assertEquals(PoemStatus.MASTERED, state.status)
        assertEquals(9, state.stage)
        assertEquals(120, EbbinghausScheduler.diffNaturalDays(cursor, state.nextDueAtMs!!, zone = zone))

        val firstCheck = state.nextDueAtMs!!
        state = EbbinghausScheduler.applyReview(state, ReviewRating.GOOD, firstCheck, zone = zone)
        assertEquals(1, state.masteredCheckCount)
        assertEquals(180, EbbinghausScheduler.diffNaturalDays(firstCheck, state.nextDueAtMs!!, zone = zone))
    }

    @Test
    fun `late stage 7 forgot enters 1-3-7 rescue and resumes stage 6 without full reset`() {
        val s7 = ScheduleState(
            status = PoemStatus.REVIEWING,
            stage = 7,
            easeFactor = 2.1,
            firstRecitedAtMs = ms(2026, 1, 1),
            lastReviewedAtMs = ms(2026, 1, 31),
            nextDueAtMs = ms(2026, 3, 2)
        )
        val forgotDay = ms(2026, 3, 2)
        var r = EbbinghausScheduler.applyReview(s7, ReviewRating.FORGOT, forgotDay, zone = zone)
        assertEquals(PoemStatus.RELEARNING, r.status)
        assertEquals(listOf(1, 3, 7), r.relearnSteps)
        assertEquals(6, r.resumeStage)
        assertEquals(1.85, r.easeFactor, 0.001)

        r = EbbinghausScheduler.applyReview(r, ReviewRating.GOOD, ms(2026, 3, 3), zone = zone)
        assertEquals(1, r.relearnStepIndex)
        r = EbbinghausScheduler.applyReview(r, ReviewRating.GOOD, ms(2026, 3, 6), zone = zone)
        assertEquals(2, r.relearnStepIndex)
        r = EbbinghausScheduler.applyReview(r, ReviewRating.GOOD, ms(2026, 3, 13), zone = zone)

        assertEquals(PoemStatus.REVIEWING, r.status)
        assertEquals(6, r.stage)
        assertEquals(14, EbbinghausScheduler.diffNaturalDays(ms(2026, 3, 13), r.nextDueAtMs!!, zone = zone))
    }

    @Test
    fun `repeated forgot in relearning marks leech and clamps ef to 1_30`() {
        val state = ScheduleState(
            status = PoemStatus.RELEARNING,
            stage = 7,
            easeFactor = 1.4,
            lastReviewedAtMs = ms(2026, 3, 2),
            nextDueAtMs = ms(2026, 3, 6),
            relearnSteps = listOf(1, 3, 7),
            relearnStepIndex = 1,
            resumeStage = 6,
            lapseStreak = 1,
            totalLapses = 2
        )
        val next = EbbinghausScheduler.applyReview(state, ReviewRating.FORGOT, ms(2026, 3, 6), zone = zone)
        assertEquals(0, next.relearnStepIndex)
        assertEquals(5, next.resumeStage)
        assertEquals(1.3, next.easeFactor, 0.001)
        assertTrue(next.isLeech)
        assertEquals(29, EbbinghausScheduler.calcStageGapDays(8, 1.3))
    }

    @Test
    fun `mastered 120d and 180d spot checks trigger isDueToday priorityScore and forecast`() {
        val gradDay = ms(2026, 1, 1)
        val due120 = EbbinghausScheduler.addNaturalDays(gradDay, 120, zone = zone)
        val day119 = EbbinghausScheduler.addNaturalDays(gradDay, 119, zone = zone)
        val mastered = ScheduleState(
            status = PoemStatus.MASTERED,
            stage = 9,
            easeFactor = 2.0,
            lastReviewedAtMs = gradDay,
            nextDueAtMs = due120,
            masteredCheckCount = 0
        )

        assertFalse(EbbinghausScheduler.isDueToday(mastered, day119, zone = zone))
        assertTrue(EbbinghausScheduler.isDueToday(mastered, due120, zone = zone))
        // scheduledGap = 120, elapsed = 120 -> overdueRatio 1.0 * 50 + efBonus (2.5 - 2.0) * 20 = 60.0
        assertEquals(60.0, EbbinghausScheduler.computePriorityScore(mastered, due120, zone = zone), 0.001)

        val relearning = ScheduleState(
            status = PoemStatus.RELEARNING,
            stage = 5,
            easeFactor = 2.0,
            lastReviewedAtMs = EbbinghausScheduler.addNaturalDays(due120, -1, zone = zone),
            nextDueAtMs = due120,
            relearnSteps = listOf(1, 3),
            relearnStepIndex = 0
        )
        val earlyReview = ScheduleState(
            status = PoemStatus.REVIEWING,
            stage = 2,
            easeFactor = 2.0,
            lastReviewedAtMs = EbbinghausScheduler.addNaturalDays(due120, -1, zone = zone),
            nextDueAtMs = due120
        )
        assertTrue(
            EbbinghausScheduler.computePriorityScore(relearning, due120, zone = zone) >
                EbbinghausScheduler.computePriorityScore(mastered, due120, zone = zone)
        )
        assertTrue(
            EbbinghausScheduler.computePriorityScore(earlyReview, due120, zone = zone) >
                EbbinghausScheduler.computePriorityScore(mastered, due120, zone = zone)
        )

        val fiveDaysBefore = EbbinghausScheduler.addNaturalDays(due120, -5, zone = zone)
        val farMastered = mastered.copy(
            lastReviewedAtMs = fiveDaysBefore,
            nextDueAtMs = EbbinghausScheduler.addNaturalDays(fiveDaysBefore, 120, zone = zone)
        )
        val upcomingForecast = EbbinghausScheduler.buildForecast(
            states = listOf(mastered, farMastered),
            days = 7,
            nowMs = fiveDaysBefore,
            zone = zone
        )
        assertEquals(0, upcomingForecast[0].count)
        assertEquals(1, upcomingForecast[5].count)

        val dueForecast = EbbinghausScheduler.buildForecast(
            states = listOf(mastered),
            days = 7,
            nowMs = due120,
            zone = zone
        )
        assertEquals(1, dueForecast[0].count)

        val afterFirst = EbbinghausScheduler.applyReview(mastered, ReviewRating.GOOD, due120, zone = zone)
        assertEquals(1, afterFirst.masteredCheckCount)
        assertFalse(
            EbbinghausScheduler.isDueToday(
                afterFirst,
                EbbinghausScheduler.addNaturalDays(due120, 179, zone = zone),
                zone = zone
            )
        )
        assertTrue(
            EbbinghausScheduler.isDueToday(
                afterFirst,
                EbbinghausScheduler.addNaturalDays(due120, 180, zone = zone),
                zone = zone
            )
        )
    }

    @Test
    fun `remainingReviewQuota deducts today reviews so dailyReviewCap locks daily total`() {
        val backlogDue = 10
        val cap = 6
        assertEquals(6, EbbinghausScheduler.remainingReviewQuota(cap, 0))
        assertEquals(5, EbbinghausScheduler.remainingReviewQuota(cap, 1))
        assertEquals(0, EbbinghausScheduler.remainingReviewQuota(cap, 6))
        assertEquals(0, EbbinghausScheduler.remainingReviewQuota(cap, 7))

        for (doneToday in 0..cap) {
            val quota = EbbinghausScheduler.remainingReviewQuota(cap, doneToday)
            val visibleCount = minOf(backlogDue - doneToday, quota)
            assertEquals(cap, doneToday + visibleCount)
        }
    }

    @Test
    fun `relearning consecutive fuzzy escalates to forgot and good clears fuzzy streak`() {
        val rescue = ScheduleState(
            status = PoemStatus.RELEARNING,
            stage = 7,
            easeFactor = 2.0,
            lastReviewedAtMs = ms(2026, 2, 28),
            nextDueAtMs = ms(2026, 3, 1),
            relearnSteps = listOf(1, 3, 7),
            relearnStepIndex = 1,
            relearnFuzzyStreak = 0,
            resumeStage = 6,
            lapseStreak = 1,
            totalLapses = 1
        )

        val d1 = ms(2026, 3, 1)
        val fuzzy1 = EbbinghausScheduler.applyReview(rescue, ReviewRating.FUZZY, d1, zone = zone)
        assertEquals(PoemStatus.RELEARNING, fuzzy1.status)
        assertEquals(1, fuzzy1.relearnStepIndex)
        assertEquals(1, fuzzy1.relearnFuzzyStreak)
        assertEquals(6, fuzzy1.resumeStage)
        assertEquals(1, fuzzy1.lapseStreak)
        assertEquals(2, fuzzy1.totalLapses)
        assertEquals(1.9, fuzzy1.easeFactor, 0.001)
        assertEquals(1, EbbinghausScheduler.diffNaturalDays(d1, fuzzy1.nextDueAtMs!!, zone = zone))

        val d2 = ms(2026, 3, 2)
        val fuzzy2 = EbbinghausScheduler.applyReview(fuzzy1, ReviewRating.FUZZY, d2, zone = zone)
        assertEquals(PoemStatus.RELEARNING, fuzzy2.status)
        assertEquals(0, fuzzy2.relearnStepIndex)
        assertEquals(0, fuzzy2.relearnFuzzyStreak)
        assertEquals(5, fuzzy2.resumeStage)
        assertEquals(2, fuzzy2.lapseStreak)
        assertEquals(3, fuzzy2.totalLapses)
        assertTrue(fuzzy2.isLeech)
        assertEquals(1.7, fuzzy2.easeFactor, 0.001)
        assertEquals(1, EbbinghausScheduler.diffNaturalDays(d2, fuzzy2.nextDueAtMs!!, zone = zone))

        // GOOD clears relearnFuzzyStreak so a subsequent FUZZY does not escalate immediately
        val step0 = rescue.copy(relearnStepIndex = 0, relearnFuzzyStreak = 0, lapseStreak = 1)
        val afterFirstFuzzy = EbbinghausScheduler.applyReview(step0, ReviewRating.FUZZY, d1, zone = zone)
        assertEquals(1, afterFirstFuzzy.relearnFuzzyStreak)
        val afterGood = EbbinghausScheduler.applyReview(afterFirstFuzzy, ReviewRating.GOOD, d2, zone = zone)
        assertEquals(1, afterGood.relearnStepIndex)
        assertEquals(0, afterGood.relearnFuzzyStreak)
        val d3 = ms(2026, 3, 5)
        val fuzzyAfterGood = EbbinghausScheduler.applyReview(afterGood, ReviewRating.FUZZY, d3, zone = zone)
        assertEquals(1, fuzzyAfterGood.relearnStepIndex)
        assertEquals(1, fuzzyAfterGood.relearnFuzzyStreak)
        assertEquals(6, fuzzyAfterGood.resumeStage)

        // MASTERED rescue (resumeStage = 9) demotes to 6 on second consecutive FUZZY
        val masteredRescue = ScheduleState(
            status = PoemStatus.RELEARNING,
            stage = 9,
            easeFactor = 2.0,
            lastReviewedAtMs = d1,
            nextDueAtMs = d2,
            relearnSteps = listOf(1, 7),
            relearnStepIndex = 0,
            relearnFuzzyStreak = 1,
            resumeStage = 9,
            lapseStreak = 1,
            totalLapses = 1
        )
        val masteredEscalated = EbbinghausScheduler.applyReview(masteredRescue, ReviewRating.FUZZY, d2, zone = zone)
        assertEquals(0, masteredEscalated.relearnStepIndex)
        assertEquals(0, masteredEscalated.relearnFuzzyStreak)
        assertEquals(6, masteredEscalated.resumeStage)
        assertEquals(1.8, masteredEscalated.easeFactor, 0.001)
    }
}
