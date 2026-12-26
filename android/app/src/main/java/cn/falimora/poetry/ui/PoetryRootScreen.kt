package cn.falimora.poetry.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import cn.falimora.poetry.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.falimora.poetry.ui.components.NezhaTopNavBar
import cn.falimora.poetry.ui.garden.GardenScreen
import cn.falimora.poetry.ui.home.HomeScreen
import cn.falimora.poetry.ui.parent.ParentSpaceScreen
import cn.falimora.poetry.ui.ranks.RankGuideScreen
import cn.falimora.poetry.ui.recite.ReciteScreen
import cn.falimora.poetry.ui.recite.ResolvedIllustrationFrame
import cn.falimora.poetry.ui.theme.LocalReducedMotion
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.isSystemReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
fun PoetryRootScreen(viewModel: PoetryViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reducedMotion by remember { mutableStateOf(isSystemReducedMotion(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reducedMotion = isSystemReducedMotion(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val reciteRoute by viewModel.reciteRoute.collectAsState()
    val currentTab by viewModel.currentTab.collectAsState()

    BackHandler(enabled = reciteRoute != null) {
        viewModel.exitRecite()
    }
    BackHandler(enabled = reciteRoute == null && currentTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        val containerBg = if (reciteRoute == null && currentTab == AppTab.PARENT) {
            PoetryColors.ParentBg
        } else {
            PoetryColors.SeaDeep
        }

        Scaffold(
            containerColor = containerBg,
            snackbarHost = { PoetrySnackbarHost(viewModel = viewModel) }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(containerBg)
            ) {
                if (reciteRoute == null) {
                    TopNavBarContainer(viewModel = viewModel)
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val activeRoute = reciteRoute
                    if (activeRoute != null) {
                        Image(
                            painter = painterResource(R.drawable.bg_nezha_recite),
                            contentDescription = null,
                            modifier = Modifier.matchParentSize(),
                            alignment = Alignment.TopEnd,
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(
                                    0f to PoetryColors.SeaDeep.copy(alpha = 0.16f),
                                    0.43f to Color.Transparent,
                                    1f to PoetryColors.SeaDeep.copy(alpha = 0.77f)
                                )
                            )
                        )
                    }
                    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
                        if (activeRoute != null) {
                            ReciteRouteContent(viewModel = viewModel, route = activeRoute)
                        } else {
                            MainTabContent(viewModel = viewModel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PoetrySnackbarHost(viewModel: PoetryViewModel) {
    val toast by viewModel.toast.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toast) {
        val event = toast ?: return@LaunchedEffect
        val actionLabel = if (event.undoPoemId != null) "撤销" else null
        val res = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = actionLabel,
            duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed && event.undoPoemId != null) {
            viewModel.undoLastReview(event.undoPoemId)
        }
        viewModel.clearToast()
    }

    SnackbarHost(snackbarHostState)
}

@Composable
private fun TopNavBarContainer(viewModel: PoetryViewModel) {
    val currentTab by viewModel.currentTab.collectAsState()
    val pendingCountFlow = remember(viewModel) {
        viewModel.uiState.map { it.todayPendingTasks.size }.distinctUntilChanged()
    }
    val pendingCount by pendingCountFlow.collectAsState(initial = 0)
    val cloudEmail by viewModel.cloudEmail.collectAsState()
    val syncing by viewModel.syncing.collectAsState()

    NezhaTopNavBar(
        currentTab = currentTab,
        pendingCount = pendingCount,
        isCloudConnected = cloudEmail != null,
        syncing = syncing,
        onSelectTab = viewModel::selectTab,
        onEnterParent = viewModel::requestEnterParent,
        onSyncClick = { viewModel.syncCloudNow() }
    )
}

@Composable
private fun ReciteRouteContent(
    viewModel: PoetryViewModel,
    route: ReciteRoute
) {
    val uiState by viewModel.uiState.collectAsState()
    val reciteSession by viewModel.reciteSession.collectAsState()
    val speakingLine by viewModel.speakingLineIndex.collectAsState()

    val poem = remember(uiState.poems, route.poemId) {
        uiState.poems.find { it.id == route.poemId }
    }

    LaunchedEffect(poem, route.poemId) {
        if (poem == null) {
            viewModel.exitRecite()
        }
    }

    val presetCode = poem?.presetCode?.takeIf { it.isNotBlank() }
    val rawIllustrations by remember(presetCode) {
        if (presetCode == null) flowOf(emptyList())
        else viewModel.observePoemIllustrations(presetCode)
    }.collectAsState(initial = emptyList())

    LaunchedEffect(presetCode, uiState.settings.illustrationManifestEtag) {
        viewModel.ensureIllustrationsReady(presetCode)
    }

    val readyIllustrations by produceState<List<ResolvedIllustrationFrame>>(
        initialValue = emptyList(),
        key1 = presetCode,
        key2 = rawIllustrations
    ) {
        value = withContext(Dispatchers.IO) {
            rawIllustrations.mapNotNull { item ->
                val file = viewModel.resolveIllustrationFile(item.localPath) ?: return@mapNotNull null
                ResolvedIllustrationFrame(entity = item, file = file)
            }
        }
    }

    ReciteScreen(
        poem = poem,
        uiState = uiState,
        route = route,
        session = activeSessionFor(reciteSession, route.poemId) ?: ReciteSessionState(poemId = route.poemId),
        speakingLineIndex = speakingLine,
        illustrations = readyIllustrations,
        onSwitchPoem = viewModel::switchRecitePoemInRun,
        onExitRecite = viewModel::exitRecite,
        onSetAssistMode = viewModel::setAssistMode,
        onRevealAuthor = { viewModel.revealReciteAuthor(route.poemId) },
        onToggleRevealChar = viewModel::toggleRevealChar,
        onToggleWeakLine = viewModel::toggleSessionWeakLine,
        onSpeak = viewModel::speakPoem,
        onStopSpeak = viewModel::stopSpeaking,
        onReadPractice = viewModel::recordReadPractice,
        onFirstRecited = viewModel::markFirstRecited,
        onSubmitReview = { id, rating -> viewModel.submitReview(id, rating) },
        onUndoFromRecite = viewModel::undoFromRecite
    )
}

@Composable
private fun MainTabContent(viewModel: PoetryViewModel) {
    val currentTab by viewModel.currentTab.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val reducedMotion = LocalReducedMotion.current

    Crossfade(
        targetState = currentTab,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 220),
        label = "mainTabCrossfade"
    ) { tab ->
        when (tab) {
            AppTab.HOME -> {
                HomeScreen(
                    uiState = uiState,
                    onStartTodayChallenge = { viewModel.startTodayChallenge() },
                    onOpenTaskPoem = { id -> viewModel.startTodayChallenge(startPoemId = id) },
                    onRevisitCompletedPoem = { id -> viewModel.openFreePractice(id, AppTab.HOME) }
                )
            }

            AppTab.GARDEN -> {
                GardenScreen(
                    poems = uiState.poems,
                    onOpenPractice = { id -> viewModel.openFreePractice(id, AppTab.GARDEN) },
                    onOpenRankGuide = { viewModel.selectTab(AppTab.RANKS) }
                )
            }

            AppTab.RANKS -> {
                RankGuideScreen(
                    onGoGarden = { viewModel.selectTab(AppTab.GARDEN) }
                )
            }

            AppTab.PARENT -> {
                val parentSubTab by viewModel.parentSubTab.collectAsState()
                val presets by viewModel.presets.collectAsState()
                val cloudEmail by viewModel.cloudEmail.collectAsState()
                val syncing by viewModel.syncing.collectAsState()
                val archiveFocusPoemId by viewModel.archiveFocusPoemId.collectAsState()

                ParentSpaceScreen(
                    parentSubTab = parentSubTab,
                    uiState = uiState,
                    presets = presets,
                    cloudEmail = cloudEmail,
                    syncing = syncing,
                    archiveFocusPoemId = archiveFocusPoemId,
                    onSelectSubTab = viewModel::selectParentSubTab,
                    onOpenArchiveForPoem = viewModel::openArchiveForPoem,
                    onConsumedArchiveFocusPoem = viewModel::consumeArchiveFocusPoem,
                    onLockAndExit = viewModel::lockParentSpace,
                    onImportPreset = viewModel::importPresetAndLearn,
                    onSaveCustom = viewModel::createCustomPoem,
                    onOpenRecite = { id -> viewModel.openFreePractice(id, AppTab.PARENT) },
                    onUndoLast = viewModel::undoLastReview,
                    onTogglePause = viewModel::togglePause,
                    onDelete = viewModel::deletePoem,
                    onUpdateSyncedSettings = viewModel::updateSyncedSettings,
                    onUpdateChildNickname = viewModel::updateChildNickname,
                    onPickAvatarUri = viewModel::updateChildAvatarFromUri,
                    onResetAvatar = viewModel::resetChildAvatarToDefault,
                    onUpdateServerBaseUrl = viewModel::updateServerBaseUrl,
                    onCloudLogin = viewModel::cloudLogin,
                    onCloudLogout = viewModel::cloudLogout,
                    onSyncNow = viewModel::syncCloudNow
                )
            }
        }
    }
}
