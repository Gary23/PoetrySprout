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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.EbbinghausScheduler
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ReviewRating
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors

enum class AssistMode(val label: String) {
    FULL("全文跟读"),
    FIRST_CHAR("首字提示"),
    CLOZE("易错挖空"),
    BLIND("全遮盲背")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReciteScreen(
    poem: PoemEntity?,
    settings: AppSettingsEntity,
    speakingLineIndex: Int,
    onBackHome: () -> Unit,
    onGoEditor: () -> Unit,
    onSpeak: (PoemEntity) -> Unit,
    onStopSpeak: () -> Unit,
    onFirstRecited: (String) -> Unit,
    onSubmitReview: (String, ReviewRating, String, List<Int>) -> Unit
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

    val isLearning = poem.status == PoemStatus.LEARNING.name
    val isRescue = poem.status == PoemStatus.RELEARNING.name
    val isMastered = poem.status == PoemStatus.MASTERED.name

    var assistMode by remember(poem.id) {
        mutableStateOf(if (isLearning) AssistMode.FULL else AssistMode.BLIND)
    }
    var showPinyin by remember(poem.id) { mutableStateOf(settings.showPinyinByDefault) }
    var showTranslation by remember(poem.id) { mutableStateOf(false) }
    var showForgotModal by remember(poem.id) { mutableStateOf(false) }

    val revealedChars = remember(poem.id, assistMode) { mutableStateListOf<String>() }
    val sessionWeakLines = remember(poem.id) { mutableStateListOf<Int>() }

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
                    when {
                        isRescue -> StatusTag(
                            "🛡️ 抢救加固 · 第 ${poem.relearnStepIndex + 1}/${poem.relearnSteps.size.coerceAtLeast(1)} 步",
                            PoetryColors.RescueSoft,
                            PoetryColors.Rescue
                        )
                        isLearning -> StatusTag("🌱 初学模式 · 待首次独立背出", PoetryColors.WarnSoft, Color(0xFFB86B11))
                        poem.status == PoemStatus.MASTERED.name -> StatusTag("🏆 已毕业 · 荣誉抽查", PoetryColors.SuccessSoft, PoetryColors.Success)
                        else -> StatusTag("📅 第 ${poem.stage}/8 轮 · ${EbbinghausScheduler.getStageName(poem.stage)}", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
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
                    val lineBg = when {
                        isSpeaking -> PoetryColors.PrimarySoft
                        isWeak -> PoetryColors.WarnSoft.copy(alpha = 0.65f)
                        else -> Color.Transparent
                    }

                    FlowRow(
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(lineBg)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        val pys = poem.pinyinLines.getOrNull(li).orEmpty()
                        line.forEachIndexed { ci, ch ->
                            val isPunct = PinyinHelper.isPunctuation(ch)
                            val key = "$li-$ci"
                            val initiallyMasked = !isPunct && when (assistMode) {
                                AssistMode.FULL -> false
                                AssistMode.FIRST_CHAR -> ci > 0
                                AssistMode.CLOZE -> if (isWeak) ci >= 1 else ci >= line.length / 2
                                AssistMode.BLIND -> true
                            }
                            val isRevealed = key in revealedChars
                            val masked = initiallyMasked && !isRevealed
                            val pyText = pys.getOrNull(ci).orEmpty()

                            Column(
                                modifier = Modifier
                                    .padding(horizontal = if (isPunct) 1.dp else 3.dp)
                                    .clickable(enabled = masked) {
                                        revealedChars.add(key)
                                        if (assistMode == AssistMode.BLIND && li !in sessionWeakLines) {
                                            sessionWeakLines.add(li)
                                        }
                                    },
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
                            .clickable { assistMode = mode }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = mode.label,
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
            // 艾宾浩斯 8 轮进度条卡片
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
                            isLearning -> "初学阶段（未入曲线）"
                            isRescue -> if (poem.resumeStage == 9) "抢救目标：恢复已毕业" else "抢救目标：第 ${poem.resumeStage ?: 6}/8 轮"
                            isMastered -> "已毕业（105天通关）"
                            else -> "标准第 ${poem.stage} / 8 轮"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink
                    )
                    Text("难度系数 ${String.format("%.2f", poem.easeFactor)}", fontSize = 12.sp, color = PoetryColors.Ink3)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        isRescue && poem.resumeStage == 9 ->
                            "纯天级短周期抢救中，全部通过后无缝恢复已毕业状态，不剥夺毕业勋章。"
                        isRescue ->
                            "纯天级短周期抢救中，全部通过后无缝回归第 ${poem.resumeStage ?: 6} 轮，不打回原点。"
                        else ->
                            "纯自然日调度：+1/+1/+2/+4/+7/+15/+30/+45 天，动态以今天打卡日顺延。"
                    },
                    fontSize = 12.sp,
                    color = PoetryColors.Ink2,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 1..8) {
                        val c = when {
                            poem.status == PoemStatus.MASTERED.name || i < poem.stage -> PoetryColors.Success
                            i == poem.stage && isRescue -> PoetryColors.Rescue
                            i == poem.stage -> PoetryColors.Primary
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
                if (isLearning) {
                    Text("初学通关验收", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    RatingActionButton(
                        emoji = "🌟",
                        title = "首次独立背出！开启艾宾浩斯",
                        subtitle = "明日早 07:00 解锁第 1/8 轮（连背第 2 天）",
                        bg = PoetryColors.SuccessSoft,
                        border = Color(0xFFBFE6CC),
                        onClick = { onFirstRecited(poem.id) }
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
                            "💡 建议先用「全文跟读 → 首字提示 → 全遮盲背」循序练熟，首次独立背完再点击通关。",
                            fontSize = 12.sp,
                            color = PoetryColors.Ink2,
                            lineHeight = 19.sp
                        )
                    }
                } else {
                    val cfg = AlgoConfig(settings.dayCutoffHour, settings.spotCheckFirstDays, settings.spotCheckLaterDays)
                    val nextGap = if (poem.stage >= 8) {
                        settings.spotCheckFirstDays
                    } else {
                        EbbinghausScheduler.calcStageGapDays(poem.stage + 1, poem.easeFactor)
                    }
                    val passSubtitle = when {
                        isRescue && poem.relearnStepIndex + 1 < poem.relearnSteps.size ->
                            "进入抢救下一步（+${poem.relearnSteps[poem.relearnStepIndex + 1]} 天）"
                        isRescue && poem.resumeStage == 9 ->
                            "完成抢救！恢复已毕业状态"
                        isRescue ->
                            "完成抢救！回归第 ${poem.resumeStage ?: 6} 轮"
                        isMastered ->
                            "荣誉抽查通过 🏆（+${EbbinghausScheduler.nextSpotCheckDays(poem.masteredCheckCount + 1, cfg)} 天后再次抽查）"
                        poem.stage >= 8 ->
                            "通关毕业 🎉（+${settings.spotCheckFirstDays} 天首次保鲜抽查）"
                        else ->
                            "进入第 ${poem.stage + 1}/8 轮 · 约 +$nextGap 天后"
                    }
                    val fuzzySubtitle = when {
                        isRescue && poem.relearnFuzzyStreak >= 1 ->
                            "上次已模糊，再次模糊将视同忘记并重置回第 1 步"
                        isRescue ->
                            "当前步骤明天(+1天)再测一次；连续两次将视同忘记"
                        isMastered ->
                            "保留毕业勋章，轻度抢救（+1天 → +7天）后恢复"
                        else ->
                            "先明天(+1天)巩固，小幅回退不归零"
                    }

                    Text("家长背诵验收评价", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    RatingActionButton(
                        emoji = "🌟",
                        title = "脱口而出",
                        subtitle = passSubtitle,
                        bg = Color(0xFFF4FBF6),
                        border = Color(0xFFBFE6CC),
                        onClick = { onSubmitReview(poem.id, ReviewRating.PERFECT, assistMode.name, sessionWeakLines.toList()) }
                    )
                    RatingActionButton(
                        emoji = "👍",
                        title = "想了一下背出",
                        subtitle = passSubtitle,
                        bg = Color(0xFFF3FAF8),
                        border = Color(0xFFBFE2DC),
                        onClick = { onSubmitReview(poem.id, ReviewRating.GOOD, assistMode.name, sessionWeakLines.toList()) }
                    )
                    RatingActionButton(
                        emoji = "🤔",
                        title = "有点模糊（需提示）",
                        subtitle = fuzzySubtitle,
                        bg = Color(0xFFFFF9EE),
                        border = Color(0xFFF2D2A2),
                        onClick = { onSubmitReview(poem.id, ReviewRating.FUZZY, assistMode.name, sessionWeakLines.toList()) }
                    )
                    RatingActionButton(
                        emoji = "🔄",
                        title = "忘记了（重学）",
                        subtitle = "当场再读 1 遍，启动纯天级抢救",
                        bg = Color(0xFFFFF5F3),
                        border = Color(0xFFF2C4BB),
                        onClick = {
                            assistMode = AssistMode.FULL
                            showForgotModal = true
                        }
                    )
                }
            }
        }
    }

    // 「忘记了」当场唤醒弹窗
    if (showForgotModal) {
        val rescuePlanDesc = when {
            isMastered -> {
                "不会剥夺已获得的「毕业勋章」！请先陪孩子照着全文再完整背 1 遍，随后系统自动安排保鲜抢救（+1天 → +3天 → +7天 → +15天），通过后自动恢复已毕业状态。"
            }
            isRescue -> {
                val nextResume = if (poem.resumeStage == 9) 6 else maxOf(4, (poem.resumeStage ?: 5) - 1)
                val stepsDesc = if (poem.relearnSteps.isNotEmpty()) {
                    poem.relearnSteps.joinToString(" → ") { "+${it}天" }
                } else {
                    "+1天"
                }
                "抢救过程中再次卡壳很正常！请陪孩子照着全文再完整背 1 遍，系统将重置回抢救第 1 步（$stepsDesc），通过后回归第 $nextResume/8 轮进一步稳固记忆。"
            }
            poem.stage <= 3 -> {
                "当前处于早期巩固阶段，已自动切回「全文跟读」。带孩子再完整背 1 遍后，明天将从第 1/8 轮重新打牢连背 3 天基础。"
            }
            else -> {
                val resume = when {
                    poem.stage <= 4 -> 4
                    poem.stage == 5 -> 5
                    else -> 6
                }
                val stepsDesc = if (poem.stage <= 5) "+1天 → +3天" else "+1天 → +3天 → +7天"
                "根据艾宾浩斯「重学节省效应」，不会把之前的努力清零！请先陪孩子照着全文再完整背 1 遍，随后系统自动安排纯天级抢救（$stepsDesc），通过后无缝回归第 $resume/8 轮！"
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
                        onSubmitReview(poem.id, ReviewRating.FORGOT, AssistMode.FULL.name, sessionWeakLines.toList())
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
