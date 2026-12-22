package cn.falimora.poetry.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.components.ParentMathGateDialog
import cn.falimora.poetry.ui.garden.GardenScreen
import cn.falimora.poetry.ui.home.HomeScreen
import cn.falimora.poetry.ui.parent.ParentSpaceScreen
import cn.falimora.poetry.ui.recite.ReciteScreen
import cn.falimora.poetry.ui.theme.PoetryColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun PoetryRootScreen(viewModel: PoetryViewModel) {
    val reciteRoute by viewModel.reciteRoute.collectAsState()
    val currentTab by viewModel.currentTab.collectAsState()
    val showGateDialog by viewModel.showParentGateDialog.collectAsState()
    val gateChallenge by viewModel.parentGateChallenge.collectAsState()
    val gateWrongAttempts by viewModel.parentGateWrongAttempts.collectAsState()
    val gateCooldownUntilMs by viewModel.parentGateCooldownUntilMs.collectAsState()

    BackHandler(enabled = reciteRoute != null) {
        viewModel.exitRecite()
    }
    BackHandler(enabled = reciteRoute == null && currentTab == AppTab.PARENT) {
        viewModel.selectTab(AppTab.HOME)
    }
    BackHandler(enabled = reciteRoute == null && currentTab == AppTab.GARDEN) {
        viewModel.selectTab(AppTab.HOME)
    }

    Scaffold(
        containerColor = PoetryColors.PaperBg,
        snackbarHost = { PoetrySnackbarHost(viewModel = viewModel) }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(PoetryColors.PaperBg)
        ) {
            if (reciteRoute == null) {
                NavigationRailContainer(viewModel = viewModel)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                val activeRoute = reciteRoute
                if (activeRoute != null) {
                    ReciteRouteContent(viewModel = viewModel, route = activeRoute)
                } else {
                    MainTabContent(viewModel = viewModel)
                }
            }
        }
    }

    if (showGateDialog) {
        ParentMathGateDialog(
            challenge = gateChallenge,
            wrongAttempts = gateWrongAttempts,
            cooldownUntilMs = gateCooldownUntilMs,
            onSubmitAnswer = viewModel::submitParentGateAnswer,
            onDismiss = viewModel::dismissParentGate
        )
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
private fun NavigationRailContainer(viewModel: PoetryViewModel) {
    val currentTab by viewModel.currentTab.collectAsState()
    val pendingCountFlow = remember(viewModel) {
        viewModel.uiState.map { it.todayPendingTasks.size }.distinctUntilChanged()
    }
    val pendingCount by pendingCountFlow.collectAsState(initial = 0)
    val cloudEmail by viewModel.cloudEmail.collectAsState()
    val syncing by viewModel.syncing.collectAsState()

    TabletNavigationRail(
        currentTab = currentTab,
        pendingCount = pendingCount,
        isCloudConnected = cloudEmail != null,
        syncing = syncing,
        onSelectChildTab = viewModel::selectTab,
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

    ReciteScreen(
        poem = poem,
        uiState = uiState,
        route = route,
        session = reciteSession,
        speakingLineIndex = speakingLine,
        onSwitchPoem = viewModel::switchRecitePoemInRun,
        onExitRecite = viewModel::exitRecite,
        onSetAssistMode = viewModel::setAssistMode,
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

    when (currentTab) {
        AppTab.HOME -> {
            HomeScreen(
                uiState = uiState,
                onStartTodayChallenge = { viewModel.startTodayChallenge() },
                onOpenTaskPoem = { id -> viewModel.startTodayChallenge(startPoemId = id) },
                onGoGarden = { viewModel.selectTab(AppTab.GARDEN) }
            )
        }

        AppTab.GARDEN -> {
            GardenScreen(
                poems = uiState.poems,
                onOpenPractice = { id -> viewModel.openFreePractice(id, AppTab.GARDEN) }
            )
        }

        AppTab.PARENT -> {
            val parentSubTab by viewModel.parentSubTab.collectAsState()
            val presets by viewModel.presets.collectAsState()
            val cloudEmail by viewModel.cloudEmail.collectAsState()
            val syncing by viewModel.syncing.collectAsState()

            ParentSpaceScreen(
                parentSubTab = parentSubTab,
                uiState = uiState,
                presets = presets,
                cloudEmail = cloudEmail,
                syncing = syncing,
                onSelectSubTab = viewModel::selectParentSubTab,
                onLockAndExit = viewModel::lockParentSpace,
                onImportPreset = viewModel::importPresetAndLearn,
                onSaveCustom = viewModel::createCustomPoem,
                onOpenRecite = { id -> viewModel.openFreePractice(id, AppTab.PARENT) },
                onUndoLast = viewModel::undoLastReview,
                onTogglePause = viewModel::togglePause,
                onDelete = viewModel::deletePoem,
                onUpdateSettings = viewModel::updateSettings,
                onCloudLogin = viewModel::cloudLogin,
                onCloudLogout = viewModel::cloudLogout,
                onSyncNow = viewModel::syncCloudNow
            )
        }
    }
}

@Composable
private fun TabletNavigationRail(
    currentTab: AppTab,
    pendingCount: Int,
    isCloudConnected: Boolean,
    syncing: Boolean,
    onSelectChildTab: (AppTab) -> Unit,
    onEnterParent: () -> Unit,
    onSyncClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(96.dp)
            .fillMaxHeight()
            .background(PoetryColors.RailBg)
            .border(width = 1.dp, color = PoetryColors.Border)
            .padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 诗芽品牌标识
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.linearGradient(listOf(Color(0xFF359E8D), Color(0xFF237366)))
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🌱", fontSize = 20.sp)
                Text("诗芽", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 儿童 2 主入口：今天背 / 诗芽园
        listOf(
            AppTab.HOME to Icons.Rounded.Today,
            AppTab.GARDEN to Icons.Rounded.Park
        ).forEach { (tab, icon) ->
            val selected = tab == currentTab
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(72.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) PoetryColors.Primary else Color.Transparent)
                    .clickable { onSelectChildTab(tab) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tab.label,
                        tint = if (selected) Color.White else PoetryColors.Ink2,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) Color.White else PoetryColors.Ink2,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (tab == AppTab.HOME && pendingCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 8.dp)
                            .clip(CircleShape)
                            .background(PoetryColors.Rescue)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = pendingCount.toString(),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // 底部云端同步指示（弱化存在感）
        Column(
            modifier = Modifier
                .width(74.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(PoetryColors.CardBg.copy(alpha = 0.7f))
                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(10.dp))
                .clickable { onSyncClick() }
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (isCloudConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                contentDescription = "云端同步",
                tint = if (isCloudConnected) PoetryColors.Success else PoetryColors.Ink3,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (syncing) "同步中" else if (isCloudConnected) "已同步" else "本地",
                fontSize = 10.sp,
                color = PoetryColors.Ink3
            )
        }

        // 低存在感家长空间入口
        val parentSelected = currentTab == AppTab.PARENT
        Row(
            modifier = Modifier
                .width(74.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (parentSelected) PoetryColors.Ink else PoetryColors.PaperBg.copy(alpha = 0.75f))
                .border(
                    1.dp,
                    if (parentSelected) PoetryColors.Ink else PoetryColors.Border,
                    RoundedCornerShape(12.dp)
                )
                .clickable(onClick = onEnterParent),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "家长",
                tint = if (parentSelected) Color.White else PoetryColors.Ink3,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "家长",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (parentSelected) Color.White else PoetryColors.Ink3
            )
        }
    }
}
