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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.DuePoemItem
import cn.falimora.poetry.ui.ReciteSessionState
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors

private fun AssistMode.cnLabel(): String = when (this) {
    AssistMode.FULL -> "全文跟读"
    AssistMode.FIRST_CHAR -> "首字提示"
    AssistMode.CLOZE -> "易错挖空"
    AssistMode.BLIND -> "全遮盲背"
}

@Composable
fun ReciteScreen(
    poem: PoemEntity?,
    settings: AppSettingsEntity,
    session: ReciteSessionState,
    speakingLineIndex: Int,
    duePoems: List<DuePoemItem>,
    learningPoems: List<PoemEntity>,
    onSwitchPoem: (String) -> Unit,
    onBackHome: () -> Unit,
    onGoEditor: () -> Unit,
    onSetAssistMode: (AssistMode) -> Unit,
    onToggleRevealChar: (Int, Int) -> Unit,
    onToggleWeakLine: (Int) -> Unit,
    onSpeak: (PoemEntity) -> Unit,
    onStopSpeak: () -> Unit,
    onReadPractice: (String) -> Unit,
    onFirstRecited: (String) -> Unit,
    onSubmitReview: (String, ReviewRating) -> Unit
) {
    if (poem == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没有正在学习的古诗", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onGoEditor) {
                    Text("去斗半匠 75+80 词库挑一首")
                }
            }
        }
        return
    }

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
    var showSwitcherDialog by remember(poem.id) { mutableStateOf(false) }
    var pendingParentConfirm by remember(poem.id) { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val candidateCount = remember(duePoems, learningPoems) {
        (duePoems.map { it.poem.id } + learningPoems.map { it.id }).distinct().size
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
            // 顶部轻工具栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onBackHome, shape = RoundedCornerShape(10.dp)) {
                        Text("← 返回")
                    }
                    if (candidateCount > 1) {
                        OutlinedButton(
                            onClick = { showSwitcherDialog = true },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("⇄ 切诗 ($candidateCount)")
                        }
                    }
                    when {
                        isPaused -> StatusTag("⏸️ 已暂停排期", PoetryColors.BorderSoft, PoetryColors.Ink3)
                        isRescue -> StatusTag(
                            "💧 露珠唤醒 · 明日通过后恢复 ${String.format("%.1f", st.recoveryTargetS ?: 3.0)} 天",
                            PoetryColors.RescueSoft,
                            PoetryColors.Rescue
                        )
                        isLearning -> StatusTag("🌱 初学跟读 · 已读 ${st.learningReadDays} 天", PoetryColors.WarnSoft, Color(0xFFB86B11))
                        isGraduated -> StatusTag("🍎 硕果毕业 · 勋章保鲜", PoetryColors.SuccessSoft, PoetryColors.Success)
                        else -> StatusTag("${growth.icon} ${growth.label} (Lv.${growth.tier})", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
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
                        colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.PrimarySoft, contentColor = PoetryColors.PrimaryDark),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (speakingLineIndex >= 0) "⏹ 停止朗读" else "🔊 朗读古诗", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 中央超大字宣纸诗文区（可滚动以适配长诗）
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
                            text = mode.cnLabel(),
                            color = if (active) Color.White else PoetryColors.Ink2,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 右侧 32%：进度卡片与 4 级验收按钮面板
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 5 阶诗芽成长进度卡
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = when {
                            isLearning -> "初学跟读（已读 ${st.learningReadDays} 天）"
                            isRescue -> "💧 露珠唤醒中"
                            isGraduated -> "🍎 硕果毕业（勋章保鲜）"
                            else -> "${growth.icon} ${growth.label} (Lv.${growth.tier}/5)"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink
                    )
                    Text("难度 ${String.format("%.2f", st.difficulty)} · 稳定 ${String.format("%.1f", st.stability)}天", fontSize = 11.sp, color = PoetryColors.Ink3)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        isLearning -> "累计熟读 ${st.learningReadCount} 遍，脱稿独立背出后开启 FSRS 智能曲线。"
                        isRescue -> "温柔唤醒中，明日盲背通过后即恢复 ${String.format("%.1f", st.recoveryTargetS ?: 3.0)} 天记忆周期。"
                        isGraduated -> "已点亮毕业勋章（S ≥ 90 天），到期保鲜抽查不会剥夺勋章。"
                        else -> "智能幂律遗忘曲线：根据每次回忆把握度动态计算最省力的复习间隔。"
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

            // 验收操作区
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
                if (isPaused) {
                    Text("排期已暂停", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PoetryColors.PaperBg)
                            .padding(14.dp)
                    ) {
                        Text(
                            "⏸️ 该古诗当前处于「暂停排期」状态，暂不参与记忆调度。你可以自由跟读复习，如需恢复排期请前往「诗词书架」点击「恢复排期」。",
                            fontSize = 13.sp,
                            color = PoetryColors.Ink2,
                            lineHeight = 20.sp
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = onBackHome,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("返回今日背诵")
                    }
                } else if (isLearning) {
                    Text("初学跟读与通关", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    RatingActionButton(
                        emoji = "📖",
                        title = "今日已熟读 (+1⭐)",
                        subtitle = "记录今日跟读天数，不急着背出也能攒星星",
                        bg = PoetryColors.WarnSoft,
                        border = Color(0xFFF2D2A2),
                        onClick = { onReadPractice(poem.id) }
                    )
                    RatingActionButton(
                        emoji = "🌟",
                        title = "首次独立背出！开启记忆曲线 (+5⭐)",
                        subtitle = "明日早 07:00 解锁初生新芽巩固",
                        bg = PoetryColors.SuccessSoft,
                        border = Color(0xFFBFE6CC),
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
                            "💡 建议先用「全文跟读 → 首字提示 → 全遮盲背」循序练熟，每天点一次「今日已熟读」，首次独立背完再点击通关。",
                            fontSize = 12.sp,
                            color = PoetryColors.Ink2,
                            lineHeight = 19.sp
                        )
                    }
                } else {
                    val (previewPerfect, previewGood, previewFuzzy) = remember(
                        poem.id,
                        poem.version,
                        poem.updatedAtMs,
                        settings.dayCutoffHour,
                        settings.targetRetention,
                        settings.maxIntervalDays,
                        assistMode,
                        session.peekCount
                    ) {
                        val cfg = AlgoConfig(settings.dayCutoffHour, settings.targetRetention, settings.maxIntervalDays)
                        val nowMs = System.currentTimeMillis()
                        Triple(
                            PoetryScheduler.applyReview(st, ReviewRating.PERFECT, nowMs, cfg, assistMode, session.peekCount),
                            PoetryScheduler.applyReview(st, ReviewRating.GOOD, nowMs, cfg, assistMode, session.peekCount),
                            PoetryScheduler.applyReview(st, ReviewRating.FUZZY, nowMs, cfg, assistMode, session.peekCount)
                        )
                    }
                    val isGated = assistMode != AssistMode.BLIND || session.peekCount > 0

                    Text("家长背诵验收评价", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    if (isGated) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(PoetryColors.WarnSoft)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "💧 当前使用了辅助提示或偷看(${session.peekCount}字)，评价将温柔安排明日盲背确认",
                                fontSize = 11.sp,
                                color = Color(0xFF9C5809)
                            )
                        }
                    }
                    RatingActionButton(
                        emoji = "🌟",
                        title = "脱口而出",
                        subtitle = "预计 +${previewPerfect.nextGapDays} 天后复习",
                        bg = Color(0xFFF4FBF6),
                        border = Color(0xFFBFE6CC),
                        onClick = { triggerWithParentLock("提交评价：脱口而出") { onSubmitReview(poem.id, ReviewRating.PERFECT) } }
                    )
                    RatingActionButton(
                        emoji = "👍",
                        title = "想了一下背出",
                        subtitle = "预计 +${previewGood.nextGapDays} 天后复习",
                        bg = Color(0xFFF3FAF8),
                        border = Color(0xFFBFE2DC),
                        onClick = { triggerWithParentLock("提交评价：想了一下背出") { onSubmitReview(poem.id, ReviewRating.GOOD) } }
                    )
                    RatingActionButton(
                        emoji = "🤔",
                        title = "有点模糊（需提示）",
                        subtitle = "预计 +${previewFuzzy.nextGapDays} 天后唤醒巩固，不清零",
                        bg = Color(0xFFFFF9EE),
                        border = Color(0xFFF2D2A2),
                        onClick = { triggerWithParentLock("提交评价：有点模糊") { onSubmitReview(poem.id, ReviewRating.FUZZY) } }
                    )
                    RatingActionButton(
                        emoji = "🔄",
                        title = "忘记了（重学）",
                        subtitle = "当场再读 1 遍，启动温柔唤醒 (+1天)",
                        bg = Color(0xFFFFF5F3),
                        border = Color(0xFFF2C4BB),
                        onClick = {
                            onSetAssistMode(AssistMode.FULL)
                            showForgotModal = true
                        }
                    )
                }
            }
        }
    }

    if (showSwitcherDialog) {
        AlertDialog(
            onDismissRequest = { showSwitcherDialog = false },
            title = { Text("切换今日待背 / 初学古诗", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (duePoems.isNotEmpty()) {
                        item(key = "header_due") {
                            Text(
                                text = "今日待背复习 (${duePoems.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = PoetryColors.PrimaryDark
                            )
                        }
                        items(duePoems, key = { "due_${it.poem.id}" }) { item ->
                            val isCurrent = item.poem.id == poem.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) PoetryColors.PrimarySoft else PoetryColors.PaperBg)
                                    .border(
                                        width = 1.dp,
                                        color = if (isCurrent) PoetryColors.Primary else PoetryColors.Border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        showSwitcherDialog = false
                                        if (!isCurrent) onSwitchPoem(item.poem.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.poem.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                    Text(
                                        text = if (item.isRescue) "💧 露珠唤醒 · 记忆 ${item.retentionPercent}%"
                                        else "${item.growthTier.icon} ${item.growthTier.label} · 记忆 ${item.retentionPercent}%",
                                        fontSize = 11.sp,
                                        color = PoetryColors.Ink2
                                    )
                                }
                                if (isCurrent) {
                                    StatusTag("当前", PoetryColors.Primary, Color.White)
                                }
                            }
                        }
                    }
                    if (learningPoems.isNotEmpty()) {
                        item(key = "header_learning") {
                            Text(
                                text = "初学跟读中 (${learningPoems.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFB86B11),
                                modifier = Modifier.padding(top = if (duePoems.isNotEmpty()) 6.dp else 0.dp)
                            )
                        }
                        items(learningPoems, key = { "learn_${it.id}" }) { item ->
                            val isCurrent = item.id == poem.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) PoetryColors.WarnSoft else PoetryColors.PaperBg)
                                    .border(
                                        width = 1.dp,
                                        color = if (isCurrent) PoetryColors.Warn else PoetryColors.Border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        showSwitcherDialog = false
                                        if (!isCurrent) onSwitchPoem(item.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                    Text(
                                        text = "🌱 已读 ${item.learningReadDays} 天 · ${item.learningReadCount} 遍",
                                        fontSize = 11.sp,
                                        color = PoetryColors.Ink2
                                    )
                                }
                                if (isCurrent) {
                                    StatusTag("当前", PoetryColors.Warn, Color.White)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSwitcherDialog = false }) {
                    Text("关闭")
                }
            }
        )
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

    // 「忘记了」当场唤醒弹窗
    if (showForgotModal) {
        val rescuePlanDesc = when {
            isGraduated -> {
                "不会剥夺已获得的「毕业勋章」！请先陪孩子照着全文再完整背 1 遍，随后系统自动安排明日(+1天)温柔唤醒确认，通过后立即恢复长周期。"
            }
            isRescue -> {
                "唤醒过程中再次卡壳很正常！请陪孩子照着全文再完整背 1 遍，系统将平滑调低唤醒目标并安排明日(+1天)继续巩固。"
            }
            st.subPhase == ActiveSubPhase.EARLY_1 || st.subPhase == ActiveSubPhase.EARLY_2 || st.stability < 4.0 -> {
                "当前处于初生新芽地基阶段，已自动切回「全文跟读」。带孩子再完整背 1 遍后，明天将重新巩固。"
            }
            else -> {
                "根据记忆「重学节省效应」，不会把之前的努力清零！请先陪孩子照着全文再完整背 1 遍，随后系统自动安排明日(+1天)露珠唤醒，通过后直接恢复残余稳定性！"
            }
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
                        triggerWithParentLock("提交评价：忘记了（启动唤醒）") {
                            onSubmitReview(poem.id, ReviewRating.FORGOT)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Rescue)
                ) {
                    Text("已陪孩子重背 1 遍，启动抢救")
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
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
