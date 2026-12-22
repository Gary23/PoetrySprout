package cn.falimora.poetry.core.algorithm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PoetrySchedulerTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 19): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private val lines20 = listOf("床前明月光", "疑是地上霜", "举头望明月", "低头思故乡")
    private val lines28 = listOf("朝辞白帝彩云间", "千里江陵一日还", "两岸猿声啼不住", "轻舟已过万重山")
    private val lines56 = listOf(
        "昔人已乘黄鹤去", "此地空余黄鹤楼", "黄鹤一去不复返", "白云千载空悠悠",
        "晴川历历汉阳树", "芳草萋萋鹦鹉洲", "日暮乡关何处是", "烟波江上使人愁"
    )

    @Test
    fun `scenario 1 short poem 20 chars fast pass PERFECT 0_93`() {
        val cfg = AlgoConfig(targetRetention = 0.93)
        var t = ms(2026, 1, 1)
        var s = ScheduleState()
        s = PoetryScheduler.onReadPractice(s, t, 0, cfg, zone)
        assertEquals(1, s.learningReadDays)

        s = PoetryScheduler.onFirstRecited(s, PoemMeta(lines20, listOf("必背75首"), "DBJ-001"), t, cfg, zone)
        assertEquals(3.10, s.difficulty, 0.001)
        assertEquals(ActiveSubPhase.EARLY_1, s.subPhase)

        val gaps = mutableListOf(PoetryScheduler.diffNaturalDays(t, s.nextDueAtMs!!, cfg.dayCutoffHour, zone))
        repeat(8) {
            t = s.nextDueAtMs!!
            val res = PoetryScheduler.applyReview(s, ReviewRating.PERFECT, t, cfg, AssistMode.BLIND, 0, zone)
            s = res.nextState
            gaps.add(res.nextGapDays)
        }
        assertEquals(listOf(1, 2, 3, 8, 19, 42, 84, 156, 180), gaps)
        assertNotNull(s.graduatedAtMs)
        assertTrue(s.stability >= FsrsParams.GRADUATION_S)
    }

    @Test
    fun `scenario 2 medium poem 28 chars GOOD 0_93`() {
        val cfg = AlgoConfig(targetRetention = 0.93)
        var t = ms(2026, 1, 1)
        var s = ScheduleState()
        s = PoetryScheduler.onReadPractice(s, t, 0, cfg, zone)
        t = PoetryScheduler.addNaturalDays(t, 1, cfg.dayCutoffHour, zone)
        s = PoetryScheduler.onReadPractice(s, t, 0, cfg, zone)
        s = PoetryScheduler.onFirstRecited(s, PoemMeta(lines28, listOf("必背75首"), "DBJ-010"), t, cfg, zone)
        assertEquals(4.80, s.difficulty, 0.001)

        val gaps = mutableListOf(PoetryScheduler.diffNaturalDays(t, s.nextDueAtMs!!, cfg.dayCutoffHour, zone))
        repeat(9) {
            t = s.nextDueAtMs!!
            val res = PoetryScheduler.applyReview(s, ReviewRating.GOOD, t, cfg, AssistMode.BLIND, 0, zone)
            s = res.nextState
            gaps.add(res.nextGapDays)
        }
        assertEquals(listOf(1, 1, 2, 4, 8, 14, 23, 38, 60, 92), gaps)
        assertNotNull(s.graduatedAtMs)
    }

    @Test
    fun `scenario 3 medium poem relaxed 0_90`() {
        val cfg = AlgoConfig(targetRetention = 0.90)
        var t = ms(2026, 1, 1)
        var s = ScheduleState()
        s = PoetryScheduler.onReadPractice(s, t, 0, cfg, zone)
        t = PoetryScheduler.addNaturalDays(t, 1, cfg.dayCutoffHour, zone)
        s = PoetryScheduler.onReadPractice(s, t, 0, cfg, zone)
        s = PoetryScheduler.onFirstRecited(s, PoemMeta(lines28, emptyList(), "DBJ-010"), t, cfg, zone)

        val gaps = mutableListOf(PoetryScheduler.diffNaturalDays(t, s.nextDueAtMs!!, cfg.dayCutoffHour, zone))
        repeat(8) {
            t = s.nextDueAtMs!!
            val res = PoetryScheduler.applyReview(s, ReviewRating.GOOD, t, cfg, AssistMode.BLIND, 0, zone)
            s = res.nextState
            gaps.add(res.nextGapDays)
        }
        assertEquals(listOf(1, 1, 3, 7, 16, 33, 63, 114, 180), gaps)
    }

    @Test
    fun `scenario 4 hard long poem 56 chars extension 4 days 5 peeks`() {
        val cfg = AlgoConfig(targetRetention = 0.93)
        val t0 = ms(2026, 1, 1)
        var s = ScheduleState()
        for (d in 0 until 4) {
            s = PoetryScheduler.onReadPractice(
                s,
                PoetryScheduler.addNaturalDays(t0, d, cfg.dayCutoffHour, zone),
                if (d == 0) 5 else 0,
                cfg,
                zone
            )
        }
        var t = PoetryScheduler.addNaturalDays(t0, 3, cfg.dayCutoffHour, zone)
        s = PoetryScheduler.onFirstRecited(s, PoemMeta(lines56, listOf("拓展80首"), "DBJ-080"), t, cfg, zone)
        assertEquals(8.20, s.difficulty, 0.001)

        val gaps = mutableListOf(PoetryScheduler.diffNaturalDays(t, s.nextDueAtMs!!, cfg.dayCutoffHour, zone))
        val ratings = listOf(
            ReviewRating.FUZZY, ReviewRating.GOOD, ReviewRating.GOOD,
            ReviewRating.GOOD, ReviewRating.GOOD, ReviewRating.GOOD
        )
        for (r in ratings) {
            t = s.nextDueAtMs!!
            val res = PoetryScheduler.applyReview(s, r, t, cfg, AssistMode.BLIND, 0, zone)
            s = res.nextState
            gaps.add(res.nextGapDays)
        }
        assertEquals(listOf(1, 1, 1, 2, 3, 4, 6), gaps)
    }

    @Test
    fun `scenario 5 mid-term forgot and scenario 6 graduated recover priority`() {
        val cfg = AlgoConfig(targetRetention = 0.93)
        val t0 = ms(2026, 1, 1)
        val grad = ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.NORMAL,
            difficulty = 3.5,
            stability = 120.0,
            graduatedAtMs = t0,
            firstRecitedAtMs = t0,
            lastReviewedAtMs = t0,
            nextDueAtMs = PoetryScheduler.addNaturalDays(t0, 80, cfg.dayCutoffHour, zone)
        )
        var t = PoetryScheduler.addNaturalDays(t0, 80, cfg.dayCutoffHour, zone)
        var s = PoetryScheduler.applyReview(grad, ReviewRating.FORGOT, t, cfg, zone = zone).nextState
        assertEquals(ActiveSubPhase.RECOVER, s.subPhase)
        val target1 = s.recoveryTargetS!!
        assertTrue(target1 > 2.0 && target1 <= 120.0 * 0.45)
        assertNotNull(s.graduatedAtMs)

        while (s.subPhase == ActiveSubPhase.RECOVER) {
            t = s.nextDueAtMs!!
            s = PoetryScheduler.applyReview(s, ReviewRating.FORGOT, t, cfg, zone = zone).nextState
        }
        assertEquals(ActiveSubPhase.EARLY_1, s.subPhase)
        assertNull(s.recoveryTargetS)
        assertNotNull(s.graduatedAtMs)
    }

    @Test
    fun `scenario 7 and 8 anti-spam same-day early check spacing effect and assist gating`() {
        val cfg = AlgoConfig(targetRetention = 0.93)
        val t0 = ms(2026, 1, 10, 9)
        val base = ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.NORMAL,
            difficulty = 4.8,
            stability = 11.27,
            firstRecitedAtMs = ms(2026, 1, 1, 9),
            lastReviewedAtMs = t0,
            nextDueAtMs = PoetryScheduler.addNaturalDays(t0, 8, cfg.dayCutoffHour, zone)
        )

        val sameDay = PoetryScheduler.applyReview(base, ReviewRating.GOOD, ms(2026, 1, 10, 20), cfg, zone = zone)
        assertEquals(11.27, sameDay.nextState.stability, 0.001)
        assertEquals(base.nextDueAtMs, sameDay.nextState.nextDueAtMs)

        val gated = PoetryScheduler.applyReview(
            base, ReviewRating.PERFECT,
            PoetryScheduler.addNaturalDays(t0, 8, cfg.dayCutoffHour, zone),
            cfg, AssistMode.BLIND, 1, zone
        )
        assertEquals(ReviewRating.FUZZY, gated.effectiveRating)
        assertEquals(ActiveSubPhase.RECOVER, gated.nextState.subPhase)
    }

    @Test
    fun `legacy kotlin ms snapshot restore and v2 round-trip`() {
        val legacyJson = """
            {"status":"REVIEWING","stage":6,"easeFactor":2.25,"firstRecitedAtMs":1767261600000,"lastReviewedAtMs":1768903200000,"nextDueAtMs":1770159600000,"lapseStreak":0,"totalLapses":1,"isLeech":false}
        """.trimIndent()
        val restored = PoetryScheduler.parseSnapshotForUndo(legacyJson)!!
        assertEquals(PoemStatus.ACTIVE, restored.status)
        assertEquals(ActiveSubPhase.NORMAL, restored.subPhase)
        assertEquals(22.0, restored.stability, 0.001)
        assertEquals(4.0, restored.difficulty, 0.001)

        val v2Json = PoetryScheduler.extractSnapshotJson(restored, 0.91)
        val roundTrip = PoetryScheduler.parseSnapshotForUndo(v2Json)!!
        assertEquals(22.0, roundTrip.stability, 0.001)
        assertEquals(3, PoetryScheduler.deriveGrowthTier(roundTrip).tier)
    }

    @Test
    fun `deriveGrowthTier distinguishes learning book icon from lv1 sprout and all tiers`() {
        val learning = PoetryScheduler.deriveGrowthTier(ScheduleState(status = PoemStatus.LEARNING))
        assertEquals(0, learning.tier)
        assertEquals("📖", learning.icon)

        val recover = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.RECOVER, stability = 2.0)
        )
        assertEquals(-1, recover.tier)
        assertEquals("💧", recover.icon)

        val tier1 = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.EARLY_1, stability = 1.0)
        )
        assertEquals(1, tier1.tier)
        assertEquals("🌱", tier1.icon)

        val tier2 = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.NORMAL, stability = 5.0)
        )
        assertEquals(2, tier2.tier)
        assertEquals("🌿", tier2.icon)

        val tier3 = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.NORMAL, stability = 20.0)
        )
        assertEquals(3, tier3.tier)
        assertEquals("🌷", tier3.icon)

        val tier4 = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.NORMAL, stability = 50.0)
        )
        assertEquals(4, tier4.tier)
        assertEquals("🌸", tier4.icon)

        val tier5 = PoetryScheduler.deriveGrowthTier(
            ScheduleState(status = PoemStatus.ACTIVE, subPhase = ActiveSubPhase.NORMAL, stability = 95.0)
        )
        assertEquals(5, tier5.tier)
        assertEquals("🍎", tier5.icon)
    }
}
