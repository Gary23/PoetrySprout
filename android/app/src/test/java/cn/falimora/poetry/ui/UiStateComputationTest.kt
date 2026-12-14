package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class UiStateComputationTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 19, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun poem(
        id: String,
        title: String,
        status: PoemStatus = PoemStatus.LEARNING,
        startedAtMs: Long = 1000L,
        updatedAtMs: Long = 1000L
    ): PoemEntity = PoemEntity(
        id = id,
        title = title,
        contentLines = listOf("床前明月光", "疑是地上霜"),
        pinyinLines = listOf(listOf("chuáng", "qián", "míng", "yuè", "guāng"), listOf("yí", "shì", "dì", "shàng", "shuāng")),
        status = status.name,
        subPhase = if (status == PoemStatus.ACTIVE) ActiveSubPhase.EARLY_1.name else ActiveSubPhase.NONE.name,
        startedAtMs = startedAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun log(
        id: String,
        poemId: String,
        rating: ReviewRating,
        reviewedAtMs: Long,
        revertedAtMs: Long? = null
    ): ReviewLogEntity = ReviewLogEntity(
        id = id,
        clientEventId = "evt_$id",
        poemId = poemId,
        rating = rating.name,
        reviewedAtMs = reviewedAtMs,
        beforeSnapshotJson = "{}",
        afterSnapshotJson = "{}",
        revertedAtMs = revertedAtMs
    )

    @Test
    fun `learningPoems sorted stably by startedAtMs asc then id asc`() {
        val p1 = poem("p_b", "春晓", startedAtMs = 2000L, updatedAtMs = 9999L)
        val p2 = poem("p_a", "静夜思", startedAtMs = 2000L, updatedAtMs = 1000L)
        val p3 = poem("p_c", "咏鹅", startedAtMs = 1000L, updatedAtMs = 5000L)

        val state = computeUiState(
            poems = listOf(p1, p2, p3),
            logs = emptyList(),
            settings = AppSettingsEntity(),
            now = ms(2026, 12, 14, 10),
            zone = zone
        )

        assertEquals(listOf("p_c", "p_a", "p_b"), state.learningPoems.map { it.id })
    }

    @Test
    fun `logical day cutoff 04_00 groups early morning into previous day and excludes reverted logs`() {
        val p1 = poem("p_1", "静夜思", status = PoemStatus.ACTIVE)
        val p2 = poem("p_2", "春晓", status = PoemStatus.LEARNING)
        // 2026-12-14 02:30 -> 逻辑日仍为 2026-12-13
        val now = ms(2026, 12, 14, 2, 30)

        val logs = listOf(
            log("l1", "p_1", ReviewRating.GOOD, ms(2026, 12, 13, 20, 0)),
            log("l2", "p_2", ReviewRating.READ_PRACTICE, ms(2026, 12, 14, 1, 30)),
            // 同诗同日再次正式复习，todayCompletedCount 计原始条数，todayReviewCount 按诗去重
            log("l3", "p_1", ReviewRating.PERFECT, ms(2026, 12, 14, 2, 0)),
            // 已撤销日志不计入
            log("l4", "p_1", ReviewRating.FORGOT, ms(2026, 12, 14, 2, 10), revertedAtMs = now),
            // 已软删除古诗的历史日志，热力图降级显示 "已移除古诗"
            log("l5", "p_deleted", ReviewRating.GOOD, ms(2026, 12, 10, 19, 0))
        )

        val state = computeUiState(
            poems = listOf(p1, p2),
            logs = logs,
            settings = AppSettingsEntity(dayCutoffHour = 4),
            now = now,
            zone = zone
        )

        assertEquals(LocalDate.of(2026, 12, 13), state.todayLogicalDate)
        assertEquals(3, state.todayCompletedCount)
        assertEquals(1, state.todayReviewCount)
        assertEquals(30, state.heatmap30Days.size)

        val todayBucket = state.heatmap30Days.last()
        assertEquals(LocalDate.of(2026, 12, 13), todayBucket.date)
        assertEquals(3, todayBucket.totalCount)
        assertEquals(1, todayBucket.readPracticeCount)
        assertEquals(2, todayBucket.formalReviewCount)
        assertEquals(listOf("静夜思", "春晓"), todayBucket.poemTitles)

        val dec10Bucket = state.heatmap30Days.first { it.date == LocalDate.of(2026, 12, 10) }
        assertEquals(1, dec10Bucket.totalCount)
        assertEquals(listOf("已移除古诗"), dec10Bucket.poemTitles)
    }

    @Test
    fun `activeSessionFor isolates peekCount across poems`() {
        val sess = ReciteSessionState(
            poemId = "p_1",
            assistMode = AssistMode.CLOZE,
            revealedChars = setOf(0 to 1, 0 to 2),
            sessionWeakLines = setOf(1)
        )

        assertNotNull(activeSessionFor(sess, "p_1"))
        assertEquals(2, activeSessionFor(sess, "p_1")?.peekCount)
        assertNull(activeSessionFor(sess, "p_2"))
    }
}
