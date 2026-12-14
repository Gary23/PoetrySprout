package cn.falimora.poetry.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.ui.DuePoemItem
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.theme.PoetryColors
import java.time.temporal.ChronoUnit

private val WEEKDAY_CN = arrayOf("一", "二", "三", "四", "五", "六", "日")

@Composable
fun HomeScreen(
    uiState: PoetryUiState,
    onOpenRecite: (String) -> Unit,
    onReadPractice: (String) -> Unit,
    onGoEditor: () -> Unit
) {
    val settings = uiState.settings
    val cap = settings.dailyReviewCap
    val visibleDue = uiState.visibleDuePoems
    val overflowDueCount = uiState.overflowDueCount
    val todayReviewCount = uiState.todayReviewCount

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 顶部元气欢迎横幅
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFFE7F5F2), Color(0xFFFAF3E3), Color(0xFFF9EBD9))
                    )
                )
                .border(1.dp, Color(0xFFDCEBE7), RoundedCornerShape(20.dp))
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFF8C56C), Color(0xFFE08E26)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🐣", fontSize = 26.sp)
                }
                Column {
                    Text(
                        text = when {
                            visibleDue.isNotEmpty() ->
                                "${settings.childNickname}，今天还有 ${visibleDue.size} 首古诗等你打卡！"
                            overflowDueCount > 0 ->
                                "${settings.childNickname}太棒了！今日 $cap 首复习目标已达标 🎉"
                            else ->
                                "${settings.childNickname}太棒了！今日复习任务已全部清空 🎉"
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val modeText = if (settings.targetRetention >= 0.92) "稳固模式（93%）" else "轻松模式（90%）"
                    Text(
                        text = "诗芽智能记忆节奏 · $modeText · 唤醒置顶",
                        fontSize = 13.sp,
                        color = PoetryColors.Ink2
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroStatPill(
                    value = "$todayReviewCount/${todayReviewCount + visibleDue.size}",
                    label = "今日进度",
                    valueColor = PoetryColors.Primary
                )
                HeroStatPill(
                    value = "${settings.streakDays} 天",
                    label = "连续打卡",
                    valueColor = PoetryColors.Warn
                )
                HeroStatPill(
                    value = "⭐ ${settings.totalStars}",
                    label = "诗芽星星",
                    valueColor = PoetryColors.PrimaryDark
                )
            }
        }

        // 下方黄金双栏（左 62% / 右 38%）
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 左主栏：今日必背复习 + 当前初学主线
            Column(
                modifier = Modifier
                    .weight(1.58f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 今日必背复习卡片
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PoetryColors.CardBg)
                        .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "今日必背复习（按遗忘风险排序）",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = PoetryColors.Ink
                        )
                        Text(
                            text = if (overflowDueCount > 0) "每日上限 $cap 首 · 另有 $overflowDueCount 首顺延明日" else "每日建议上限 $cap 首",
                            fontSize = 12.sp,
                            color = PoetryColors.Ink3
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    if (visibleDue.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (overflowDueCount > 0) "🎉 今日 $cap 首复习上限已达标" else "✨ 今天没有到期复习",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.Ink2
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = when {
                                        uiState.poems.isEmpty() -> "去「词库/录诗」从斗半匠 75+80 词库挑第一首开始吧！"
                                        overflowDueCount > 0 -> "另有 $overflowDueCount 首已自动顺延至明日，保护学习节奏，今天可以安心休息啦"
                                        else -> "可以安心休息，或从下方初学一首新诗"
                                    },
                                    fontSize = 13.sp,
                                    color = PoetryColors.Ink3
                                )
                            }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(visibleDue, key = { it.poem.id }) { item ->
                                DueTaskCard(item = item, onStart = { onOpenRecite(item.poem.id) })
                            }
                        }
                    }
                }

                // 当前初学主线卡片
                val learningList = uiState.learningPoems
                var selectedLearningId by rememberSaveable { mutableStateOf<String?>(null) }
                val currentIdx = learningList.indexOfFirst { it.id == selectedLearningId }.let { if (it >= 0) it else 0 }
                val currentLearn = learningList.getOrNull(currentIdx)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PoetryColors.CardBg)
                        .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("当前初学主线", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        if (learningList.size > 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "‹",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.Primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            val prevIdx = (currentIdx - 1 + learningList.size) % learningList.size
                                            selectedLearningId = learningList[prevIdx].id
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Text(
                                    text = "第 ${currentIdx + 1} / ${learningList.size} 首",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PoetryColors.Ink2
                                )
                                Text(
                                    text = "›",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.Primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            val nextIdx = (currentIdx + 1) % learningList.size
                                            selectedLearningId = learningList[nextIdx].id
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else {
                            Text("脱稿独立背出后开启智能记忆曲线", fontSize = 12.sp, color = PoetryColors.Ink3)
                        }
                    }
                    if (uiState.avgNext3Days >= cap * 0.85) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(PoetryColors.WarnSoft)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "💡 近 3 天待复习较满（日均约 ${String.format("%.1f", uiState.avgNext3Days)} 首），建议先巩固老诗再开新诗",
                                fontSize = 12.sp,
                                color = Color(0xFF9C5809)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (currentLearn == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("暂无初学中的古诗，可从斗半匠 75+80 词库一键添加", fontSize = 13.sp, color = PoetryColors.Ink3)
                            OutlinedButton(onClick = onGoEditor) {
                                Text("去选一首")
                            }
                        }
                    } else {
                        val startedDate = PoetryScheduler.toLogicalDate(
                            currentLearn.startedAtMs,
                            uiState.settings.dayCutoffHour
                        )
                        val naturalDays = ChronoUnit.DAYS.between(startedDate, uiState.todayLogicalDate).toInt().coerceAtLeast(0) + 1
                        val learnDays = maxOf(currentLearn.learningReadDays, naturalDays)
                        val metaLine = listOfNotNull(
                            currentLearn.dynasty?.takeIf { it.isNotBlank() },
                            currentLearn.author?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(PoetryColors.PaperBg)
                                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(currentLearn.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                    StatusTag("🌱 已读 $learnDays 天 · ${currentLearn.learningReadCount} 遍", PoetryColors.WarnSoft, Color(0xFFB86B11))
                                }
                                if (metaLine.isNotEmpty()) {
                                    Text(
                                        text = metaLine,
                                        fontSize = 12.sp,
                                        color = PoetryColors.Ink2
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onReadPractice(currentLearn.id) }) {
                                    Text("今日已熟读")
                                }
                                Button(
                                    onClick = { onOpenRecite(currentLearn.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Warn)
                                ) {
                                    Text("跟读 / 通关", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (learningList.size > 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(learningList, key = { it.id }) { item ->
                                    val selected = item.id == currentLearn.id
                                    val d = PoetryScheduler.toLogicalDate(item.startedAtMs, uiState.settings.dayCutoffHour)
                                    val days = maxOf(
                                        item.learningReadDays,
                                        ChronoUnit.DAYS.between(d, uiState.todayLogicalDate).toInt().coerceAtLeast(0) + 1
                                    )
                                    Box(
                                        modifier = Modifier
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(if (selected) PoetryColors.WarnSoft else PoetryColors.PaperBg)
                                            .border(
                                                width = 1.dp,
                                                color = if (selected) PoetryColors.Warn else PoetryColors.Border,
                                                shape = RoundedCornerShape(99.dp)
                                            )
                                            .clickable { selectedLearningId = item.id }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (selected) "● 《${item.title}》· ${days}天" else "《${item.title}》· ${days}天",
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) Color(0xFF9C5809) else PoetryColors.Ink2
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 右辅栏：未来7天负荷柱状图 + 勋章 + 快速添加按钮
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 未来 7 天负荷预报
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PoetryColors.CardBg)
                        .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("未来 7 天复习负荷预报", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        Text("单位：首/天", fontSize = 11.sp, color = PoetryColors.Ink3)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    val maxCnt = (uiState.forecast7Days.maxOfOrNull { it.count } ?: 1).coerceAtLeast(4)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        uiState.forecast7Days.forEach { day ->
                            val barHeight = if (day.count == 0) 10.dp else (18 + (day.count.toFloat() / maxCnt) * 72).dp
                            val barColor = when {
                                day.offset == 0 -> PoetryColors.Primary
                                day.count >= cap -> PoetryColors.Warn
                                else -> Color(0xFFC8E4DF)
                            }
                            val dayLbl = if (day.offset == 0) "今天" else WEEKDAY_CN[day.date.dayOfWeek.value - 1]
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                Text(day.count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(26.dp)
                                        .height(barHeight)
                                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                        .background(barColor)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(dayLbl, fontSize = 11.sp, color = PoetryColors.Ink3)
                            }
                        }
                    }
                }

                // 成长印章小卡
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PoetryColors.CardBg)
                        .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Text("学习成就", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MiniBadge("🌱", "已加入", "${uiState.poems.size}/155", Modifier.weight(1f))
                        MiniBadge("🍎", "硕果毕业", "${uiState.graduatedCount} 首", Modifier.weight(1f))
                        MiniBadge("💧", "露珠唤醒", "${uiState.recoveringCount} 首", Modifier.weight(1f))
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = onGoEditor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                ) {
                    Text("✍️ 从 75+80 词库选诗 / 自由录入", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun HeroStatPill(value: String, label: String, valueColor: Color) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PoetryColors.CardBg)
            .border(1.dp, PoetryColors.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = valueColor)
        Text(label, fontSize = 11.sp, color = PoetryColors.Ink3)
    }
}

@Composable
private fun DueTaskCard(item: DuePoemItem, onStart: () -> Unit) {
    val p = item.poem
    val growth = item.growthTier
    val isRescue = item.isRescue
    val isGraduated = item.isGraduated
    val bgColor = when {
        isRescue -> Color(0xFFFFF7F5)
        isGraduated -> Color(0xFFF4FBF6)
        else -> PoetryColors.PaperBg
    }
    val borderColor = when {
        isRescue -> Color(0xFFF2C5BC)
        isGraduated -> Color(0xFFBFE6CC)
        else -> PoetryColors.BorderSoft
    }
    val accentColor = when {
        isRescue -> PoetryColors.Rescue
        isGraduated -> PoetryColors.Success
        else -> PoetryColors.Primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                when {
                    isRescue -> StatusTag(
                        "💧 露珠唤醒",
                        PoetryColors.RescueSoft,
                        PoetryColors.Rescue
                    )
                    isGraduated -> StatusTag("🍎 勋章保鲜", PoetryColors.SuccessSoft, PoetryColors.Success)
                    else -> StatusTag("${growth.icon} ${growth.label}", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
                }
                if (item.overdueDays > 0) {
                    StatusTag("超期 ${item.overdueDays} 天", PoetryColors.WarnSoft, Color(0xFFB86B11))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = when {
                        isRescue -> "唤醒确认后恢复 ${String.format("%.1f", item.recoveryTargetS ?: 3.0)} 天周期"
                        isGraduated -> "已获毕业勋章 · 稳定性 ${String.format("%.0f", item.stability)} 天"
                        else -> "Lv.${growth.tier} · 稳定性 ${String.format("%.1f", item.stability)} 天"
                    },
                    fontSize = 12.sp,
                    color = PoetryColors.Ink2
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("记忆 ${item.retentionPercent}%", fontSize = 11.sp, color = PoetryColors.Ink3)
                    LinearProgressIndicator(
                        progress = { item.retentionPercent / 100f },
                        modifier = Modifier
                            .width(66.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (item.retentionPercent < 65) PoetryColors.Rescue else accentColor,
                        trackColor = PoetryColors.BorderSoft
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Button(
            onClick = onStart,
            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                when {
                    isRescue -> "去唤醒"
                    isGraduated -> "荣誉抽查"
                    else -> "开始背诵"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
fun StatusTag(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MiniBadge(emoji: String, title: String, value: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(emoji, fontSize = 22.sp)
        Spacer(modifier = Modifier.height(3.dp))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
        Text(title, fontSize = 11.sp, color = PoetryColors.Ink3)
    }
}
