package cn.falimora.poetry.ui

import androidx.compose.runtime.Immutable
import cn.falimora.poetry.core.algorithm.GrowthTier
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.data.local.PoemEntity
import kotlin.random.Random

enum class AppTab(val label: String) {
    HOME("今天背"),
    GARDEN("陈塘诗阁"),
    RANKS("成长图鉴"),
    PARENT("家长")
}

enum class ParentSubTab(val label: String) {
    EDITOR("选诗与录诗"),
    ARCHIVE("记忆曲线档案"),
    SETTINGS("规则与云同步")
}

enum class ReciteQueueMode {
    TODAY_CHALLENGE,
    FREE_PRACTICE
}

@Immutable
data class ReciteRoute(
    val poemId: String,
    val originTab: AppTab,
    val queueMode: ReciteQueueMode,
    val challengePoemIds: List<String> = emptyList(),
    val completedInRunIds: Set<String> = emptySet()
)

enum class TodayTaskKind {
    RESCUE,
    REVIEW,
    LEARNING
}

@Immutable
data class TodayTaskItem(
    val poem: PoemEntity,
    val kind: TodayTaskKind,
    val growthTier: GrowthTier,
    val readPracticedToday: Boolean = false,
    val isGraduated: Boolean = false
)

enum class TodayHomeState {
    EMPTY_LIBRARY,
    IN_PROGRESS,
    ALL_DONE,
    QUOTA_EXHAUSTED_NO_PLAN_DONE,
    NO_TASKS_TODAY
}

enum class TodayScrollCompletionKind {
    REVIEW_DONE,
    FIRST_RECITED_DONE,
    READ_PRACTICE_DONE
}

@Immutable
data class TodayScrollItem(
    val poem: PoemEntity,
    val taskKind: TodayTaskKind,
    val isDoneToday: Boolean,
    val completionKind: TodayScrollCompletionKind? = null,
    val isGraduated: Boolean = false
)

enum class CompletionActionType {
    READ_PRACTICE,
    FIRST_RECITED,
    REVIEW_PERFECT,
    REVIEW_GOOD,
    REVIEW_FUZZY,
    REVIEW_FORGOT
}

@Immutable
data class ReciteCompletionState(
    val poemId: String,
    val poemTitle: String,
    val actionType: CompletionActionType,
    val wasGated: Boolean = false,
    val headline: String,
    val subline: String
)

@Immutable
data class ParentMathChallenge(
    val left: Int,
    val right: Int
) {
    val answer: Int get() = left * right
    val expression: String get() = "$left × $right = ?"

    companion object {
        /** 12~19 × 4~9：超出低年级九九乘法表范围，防孩子心算绕过；家长 2 秒可算 */
        fun generate(random: Random = Random.Default): ParentMathChallenge =
            ParentMathChallenge(
                left = random.nextInt(12, 20),
                right = random.nextInt(4, 10)
            )
    }
}

object ReciteFlowReducer {

    /**
     * 合并启动快照与做法 A 补位的新诗，过滤已软删除、已暂停、以及因撤销回退而离开当前队列的未完成陈旧项
     */
    fun resolveEffectiveChallengeIds(
        route: ReciteRoute,
        uiState: PoetryUiState
    ): List<String> {
        val activeMap = uiState.poems.associateBy { it.id }
        val todayQueueIds = uiState.todayQueue.map { it.poem.id }.toSet()
        val base = route.challengePoemIds.filter { id ->
            val p = activeMap[id]
            p != null && p.status != PoemStatus.PAUSED.name &&
                (id == route.poemId || id in todayQueueIds || id in route.completedInRunIds)
        }
        val newlySurfaced = uiState.todayPendingTasks
            .map { it.poem.id }
            .filter { it !in base }
        return base + newlySurfaced
    }

    /**
     * 计算结算卡中「▶ 下一首」的目标古诗 ID：
     * 1. 优先在 effectiveIds 中从当前诗之后向后找第一个未完成且仍在 todayPendingTasks 中的诗；
     * 2. 若后半段均已完成，再从头回绕到当前诗之前找；
     * 3. 均无则返回 null（触发「🏆 今日古诗全部通关！」庆祝态）。
     */
    fun resolveNextPendingPoemId(
        currentPoemId: String,
        effectiveIds: List<String>,
        completedInRunIds: Set<String>,
        todayPendingIds: Set<String>
    ): String? {
        if (effectiveIds.isEmpty()) return null
        val curIdx = effectiveIds.indexOf(currentPoemId)
        val orderedCandidates = if (curIdx >= 0) {
            effectiveIds.drop(curIdx + 1) + effectiveIds.take(curIdx)
        } else {
            effectiveIds
        }
        return orderedCandidates.firstOrNull { id ->
            id != currentPoemId && id !in completedInRunIds && id in todayPendingIds
        }
    }
}
