package cn.falimora.poetry.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.ForecastDay
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.tts.PoemTtsPlayer
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.repository.PoetryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    HOME("今日背诵"),
    RECITE("背诵舞台"),
    EDITOR("词库/录诗"),
    LIBRARY("诗词书架"),
    STATS("成长设置")
}

data class DuePoemItem(
    val poem: PoemEntity,
    val retentionPercent: Int,
    val priorityScore: Double,
    val overdueDays: Int
)

data class ReciteSessionState(
    val poemId: String? = null,
    val assistMode: AssistMode = AssistMode.BLIND,
    val revealedChars: Set<Pair<Int, Int>> = emptySet(),
    val sessionWeakLines: Set<Int> = emptySet(),
    val enteredAtMs: Long = 0L
) {
    val peekCount: Int get() = revealedChars.size
}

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
    val todayCompletedCount: Int = 0,
    val todayReviewCount: Int = 0,
    val remainingQuota: Int = 6
)

data class ToastEvent(
    val message: String,
    val undoPoemId: String? = null
)

class PoetryViewModel(app: Application) : AndroidViewModel(app) {
    val repository = PoetryRepository(app)
    val ttsPlayer = PoemTtsPlayer(app)

    val presets: List<PresetPoem> = repository.presetCatalog.poems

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

    val uiState: StateFlow<PoetryUiState> = combine(
        repository.poemsFlow,
        repository.validLogsFlow,
        repository.settingsFlow
    ) { poems, logs, settings ->
        val now = System.currentTimeMillis()
        val cfg = AlgoConfig(
            dayCutoffHour = settings.dayCutoffHour,
            targetRetention = settings.targetRetention,
            maxIntervalDays = settings.maxIntervalDays
        )
        val due = poems.mapNotNull { p ->
            val st = p.toScheduleState()
            if (!PoetryScheduler.isDueToday(st, now, cfg)) return@mapNotNull null
            val overdue = st.nextDueAtMs?.let {
                maxOf(0, PoetryScheduler.diffNaturalDays(it, now, cfg.dayCutoffHour))
            } ?: 0
            DuePoemItem(
                poem = p,
                retentionPercent = PoetryScheduler.estimateRetentionPercent(st, now, cfg),
                priorityScore = PoetryScheduler.computePriorityScore(st, now, cfg),
                overdueDays = overdue
            )
        }.sortedByDescending { it.priorityScore }

        val learning = poems.filter { it.status == PoemStatus.LEARNING.name }
        val forecast = PoetryScheduler.buildForecast(poems.map { it.toScheduleState() }, 7, now, cfg)
        val avg3 = if (forecast.size >= 3) {
            (forecast[0].count + forecast[1].count + forecast[2].count) / 3.0
        } else 0.0

        val todayDate = PoetryScheduler.toLogicalDate(now, cfg.dayCutoffHour)
        val todayLogs = logs.filter {
            PoetryScheduler.toLogicalDate(it.reviewedAtMs, cfg.dayCutoffHour) == todayDate
        }
        val doneToday = todayLogs.size
        val formalRatings = setOf(
            ReviewRating.PERFECT.name,
            ReviewRating.GOOD.name,
            ReviewRating.FUZZY.name,
            ReviewRating.FORGOT.name
        )
        val todayReviewCount = todayLogs.filter { it.rating in formalRatings }.map { it.poemId }.distinct().size
        val remainingQuota = PoetryScheduler.remainingReviewQuota(settings.dailyReviewCap, todayReviewCount)
        val visibleDue = due.take(remainingQuota)
        val overflowDue = (due.size - visibleDue.size).coerceAtLeast(0)

        PoetryUiState(
            poems = poems,
            duePoems = due,
            visibleDuePoems = visibleDue,
            overflowDueCount = overflowDue,
            learningPoems = learning,
            forecast7Days = forecast,
            avgNext3Days = avg3,
            validLogs = logs,
            settings = settings,
            todayCompletedCount = doneToday,
            todayReviewCount = todayReviewCount,
            remainingQuota = remainingQuota
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PoetryUiState())

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
        }
    }

    fun selectTab(tab: AppTab) {
        ttsPlayer.stop()
        _speakingLineIndex.value = -1
        _currentTab.value = tab
    }

    fun openRecite(poemId: String, initialAssistMode: AssistMode? = null) {
        ttsPlayer.stop()
        _speakingLineIndex.value = -1
        _activeRecitePoemId.value = poemId
        val poem = uiState.value.poems.find { it.id == poemId }
        val defaultMode = initialAssistMode ?: if (poem?.status == PoemStatus.LEARNING.name) {
            AssistMode.FULL
        } else {
            AssistMode.BLIND
        }
        _reciteSession.value = ReciteSessionState(
            poemId = poemId,
            assistMode = defaultMode,
            revealedChars = emptySet(),
            sessionWeakLines = poem?.weakLineIndices?.toSet() ?: emptySet(),
            enteredAtMs = System.currentTimeMillis()
        )
        _currentTab.value = AppTab.RECITE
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
            val sess = _reciteSession.value
            val updated = repository.recordReadPractice(
                poemId = poemId,
                peekCount = sess.peekCount,
                assistMode = sess.assistMode.name
            ) ?: return@launch
            _toast.value = ToastEvent(
                "🌱 已记录《${updated.title}》今日熟读（累计 ${updated.learningReadDays} 天）(+1⭐)",
                undoPoemId = updated.id
            )
        }
    }

    fun markFirstRecited(poemId: String) {
        viewModelScope.launch {
            val sess = _reciteSession.value
            val updated = repository.markFirstRecited(
                poemId = poemId,
                assistMode = sess.assistMode.name,
                peekCount = sess.peekCount
            ) ?: return@launch
            _toast.value = ToastEvent(
                "🎉 《${updated.title}》首次背出！明日开启初生新芽巩固 (+5⭐)",
                undoPoemId = updated.id
            )
            _currentTab.value = AppTab.HOME
        }
    }

    fun submitReview(poemId: String, rating: ReviewRating, weakLines: List<Int>? = null) {
        viewModelScope.launch {
            val sess = _reciteSession.value
            val eff = PoetryScheduler.resolveEffectiveRating(rating, sess.assistMode, sess.peekCount)
            val updated = repository.submitReview(
                poemId = poemId,
                rating = rating,
                assistMode = sess.assistMode.name,
                peekCount = sess.peekCount,
                weakLines = weakLines ?: sess.sessionWeakLines.toList()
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

    fun cloudLogin(email: String, password: String, register: Boolean) {
        viewModelScope.launch {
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

    fun syncCloudNow() {
        viewModelScope.launch {
            _syncing.value = true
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
