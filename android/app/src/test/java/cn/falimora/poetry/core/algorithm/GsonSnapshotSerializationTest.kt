package cn.falimora.poetry.core.algorithm

import cn.falimora.poetry.data.local.PresetCatalogPayload
import cn.falimora.poetry.data.local.PresetPoem
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GsonSnapshotSerializationTest {
    private val gson = Gson()

    @Test
    fun `SnapshotV2Dto round-trip preserves all undo fields`() {
        val state = ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = ActiveSubPhase.RECOVER,
            difficulty = 6.25,
            stability = 14.5,
            recoveryTargetS = 22.0,
            firstRecitedAtMs = 1_700_000_000_000L,
            lastReviewedAtMs = 1_700_100_000_000L,
            nextDueAtMs = 1_700_500_000_000L,
            graduatedAtMs = null,
            learningReadDays = 3,
            learningReadCount = 5,
            learningPeekCount = 1,
            lastReadAtMs = 1_699_900_000_000L,
            lapseStreak = 1,
            totalLapses = 2,
            isLeech = true
        )

        val json = PoetryScheduler.extractSnapshotJson(state, retrievabilityAtReview = 0.87)
        val restored = PoetryScheduler.parseSnapshotForUndo(json)
        assertNotNull(restored)
        assertEquals(state, restored)
    }

    @Test
    fun `AlgoConfig round-trip preserves fields`() {
        val cfg = AlgoConfig(dayCutoffHour = 5, targetRetention = 0.90, maxIntervalDays = 240)
        val json = gson.toJson(cfg)
        val restored = gson.fromJson(json, AlgoConfig::class.java)
        assertEquals(cfg, restored)
    }

    @Test
    fun `PresetCatalogPayload round-trip preserves nested lists`() {
        val payload = PresetCatalogPayload(
            catalog = "dbj",
            version = "1.0",
            total = 1,
            part1Count = 1,
            part2Count = 0,
            textbook113Count = 1,
            poems = listOf(
                PresetPoem(
                    presetCode = "P001",
                    order = 1,
                    part = "1",
                    inTextbook113 = true,
                    title = "静夜思",
                    dynasty = "唐",
                    author = "李白",
                    contentLines = listOf("床前明月光"),
                    pinyinLines = listOf(listOf("chuáng", "qián", "míng", "yuè", "guāng")),
                    translation = "床前照着明亮的月光。",
                    tags = listOf("思乡")
                )
            )
        )
        val json = gson.toJson(payload)
        val restored = gson.fromJson(json, PresetCatalogPayload::class.java)
        assertEquals(payload, restored)
    }
}
