package cn.falimora.poetry.ui

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.ForecastDay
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
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

enum class AppTab(val label: String) {
    HOME("今日背诵"),
    RECITE("背诵舞台"),
    EDITOR("词库/录诗"),
    LIBRARY("诗词书架"),
    STATS("成长设置")
}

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
    val enteredAtMs: Long = 0L
) {
    val peekCount: Int get() = revealedChars.size
}

@Immutable
data class PoetryUiState(
    val poems: List<PoemEntity> = emptyList(),
    val duePoems: List<DuePoemItem> = emptyList(),
    val visibleDuePoems: List<DuePoemItem> = emptyList(),
    val overflowDueCount: Int = 0,
    val learningPoems: List<PoemEntity> = emptyList(),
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
    val heatmap30Days: List<HeatmapDayDetail> = emptyList()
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

fun resolveRecitePoem(uiState: PoetryUiState, activeReciteId: String?): PoemEntity? {
    return uiState.poems.find { it.id == activeReciteId }
        ?: uiState.visibleDuePoems.firstOrNull()?.poem
        ?: uiState.learningPoems.firstOrNull()
        ?: uiState.duePoems.firstOrNull()?.poem
        ?: uiState.poems.firstOrNull()
}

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

    return PoetryUiState(
        poems = poems,
        duePoems = due,
        visibleDuePoems = visibleDue,
        overflowDueCount = overflowDue,
        learningPoems = learning,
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
        heatmap30Days = heatmap30Days
    )
}

class PoetryViewModel(app: Application) : AndroidViewModel(app) {
    val repository = PoetryRepository(app)
    val ttsPlayer = PoemTtsPlayer(app)

    private val _presets = MutableStateFlow<List<IndexedPresetPoem>>(emptyList())
    val presets: StateFlow<List<IndexedPresetPoem>> = _presets.asStateFlow()

    private val _currentTab = MutableStateFlow(AppTab.HOME)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _activeRecitePoemId = MutableStateFlow<String?>(null)
    val activeRecitePoemId: StateFlow<String?> = _activeRecitePoemId.asStateFlow()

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

    private fun createFreshSession(poem: PoemEntity?, poemId: String, initialAssistMode: AssistMode? = null): ReciteSessionState {
        val defaultMode = initialAssistMode ?: if (poem?.status == PoemStatus.LEARNING.name) {
            AssistMode.FULL
        } else {
            AssistMode.BLIND
        }
        return ReciteSessionState(
            poemId = poemId,
            assistMode = defaultMode,
            revealedChars = emptySet(),
            sessionWeakLines = poem?.weakLineIndices?.toSet() ?: emptySet(),
            enteredAtMs = System.currentTimeMillis()
        )
    }

    fun selectTab(tab: AppTab) {
        ttsPlayer.stop()
        _speakingLineIndex.value = -1
        if (tab == AppTab.RECITE) {
            val target = resolveRecitePoem(uiState.value, _activeRecitePoemId.value)
            if (target != null && _reciteSession.value.poemId != target.id) {
                _activeRecitePoemId.value = target.id
                _reciteSession.value = createFreshSession(target, target.id)
            }
        }
        _currentTab.value = tab
    }

    fun ensureReciteSession(poemId: String) {
        if (_reciteSession.value.poemId == poemId) return
        val poem = uiState.value.poems.find { it.id == poemId }
        _activeRecitePoemId.value = poemId
        _reciteSession.value = createFreshSession(poem, poemId)
    }

    fun openRecite(poemId: String, initialAssistMode: AssistMode? = null) {
        ttsPlayer.stop()
        _speakingLineIndex.value = -1
        _activeRecitePoemId.value = poemId
        val poem = uiState.value.poems.find { it.id == poemId }
        _reciteSession.value = createFreshSession(poem, poemId, initialAssistMode)
        _currentTab.value = AppTab.RECITE
    }

    fun switchRecitePoem(poemId: String) {
        openRecite(poemId)
    }

    /** 切换辅助模式时不清空 revealedChars，确保偷看门控防绕过 */
    fun setAssistMode(mode: AssistMode) {
        _reciteSession.value = _reciteSession.value.copy(assistMode = mode)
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

    fun importPresetAndLearn(preset: PresetPoem, openImmediately: Boolean = true) {
        viewModelScope.launch {
            val poem = repository.importPresetPoem(preset)
            _toast.value = ToastEvent("✨ 已将《${poem.title}》加入初学")
            if (openImmediately) openRecite(poem.id, AssistMode.FULL)
        }
    }

    fun createCustomPoem(
        title: String,
        dynasty: String?,
        author: String?,
        lines: List<String>,
        pinyinLines: List<List<String>>,
        translation: String?,
        tags: List<String>
    ) {
        viewModelScope.launch {
            val poem = repository.createCustomPoem(title, dynasty, author, lines, pinyinLines, translation, tags)
            _toast.value = ToastEvent("✨ 《${poem.title}》录入成功，快去初学吧！")
            openRecite(poem.id, AssistMode.FULL)
        }
    }

    fun recordReadPractice(poemId: String) {
        viewModelScope.launch {
            val sess = activeSessionFor(_reciteSession.value, poemId)
            val updated = repository.recordReadPractice(
                poemId = poemId,
                peekCount = sess?.peekCount ?: 0,
                assistMode = (sess?.assistMode ?: AssistMode.FULL).name
            ) ?: return@launch
            _toast.value = ToastEvent(
                "🌱 已记录《${updated.title}》今日熟读（累计 ${updated.learningReadDays} 天）(+1⭐)",
                undoPoemId = updated.id
            )
        }
    }

    fun markFirstRecited(poemId: String) {
        viewModelScope.launch {
            val sess = activeSessionFor(_reciteSession.value, poemId)
            val updated = repository.markFirstRecited(
                poemId = poemId,
                assistMode = (sess?.assistMode ?: AssistMode.BLIND).name,
                peekCount = sess?.peekCount ?: 0
            ) ?: return@launch
            _toast.value = ToastEvent(
                "🎉 《${updated.title}》首次背出！明日开启初生新芽巩固 (+5⭐)",
                undoPoemId = updated.id
            )
            _reciteSession.value = ReciteSessionState()
            _activeRecitePoemId.value = null
            _currentTab.value = AppTab.HOME
        }
    }

    fun submitReview(poemId: String, rating: ReviewRating, weakLines: List<Int>? = null) {
        viewModelScope.launch {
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

            val wasGated = rating != eff
            val msg = when {
                wasGated -> "💧 使用提示/偷看字格，已温柔安排《${updated.title}》明日盲背确认"
                eff == ReviewRating.PERFECT -> "🌟 《${updated.title}》脱口而出！记忆更稳固啦"
                eff == ReviewRating.GOOD -> "👍 《${updated.title}》打卡通过！继续保持"
                eff == ReviewRating.FUZZY -> "💧 已为《${updated.title}》安排明天露珠唤醒巩固"
                eff == ReviewRating.FORGOT -> "🛡️ 已为《${updated.title}》开启温柔唤醒，明天优先复习"
                else -> "打卡完成"
            }
            _toast.value = ToastEvent(msg, undoPoemId = updated.id)
            _reciteSession.value = ReciteSessionState()
            _activeRecitePoemId.value = null
            _currentTab.value = AppTab.HOME
        }
    }

    fun undoLastReview(poemId: String) {
        viewModelScope.launch {
            val ok = repository.undoLastReview(poemId)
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
        viewModelScope.launch {
            _syncing.value = true
            persistPendingServerUrl(pendingServerUrl)
            val res = repository.syncNow()
            _syncing.value = false
            _toast.value = ToastEvent(res.message)
        }
    }

    override fun onCleared() {
        ttsPlayer.release()
        super.onCleared()
    }
}
