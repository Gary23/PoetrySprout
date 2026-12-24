package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ScheduleState
import cn.falimora.poetry.ui.components.GrowthRankUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowthRankUiTest {

    @Test
    fun resolve_stabilityThresholds_exactBoundaries() {
        val cases = listOf(
            0.0 to GrowthRankUi.TIER_1,
            3.99 to GrowthRankUi.TIER_1,
            4.0 to GrowthRankUi.TIER_2,
            14.99 to GrowthRankUi.TIER_2,
            15.0 to GrowthRankUi.TIER_3,
            39.99 to GrowthRankUi.TIER_3,
            40.0 to GrowthRankUi.TIER_4,
            89.99 to GrowthRankUi.TIER_4,
            90.0 to GrowthRankUi.TIER_5,
            180.0 to GrowthRankUi.TIER_5
        )
        for ((s, expected) in cases) {
            val state = ScheduleState(
                status = PoemStatus.ACTIVE,
                subPhase = ActiveSubPhase.NORMAL,
                stability = s
            )
            assertEquals("S=$s should map to $expected", expected, GrowthRankUi.resolve(state))
        }
    }

    @Test
    fun resolve_graduatedRecordWithLowerStability_mapsToTier5() {
        val state = ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.NORMAL,
            stability = 35.0,
            graduatedAtMs = 1_700_000_000_000L
        )
        assertEquals(GrowthRankUi.TIER_5, GrowthRankUi.resolve(state))
    }

    @Test
    fun resolve_graduatedInRecover_prioritizesRecover() {
        val state = ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.RECOVER,
            stability = 95.0,
            graduatedAtMs = 1_700_000_000_000L
        )
        assertEquals(GrowthRankUi.RECOVER, GrowthRankUi.resolve(state))
    }

    @Test
    fun resolve_pausedOverridesAllOtherStates() {
        val variants = listOf(
            ScheduleState(status = PoemStatus.PAUSED, subPhase = ActiveSubPhase.NONE, stability = 0.0),
            ScheduleState(status = PoemStatus.PAUSED, subPhase = ActiveSubPhase.EARLY_1, stability = 2.0),
            ScheduleState(status = PoemStatus.PAUSED, subPhase = ActiveSubPhase.RECOVER, stability = 20.0),
            ScheduleState(
                status = PoemStatus.PAUSED,
                subPhase = ActiveSubPhase.NORMAL,
                stability = 120.0,
                graduatedAtMs = 1_700_000_000_000L
            )
        )
        for (state in variants) {
            assertEquals(GrowthRankUi.PAUSED, GrowthRankUi.resolve(state))
        }
    }

    @Test
    fun resolve_learningOverridesStability() {
        val state = ScheduleState(
            status = PoemStatus.LEARNING,
            subPhase = ActiveSubPhase.NONE,
            stability = 100.0
        )
        assertEquals(GrowthRankUi.LEARNING, GrowthRankUi.resolve(state))
    }

    @Test
    fun naming_fiveTiersHavePrefixAndThreeStatesHaveNoPrefix() {
        val expectedTierNames = listOf(
            "一阶·灵珠初醒",
            "二阶·混天绫舞",
            "三阶·乾坤圈成",
            "四阶·风火轮行",
            "五阶·莲花重生"
        )
        assertEquals(expectedTierNames, GrowthRankUi.TIER_ORDER.map { it.displayName })
        GrowthRankUi.TIER_ORDER.forEach {
            assertTrue(it.isTiered)
            assertTrue(it.displayName.contains("阶·"))
        }

        val expectedStateNames = listOf("陈塘初识", "莲心复燃", "云中小憩")
        assertEquals(expectedStateNames, GrowthRankUi.STATE_ORDER.map { it.displayName })
        GrowthRankUi.STATE_ORDER.forEach {
            assertFalse(it.isTiered)
            assertFalse(it.displayName.contains("阶·"))
        }
    }
}
