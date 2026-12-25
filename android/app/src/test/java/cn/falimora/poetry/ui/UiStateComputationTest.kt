package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.algorithm.ScheduleState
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

    @Test
    fun `todayQueue orders rescue then review then all non-paused learning poems`() {
        val now = ms(2026, 12, 22, 10, 0)
        val duePast = ms(2026, 12, 21, 7, 0)
        val pRescue = poem("p_r", "静夜思", status = PoemStatus.ACTIVE).copy(
            subPhase = ActiveSubPhase.RECOVER.name,
            nextDueAtMs = duePast
        )
        val pReview = poem("p_v", "春晓", status = PoemStatus.ACTIVE).copy(
            subPhase = ActiveSubPhase.NORMAL.name,
            nextDueAtMs = duePast
        )
        val pLearn1 = poem("p_l1", "咏鹅", status = PoemStatus.LEARNING, startedAtMs = 1000L)
        val pLearn2 = poem("p_l2", "画", status = PoemStatus.LEARNING, startedAtMs = 2000L)
        val pPaused = poem("p_paused", "悯农", status = PoemStatus.PAUSED, startedAtMs = 500L)

        val state = computeUiState(
            poems = listOf(pReview, pLearn2, pRescue, pLearn1, pPaused),
            logs = emptyList(),
            settings = AppSettingsEntity(dailyReviewCap = 3),
            now = now,
            zone = zone
        )

        assertEquals(listOf("p_r", "p_v", "p_l1", "p_l2"), state.todayQueue.map { it.poem.id })
        assertEquals(
            listOf(TodayTaskKind.RESCUE, TodayTaskKind.REVIEW, TodayTaskKind.LEARNING, TodayTaskKind.LEARNING),
            state.todayQueue.map { it.kind }
        )
        assertEquals(0, state.todayDoneCount)
        assertEquals(4, state.todayTotalCount)

        // p_l1 首次背出转为 ACTIVE 后，p_l1 生成今日背出完成卡，p_l2 仍留在待背队列
        val pLearn1Active = pLearn1.copy(
            status = PoemStatus.ACTIVE.name,
            subPhase = ActiveSubPhase.EARLY_1.name,
            nextDueAtMs = ms(2026, 12, 23, 7, 0)
        )
        val logs = listOf(log("l_first", "p_l1", ReviewRating.FIRST_RECITED, now))
        val stateAfter = computeUiState(
            poems = listOf(pReview, pLearn2, pRescue, pLearn1Active, pPaused),
            logs = logs,
            settings = AppSettingsEntity(dailyReviewCap = 3),
            now = now,
            zone = zone
        )

        assertEquals(listOf("p_r", "p_v", "p_l2"), stateAfter.todayQueue.map { it.poem.id })
        assertEquals(1, stateAfter.todayTaskDoneCount)
        assertEquals(4, stateAfter.todayTaskTotalCount)
        assertEquals(TodayScrollCompletionKind.FIRST_RECITED_DONE, stateAfter.todayScrollItems.last().completionKind)
    }

    @Test
    fun `three learning poems with one read practice keep consistent pending, progress bar, and completion card`() {
        val now = ms(2026, 12, 24, 10, 0)
        val pLearn1 = poem("p_l1", "咏鹅", status = PoemStatus.LEARNING, startedAtMs = 1000L)
        val pLearn2 = poem("p_l2", "画", status = PoemStatus.LEARNING, startedAtMs = 2000L)
        val pLearn3 = poem("p_l3", "春晓", status = PoemStatus.LEARNING, startedAtMs = 3000L)

        // 3 首初学诗中仅 p_l1 完成今日跟读打卡
        val logs = listOf(log("l_1", "p_l1", ReviewRating.READ_PRACTICE, now))
        val state = computeUiState(
            poems = listOf(pLearn1, pLearn2, pLearn3),
            logs = logs,
            settings = AppSettingsEntity(dailyReviewCap = 3),
            now = now,
            zone = zone
        )

        assertEquals(listOf("p_l2", "p_l3"), state.todayPendingTasks.map { it.poem.id })
        assertEquals(2, state.todayPendingTasks.size)
        assertEquals(1, state.todayTaskDoneCount)
        assertEquals(3, state.todayTaskTotalCount)
        assertEquals(TodayHomeState.IN_PROGRESS, state.todayHomeState)
        assertEquals(listOf("p_l2", "p_l3", "p_l1"), state.todayScrollItems.map { it.poem.id })
        assertEquals(TodayScrollCompletionKind.READ_PRACTICE_DONE, state.todayScrollItems.last().completionKind)

        // 次日逻辑切日后，仅跟读的 p_l1 因尚未首次背出，自动回到次日待背计划
        val nextDayNow = ms(2026, 12, 25, 8, 0)
        val nextDayState = computeUiState(
            poems = listOf(pLearn1, pLearn2, pLearn3),
            logs = logs,
            settings = AppSettingsEntity(dayCutoffHour = 4),
            now = nextDayNow,
            zone = zone
        )
        assertEquals(listOf("p_l1", "p_l2", "p_l3"), nextDayState.todayPendingTasks.map { it.poem.id })
        assertEquals(0, nextDayState.todayTaskDoneCount)
        assertEquals(3, nextDayState.todayTaskTotalCount)
    }

    private fun dueSnapshotJson(
        dueMs: Long,
        subPhase: ActiveSubPhase = ActiveSubPhase.NORMAL,
        stability: Double = 10.0,
        graduatedAtMs: Long? = null
    ): String = PoetryScheduler.extractSnapshotJson(
        ScheduleState(
            status = PoemStatus.ACTIVE,
            subPhase = subPhase,
            stability = stability,
            difficulty = 5.0,
            nextDueAtMs = dueMs,
            graduatedAtMs = graduatedAtMs
        )
    )

    @Test
    fun `review only 5 poems progress from 0_5 to 5_5 and reach ALL_DONE keeping 5 completed cards`() {
        val now = ms(2026, 12, 24, 10, 0)
        val dueToday = ms(2026, 12, 24, 7, 0)
        val nextTomorrow = ms(2026, 12, 25, 7, 0)
        val initialPoems = (1..5).map { idx ->
            poem("p_$idx", "诗$idx", status = PoemStatus.ACTIVE).copy(
                subPhase = ActiveSubPhase.NORMAL.name,
                stability = 12.0,
                nextDueAtMs = dueToday
            )
        }

        val logs = mutableListOf<ReviewLogEntity>()
        val poems = initialPoems.toMutableList()

        // 0/5
        val s0 = computeUiState(poems, logs, AppSettingsEntity(dailyReviewCap = 6), now, zone)
        assertEquals(TodayHomeState.IN_PROGRESS, s0.todayHomeState)
        assertEquals(0, s0.todayTaskDoneCount)
        assertEquals(5, s0.todayTaskTotalCount)
        assertEquals(5, s0.todayScrollItems.count { !it.isDoneToday })

        // 逐一完成 1..5
        for (i in 0 until 5) {
            val target = poems[i]
            logs.add(
                log("l_$i", target.id, ReviewRating.GOOD, now + i * 1000L).copy(
                    beforeSnapshotJson = dueSnapshotJson(dueToday)
                )
            )
            poems[i] = target.copy(nextDueAtMs = nextTomorrow, stability = 20.0)

            val si = computeUiState(poems, logs, AppSettingsEntity(dailyReviewCap = 6), now, zone)
            assertEquals(i + 1, si.todayTaskDoneCount)
            assertEquals(5, si.todayTaskTotalCount)
            assertEquals(5, si.todayScrollItems.size)
            assertEquals(i + 1, si.todayScrollItems.count { it.isDoneToday })
            assertEquals(4 - i, si.todayScrollItems.count { !it.isDoneToday })
            if (i < 4) {
                assertEquals(TodayHomeState.IN_PROGRESS, si.todayHomeState)
            } else {
                assertEquals(TodayHomeState.ALL_DONE, si.todayHomeState)
                assertEquals(
                    List(5) { TodayScrollCompletionKind.REVIEW_DONE },
                    si.todayScrollItems.map { it.completionKind }
                )
            }
        }
    }

    @Test
    fun `graduated tier5 due poem completion counts toward today progress and keeps isGraduated`() {
        val now = ms(2026, 12, 24, 10, 0)
        val dueToday = ms(2026, 12, 24, 7, 0)
        val gradAt = ms(2026, 1, 1, 7, 0)
        val pTier5 = poem("p_5", "将进酒", status = PoemStatus.ACTIVE).copy(
            subPhase = ActiveSubPhase.NORMAL.name,
            stability = 120.0,
            graduatedAtMs = gradAt,
            nextDueAtMs = ms(2027, 3, 1, 7, 0)
        )
        val logs = listOf(
            log("l_5", "p_5", ReviewRating.PERFECT, now).copy(
                beforeSnapshotJson = dueSnapshotJson(dueToday, stability = 95.0, graduatedAtMs = gradAt)
            )
        )

        val state = computeUiState(listOf(pTier5), logs, AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, state.todayHomeState)
        assertEquals(1, state.todayTaskDoneCount)
        assertEquals(1, state.todayTaskTotalCount)
        val item = state.todayScrollItems.single()
        assertEquals(TodayScrollCompletionKind.REVIEW_DONE, item.completionKind)
        assertEquals(true, item.isGraduated)
    }

    @Test
    fun `non-due free practice does not count toward progress and enters QUOTA_EXHAUSTED_NO_PLAN_DONE when cap full`() {
        val now = ms(2026, 12, 24, 10, 0)
        val duePast = ms(2026, 12, 23, 7, 0)
        val futureDue = ms(2026, 12, 30, 7, 0)

        // 场景 A：无待办日对未到期诗自由练习 -> 保持 NO_TASKS_TODAY
        val pNotDue = poem("p_free", "望庐山瀑布", status = PoemStatus.ACTIVE).copy(nextDueAtMs = futureDue)
        val freeLogs = listOf(
            log("lf_1", "p_free", ReviewRating.GOOD, now).copy(
                beforeSnapshotJson = dueSnapshotJson(futureDue)
            )
        )
        val stateNoTasks = computeUiState(listOf(pNotDue), freeLogs, AppSettingsEntity(dailyReviewCap = 6), now, zone)
        assertEquals(TodayHomeState.NO_TASKS_TODAY, stateNoTasks.todayHomeState)
        assertEquals(0, stateNoTasks.todayTaskDoneCount)
        assertEquals(0, stateNoTasks.todayTaskTotalCount)

        // 场景 B：有 1 首到期诗，但配额 cap=3 被 3 首未到期自由练习占满 -> QUOTA_EXHAUSTED_NO_PLAN_DONE
        val pDue = poem("p_due", "登鹳雀楼", status = PoemStatus.ACTIVE).copy(nextDueAtMs = duePast)
        val freePoems = (1..3).map { i ->
            poem("p_f$i", "自由$i", status = PoemStatus.ACTIVE).copy(nextDueAtMs = futureDue)
        }
        val capFullLogs = (1..3).map { i ->
            log("l_f$i", "p_f$i", ReviewRating.GOOD, now + i * 100L).copy(
                beforeSnapshotJson = dueSnapshotJson(futureDue)
            )
        }
        val stateQuotaFull = computeUiState(
            poems = freePoems + pDue,
            logs = capFullLogs,
            settings = AppSettingsEntity(dailyReviewCap = 3),
            now = now,
            zone = zone
        )
        assertEquals(TodayHomeState.QUOTA_EXHAUSTED_NO_PLAN_DONE, stateQuotaFull.todayHomeState)
        assertEquals(0, stateQuotaFull.todayTaskDoneCount)
        assertEquals(0, stateQuotaFull.todayTaskTotalCount)
        assertEquals(1, stateQuotaFull.overflowDueCount)
    }

    @Test
    fun `quota overflow 10 due with cap 6 reaches 6_6 and extra 7th review does not break 6_6`() {
        val now = ms(2026, 12, 24, 10, 0)
        val dueToday = ms(2026, 12, 24, 7, 0)
        val nextTomorrow = ms(2026, 12, 25, 7, 0)

        val poems = (1..10).map { i ->
            poem("p_$i", "诗$i", status = PoemStatus.ACTIVE).copy(nextDueAtMs = dueToday)
        }.toMutableList()
        val logs = mutableListOf<ReviewLogEntity>()

        for (i in 0 until 6) {
            logs.add(
                log("l_$i", poems[i].id, ReviewRating.GOOD, now + i * 1000L).copy(
                    beforeSnapshotJson = dueSnapshotJson(dueToday)
                )
            )
            poems[i] = poems[i].copy(nextDueAtMs = nextTomorrow)
        }

        val stateAtCap = computeUiState(poems, logs, AppSettingsEntity(dailyReviewCap = 6), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, stateAtCap.todayHomeState)
        assertEquals(6, stateAtCap.todayTaskDoneCount)
        assertEquals(6, stateAtCap.todayTaskTotalCount)
        assertEquals(4, stateAtCap.overflowDueCount)

        // 通关后额外背第 7 首到期诗
        logs.add(
            log("l_6", poems[6].id, ReviewRating.GOOD, now + 7000L).copy(
                beforeSnapshotJson = dueSnapshotJson(dueToday)
            )
        )
        poems[6] = poems[6].copy(nextDueAtMs = nextTomorrow)
        val stateAfter7th = computeUiState(poems, logs, AppSettingsEntity(dailyReviewCap = 6), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, stateAfter7th.todayHomeState)
        assertEquals(6, stateAfter7th.todayTaskDoneCount)
        assertEquals(6, stateAfter7th.todayTaskTotalCount)
        assertEquals(3, stateAfter7th.overflowDueCount)
    }

    @Test
    fun `learning read practice, first recited promotion, and independent L2 completion`() {
        val now = ms(2026, 12, 24, 10, 0)
        val l1 = poem("p_l1", "咏鹅", status = PoemStatus.LEARNING, startedAtMs = 1000L)
        val l2 = poem("p_l2", "画", status = PoemStatus.LEARNING, startedAtMs = 2000L)

        // 1. 直接先背出 L2 -> L2 独立生成完成卡，L1 仍留在待背队列 (1/2)
        val l2Active = l2.copy(status = PoemStatus.ACTIVE.name, nextDueAtMs = ms(2026, 12, 25, 7, 0))
        val l2Log = listOf(log("l_l2", "p_l2", ReviewRating.FIRST_RECITED, now))
        val l2DoneState = computeUiState(listOf(l1, l2Active), l2Log, AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.IN_PROGRESS, l2DoneState.todayHomeState)
        assertEquals(1, l2DoneState.todayTaskDoneCount)
        assertEquals(2, l2DoneState.todayTaskTotalCount)
        assertEquals(listOf("p_l1", "p_l2"), l2DoneState.todayScrollItems.map { it.poem.id })
        assertEquals(TodayScrollCompletionKind.FIRST_RECITED_DONE, l2DoneState.todayScrollItems[1].completionKind)

        // 2. 正常背出 L1 后 L2 待背 -> 1/2
        val l1Active = l1.copy(status = PoemStatus.ACTIVE.name, nextDueAtMs = ms(2026, 12, 25, 7, 0))
        val normalLog = listOf(log("l_ok", "p_l1", ReviewRating.FIRST_RECITED, now))
        val promoteState = computeUiState(listOf(l1Active, l2), normalLog, AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.IN_PROGRESS, promoteState.todayHomeState)
        assertEquals(1, promoteState.todayTaskDoneCount)
        assertEquals(2, promoteState.todayTaskTotalCount)
        assertEquals(listOf("p_l2", "p_l1"), promoteState.todayScrollItems.map { it.poem.id })
        assertEquals(TodayScrollCompletionKind.FIRST_RECITED_DONE, promoteState.todayScrollItems[1].completionKind)

        // 3. L1 仅熟读，无 L2 -> ALL_DONE (READ_PRACTICE_DONE)
        val readLog = listOf(log("l_rp", "p_l1", ReviewRating.READ_PRACTICE, now))
        val readState = computeUiState(listOf(l1), readLog, AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, readState.todayHomeState)
        assertEquals(1, readState.todayTaskDoneCount)
        assertEquals(1, readState.todayTaskTotalCount)
        assertEquals(TodayScrollCompletionKind.READ_PRACTICE_DONE, readState.todayScrollItems.single().completionKind)
    }

    @Test
    fun `duplicate reviews, undo, pause, soft delete, and logical day rollover`() {
        val now = ms(2026, 12, 24, 10, 0)
        val dueToday = ms(2026, 12, 24, 7, 0)
        val nextTomorrow = ms(2026, 12, 25, 7, 0)
        val p1 = poem("p_1", "静夜思", status = PoemStatus.ACTIVE).copy(nextDueAtMs = nextTomorrow)

        // 重复打卡两次（第 2 次 before 已推到明天）-> 仍只计 1 首完成
        val log1 = log("l_1", "p_1", ReviewRating.GOOD, now).copy(beforeSnapshotJson = dueSnapshotJson(dueToday))
        val log2 = log("l_2", "p_1", ReviewRating.PERFECT, now + 5000L).copy(beforeSnapshotJson = dueSnapshotJson(nextTomorrow))
        val dupState = computeUiState(listOf(p1), listOf(log2, log1), AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, dupState.todayHomeState)
        assertEquals(1, dupState.todayTaskDoneCount)
        assertEquals(1, dupState.todayTaskTotalCount)

        // 撤销第 2 次 -> 第 1 次仍在，保留完成卡
        val undo2State = computeUiState(
            listOf(p1),
            listOf(log1, log2.copy(revertedAtMs = now + 6000L)),
            AppSettingsEntity(),
            now,
            zone
        )
        assertEquals(TodayHomeState.ALL_DONE, undo2State.todayHomeState)
        assertEquals(1, undo2State.todayTaskDoneCount)

        // 撤销第 1 次并还原 poem -> 退回待办与 IN_PROGRESS
        val undo1State = computeUiState(
            listOf(p1.copy(nextDueAtMs = dueToday)),
            listOf(log1.copy(revertedAtMs = now + 7000L)),
            AppSettingsEntity(),
            now,
            zone
        )
        assertEquals(TodayHomeState.IN_PROGRESS, undo1State.todayHomeState)
        assertEquals(0, undo1State.todayTaskDoneCount)
        assertEquals(1, undo1State.todayTaskTotalCount)

        // 暂停 -> 移出完成卡
        val pausedState = computeUiState(
            listOf(p1.copy(status = PoemStatus.PAUSED.name)),
            listOf(log1),
            AppSettingsEntity(),
            now,
            zone
        )
        assertEquals(TodayHomeState.NO_TASKS_TODAY, pausedState.todayHomeState)
        assertEquals(0, pausedState.todayTaskDoneCount)

        // 软删除（poems 中已无 p_1）-> EMPTY_LIBRARY
        val deletedState = computeUiState(emptyList(), listOf(log1), AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.EMPTY_LIBRARY, deletedState.todayHomeState)
        assertEquals(0, deletedState.todayTaskDoneCount)

        // 跨 04:00 逻辑日 -> 次日 04:05 昨日完成卡清零，进入新一天待办
        val nextDayNow = ms(2026, 12, 25, 4, 5)
        val rolloverState = computeUiState(listOf(p1), listOf(log1), AppSettingsEntity(dayCutoffHour = 4), nextDayNow, zone)
        assertEquals(TodayHomeState.IN_PROGRESS, rolloverState.todayHomeState)
        assertEquals(0, rolloverState.todayTaskDoneCount)
        assertEquals(1, rolloverState.todayTaskTotalCount)
    }

    @Test
    fun `server iso8601 v2 snapshot, legacy layer1_2 snapshot, and fail-closed invalid snapshot`() {
        val now = ms(2026, 12, 24, 10, 0)
        val p1 = poem("p_1", "静夜思", status = PoemStatus.ACTIVE).copy(nextDueAtMs = ms(2026, 12, 26, 7, 0))
        val p2 = poem("p_2", "春晓", status = PoemStatus.ACTIVE).copy(nextDueAtMs = ms(2026, 12, 26, 7, 0))
        val p3 = poem("p_3", "画", status = PoemStatus.ACTIVE).copy(nextDueAtMs = ms(2026, 12, 26, 7, 0))

        // 服务端 ISO-8601 v2 快照（2026-12-23T23:00:00Z = 北京时间 2026-12-24 07:00，当天到期）
        val serverV2Json = """
            {"schemaVersion":2,"status":"ACTIVE","subPhase":"NORMAL","stability":12.0,"difficulty":5.0,"nextDueAt":"2026-12-23T23:00:00.000Z"}
        """.trimIndent()
        // 旧版 Layer 1/2 快照（nextDueAtMs 当天到期）
        val legacyJson = """
            {"status":"ACTIVE","round":2,"ef":2.5,"nextDueAtMs":${ms(2026, 12, 24, 7, 0)}}
        """.trimIndent()
        // 损坏/空快照 -> fail-closed 不计入
        val invalidJson = "{}"

        val logs = listOf(
            log("l1", "p_1", ReviewRating.GOOD, now).copy(beforeSnapshotJson = serverV2Json),
            log("l2", "p_2", ReviewRating.GOOD, now + 100L).copy(beforeSnapshotJson = legacyJson),
            log("l3", "p_3", ReviewRating.GOOD, now + 200L).copy(beforeSnapshotJson = invalidJson)
        )

        val state = computeUiState(listOf(p1, p2, p3), logs, AppSettingsEntity(), now, zone)
        assertEquals(TodayHomeState.ALL_DONE, state.todayHomeState)
        assertEquals(2, state.todayTaskDoneCount)
        assertEquals(listOf("p_1", "p_2"), state.todayScrollItems.map { it.poem.id })
    }
}
