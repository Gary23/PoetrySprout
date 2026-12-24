package cn.falimora.poetry.ui

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.ForecastDay
import cn.falimora.poetry.core.algorithm.FsrsParams
import cn.falimora.poetry.core.algorithm.GrowthTier
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.algorithm.ScheduleState
import cn.falimora.poetry.core.tts.PoemTtsPlayer
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.IndexedPresetPoem
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.repository.PoetryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@Immutable
data class DuePoemItem(
    val poem: PoemEntity,
    val retentionPercent: Int,
    val priorityScore: Double,
    val overdueDays: Int,
    val growthTier: GrowthTier,
    val isRescue: Boolean,
    val isGraduated: Boolean,
    val stability: Double,
    val recoveryTargetS: Double?
)

@Immutable
data class HeatmapDayDetail(
    val date: LocalDate,
    val totalCount: Int,
    val readPracticeCount: Int,
    val formalReviewCount: Int,
    val poemTitles: List<String>
)

@Immutable
data class ReciteSessionState(
    val poemId: String? = null,
    val assistMode: AssistMode = AssistMode.BLIND,
    val revealedChars: Set<Pair<Int, Int>> = emptySet(),
    val sessionWeakLines: Set<Int> = emptySet(),
    val enteredAtMs: Long = 0L,
    val submitting: Boolean = false,
    val completionState: ReciteCompletionState? = null,
    val isAuthorVisible: Boolean = false,
    val didRevealAuthor: Boolean = false
) {
    val peekCount: Int get() = revealedChars.size + if (didRevealAuthor) 1 else 0

    fun changeAssistMode(mode: AssistMode) = copy(
        assistMode = mode,
        isAuthorVisible = isAuthorVisible && mode != AssistMode.BLIND
    )

    fun revealAuthor() = copy(isAuthorVisible = true, didRevealAuthor = true)
}

@Immutable
data class PoetryUiState(
    val poems: List<PoemEntity> = emptyList(),
    val duePoems: List<DuePoemItem> = emptyList(),
    val visibleDuePoems: List<DuePoemItem> = emptyList(),
    val overflowDueCount: Int = 0,
    val learningPoems: List<PoemEntity> = emptyList(),
    val todayQueue: List<TodayTaskItem> = emptyList(),
    val todayPendingTasks: List<TodayTaskItem> = emptyList(),
    val todayDoneCount: Int = 0,
    val todayTotalCount: Int = 0,
    val todayReadPracticePoemIds: Set<String> = emptySet(),
    val todayActionedPoemIds: Set<String> = emptySet(),
    val forecast7Days: List<ForecastDay> = emptyList(),
    val avgNext3Days: Double = 0.0,
    val validLogs: List<ReviewLogEntity> = emptyList(),
    val settings: AppSettingsEntity = AppSettingsEntity(),
    val todayLogicalDate: LocalDate = LocalDate.now(),
    val todayCompletedCount: Int = 0,
    val todayReviewCount: Int = 0,
    val remainingQuota: Int = 6,
    val graduatedCount: Int = 0,
    val activeCount: Int = 0,
    val recoveringCount: Int = 0,
    val leechPoems: List<PoemEntity> = emptyList(),
    val heatmap30Days: List<HeatmapDayDetail> = emptyList(),
    // P1-1：首页今日进度与完成卡纯 UI 派生字段
    val todayScrollItems: List<TodayScrollItem> = emptyList(),
    val todayTaskDoneCount: Int = 0,
    val todayTaskTotalCount: Int = 0,
    val todayHomeState: TodayHomeState = TodayHomeState.EMPTY_LIBRARY
)

@Immutable
data class ToastEvent(
    val message: String,
    val undoPoemId: String? = null
)

private val FORMAL_RATINGS = setOf(
    ReviewRating.PERFECT.name,
    ReviewRating.GOOD.name,
    ReviewRating.FUZZY.name,
    ReviewRating.FORGOT.name
)

internal fun activeSessionFor(session: ReciteSessionState, poemId: String): ReciteSessionState? =
    session.takeIf { it.poemId == poemId }

internal fun computeUiState(
    poems: List<PoemEntity>,
    logs: List<ReviewLogEntity>,
    settings: AppSettingsEntity,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): PoetryUiState {
    val cfg = AlgoConfig(
        dayCutoffHour = settings.dayCutoffHour,
        targetRetention = settings.targetRetention,
        maxIntervalDays = settings.maxIntervalDays
    )
    val todayDate = PoetryScheduler.toLogicalDate(now, cfg.dayCutoffHour, zone)

    val scheduleStates = ArrayList<ScheduleState>(poems.size)
    val due = ArrayList<DuePoemItem>()
    val learning = ArrayList<PoemEntity>()
    val leechCandidates = ArrayList<PoemEntity>()
    val poemTitleMap = HashMap<String, String>(poems.size)

    var graduatedCount = 0
    var activeCount = 0
    var recoveringCount = 0

    for (p in poems) {
        poemTitleMap[p.id] = p.title
        val st = p.toScheduleState()
        scheduleStates.add(st)

        if (p.status == PoemStatus.LEARNING.name) {
            learning.add(p)
        } else if (p.status == PoemStatus.ACTIVE.name) {
            activeCount++
            if (st.graduatedAtMs != null) graduatedCount++
            if (st.subPhase == ActiveSubPhase.RECOVER) recoveringCount++
        }
        if (p.isLeech) {
            leechCandidates.add(p)
        }

        if (PoetryScheduler.isDueToday(st, now, cfg)) {
            val overdue = st.nextDueAtMs?.let {
                maxOf(0, PoetryScheduler.diffNaturalDays(it, now, cfg.dayCutoffHour, zone))
            } ?: 0
            due.add(
                DuePoemItem(
                    poem = p,
                    retentionPercent = PoetryScheduler.estimateRetentionPercent(st, now, cfg),
                    priorityScore = PoetryScheduler.computePriorityScore(st, now, cfg),
                    overdueDays = overdue,
                    growthTier = PoetryScheduler.deriveGrowthTier(st),
                    isRescue = st.subPhase == ActiveSubPhase.RECOVER,
                    isGraduated = st.graduatedAtMs != null,
                    stability = st.stability,
                    recoveryTargetS = st.recoveryTargetS
                )
            )
        }
    }

    due.sortByDescending { it.priorityScore }
    learning.sortWith(compareBy<PoemEntity> { it.startedAtMs }.thenBy { it.id })
    leechCandidates.sortWith(
        compareByDescending<PoemEntity> { it.lapseStreak }
            .thenByDescending { it.totalLapses }
            .thenBy { it.id }
    )
    val leechPoems = leechCandidates.take(6)

    val forecast = PoetryScheduler.buildForecast(scheduleStates, 7, now, cfg)
    val avg3 = if (forecast.size >= 3) {
        (forecast[0].count + forecast[1].count + forecast[2].count) / 3.0
    } else 0.0

    val startDate = todayDate.minusDays(29)
    var todayCompletedCount = 0
    val todayFormalPoemIds = HashSet<String>()
    val todayReadPracticePoemIds = HashSet<String>()
    val todayActionedPoemIds = HashSet<String>()

    class DayBucket {
        var total = 0
        var readPractice = 0
        var formal = 0
        val titles = LinkedHashSet<String>()
    }

    val buckets = HashMap<LocalDate, DayBucket>(32)
    for (log in logs) {
        if (log.revertedAtMs != null) continue
        val logDate = PoetryScheduler.toLogicalDate(log.reviewedAtMs, cfg.dayCutoffHour, zone)
        if (logDate == todayDate) {
            todayCompletedCount++
            todayActionedPoemIds.add(log.poemId)
            if (log.rating == ReviewRating.READ_PRACTICE.name) {
                todayReadPracticePoemIds.add(log.poemId)
            }
            if (log.rating in FORMAL_RATINGS) {
                todayFormalPoemIds.add(log.poemId)
            }
        }
        if (!logDate.isBefore(startDate) && !logDate.isAfter(todayDate)) {
            val b = buckets.getOrPut(logDate) { DayBucket() }
            b.total++
            if (log.rating == ReviewRating.READ_PRACTICE.name) {
                b.readPractice++
            } else {
                b.formal++
            }
            b.titles.add(poemTitleMap[log.poemId] ?: "已移除古诗")
        }
    }

    val heatmap30Days = (0L until 30L).map { offset ->
        val d = startDate.plusDays(offset)
        val b = buckets[d]
        if (b == null) {
            HeatmapDayDetail(
                date = d,
                totalCount = 0,
                readPracticeCount = 0,
                formalReviewCount = 0,
                poemTitles = emptyList()
            )
        } else {
            HeatmapDayDetail(
                date = d,
                totalCount = b.total,
                readPracticeCount = b.readPractice,
                formalReviewCount = b.formal,
                poemTitles = b.titles.toList()
            )
        }
    }

    val todayReviewCount = todayFormalPoemIds.size
    val remainingQuota = PoetryScheduler.remainingReviewQuota(settings.dailyReviewCap, todayReviewCount)
    val visibleDue = due.take(remainingQuota)
    val overflowDue = (due.size - visibleDue.size).coerceAtLeast(0)

    // 做法 A：到期复习队列 + 仅 1 首最早加入的 LEARNING 主学新诗
    val dueTasks = visibleDue.map { item ->
        TodayTaskItem(
            poem = item.poem,
            kind = if (item.isRescue) TodayTaskKind.RESCUE else TodayTaskKind.REVIEW,
            growthTier = item.growthTier,
            readPracticedToday = false,
            isGraduated = item.isGraduated
        )
    }
    val primaryLearnTask = learning.firstOrNull()?.let { firstLearn ->
        TodayTaskItem(
            poem = firstLearn,
            kind = TodayTaskKind.LEARNING,
            growthTier = PoetryScheduler.deriveGrowthTier(firstLearn.toScheduleState()),
            readPracticedToday = firstLearn.id in todayReadPracticePoemIds,
            isGraduated = false
        )
    }
    val todayQueue = if (primaryLearnTask != null) dueTasks + primaryLearnTask else dueTasks
    val todayPendingTasks = todayQueue.filterNot { it.kind == TodayTaskKind.LEARNING && it.readPracticedToday }
    // P1-2：严格按今日队列内口径计算分母与已完成数
    val todayDoneCount = todayQueue.count { it.poem.id in todayActionedPoemIds }
    val todayTotalCount = todayQueue.size

    // P1-1：首页今日诗卷进度、完成卡与 5 态纯函数派生（不改变既有队列与配额逻辑）
    val poemMap = poems.associateBy { it.id }
    val validTodayLogs = logs
        .asSequence()
        .filter {
            it.revertedAtMs == null &&
                PoetryScheduler.toLogicalDate(it.reviewedAtMs, cfg.dayCutoffHour, zone) == todayDate
        }
        .sortedWith(compareBy<ReviewLogEntity> { it.reviewedAtMs }.thenBy { it.id })
        .toList()

    val completedReviewItems = ArrayList<TodayScrollItem>()
    val firstFormalLogsByPoem = validTodayLogs
        .asSequence()
        .filter { it.rating in FORMAL_RATINGS }
        .distinctBy { it.poemId }
        .toList()
    for ((slotIndex, firstLog) in firstFormalLogsByPoem.withIndex()) {
        if (slotIndex >= settings.dailyReviewCap) break
        val before = PoetryScheduler.parseSnapshotForUndo(firstLog.beforeSnapshotJson) ?: continue
        if (!PoetryScheduler.isDueToday(before, now, cfg, zone)) continue
        val currentPoem = poemMap[firstLog.poemId] ?: continue
        if (currentPoem.status == PoemStatus.PAUSED.name) continue
        completedReviewItems.add(
            TodayScrollItem(
                poem = currentPoem,
                taskKind = if (before.subPhase == ActiveSubPhase.RECOVER) {
                    TodayTaskKind.RESCUE
                } else {
                    TodayTaskKind.REVIEW
                },
                isDoneToday = true,
                completionKind = TodayScrollCompletionKind.REVIEW_DONE,
                isGraduated = currentPoem.graduatedAtMs != null ||
                    currentPoem.stability >= FsrsParams.GRADUATION_S
            )
        )
    }

    val completedFirstRecitedItems = ArrayList<TodayScrollItem>()
    val firstRecitedLogsByPoem = validTodayLogs
        .asSequence()
        .filter { it.rating == ReviewRating.FIRST_RECITED.name }
        .distinctBy { it.poemId }
        .toList()
    for (firstLog in firstRecitedLogsByPoem) {
        val currentPoem = poemMap[firstLog.poemId] ?: continue
        if (currentPoem.status == PoemStatus.PAUSED.name) continue
        val before = PoetryScheduler.parseSnapshotForUndo(firstLog.beforeSnapshotJson)
        if (before?.status == PoemStatus.ACTIVE || before?.status == PoemStatus.PAUSED) continue
        val hasEarlierLearning = learning.any { other ->
            other.id != currentPoem.id &&
                other.startedAtMs <= firstLog.reviewedAtMs &&
                (other.startedAtMs < currentPoem.startedAtMs ||
                    (other.startedAtMs == currentPoem.startedAtMs && other.id < currentPoem.id))
        }
        if (hasEarlierLearning) continue
        completedFirstRecitedItems.add(
            TodayScrollItem(
                poem = currentPoem,
                taskKind = TodayTaskKind.LEARNING,
                isDoneToday = true,
                completionKind = TodayScrollCompletionKind.FIRST_RECITED_DONE,
                isGraduated = false
            )
        )
    }

    val completedReadPracticeItem = if (primaryLearnTask != null && primaryLearnTask.readPracticedToday) {
        TodayScrollItem(
            poem = primaryLearnTask.poem,
            taskKind = TodayTaskKind.LEARNING,
            isDoneToday = true,
            completionKind = TodayScrollCompletionKind.READ_PRACTICE_DONE,
            isGraduated = false
        )
    } else {
        null
    }

    val pendingItems = todayPendingTasks.map { task ->
        TodayScrollItem(
            poem = task.poem,
            taskKind = task.kind,
            isDoneToday = false,
            completionKind = null,
            isGraduated = task.isGraduated
        )
    }
    val pendingIds = pendingItems.mapTo(HashSet()) { it.poem.id }
    val completedItems = (completedReviewItems + completedFirstRecitedItems + listOfNotNull(completedReadPracticeItem))
        .distinctBy { it.poem.id }
        .filter { it.poem.id !in pendingIds }
    val todayScrollItems = pendingItems + completedItems
    val todayTaskDoneCount = completedItems.size
    val todayTaskTotalCount = todayScrollItems.size
    val todayHomeState = when {
        poems.isEmpty() -> TodayHomeState.EMPTY_LIBRARY
        todayPendingTasks.isNotEmpty() -> TodayHomeState.IN_PROGRESS
        todayTaskDoneCount > 0 -> TodayHomeState.ALL_DONE
        overflowDue > 0 -> TodayHomeState.QUOTA_EXHAUSTED_NO_PLAN_DONE
        else -> TodayHomeState.NO_TASKS_TODAY
    }

    return PoetryUiState(
        poems = poems,
        duePoems = due,
        visibleDuePoems = visibleDue,
        overflowDueCount = overflowDue,
        learningPoems = learning,
        todayQueue = todayQueue,
        todayPendingTasks = todayPendingTasks,
        todayDoneCount = todayDoneCount,
        todayTotalCount = todayTotalCount,
        todayReadPracticePoemIds = todayReadPracticePoemIds,
        todayActionedPoemIds = todayActionedPoemIds,
        forecast7Days = forecast,
        avgNext3Days = avg3,
        validLogs = logs,
        settings = settings,
        todayLogicalDate = todayDate,
        todayCompletedCount = todayCompletedCount,
        todayReviewCount = todayReviewCount,
        remainingQuota = remainingQuota,
        graduatedCount = graduatedCount,
        activeCount = activeCount,
        recoveringCount = recoveringCount,
        leechPoems = leechPoems,
        heatmap30Days = heatmap30Days,
        todayScrollItems = todayScrollItems,
        todayTaskDoneCount = todayTaskDoneCount,
        todayTaskTotalCount = todayTaskTotalCount,
        todayHomeState = todayHomeState
    )
}

class PoetryViewModel(app: Application) : AndroidViewModel(app) {
    val repository = PoetryRepository(app)
    val ttsPlayer = PoemTtsPlayer(app)

    private val _presets = MutableStateFlow<List<IndexedPresetPoem>>(emptyList())
    val presets: StateFlow<List<IndexedPresetPoem>> = _presets.asStateFlow()

    private val _currentTab = MutableStateFlow(AppTab.HOME)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _parentSubTab = MutableStateFlow(ParentSubTab.EDITOR)
    val parentSubTab: StateFlow<ParentSubTab> = _parentSubTab.asStateFlow()

    private val _reciteRoute = MutableStateFlow<ReciteRoute?>(null)
    val reciteRoute: StateFlow<ReciteRoute?> = _reciteRoute.asStateFlow()

    private val _isParentUnlocked = MutableStateFlow(false)
    val isParentUnlocked: StateFlow<Boolean> = _isParentUnlocked.asStateFlow()

    private val _showParentGateDialog = MutableStateFlow(false)
    val showParentGateDialog: StateFlow<Boolean> = _showParentGateDialog.asStateFlow()

    private val _parentGateChallenge = MutableStateFlow(ParentMathChallenge.generate())
    val parentGateChallenge: StateFlow<ParentMathChallenge> = _parentGateChallenge.asStateFlow()

    private val _parentGateWrongAttempts = MutableStateFlow(0)
    val parentGateWrongAttempts: StateFlow<Int> = _parentGateWrongAttempts.asStateFlow()

    private val _parentGateCooldownUntilMs = MutableStateFlow(0L)
    val parentGateCooldownUntilMs: StateFlow<Long> = _parentGateCooldownUntilMs.asStateFlow()

    private var backgroundedAtMs: Long? = null

    private val _reciteSession = MutableStateFlow(ReciteSessionState())
    val reciteSession: StateFlow<ReciteSessionState> = _reciteSession.asStateFlow()

    private val _speakingLineIndex = MutableStateFlow(-1)
    val speakingLineIndex: StateFlow<Int> = _speakingLineIndex.asStateFlow()

    private val _toast = MutableStateFlow<ToastEvent?>(null)
    val toast: StateFlow<ToastEvent?> = _toast.asStateFlow()

    private val _cloudEmail = MutableStateFlow(repository.getLoggedInEmail())
    val cloudEmail: StateFlow<String?> = _cloudEmail.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _logicalDayTick = MutableStateFlow(0L)

    val uiState: StateFlow<PoetryUiState> = combine(
        repository.poemsFlow,
        repository.validLogsFlow,
        repository.settingsFlow,
        _logicalDayTick
    ) { poems, logs, settings, _ ->
        computeUiState(poems, logs, settings, now = System.currentTimeMillis())
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PoetryUiState())

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
        }
        viewModelScope.launch {
            _presets.value = repository.loadPresetCatalog()
        }
    }

    fun refreshLogicalDateIfNeeded() {
        val currentState = uiState.value
        val realToday = PoetryScheduler.toLogicalDate(
            System.currentTimeMillis(),
            currentState.settings.dayCutoffHour
        )
        if (realToday != currentState.todayLogicalDate) {
            _logicalDayTick.value += 1
        }
    }

    private fun createFreshSession(poem: PoemEntity?, poemId: String): ReciteSessionState =
        ReciteSessionState(
            poemId = poemId,
            sessionWeakLines = poem?.weakLineIndices?.toSet().orEmpty(),
            enteredAtMs = System.currentTimeMillis()
        )

    fun selectTab(tab: AppTab) {
        stopSpeaking()
        if (tab != AppTab.PARENT) {
            _isParentUnlocked.value = false
        }
        _currentTab.value = tab
    }

    fun selectParentSubTab(subTab: ParentSubTab) {
        stopSpeaking()
        _parentSubTab.value = subTab
    }

    fun requestEnterParent() {
        stopSpeaking()
        if (!uiState.value.settings.parentGateEnabled || _isParentUnlocked.value) {
            _currentTab.value = AppTab.PARENT
        } else {
            _parentGateChallenge.value = ParentMathChallenge.generate()
            _showParentGateDialog.value = true
        }
    }

    fun dismissParentGate() {
        _showParentGateDialog.value = false
    }

    fun submitParentGateAnswer(input: Int): Boolean {
        val now = System.currentTimeMillis()
        if (_parentGateCooldownUntilMs.value > 0L) {
            if (now < _parentGateCooldownUntilMs.value) {
                return false
            }
            _parentGateCooldownUntilMs.value = 0L
        }
        if (input == _parentGateChallenge.value.answer) {
            _parentGateWrongAttempts.value = 0
            _parentGateCooldownUntilMs.value = 0L
            _isParentUnlocked.value = true
            _showParentGateDialog.value = false
            _currentTab.value = AppTab.PARENT
            return true
        }
        val attempts = _parentGateWrongAttempts.value + 1
        if (attempts >= 3) {
            _parentGateWrongAttempts.value = 0
            _parentGateCooldownUntilMs.value = now + 30_000L
        } else {
            _parentGateWrongAttempts.value = attempts
        }
        _parentGateChallenge.value = ParentMathChallenge.generate()
        return false
    }

    fun lockParentSpace() {
        stopSpeaking()
        _isParentUnlocked.value = false
        _currentTab.value = AppTab.HOME
    }

    fun onAppBackgrounded() {
        stopSpeaking()
        backgroundedAtMs = System.currentTimeMillis()
    }

    fun onAppResumed() {
        refreshLogicalDateIfNeeded()
        val bgAt = backgroundedAtMs
        backgroundedAtMs = null
        if (bgAt != null &&
            System.currentTimeMillis() - bgAt > 60_000L &&
            _reciteRoute.value == null &&
            _currentTab.value == AppTab.PARENT &&
            uiState.value.settings.parentGateEnabled
        ) {
            _isParentUnlocked.value = false
            _currentTab.value = AppTab.HOME
        }
    }

    fun startTodayChallenge(startPoemId: String? = null) {
        val state = uiState.value
        val queueIds = state.todayQueue.map { it.poem.id }
        if (queueIds.isEmpty()) return
        val targetId = startPoemId?.takeIf { id -> state.poems.any { it.id == id } }
            ?: state.todayPendingTasks.firstOrNull()?.poem?.id
            ?: queueIds.first()
        val preCompleted = state.todayQueue
            .filter { it.kind == TodayTaskKind.LEARNING && it.readPracticedToday }
            .map { it.poem.id }
            .toSet()
        stopSpeaking()
        val targetPoem = state.poems.find { it.id == targetId }
        _reciteRoute.value = ReciteRoute(
            poemId = targetId,
            originTab = AppTab.HOME,
            queueMode = ReciteQueueMode.TODAY_CHALLENGE,
            challengePoemIds = queueIds,
            completedInRunIds = preCompleted
        )
        _reciteSession.value = createFreshSession(targetPoem, targetId)
    }

    fun openFreePractice(poemId: String, originTab: AppTab) {
        val targetPoem = uiState.value.poems.find { it.id == poemId } ?: return
        stopSpeaking()
        _reciteRoute.value = ReciteRoute(
            poemId = poemId,
            originTab = originTab,
            queueMode = ReciteQueueMode.FREE_PRACTICE
        )
        _reciteSession.value = createFreshSession(targetPoem, poemId)
    }

    fun switchRecitePoemInRun(targetPoemId: String) {
        val route = _reciteRoute.value ?: return
        val targetPoem = uiState.value.poems.find { it.id == targetPoemId } ?: return
        stopSpeaking()
        _reciteRoute.value = route.copy(poemId = targetPoemId)
        _reciteSession.value = createFreshSession(targetPoem, targetPoemId)
    }

    fun exitRecite() {
        stopSpeaking()
        val route = _reciteRoute.value
        val comp = _reciteSession.value.completionState
        if (comp != null) {
            _toast.value = ToastEvent("已完成《${comp.poemTitle}》打卡", undoPoemId = comp.poemId)
        }
        _reciteRoute.value = null
        _reciteSession.value = ReciteSessionState()
        if (route != null) {
            _currentTab.value = route.originTab
            if (route.originTab != AppTab.PARENT) {
                _isParentUnlocked.value = false
            }
        }
    }

    /** 切换辅助模式时不清空 revealedChars，确保偷看门控防绕过 */
    fun setAssistMode(mode: AssistMode) {
        _reciteSession.update { it.changeAssistMode(mode) }
    }

    fun revealReciteAuthor(poemId: String) {
        _reciteSession.update { session ->
            if (session.poemId == poemId) session.revealAuthor() else session
        }
    }

    fun toggleRevealChar(lineIdx: Int, charIdx: Int) {
        val curr = _reciteSession.value.revealedChars
        val key = lineIdx to charIdx
        val next = if (key in curr) curr - key else curr + key
        _reciteSession.value = _reciteSession.value.copy(revealedChars = next)
    }

    fun toggleSessionWeakLine(lineIdx: Int) {
        val curr = _reciteSession.value.sessionWeakLines
        val next = if (lineIdx in curr) curr - lineIdx else curr + lineIdx
        _reciteSession.value = _reciteSession.value.copy(sessionWeakLines = next)
    }

    fun clearToast() {
        _toast.value = null
    }

    fun importPresetAndLearn(preset: PresetPoem, openImmediately: Boolean = false) {
        viewModelScope.launch {
            val poem = repository.importPresetPoem(preset)
            _toast.value = ToastEvent("✨ 已将《${poem.title}》加入学习计划")
            if (openImmediately) openFreePractice(poem.id, AppTab.PARENT)
        }
    }

    fun createCustomPoem(
        title: String,
        dynasty: String?,
        author: String?,
        lines: List<String>,
        pinyinLines: List<List<String>>,
        translation: String?,
        tags: List<String>,
        openImmediately: Boolean = false
    ) {
        viewModelScope.launch {
            val poem = repository.createCustomPoem(title, dynasty, author, lines, pinyinLines, translation, tags)
            _toast.value = ToastEvent("✨ 《${poem.title}》录入成功，已加入学习计划！")
            if (openImmediately) openFreePractice(poem.id, AppTab.PARENT)
        }
    }

    fun recordReadPractice(poemId: String) {
        val sessSnapshot = _reciteSession.value
        if (sessSnapshot.submitting || sessSnapshot.completionState?.poemId == poemId) return
        viewModelScope.launch {
            _reciteSession.update { it.copy(submitting = true) }
            try {
                val sess = activeSessionFor(_reciteSession.value, poemId)
                val updated = repository.recordReadPractice(
                    poemId = poemId,
                    peekCount = sess?.peekCount ?: 0,
                    assistMode = (sess?.assistMode ?: AssistMode.FULL).name
                ) ?: return@launch
                stopSpeaking()
                val completion = ReciteCompletionState(
                    poemId = updated.id,
                    poemTitle = updated.title,
                    actionType = CompletionActionType.READ_PRACTICE,
                    headline = "《${updated.title}》今天读得很认真！",
                    subline = "已记录今日熟读（累计 ${updated.learningReadDays} 天）"
                )
                if (_reciteRoute.value?.poemId == updated.id) {
                    _reciteSession.update { it.copy(completionState = completion) }
                    _reciteRoute.update { route ->
                        route?.copy(completedInRunIds = route.completedInRunIds + updated.id)
                    }
                } else {
                    _toast.value = ToastEvent("📖 已记录《${updated.title}》今日熟读", undoPoemId = updated.id)
                }
            } finally {
                _reciteSession.update { it.copy(submitting = false) }
            }
        }
    }

    fun markFirstRecited(poemId: String) {
        val sessSnapshot = _reciteSession.value
        if (sessSnapshot.submitting || sessSnapshot.completionState?.poemId == poemId) return
        viewModelScope.launch {
            _reciteSession.update { it.copy(submitting = true) }
            try {
                val sess = activeSessionFor(_reciteSession.value, poemId)
                val updated = repository.markFirstRecited(
                    poemId = poemId,
                    assistMode = (sess?.assistMode ?: AssistMode.BLIND).name,
                    peekCount = sess?.peekCount ?: 0
                ) ?: return@launch
                stopSpeaking()
                val completion = ReciteCompletionState(
                    poemId = updated.id,
                    poemTitle = updated.title,
                    actionType = CompletionActionType.FIRST_RECITED,
                    headline = "哇！《${updated.title}》能自己背出来啦！",
                    subline = "点亮「一阶·灵珠初醒」，明天早 07:00 开始巩固"
                )
                if (_reciteRoute.value?.poemId == updated.id) {
                    _reciteSession.update { it.copy(completionState = completion) }
                    _reciteRoute.update { route ->
                        route?.copy(completedInRunIds = route.completedInRunIds + updated.id)
                    }
                } else {
                    _toast.value = ToastEvent("🎉 《${updated.title}》首次背出！明天继续巩固", undoPoemId = updated.id)
                }
            } finally {
                _reciteSession.update { it.copy(submitting = false) }
            }
        }
    }

    fun submitReview(poemId: String, rating: ReviewRating, weakLines: List<Int>? = null) {
        val sessSnapshot = _reciteSession.value
        if (sessSnapshot.submitting || sessSnapshot.completionState?.poemId == poemId) return
        viewModelScope.launch {
            _reciteSession.update { it.copy(submitting = true) }
            try {
                val sess = activeSessionFor(_reciteSession.value, poemId)
                val mode = sess?.assistMode ?: AssistMode.BLIND
                val peek = sess?.peekCount ?: 0
                val finalWeakLines = weakLines ?: sess?.sessionWeakLines?.toList() ?: emptyList()

                val eff = PoetryScheduler.resolveEffectiveRating(rating, mode, peek)
                val updated = repository.submitReview(
                    poemId = poemId,
                    rating = rating,
                    assistMode = mode.name,
                    peekCount = peek,
                    weakLines = finalWeakLines
                ) ?: return@launch

                stopSpeaking()
                val wasGated = rating != eff
                val (actionType, headline, subline) = when {
                    wasGated -> Triple(
                        CompletionActionType.REVIEW_FUZZY,
                        "《${updated.title}》练得不错哦！",
                        "用了小提示，明天不看字再试一次吧"
                    )
                    eff == ReviewRating.PERFECT -> Triple(
                        CompletionActionType.REVIEW_PERFECT,
                        "太厉害了！《${updated.title}》一下子就背出来了！",
                        "记得很牢，真棒！"
                    )
                    eff == ReviewRating.GOOD -> Triple(
                        CompletionActionType.REVIEW_GOOD,
                        "很稳哦！《${updated.title}》顺利过关！",
                        "继续保持这个节奏"
                    )
                    eff == ReviewRating.FUZZY -> Triple(
                        CompletionActionType.REVIEW_FUZZY,
                        "《${updated.title}》再提醒巩固一下就牢啦！",
                        "明天再来轻松看一眼"
                    )
                    else -> Triple(
                        CompletionActionType.REVIEW_FORGOT,
                        "没关系，《${updated.title}》已经帮你记好啦",
                        "明天优先温柔复习一遍"
                    )
                }
                val completion = ReciteCompletionState(
                    poemId = updated.id,
                    poemTitle = updated.title,
                    actionType = actionType,
                    wasGated = wasGated,
                    headline = headline,
                    subline = subline
                )
                if (_reciteRoute.value?.poemId == updated.id) {
                    _reciteSession.update { it.copy(completionState = completion) }
                    _reciteRoute.update { route ->
                        route?.copy(completedInRunIds = route.completedInRunIds + updated.id)
                    }
                } else {
                    _toast.value = ToastEvent(headline, undoPoemId = updated.id)
                }
            } finally {
                _reciteSession.update { it.copy(submitting = false) }
            }
        }
    }

    fun undoFromRecite(poemId: String) {
        if (_reciteSession.value.submitting) return
        viewModelScope.launch {
            _reciteSession.update { it.copy(submitting = true) }
            try {
                val restored = repository.undoLastReview(poemId)
                if (restored != null) {
                    val todayQueueIds = uiState.value.todayQueue.map { it.poem.id }.toSet()
                    _reciteRoute.update { route ->
                        if (route == null) return@update null
                        val nextCompleted = route.completedInRunIds - poemId
                        val nextChallenge = route.challengePoemIds.filter { id ->
                            id == poemId || id in nextCompleted || id in todayQueueIds
                        }
                        route.copy(
                            challengePoemIds = nextChallenge,
                            completedInRunIds = nextCompleted
                        )
                    }
                    _reciteSession.value = createFreshSession(restored, poemId)
                    _toast.value = ToastEvent("已无损撤销上一次打卡")
                } else {
                    _toast.value = ToastEvent("没有可撤销的打卡记录")
                }
            } finally {
                _reciteSession.update { it.copy(submitting = false) }
            }
        }
    }

    fun undoLastReview(poemId: String) {
        viewModelScope.launch {
            val ok = repository.undoLastReview(poemId) != null
            _toast.value = ToastEvent(if (ok) "已无损撤销上一次打卡" else "没有可撤销的打卡记录")
        }
    }

    fun togglePause(poemId: String) {
        viewModelScope.launch {
            repository.togglePause(poemId)
            _toast.value = ToastEvent("已切换古诗排期状态")
        }
    }

    fun deletePoem(poemId: String) {
        viewModelScope.launch {
            repository.softDeletePoem(poemId)
            _toast.value = ToastEvent("已删除该古诗")
        }
    }

    fun speakPoem(poem: PoemEntity) {
        val speed = uiState.value.settings.ttsSpeed
        ttsPlayer.speakPoem(
            title = poem.title,
            author = poem.author,
            lines = poem.contentLines,
            speed = speed,
            onLineChanged = { _speakingLineIndex.value = it },
            onFinished = { _speakingLineIndex.value = -1 }
        )
    }

    fun stopSpeaking() {
        ttsPlayer.stop()
        _speakingLineIndex.value = -1
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            repository.updateSettings(transform)
        }
    }

    private suspend fun persistPendingServerUrl(pendingServerUrl: String?) {
        val trimmed = pendingServerUrl?.trim()?.trimEnd('/')
        if (!trimmed.isNullOrEmpty() && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))) {
            repository.updateSettings {
                if (it.serverBaseUrl != trimmed) it.copy(serverBaseUrl = trimmed) else it
            }
        }
    }

    fun cloudLogin(email: String, password: String, register: Boolean, pendingServerUrl: String? = null) {
        viewModelScope.launch {
            persistPendingServerUrl(pendingServerUrl)
            val res = repository.loginOrRegisterCloud(email, password, register)
            _cloudEmail.value = repository.getLoggedInEmail()
            _toast.value = ToastEvent(res.message)
            if (res.ok) syncCloudNow()
        }
    }

    fun cloudLogout() {
        repository.logoutCloud()
        _cloudEmail.value = null
        _toast.value = ToastEvent("已退出云端账号，本地数据完整保留")
    }

    fun syncCloudNow(pendingServerUrl: String? = null) {
        if (!_syncing.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                persistPendingServerUrl(pendingServerUrl)
                val res = repository.syncNow()
                _cloudEmail.value = repository.getLoggedInEmail()
                _toast.value = ToastEvent(res.message)
            } finally {
                _syncing.value = false
            }
        }
    }

    override fun onCleared() {
        ttsPlayer.release()
        super.onCleared()
    }
}
