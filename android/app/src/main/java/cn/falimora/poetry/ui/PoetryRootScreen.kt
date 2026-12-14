package cn.falimora.poetry.ui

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.editor.EditorScreen
import cn.falimora.poetry.ui.home.HomeScreen
import cn.falimora.poetry.ui.library.LibraryScreen
import cn.falimora.poetry.ui.recite.ReciteScreen
import cn.falimora.poetry.ui.stats.StatsScreen
import cn.falimora.poetry.ui.theme.PoetryColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val NAV_ITEMS: List<Pair<AppTab, ImageVector>> = listOf(
    AppTab.HOME to Icons.Rounded.Today,
    AppTab.RECITE to Icons.Rounded.AutoStories,
    AppTab.EDITOR to Icons.Rounded.EditNote,
    AppTab.LIBRARY to Icons.Rounded.Book,
    AppTab.STATS to Icons.Rounded.Insights
)

@Composable
fun PoetryRootScreen(viewModel: PoetryViewModel) {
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
            NavigationRailContainer(viewModel = viewModel)

            MainTabContent(
                viewModel = viewModel,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            )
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
private fun NavigationRailContainer(viewModel: PoetryViewModel) {
    val currentTab by viewModel.currentTab.collectAsState()
    val dueCountFlow = remember(viewModel) {
        viewModel.uiState.map { it.visibleDuePoems.size }.distinctUntilChanged()
    }
    val dueCount by dueCountFlow.collectAsState(initial = 0)
    val cloudEmail by viewModel.cloudEmail.collectAsState()
    val syncing by viewModel.syncing.collectAsState()

    TabletNavigationRail(
        currentTab = currentTab,
        dueCount = dueCount,
        isCloudConnected = cloudEmail != null,
        syncing = syncing,
        onSelectTab = viewModel::selectTab,
        onSyncClick = { viewModel.syncCloudNow() }
    )
}

@Composable
private fun MainTabContent(
    viewModel: PoetryViewModel,
    modifier: Modifier = Modifier
) {
    val currentTab by viewModel.currentTab.collectAsState()

    Box(modifier = modifier) {
        when (currentTab) {
            AppTab.HOME -> {
                val uiState by viewModel.uiState.collectAsState()
                HomeScreen(
                    uiState = uiState,
                    onOpenRecite = { id -> viewModel.openRecite(id) },
                    onReadPractice = viewModel::recordReadPractice,
                    onGoEditor = { viewModel.selectTab(AppTab.EDITOR) }
                )
            }

            AppTab.RECITE -> {
                val uiState by viewModel.uiState.collectAsState()
                val activeReciteId by viewModel.activeRecitePoemId.collectAsState()
                val reciteSession by viewModel.reciteSession.collectAsState()
                val speakingLine by viewModel.speakingLineIndex.collectAsState()

                val poem = remember(uiState, activeReciteId) {
                    resolveRecitePoem(uiState, activeReciteId)
                }

                LaunchedEffect(poem?.id) {
                    poem?.let { viewModel.ensureReciteSession(it.id) }
                }

                ReciteScreen(
                    poem = poem,
                    settings = uiState.settings,
                    session = reciteSession,
                    speakingLineIndex = speakingLine,
                    duePoems = uiState.visibleDuePoems,
                    learningPoems = uiState.learningPoems,
                    onSwitchPoem = viewModel::switchRecitePoem,
                    onBackHome = { viewModel.selectTab(AppTab.HOME) },
                    onGoEditor = { viewModel.selectTab(AppTab.EDITOR) },
                    onSetAssistMode = viewModel::setAssistMode,
                    onToggleRevealChar = viewModel::toggleRevealChar,
                    onToggleWeakLine = viewModel::toggleSessionWeakLine,
                    onSpeak = viewModel::speakPoem,
                    onStopSpeak = viewModel::stopSpeaking,
                    onReadPractice = viewModel::recordReadPractice,
                    onFirstRecited = viewModel::markFirstRecited,
                    onSubmitReview = { id, rating -> viewModel.submitReview(id, rating) }
                )
            }

            AppTab.EDITOR -> {
                val presets by viewModel.presets.collectAsState()
                val uiState by viewModel.uiState.collectAsState()
                EditorScreen(
                    presets = presets,
                    existingPoems = uiState.poems,
                    onImportPreset = { preset -> viewModel.importPresetAndLearn(preset, openImmediately = true) },
                    onSaveCustom = viewModel::createCustomPoem
                )
            }

            AppTab.LIBRARY -> {
                val uiState by viewModel.uiState.collectAsState()
                LibraryScreen(
                    poems = uiState.poems,
                    logs = uiState.validLogs,
                    settings = uiState.settings,
                    onOpenRecite = { id -> viewModel.openRecite(id) },
                    onUndoLast = viewModel::undoLastReview,
                    onTogglePause = viewModel::togglePause,
                    onDelete = viewModel::deletePoem
                )
            }

            AppTab.STATS -> {
                val uiState by viewModel.uiState.collectAsState()
                val cloudEmail by viewModel.cloudEmail.collectAsState()
                val syncing by viewModel.syncing.collectAsState()
                StatsScreen(
                    uiState = uiState,
                    cloudEmail = cloudEmail,
                    syncing = syncing,
                    onUpdateSettings = viewModel::updateSettings,
                    onCloudLogin = viewModel::cloudLogin,
                    onCloudLogout = viewModel::cloudLogout,
                    onSyncNow = viewModel::syncCloudNow
                )
            }
        }
    }
}

@Composable
private fun TabletNavigationRail(
    currentTab: AppTab,
    dueCount: Int,
    isCloudConnected: Boolean,
    syncing: Boolean,
    onSelectTab: (AppTab) -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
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

        NAV_ITEMS.forEach { (tab, icon) ->
            val selected = tab == currentTab
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(66.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) PoetryColors.Primary else Color.Transparent)
                    .clickable { onSelectTab(tab) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tab.label,
                        tint = if (selected) Color.White else PoetryColors.Ink2,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) Color.White else PoetryColors.Ink2,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (tab == AppTab.HOME && dueCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 8.dp)
                            .clip(CircleShape)
                            .background(PoetryColors.Rescue)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = dueCount.toString(),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // 底部云端同步指示
        Column(
            modifier = Modifier
                .width(78.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(12.dp))
                .clickable { onSyncClick() }
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (isCloudConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                contentDescription = "云端同步",
                tint = if (isCloudConnected) PoetryColors.Success else PoetryColors.Ink3,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = when {
                    syncing -> "同步中"
                    isCloudConnected -> "已同步"
                    else -> "离线中"
                },
                fontSize = 10.sp,
                color = PoetryColors.Ink2,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
