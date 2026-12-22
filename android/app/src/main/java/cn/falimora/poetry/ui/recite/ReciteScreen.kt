package cn.falimora.poetry.ui.recite

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.AppTab
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.ReciteFlowReducer
import cn.falimora.poetry.ui.ReciteQueueMode
import cn.falimora.poetry.ui.ReciteRoute
import cn.falimora.poetry.ui.ReciteSessionState
import cn.falimora.poetry.ui.theme.PoetryColors

private fun AssistMode.kidLabel(): String = when (this) {
    AssistMode.FULL -> "① 看着读"
    AssistMode.FIRST_CHAR -> "② 看首字"
    AssistMode.CLOZE -> "③ 挖空练"
    AssistMode.BLIND -> "④ 遮住背"
}

@Composable
fun ReciteScreen(
    poem: PoemEntity?,
    uiState: PoetryUiState,
    route: ReciteRoute,
    session: ReciteSessionState,
    speakingLineIndex: Int,
    onSwitchPoem: (String) -> Unit,
    onExitRecite: () -> Unit,
    onSetAssistMode: (AssistMode) -> Unit,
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
                Text("返回")
            }
        }
        return
    }

    val settings = uiState.settings
    val st = remember(poem.id, poem.version, poem.updatedAtMs) { poem.toScheduleState() }
    val growth = remember(st) { PoetryScheduler.deriveGrowthTier(st) }
    val isLearning = st.status == PoemStatus.LEARNING
    val isPaused = st.status == PoemStatus.PAUSED
    val isRescue = st.subPhase == ActiveSubPhase.RECOVER
    val isGraduated = st.graduatedAtMs != null

    val assistMode = session.assistMode
    val revealedChars = session.revealedChars
    val sessionWeakLines = session.sessionWeakLines

    var showPinyin by remember(poem.id) { mutableStateOf(settings.showPinyinByDefault) }
    var showTranslation by remember(poem.id) { mutableStateOf(false) }
    var showForgotModal by remember(poem.id) { mutableStateOf(false) }
    var pendingParentConfirm by remember(poem.id) { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val backButtonLabel = when (route.originTab) {
        AppTab.HOME -> "← 回首页"
        AppTab.GARDEN -> "← 回诗芽园"
        AppTab.PARENT -> "← 回家长空间"
    }

    // P1-1：随 uiState 响应式重算有效连背队列与下一首目标，避免 Room Flow 异步延迟误判全部通关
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

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 左侧 68%：宣纸沉浸背诵卷轴
        Column(
            modifier = Modifier
                .weight(1.9f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFFFFDF7), Color(0xFFFAF3E6))))
                .border(2.dp, Color(0xFFE5D9C3), RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 顶部轻工具栏：返回 + 连背进度条 + 拼音/诗意/朗读
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onExitRecite, shape = RoundedCornerShape(10.dp)) {
                        Text(backButtonLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }

                    if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE && effectiveIds.isNotEmpty()) {
                        val curIdx = effectiveIds.indexOf(poem.id).coerceAtLeast(0)
                        if (effectiveIds.size > 1) {
                            OutlinedButton(
                                onClick = {
                                    val prevIdx = (curIdx - 1 + effectiveIds.size) % effectiveIds.size
                                    onSwitchPoem(effectiveIds[prevIdx])
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("‹", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(PoetryColors.CardBg)
                                .border(1.dp, PoetryColors.Border, RoundedCornerShape(99.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "今日第 ${curIdx + 1}/${effectiveIds.size} 首",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = PoetryColors.Ink
                            )
                            effectiveIds.forEach { id ->
                                val isCurrent = id == poem.id
                                val isDone = id in route.completedInRunIds
                                Box(
                                    modifier = Modifier
                                        .size(if (isCurrent) 11.dp else 8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isCurrent -> PoetryColors.Primary
                                                isDone -> PoetryColors.Success
                                                else -> PoetryColors.Border
                                            }
                                        )
                                        .clickable(enabled = !isCurrent) { onSwitchPoem(id) }
                                )
                            }
                        }

                        if (effectiveIds.size > 1) {
                            OutlinedButton(
                                onClick = {
                                    val nextIdx = (curIdx + 1) % effectiveIds.size
                                    onSwitchPoem(effectiveIds[nextIdx])
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("›", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showPinyin = !showPinyin }, shape = RoundedCornerShape(10.dp)) {
                        Text(if (showPinyin) "拼音：开" else "拼音：关")
                    }
                    OutlinedButton(onClick = { showTranslation = !showTranslation }, shape = RoundedCornerShape(10.dp)) {
                        Text(if (showTranslation) "收起诗意" else "看诗意")
                    }
                    Button(
                        onClick = { if (speakingLineIndex >= 0) onStopSpeak() else onSpeak(poem) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PoetryColors.PrimarySoft,
                            contentColor = PoetryColors.PrimaryDark
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (speakingLineIndex >= 0) "⏹ 停止朗读" else "🔊 朗读古诗", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 中央超大字宣纸诗文区
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = poem.title,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    color = PoetryColors.Ink
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(poem.dynasty?.let { "〔$it〕" }, poem.author).joinToString(""),
                    fontSize = 15.sp,
                    color = PoetryColors.Ink2
                )
                Spacer(modifier = Modifier.height(20.dp))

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

                if (showTranslation && !poem.translation.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(PoetryColors.CardBg)
                            .border(1.dp, PoetryColors.Border, RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Text("📖 诗意助记：${poem.translation}", fontSize = 14.sp, color = PoetryColors.Ink2, lineHeight = 22.sp)
                    }
                }
            }

            // 底部 4 档阶梯辅助切换条
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistMode.entries.forEach { mode ->
                    val active = mode == assistMode
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (active) PoetryColors.Primary else PoetryColors.CardBg)
                            .border(1.dp, if (active) PoetryColors.Primary else PoetryColors.Border, RoundedCornerShape(99.dp))
                            .clickable { onSetAssistMode(mode) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = mode.kidLabel(),
                            color = if (active) Color.White else PoetryColors.Ink2,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 右侧 32%：去算法化成长卡片 + 连背结算卡 / 儿童友好打卡区
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部成长阶段卡（隐藏 D/S 与算法长文案）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = when {
                        isPaused -> "⏸️ 已暂停排期"
                        isLearning -> "📖 初学跟读（已读 ${st.learningReadDays} 天）"
                        isRescue -> "💧 露珠温故中"
                        isGraduated -> "🍎 大苹果毕业诗"
                        else -> "${growth.icon} ${growth.label}"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.Ink
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        isPaused -> "目前不排进今日任务，随时可以跟着听和读。"
                        isLearning -> "先把诗读熟，能独立背出来就点亮小芽啦！"
                        isRescue -> "昨天有点模糊，今天再来温柔背一遍就记住啦。"
                        isGraduated -> "这首诗已经结出大苹果啦，轻松重温一下吧！"
                        else -> "每背过一次，小树苗就会往大苹果迈进一步哦！"
                    },
                    fontSize = 12.sp,
                    color = PoetryColors.Ink2,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 1..5) {
                        val c = when {
                            isGraduated || i < growth.tier -> PoetryColors.Success
                            i == growth.tier && isRescue -> PoetryColors.Rescue
                            i == growth.tier -> PoetryColors.Primary
                            else -> PoetryColors.BorderSoft
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(c)
                        )
                    }
                }
            }

            // 操作区 / 连背结算卡
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val completion = session.completionState
                val alreadyCompletedActiveInRun = route.queueMode == ReciteQueueMode.TODAY_CHALLENGE &&
                    poem.id in route.completedInRunIds &&
                    !isLearning

                when {
                    isPaused -> {
                        Text("排期已暂停", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(PoetryColors.PaperBg)
                                .padding(14.dp)
                        ) {
                            Text(
                                "⏸️ 这首古诗目前处于「暂停排期」状态，你可以自由跟读听朗读；如需恢复排期请让爸爸妈妈在「家长空间」开启。",
                                fontSize = 13.sp,
                                color = PoetryColors.Ink2,
                                lineHeight = 20.sp
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        OutlinedButton(
                            onClick = onExitRecite,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(backButtonLabel)
                        }
                    }

                    completion != null -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.verticalGradient(listOf(PoetryColors.SuccessSoft, PoetryColors.PaperBg)))
                                .border(1.5.dp, Color(0xFFBFE6CC), RoundedCornerShape(16.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE && nextPendingPoem == null) "🏆" else "🎉",
                                fontSize = 38.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = completion.headline,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = PoetryColors.Ink
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = completion.subline,
                                fontSize = 12.sp,
                                color = PoetryColors.Ink2
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            if (route.queueMode == ReciteQueueMode.TODAY_CHALLENGE) {
                                if (nextPendingPoem != null) {
                                    Button(
                                        onClick = { onSwitchPoem(nextPendingPoem.id) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                                    ) {
                                        Text(
                                            text = "▶ 下一首：《${nextPendingPoem.title}》（还剩 $remainingPendingCount 首）",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = onExitRecite,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("先回首页休息")
                                    }
                                } else {
                                    Button(
                                        onClick = onExitRecite,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Success)
                                    ) {
                                        Text("🏆 今日古诗全部通关！回首页", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = onExitRecite,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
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
                            Text("↩️ 点错了？撤销这次打卡", fontSize = 12.sp, color = PoetryColors.Ink3)
                        }
                    }

                    alreadyCompletedActiveInRun -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(PoetryColors.PaperBg)
                                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("✅", fontSize = 34.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("这首今天已经完成啦！", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("可以点上面「🔊 朗读古诗」再听一遍", fontSize = 12.sp, color = PoetryColors.Ink2)
                            Spacer(modifier = Modifier.height(14.dp))
                            if (nextPendingPoem != null) {
                                Button(
                                    onClick = { onSwitchPoem(nextPendingPoem.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                                ) {
                                    Text("▶ 继续下一首：《${nextPendingPoem.title}》")
                                }
                            } else {
                                OutlinedButton(onClick = onExitRecite, modifier = Modifier.fillMaxWidth()) {
                                    Text(backButtonLabel)
                                }
                            }
                        }
                        TextButton(
                            onClick = { onUndoFromRecite(poem.id) },
                            enabled = !session.submitting,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("↩️ 撤销刚才打卡", fontSize = 12.sp, color = PoetryColors.Ink3)
                        }
                    }

                    isLearning -> {
                        Text("初学跟读与通关", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                        if (poem.id in uiState.todayReadPracticePoemIds) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PoetryColors.SuccessSoft)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "✓ 今天已经熟读过啦，可以直接挑战自己背哦",
                                    fontSize = 11.sp,
                                    color = PoetryColors.Success,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        RatingActionButton(
                            emoji = "📖",
                            title = "跟着读完一遍",
                            subtitle = "记录今日熟读，不用急着背出",
                            bg = PoetryColors.WarnSoft,
                            border = Color(0xFFF2D2A2),
                            enabled = !session.submitting,
                            onClick = { onReadPractice(poem.id) }
                        )
                        RatingActionButton(
                            emoji = "🌟",
                            title = "我能自己背出来！",
                            subtitle = "点亮小芽，明天开始巩固",
                            bg = PoetryColors.SuccessSoft,
                            border = Color(0xFFBFE6CC),
                            enabled = !session.submitting,
                            onClick = { triggerWithParentLock("首次独立背出通关") { onFirstRecited(poem.id) } }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(PoetryColors.PaperBg)
                                .padding(12.dp)
                        ) {
                            Text(
                                "💡 不会读的字点上面「🔊 朗读古诗」，或用下方「① 看着读 → ④ 遮住背」一步步练熟。",
                                fontSize = 12.sp,
                                color = PoetryColors.Ink2,
                                lineHeight = 19.sp
                            )
                        }
                    }

                    else -> {
                        val isGated = assistMode != AssistMode.BLIND || session.peekCount > 0

                        Text("背完选一个最像自己的表现吧", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                        if (isGated) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PoetryColors.WarnSoft)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "💧 用了小提示，明天再不看字背一遍就过关啦",
                                    fontSize = 11.sp,
                                    color = Color(0xFF9C5809)
                                )
                            }
                        }
                        RatingActionButton(
                            emoji = "🌟",
                            title = "一下子背出来",
                            subtitle = "记得很牢，真棒！",
                            bg = Color(0xFFF4FBF6),
                            border = Color(0xFFBFE6CC),
                            enabled = !session.submitting,
                            onClick = { triggerWithParentLock("提交评价：一下子背出来") { onSubmitReview(poem.id, ReviewRating.PERFECT) } }
                        )
                        RatingActionButton(
                            emoji = "👍",
                            title = "想了想背出来",
                            subtitle = "稍微想了一下下，顺利过关",
                            bg = Color(0xFFF3FAF8),
                            border = Color(0xFFBFE2DC),
                            enabled = !session.submitting,
                            onClick = { triggerWithParentLock("提交评价：想了想背出来") { onSubmitReview(poem.id, ReviewRating.GOOD) } }
                        )
                        RatingActionButton(
                            emoji = "💡",
                            title = "提醒了才背出",
                            subtitle = "明天再来轻松巩固一下",
                            bg = Color(0xFFFFF9EE),
                            border = Color(0xFFF2D2A2),
                            enabled = !session.submitting,
                            onClick = { triggerWithParentLock("提交评价：提醒了才背出") { onSubmitReview(poem.id, ReviewRating.FUZZY) } }
                        )
                        RatingActionButton(
                            emoji = "🔄",
                            title = "忘了，再读一遍",
                            subtitle = "马上打开全文跟着读熟",
                            bg = Color(0xFFFFF5F3),
                            border = Color(0xFFF2C4BB),
                            enabled = !session.submitting,
                            onClick = {
                                onSetAssistMode(AssistMode.FULL)
                                showForgotModal = true
                            }
                        )
                    }
                }
            }
        }
    }

    if (pendingParentConfirm != null) {
        val (label, action) = pendingParentConfirm!!
        AlertDialog(
            onDismissRequest = { pendingParentConfirm = null },
            containerColor = PoetryColors.CardBg,
            title = { Text("🔒 家长防误触确认", fontWeight = FontWeight.Bold) },
            text = { Text("确认由家长核验后执行「$label」吗？", fontSize = 14.sp, color = PoetryColors.Ink2) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingParentConfirm = null
                        action()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                ) {
                    Text("确认提交")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingParentConfirm = null }) {
                    Text("取消")
                }
            }
        )
    }

    if (showForgotModal) {
        val rescuePlanDesc = when {
            isGraduated ->
                "不会失去「大苹果毕业勋章」哦！请先照着全文再完整读背 1 遍，明天再来温柔巩固一次。"
            isRescue ->
                "唤醒过程中卡壳很正常！请先照着全文再完整读背 1 遍，明天继续轻松巩固。"
            st.subPhase == ActiveSubPhase.EARLY_1 || st.subPhase == ActiveSubPhase.EARLY_2 || st.stability < 4.0 ->
                "已为你打开全文，先照着再完整读背 1 遍，明天继续巩固。"
            else ->
                "之前的努力不会清零！请先照着全文再完整读背 1 遍，明天优先温柔温故一次。"
        }

        AlertDialog(
            onDismissRequest = { showForgotModal = false },
            containerColor = PoetryColors.CardBg,
            title = { Text("💛 没关系，忘掉很正常！", fontWeight = FontWeight.Bold) },
            text = { Text(rescuePlanDesc, fontSize = 14.sp, lineHeight = 22.sp, color = PoetryColors.Ink2) },
            confirmButton = {
                Button(
                    onClick = {
                        showForgotModal = false
                        triggerWithParentLock("提交评价：忘了，再读一遍") {
                            onSubmitReview(poem.id, ReviewRating.FORGOT)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Rescue)
                ) {
                    Text("已经读熟 1 遍啦")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showForgotModal = false }) {
                    Text("先继续跟读")
                }
            }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(emoji, fontSize = 24.sp)
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
            Text(subtitle, fontSize = 11.sp, color = PoetryColors.Ink2)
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
    boxSize: androidx.compose.ui.unit.Dp,
    onRevealChar: (Int) -> Unit
) {
    val lineBg = when {
        isSpeaking -> PoetryColors.PrimarySoft
        isWeak -> PoetryColors.WarnSoft.copy(alpha = 0.65f)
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
                        color = PoetryColors.Pinyin
                    )
                }
                Box(
                    modifier = Modifier
                        .size(width = if (isPunct) 22.dp else boxSize, height = boxSize)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                masked -> PoetryColors.MaskFill
                                isRevealed -> PoetryColors.WarnSoft
                                else -> Color.Transparent
                            }
                        )
                        .then(
                            if (masked) Modifier.border(1.5.dp, PoetryColors.MaskBorder, RoundedCornerShape(10.dp))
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
                            isRevealed -> Color(0xFF9C5809)
                            else -> PoetryColors.Ink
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
