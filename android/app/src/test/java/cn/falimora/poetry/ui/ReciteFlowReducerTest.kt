package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.data.local.PoemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReciteFlowReducerTest {

    private fun poem(id: String, status: PoemStatus = PoemStatus.ACTIVE): PoemEntity = PoemEntity(
        id = id,
        title = "诗_$id",
        contentLines = listOf("一二三四五"),
        pinyinLines = listOf(listOf("yi", "er", "san", "si", "wu")),
        status = status.name,
        subPhase = if (status == PoemStatus.ACTIVE) ActiveSubPhase.NORMAL.name else ActiveSubPhase.NONE.name
    )

    @Test
    fun `resolveNextPendingPoemId advances sequentially, wraps around, and returns null when all done`() {
        val ids = listOf("p1", "p2", "p3")
        val pending = setOf("p1", "p2", "p3")

        assertEquals(
            "p2",
            ReciteFlowReducer.resolveNextPendingPoemId("p1", ids, setOf("p1"), pending)
        )
        // 从中间 p2 开始，p3 已完成，应回绕找到 p1
        assertEquals(
            "p1",
            ReciteFlowReducer.resolveNextPendingPoemId("p2", ids, setOf("p2", "p3"), pending)
        )
        // 全部完成返回 null
        assertNull(
            ReciteFlowReducer.resolveNextPendingPoemId("p3", ids, setOf("p1", "p2", "p3"), pending)
        )
    }

    @Test
    fun `resolveEffectiveChallengeIds appends newly surfaced learning poem and filters paused`() {
        val p1 = poem("p1", PoemStatus.ACTIVE)
        val p2 = poem("p2", PoemStatus.PAUSED)
        val p3 = poem("p3", PoemStatus.LEARNING)
        val uiState = PoetryUiState(
            poems = listOf(p1, p2, p3),
            todayQueue = listOf(
                TodayTaskItem(p3, TodayTaskKind.LEARNING, cn.falimora.poetry.core.algorithm.PoetryScheduler.deriveGrowthTier(p3.toScheduleState()))
            ),
            todayPendingTasks = listOf(
                TodayTaskItem(p3, TodayTaskKind.LEARNING, cn.falimora.poetry.core.algorithm.PoetryScheduler.deriveGrowthTier(p3.toScheduleState()))
            )
        )
        val route = ReciteRoute(
            poemId = "p1",
            originTab = AppTab.HOME,
            queueMode = ReciteQueueMode.TODAY_CHALLENGE,
            challengePoemIds = listOf("p1", "p2"),
            completedInRunIds = setOf("p1")
        )

        val effective = ReciteFlowReducer.resolveEffectiveChallengeIds(route, uiState)
        assertEquals(listOf("p1", "p3"), effective)
    }

    @Test
    fun `cascade undo A after B completed converges without false celebration (P1-4)`() {
        // 场景：A 通关 -> B 补位 -> B 通关 -> 撤销 A（A 回到 LEARNING，B 已在今日队列外）
        val pA = poem("A", PoemStatus.LEARNING)
        val pB = poem("B", PoemStatus.ACTIVE)
        val pR = poem("R", PoemStatus.ACTIVE)
        val tierA = cn.falimora.poetry.core.algorithm.PoetryScheduler.deriveGrowthTier(pA.toScheduleState())
        val tierR = cn.falimora.poetry.core.algorithm.PoetryScheduler.deriveGrowthTier(pR.toScheduleState())

        val uiState = PoetryUiState(
            poems = listOf(pA, pB, pR),
            todayQueue = listOf(
                TodayTaskItem(pR, TodayTaskKind.REVIEW, tierR),
                TodayTaskItem(pA, TodayTaskKind.LEARNING, tierA)
            ),
            todayPendingTasks = listOf(
                TodayTaskItem(pR, TodayTaskKind.REVIEW, tierR),
                TodayTaskItem(pA, TodayTaskKind.LEARNING, tierA)
            )
        )

        val route = ReciteRoute(
            poemId = "A",
            originTab = AppTab.HOME,
            queueMode = ReciteQueueMode.TODAY_CHALLENGE,
            challengePoemIds = listOf("R", "A", "B"),
            completedInRunIds = setOf("B")
        )

        val effective = ReciteFlowReducer.resolveEffectiveChallengeIds(route, uiState)
        // B 已不在今日待办中但仍在 completedInRunIds；R 仍在待办中，应从 A 指向 R
        val next = ReciteFlowReducer.resolveNextPendingPoemId(
            currentPoemId = "A",
            effectiveIds = effective,
            completedInRunIds = route.completedInRunIds,
            todayPendingIds = uiState.todayPendingTasks.map { it.poem.id }.toSet()
        )
        assertEquals("R", next)

        // 若无其他待办，仅 A 待办且当前正停留在 A（操作态），next 为 null（无下一首），不误跳走
        val uiStateOnlyA = uiState.copy(
            todayQueue = listOf(TodayTaskItem(pA, TodayTaskKind.LEARNING, tierA)),
            todayPendingTasks = listOf(TodayTaskItem(pA, TodayTaskKind.LEARNING, tierA))
        )
        val nextOnlyA = ReciteFlowReducer.resolveNextPendingPoemId(
            currentPoemId = "A",
            effectiveIds = ReciteFlowReducer.resolveEffectiveChallengeIds(route, uiStateOnlyA),
            completedInRunIds = route.completedInRunIds,
            todayPendingIds = setOf("A")
        )
        assertNull(nextOnlyA)
    }

    @Test
    fun `multi-learning challenge queue advances sequentially across all unrecited poems`() {
        val l1 = poem("L1", PoemStatus.LEARNING)
        val l2 = poem("L2", PoemStatus.LEARNING)
        val l3 = poem("L3", PoemStatus.LEARNING)
        val tier = cn.falimora.poetry.core.algorithm.PoetryScheduler.deriveGrowthTier(l1.toScheduleState())
        val queue = listOf(
            TodayTaskItem(l1, TodayTaskKind.LEARNING, tier),
            TodayTaskItem(l2, TodayTaskKind.LEARNING, tier),
            TodayTaskItem(l3, TodayTaskKind.LEARNING, tier)
        )
        val uiState = PoetryUiState(
            poems = listOf(l1, l2, l3),
            todayQueue = queue,
            todayPendingTasks = queue
        )
        val route = ReciteRoute(
            poemId = "L1",
            originTab = AppTab.HOME,
            queueMode = ReciteQueueMode.TODAY_CHALLENGE,
            challengePoemIds = listOf("L1", "L2", "L3"),
            completedInRunIds = setOf("L1")
        )
        val effective = ReciteFlowReducer.resolveEffectiveChallengeIds(route, uiState)
        assertEquals(listOf("L1", "L2", "L3"), effective)
        assertEquals(
            "L2",
            ReciteFlowReducer.resolveNextPendingPoemId("L1", effective, setOf("L1"), setOf("L1", "L2", "L3"))
        )
    }
}
