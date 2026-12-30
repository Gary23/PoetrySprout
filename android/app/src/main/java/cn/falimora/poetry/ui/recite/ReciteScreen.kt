package cn.falimora.poetry.ui.recite

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cn.falimora.poetry.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.AppTab
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.ReciteFlowReducer
import cn.falimora.poetry.ui.ReciteQueueMode
import cn.falimora.poetry.ui.ReciteRoute
import cn.falimora.poetry.ui.ReciteSessionState
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.components.RankDetailDialog
import cn.falimora.poetry.ui.components.SparkCelebrationOverlay
import cn.falimora.poetry.ui.theme.LocalReducedMotion
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback

private fun AssistMode.kidLabel(): String = when (this) {
    AssistMode.FULL -> "看着读"
    AssistMode.FIRST_CHAR -> "看首字"
    AssistMode.CLOZE -> "挖空练"
    AssistMode.BLIND -> "遮住背"
}

@Composable
fun ReciteScreen(
    poem: PoemEntity?,
    uiState: PoetryUiState,
    route: ReciteRoute,
    session: ReciteSessionState,
    speakingLineIndex: Int,
    illustrations: List<ResolvedIllustrationFrame> = emptyList(),
    onSwitchPoem: (String) -> Unit,
    onExitRecite: () -> Unit,
    onSetAssistMode: (AssistMode) -> Unit,
    onRevealAuthor: () -> Unit,
    onToggleRevealChar: (Int, Int) -> Unit,
    onToggleWeakLine: (Int) -> Unit,
    onSpeak: (PoemEntity) -> Unit,
    onStopSpeak: () -> Unit,
    onReadPractice: (String) -> Unit,
    onFirstRecited: (String) -> Unit,
    onSubmitReview: (String, ReviewRating) -> Unit,
    onUndoFromRecite: (String) -> Unit
) {
    if (poem == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OutlinedButton(onClick = onExitRecite) {
                Text("返回", color = PoetryColors.GoldLight)
            }
        }
        return
    }

    val settings = uiState.settings
    val st = remember(poem.id, poem.version, poem.updatedAtMs) { poem.toScheduleState() }
    val rank = remember(st) { GrowthRankUi.resolve(st) }
    val isLearning = st.status == PoemStatus.LEARNING
    val isPaused = st.status == PoemStatus.PAUSED
    val isRescue = st.subPhase == ActiveSubPhase.RECOVER
    val isGraduated = st.graduatedAtMs != null

    val assistMode = session.assistMode
    val revealedChars = session.revealedChars
    val sessionWeakLines = session.sessionWeakLines

    var showPinyin by remember(poem.id) { mutableStateOf(settings.showPinyinByDefault) }
    var showTranslationDialog by remember(poem.id) { mutableStateOf(false) }
    var showRankDialog by remember(poem.id) { mutableStateOf(false) }
    var showForgotModal by remember(poem.id) { mutableStateOf(false) }
    var showIllustrationModal by remember(poem.id) { mutableStateOf(false) }
    var manuallyRevealedIllustration by remember(poem.id, assistMode) { mutableStateOf(false) }
    var modalInitialIndex by remember(poem.id) { mutableIntStateOf(0) }
    var pendingParentConfirm by remember(poem.id) { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val backButtonLabel = when (route.originTab) {
        AppTab.HOME -> "← 今天背"
        AppTab.GARDEN -> "← 陈塘诗阁"
        AppTab.RANKS -> "← 成长图鉴"
        AppTab.PARENT -> "← 家长空间"
    }

    val effectiveIds = remember(route, uiState) {
        if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE) {
            ReciteFlowReducer.resolveEffectiveChallengeIds(route, uiState)
        } else {
            emptyList()
        }
    }
    val todayPendingIds = remember(uiState.todayPendingTasks) {
        uiState.todayPendingTasks.map { it.poem.id }.toSet()
    }
    val nextPendingId = remember(uiState, route, poem.id, effectiveIds, todayPendingIds) {
        if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE) {
            ReciteFlowReducer.resolveNextPendingPoemId(
                currentPoemId = poem.id,
                effectiveIds = effectiveIds,
                completedInRunIds = route.completedInRunIds,
                todayPendingIds = todayPendingIds
            )
        } else {
            null
        }
    }
    val nextPendingPoem = remember(nextPendingId, uiState.poems) {
        nextPendingId?.let { id -> uiState.poems.find { it.id == id } }
    }
    val remainingPendingCount = remember(effectiveIds, route.completedInRunIds, todayPendingIds, poem.id) {
        effectiveIds.count { it != poem.id && it !in route.completedInRunIds && it in todayPendingIds }
    }

    fun triggerWithParentLock(actionLabel: String, action: () -> Unit) {
        if (settings.parentLockEnabled) {
            pendingParentConfirm = actionLabel to action
        } else {
            action()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部沉浸控制栏：返回 + 四档辅助模式 + 队列/自由练习状态
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(PoetryColors.NavTop.copy(alpha = 0.94f), PoetryColors.NavMid.copy(alpha = 0.84f), PoetryColors.NavBottom.copy(alpha = 0.48f))
                    )
                )
                .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧返回按钮
            val backInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                    .pressFeedback(backInteraction)
                    .clickable(
                        interactionSource = backInteraction,
                        indication = null,
                        onClick = onExitRecite
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = backButtonLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.GoldLight
                )
            }

            // 中间四档阶梯辅助胶囊条
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(PoetryColors.SeaDeep.copy(alpha = 0.7f))
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistMode.entries.forEach { mode ->
                    val active = mode == assistMode
                    val modeInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                if (active) {
                                    Brush.verticalGradient(listOf(PoetryColors.CtaRedTop, PoetryColors.CtaRedBottom))
                                } else {
                                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                                }
                            )
                            .pressFeedback(modeInteraction)
                            .clickable(
                                interactionSource = modeInteraction,
                                indication = null
                            ) { onSetAssistMode(mode) }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = mode.kidLabel(),
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) PoetryColors.CtaText else PoetryColors.SeaTextSecondary
                        )
                    }
                }
            }

            // 右侧连背进度 / 自由练习标识
            if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE && effectiveIds.isNotEmpty()) {
                val curIdx = effectiveIds.indexOf(poem.id).coerceAtLeast(0)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (effectiveIds.size > 1) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, PoetryColors.ScrollPanelBorder, CircleShape)
                                .clickable {
                                    val prevIdx = (curIdx - 1 + effectiveIds.size) % effectiveIds.size
                                    onSwitchPoem(effectiveIds[prevIdx])
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("‹", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.GoldLight)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "今日第 ${curIdx + 1}/${effectiveIds.size} 首",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = PoetryColors.GoldLight
                        )
                        if (effectiveIds.size <= 10) {
                            effectiveIds.forEach { id ->
                                val isCurrent = id == poem.id
                                val isDone = id in route.completedInRunIds
                                Box(
                                    modifier = Modifier
                                        .size(if (isCurrent) 10.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isCurrent -> PoetryColors.GoldWarm
                                                isDone -> PoetryColors.Success
                                                else -> Color.White.copy(alpha = 0.28f)
                                            }
                                        )
                                        .clickable(enabled = !isCurrent) { onSwitchPoem(id) }
                                )
                            }
                        } else {
                            val progress = ((curIdx + 1).toFloat() / effectiveIds.size).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .width(64.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(progress)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(PoetryColors.GoldWarm)
                                )
                            }
                        }
                    }

                    if (effectiveIds.size > 1) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, PoetryColors.ScrollPanelBorder, CircleShape)
                                .clickable {
                                    val nextIdx = (curIdx + 1) % effectiveIds.size
                                    onSwitchPoem(effectiveIds[nextIdx])
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("›", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.GoldLight)
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "自由练习",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PoetryColors.SeaTextSecondary
                    )
                }
            }
        }

        // 主内容双栏：左宣纸正文卷轴 + 右成长印记与打卡结算区
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 左侧宣纸正文区（weight 1.95f）
            Box(
                modifier = Modifier
                    .weight(1.95f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.verticalGradient(listOf(PoetryColors.XuanTop, PoetryColors.XuanBottom)))
                    .border(2.dp, PoetryColors.XuanFrame, RoundedCornerShape(22.dp))
                    .padding(10.dp)
            ) {
                // 内嵌金线双框
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, PoetryColors.XuanFrame.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                ) {
                    Box(
                        modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(62.dp)
                    ) {
                        Image(
                            painterResource(R.drawable.ic_rank_tier2),
                            contentDescription = null,
                            modifier = Modifier.align(Alignment.BottomStart).size(38.dp)
                        )
                        Image(
                            painterResource(R.drawable.ic_rank_tier3),
                            contentDescription = null,
                            modifier = Modifier.align(Alignment.TopEnd).size(37.dp)
                        )
                    }
                    Image(
                        painterResource(R.drawable.ic_rank_tier5),
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(38.dp).alpha(0.29f)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // 中央可滚动诗文区
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = poem.title,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Serif,
                                color = PoetryColors.XuanInk,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val credit = listOfNotNull(
                                poem.dynasty?.takeIf { it.isNotBlank() }?.let { "〔$it〕" },
                                poem.author?.takeIf { it.isNotBlank() }
                            ).joinToString("")
                            if (credit.isNotEmpty()) {
                                if (session.isAuthorVisible) {
                                    Text(
                                        text = credit,
                                        fontFamily = FontFamily.Serif,
                                        fontSize = 15.sp,
                                        color = PoetryColors.XuanPinyin
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(20.dp))
                                            .clickable(role = Role.Button, onClick = onRevealAuthor)
                                            .semantics { contentDescription = "显示被遮挡的作者" }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        repeat(3) {
                                            Box(
                                                Modifier.size(12.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(PoetryColors.XuanMaskFill)
                                                    .border(1.dp, PoetryColors.XuanMaskBorder, RoundedCornerShape(3.dp))
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(18.dp))

                            val longPoem = poem.contentLines.size > 6
                            val charFontSize = if (longPoem) 28.sp else 36.sp
                            val boxSize = if (longPoem) 38.dp else 48.dp

                            poem.contentLines.forEachIndexed { li, line ->
                                val isWeak = li in poem.weakLineIndices || li in sessionWeakLines
                                val isSpeaking = li == speakingLineIndex
                                val lineRevealedCols = remember(revealedChars, li) {
                                    revealedChars.filter { it.first == li }.map { it.second }.toSet()
                                }
                                PoemLineRow(
                                    line = line,
                                    pys = poem.pinyinLines.getOrNull(li).orEmpty(),
                                    revealedCols = lineRevealedCols,
                                    isWeak = isWeak,
                                    isSpeaking = isSpeaking,
                                    showPinyin = showPinyin,
                                    assistMode = assistMode,
                                    charFontSize = charFontSize,
                                    boxSize = boxSize,
                                    onRevealChar = { ci ->
                                        onToggleRevealChar(li, ci)
                                        if (assistMode == AssistMode.BLIND && li !in sessionWeakLines) {
                                            onToggleWeakLine(li)
                                        }
                                    }
                                )
                            }
                        }

                        // 底部宣纸辅助工具栏：拼音开关 / 朗读 / 看诗意
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                XuanToolButton(
                                    label = if (showPinyin) "拼音 · 开" else "拼音 · 关",
                                    active = showPinyin,
                                    onClick = { showPinyin = !showPinyin }
                                )
                                XuanToolButton(
                                    label = if (speakingLineIndex >= 0) "⏹ 停止朗读" else "🔊 朗读古诗",
                                    active = speakingLineIndex >= 0,
                                    onClick = { if (speakingLineIndex >= 0) onStopSpeak() else onSpeak(poem) }
                                )
                                XuanToolButton(
                                    label = "看诗意",
                                    active = showTranslationDialog,
                                    onClick = { showTranslationDialog = true }
                                )
                            }
                        }
                    }
                }
            }

            // 右侧成长印记与打卡/结算区（weight 1f）
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val rightColWidth = maxWidth
                val rightColHeight = maxHeight

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (illustrations.isEmpty()) {
                        Spacer(Modifier.fillMaxHeight(0.25f))
                    } else {
                        val maxCardHeight = (rightColHeight * 0.31f).coerceIn(120.dp, 210.dp)
                        val cardWidth = minOf(rightColWidth, maxCardHeight * 16f / 9f)
                        val cardHeight = cardWidth * 9f / 16f
                        if (shouldShowIllustrationPreview(assistMode, manuallyRevealedIllustration)) {
                            PoemIllustrationMiniCard(
                                poemId = poem.id,
                                readyFrames = illustrations,
                                cardWidth = cardWidth,
                                cardHeight = cardHeight,
                                isModalOpen = showIllustrationModal,
                                onOpenModal = { idx ->
                                    modalInitialIndex = idx
                                    showIllustrationModal = true
                                },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        } else {
                            PoemIllustrationHiddenCard(
                                cardWidth = cardWidth,
                                cardHeight = cardHeight,
                                onReveal = { manuallyRevealedIllustration = true },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }
                    }
                    // 成长印记卡（可点击查看图鉴说明）
                val rankInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                            )
                        )
                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(18.dp))
                        .pressFeedback(rankInteraction)
                        .clickable(
                            interactionSource = rankInteraction,
                            indication = null
                        ) { showRankDialog = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(rank.iconRes),
                        contentDescription = rank.displayName,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = rank.displayName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.GoldLight
                    )
                }

                // 操作与结算区
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                            )
                        )
                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(18.dp))
                ) {
                    val completion = session.completionState
                    val alreadyCompletedActiveInRun = route.queueMode == ReciteQueueMode.TODAY_CHALLENGE &&
                        poem.id in route.completedInRunIds &&
                        !isLearning

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when {
                            isPaused -> {
                                Text(
                                    text = "云中小憩（已暂停）",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.GoldLight
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        text = "这首古诗目前处于「云中小憩」暂停排期状态，你可以自由跟读听朗读；如需恢复排期请让爸爸妈妈在「家长空间」开启。",
                                        fontSize = 13.sp,
                                        color = PoetryColors.SeaTextSecondary,
                                        lineHeight = 20.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = onExitRecite,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(backButtonLabel, color = PoetryColors.GoldLight)
                                }
                            }

                            completion != null -> {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(PoetryColors.SeaDeep.copy(alpha = 0.55f))
                                        .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Image(
                                        painter = painterResource(rank.iconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(56.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = completion.headline,
                                        fontFamily = FontFamily.Serif,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PoetryColors.GoldLight,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = completion.subline,
                                        fontSize = 12.sp,
                                        color = PoetryColors.SeaTextSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))

                                    if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE) {
                                        if (nextPendingPoem != null) {
                                            Button(
                                                onClick = { onSwitchPoem(nextPendingPoem.id) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = PoetryColors.CtaRedBottom,
                                                    contentColor = PoetryColors.CtaText
                                                )
                                            ) {
                                                Text(
                                                    text = "下一首 · 《${nextPendingPoem.title}》（剩 $remainingPendingCount 首）",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            OutlinedButton(
                                                onClick = onExitRecite,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text("先回首页休息", color = PoetryColors.SeaTextSecondary)
                                            }
                                        } else {
                                            Button(
                                                onClick = onExitRecite,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = PoetryColors.CtaRedBottom,
                                                    contentColor = PoetryColors.CtaText
                                                )
                                            ) {
                                                Text("今日通关 · 回到首页", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    } else {
                                        Button(
                                            onClick = onExitRecite,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(46.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = PoetryColors.CtaRedBottom,
                                                contentColor = PoetryColors.CtaText
                                            )
                                        ) {
                                            Text(backButtonLabel, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                TextButton(
                                    onClick = { onUndoFromRecite(poem.id) },
                                    enabled = !session.submitting,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text("↩️ 撤销刚才的打卡", fontSize = 12.sp, color = PoetryColors.SeaTextMuted)
                                }
                            }

                            alreadyCompletedActiveInRun -> {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(PoetryColors.SeaDeep.copy(alpha = 0.45f))
                                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(16.dp))
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text("✓", fontSize = 32.sp, color = PoetryColors.GoldLight, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "这首今天已经完成啦！",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PoetryColors.GoldLight
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "可以点「🔊 朗读古诗」再听一遍",
                                        fontSize = 12.sp,
                                        color = PoetryColors.SeaTextSecondary
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    if (nextPendingPoem != null) {
                                        Button(
                                            onClick = { onSwitchPoem(nextPendingPoem.id) },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = PoetryColors.CtaRedBottom,
                                                contentColor = PoetryColors.CtaText
                                            )
                                        ) {
                                            Text("下一首 · 《${nextPendingPoem.title}》")
                                        }
                                    } else {
                                        OutlinedButton(onClick = onExitRecite, modifier = Modifier.fillMaxWidth()) {
                                            Text(backButtonLabel, color = PoetryColors.GoldLight)
                                        }
                                    }
                                }
                                TextButton(
                                    onClick = { onUndoFromRecite(poem.id) },
                                    enabled = !session.submitting,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text("↩️ 撤销刚才的打卡", fontSize = 12.sp, color = PoetryColors.SeaTextMuted)
                                }
                            }

                            isLearning -> {
                                Text(
                                    text = "初学跟读与通关",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.GoldLight
                                )
                                if (poem.id in uiState.todayReadPracticePoemIds) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PoetryColors.GoldLight.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "✓ 今天已经熟读过啦，可以直接挑战自己背哦",
                                            fontSize = 11.sp,
                                            color = PoetryColors.GoldLight,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                RatingActionButton(
                                    emoji = "📖",
                                    title = "跟着读完一遍",
                                    subtitle = "记录今日熟读，不用急着背出",
                                    bg = Color.White.copy(alpha = 0.08f),
                                    border = PoetryColors.ScrollPanelBorder,
                                    enabled = !session.submitting,
                                    onClick = { onReadPractice(poem.id) }
                                )
                                RatingActionButton(
                                    emoji = "🌟",
                                    title = "我能自己背出来！",
                                    subtitle = "点亮「一阶·灵珠初醒」，明天开始巩固",
                                    bg = PoetryColors.CtaRedBottom.copy(alpha = 0.35f),
                                    border = PoetryColors.CtaGoldBorder.copy(alpha = 0.7f),
                                    enabled = !session.submitting,
                                    onClick = { triggerWithParentLock("首次独立背出通关") { onFirstRecited(poem.id) } }
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = "不会读的字点「🔊 朗读古诗」，或用上方「看着读 → 遮住背」一步步练熟。",
                                        fontSize = 12.sp,
                                        color = PoetryColors.SeaTextSecondary,
                                        lineHeight = 18.sp
                                    )
                                }
                            }

                            else -> {
                                val isGated = assistMode != AssistMode.BLIND || session.peekCount > 0

                                Text(
                                    text = "背得怎么样？",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.GoldLight
                                )
                                if (isGated) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PoetryColors.GoldWarm.copy(alpha = 0.16f))
                                            .border(1.dp, PoetryColors.GoldWarm.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "用了小提示，明天再不看字背一遍就过关啦",
                                            fontSize = 11.sp,
                                            color = PoetryColors.GoldLight
                                        )
                                    }
                                }
                                RatingActionButton(
                                    emoji = "🌟",
                                    title = "一下子背出来",
                                    subtitle = "记得很牢，真棒！",
                                    bg = Color.White.copy(alpha = 0.10f),
                                    border = PoetryColors.GoldLight.copy(alpha = 0.55f),
                                    enabled = !session.submitting,
                                    onClick = {
                                        triggerWithParentLock("提交评价：一下子背出来") {
                                            onSubmitReview(poem.id, ReviewRating.PERFECT)
                                        }
                                    }
                                )
                                RatingActionButton(
                                    emoji = "👍",
                                    title = "想了想背出来",
                                    subtitle = "稍微想了一下下，顺利过关",
                                    bg = Color.White.copy(alpha = 0.08f),
                                    border = PoetryColors.ScrollPanelBorder,
                                    enabled = !session.submitting,
                                    onClick = {
                                        triggerWithParentLock("提交评价：想了想背出来") {
                                            onSubmitReview(poem.id, ReviewRating.GOOD)
                                        }
                                    }
                                )
                                RatingActionButton(
                                    emoji = "💡",
                                    title = "提醒了才背出",
                                    subtitle = "明天再来轻松巩固一下",
                                    bg = PoetryColors.GoldWarm.copy(alpha = 0.12f),
                                    border = PoetryColors.GoldWarm.copy(alpha = 0.45f),
                                    enabled = !session.submitting,
                                    onClick = {
                                        triggerWithParentLock("提交评价：提醒了才背出") {
                                            onSubmitReview(poem.id, ReviewRating.FUZZY)
                                        }
                                    }
                                )
                                RatingActionButton(
                                    emoji = "🔄",
                                    title = "忘了，再读一遍",
                                    subtitle = "马上打开全文跟着读熟",
                                    bg = PoetryColors.CtaRedBottom.copy(alpha = 0.25f),
                                    border = PoetryColors.CtaRedTop.copy(alpha = 0.55f),
                                    enabled = !session.submitting,
                                    onClick = {
                                        onSetAssistMode(AssistMode.FULL)
                                        showForgotModal = true
                                    }
                                )
                            }
                        }
                    }

                    // 打卡成功金色火花散射（非阻塞，低动画模式下自动跳过）
                    SparkCelebrationOverlay(triggerKey = completion)
                }
            }
            }
        }
    }

    if (showIllustrationModal && illustrations.isNotEmpty()) {
        PoemIllustrationModal(
            poem = poem,
            readyFrames = illustrations,
            initialIndex = modalInitialIndex,
            assistMode = assistMode,
            completionState = session.completionState,
            showPinyin = showPinyin,
            onDismiss = { showIllustrationModal = false }
        )
    }

    if (showRankDialog) {
        RankDetailDialog(
            rank = rank,
            onDismiss = { showRankDialog = false }
        )
    }

    if (showTranslationDialog) {
        AlertDialog(
            onDismissRequest = { showTranslationDialog = false },
            containerColor = PoetryColors.XuanTop,
            title = {
                Text(
                    text = "《${poem.title}》诗意",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.XuanInk
                )
            },
            text = {
                Text(
                    text = poem.translation?.takeIf { it.isNotBlank() }
                        ?: "这首古诗暂未录入诗意译文，可以请爸爸妈妈在「家长空间」补充哦。",
                    fontFamily = FontFamily.Serif,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    color = PoetryColors.ParentInk
                )
            },
            confirmButton = {
                Button(
                    onClick = { showTranslationDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
                ) {
                    Text("知道了", color = PoetryColors.ParentCtaText, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (pendingParentConfirm != null) {
        val (label, action) = pendingParentConfirm!!
        AlertDialog(
            onDismissRequest = { pendingParentConfirm = null },
            containerColor = PoetryColors.ParentPanel,
            title = { Text("🔒 家长防误触确认", fontWeight = FontWeight.Bold, color = PoetryColors.ParentInk) },
            text = { Text("确认由家长核验后执行「$label」吗？", fontSize = 14.sp, color = PoetryColors.ParentInk2) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingParentConfirm = null
                        action()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
                ) {
                    Text("确认提交", color = PoetryColors.ParentCtaText)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingParentConfirm = null }) {
                    Text("取消", color = PoetryColors.ParentInk2)
                }
            }
        )
    }

    if (showForgotModal) {
        val rescuePlanDesc = when {
            isGraduated ->
                "不会失去「五阶·莲花重生」毕业记录哦！请先照着全文再完整读背 1 遍，进入「莲心复燃」唤醒阶段，明天再来温柔巩固一次。"
            isRescue ->
                "唤醒过程中卡壳很正常！请先照着全文再完整读背 1 遍，明天继续轻松巩固。"
            st.subPhase == ActiveSubPhase.EARLY_1 || st.subPhase == ActiveSubPhase.EARLY_2 || st.stability < 4.0 ->
                "已为你打开全文，先照着再完整读背 1 遍，明天继续巩固。"
            else ->
                "之前的努力不会清零！请先照着全文再完整读背 1 遍，明天优先温柔温故一次。"
        }

        AlertDialog(
            onDismissRequest = { showForgotModal = false },
            containerColor = PoetryColors.XuanTop,
            title = {
                Text(
                    text = "没关系，忘掉很正常！",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.XuanInk
                )
            },
            text = {
                Text(
                    text = rescuePlanDesc,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = PoetryColors.ParentInk
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showForgotModal = false
                        triggerWithParentLock("提交评价：忘了，再读一遍") {
                            onSubmitReview(poem.id, ReviewRating.FORGOT)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
                ) {
                    Text("已经读熟 1 遍啦", color = PoetryColors.ParentCtaText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showForgotModal = false }) {
                    Text("先继续跟读", color = PoetryColors.ParentInk2)
                }
            }
        )
    }
}

@Composable
private fun XuanToolButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (active) PoetryColors.ParentFilterActive else PoetryColors.XuanMaskFill)
            .border(
                1.dp,
                if (active) PoetryColors.ParentFilterActive else PoetryColors.XuanFrame,
                RoundedCornerShape(99.dp)
            )
            .pressFeedback(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) Color.White else PoetryColors.XuanInk
        )
    }
}

@Composable
private fun RatingActionButton(
    emoji: String,
    title: String,
    subtitle: String,
    bg: Color,
    border: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .pressFeedback(interactionSource, enabled = enabled)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(emoji, fontSize = 22.sp)
        Column {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.SeaTextPrimary)
            Text(subtitle, fontSize = 11.sp, color = PoetryColors.SeaTextSecondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PoemLineRow(
    line: String,
    pys: List<String>,
    revealedCols: Set<Int>,
    isWeak: Boolean,
    isSpeaking: Boolean,
    showPinyin: Boolean,
    assistMode: AssistMode,
    charFontSize: TextUnit,
    boxSize: Dp,
    onRevealChar: (Int) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val lineBg = when {
        isSpeaking -> PoetryColors.PrimarySoft
        isWeak -> PoetryColors.WarnSoft.copy(alpha = 0.72f)
        else -> Color.Transparent
    }
    val rowModifier = Modifier
        .padding(vertical = 4.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(lineBg)
        .padding(horizontal = 12.dp, vertical = 4.dp)

    val content: @Composable () -> Unit = {
        line.forEachIndexed { ci, ch ->
            val isPunct = PinyinHelper.isPunctuation(ch)
            val initiallyMasked = !isPunct && when (assistMode) {
                AssistMode.FULL -> false
                AssistMode.FIRST_CHAR -> ci > 0
                AssistMode.CLOZE -> if (isWeak) ci >= 1 else ci >= line.length / 2
                AssistMode.BLIND -> true
            }
            val isRevealed = ci in revealedCols
            val masked = initiallyMasked && !isRevealed
            val pyText = pys.getOrNull(ci).orEmpty()

            val revealAnim = remember(isRevealed, reducedMotion) {
                Animatable(if (isRevealed && !reducedMotion) 0f else 1f)
            }
            LaunchedEffect(isRevealed, reducedMotion) {
                if (isRevealed && !reducedMotion) {
                    revealAnim.snapTo(0f)
                    revealAnim.animateTo(1f, tween(durationMillis = 200))
                } else {
                    revealAnim.snapTo(1f)
                }
            }
            val charAlpha = if (masked || !isRevealed || reducedMotion) 1f else revealAnim.value
            val charScale = if (masked || !isRevealed || reducedMotion) 1f else (0.88f + 0.12f * revealAnim.value)

            Column(
                modifier = Modifier
                    .padding(horizontal = if (isPunct) 1.dp else 3.dp)
                    .clickable(enabled = masked) { onRevealChar(ci) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (showPinyin) {
                    Text(
                        text = if (masked || isPunct) " " else pyText,
                        fontSize = 13.sp,
                        color = PoetryColors.XuanPinyin,
                        modifier = Modifier.graphicsLayer { alpha = charAlpha }
                    )
                }
                Box(
                    modifier = Modifier
                        .size(width = if (isPunct) 22.dp else boxSize, height = boxSize)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                masked -> PoetryColors.XuanMaskFill
                                isRevealed -> PoetryColors.WarnSoft
                                else -> Color.Transparent
                            }
                        )
                        .then(
                            if (masked) Modifier.border(1.5.dp, PoetryColors.XuanMaskBorder, RoundedCornerShape(10.dp))
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (masked) "" else ch.toString(),
                        fontSize = charFontSize,
                        fontFamily = FontFamily.Serif,
                        color = when {
                            isPunct -> PoetryColors.Ink3
                            isRevealed -> PoetryColors.ParentCta
                            else -> PoetryColors.XuanInk
                        },
                        modifier = Modifier.graphicsLayer {
                            alpha = charAlpha
                            scaleX = charScale
                            scaleY = charScale
                        }
                    )
                }
            }
        }
    }

    if (line.length <= 10) {
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom
        ) {
            content()
        }
    } else {
        FlowRow(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.Center,
            verticalArrangement = Arrangement.Bottom
        ) {
            content()
        }
    }
}
