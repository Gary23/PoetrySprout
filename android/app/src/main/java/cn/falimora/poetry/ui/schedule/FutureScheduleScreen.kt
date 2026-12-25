package cn.falimora.poetry.ui.schedule

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors
import java.time.format.DateTimeFormatter

private val DATE_MD_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
private val DATE_CN_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M 月 d 日")
private val WEEKDAY_CN = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
fun FutureScheduleScreen(
    uiState: PoetryUiState,
    onGoEditor: () -> Unit,
    onOpenRecite: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
    onTogglePause: (String) -> Unit
) {
    if (uiState.poems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Text("书架还没有古诗", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Text("先去选几首古诗加入陈塘诗阁，系统将自动排定每日复习与巩固安排", fontSize = 13.sp, color = PoetryColors.Ink2)
                Button(
                    onClick = onGoEditor,
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
                ) {
                    Text("前往选诗与录诗")
                }
            }
        }
        return
    }

    var horizonName by rememberSaveable { mutableStateOf(ScheduleHorizon.DAYS_14.name) }
    val horizon = remember(horizonName) {
        ScheduleHorizon.entries.find { it.name == horizonName } ?: ScheduleHorizon.DAYS_14
    }
    var selectedOffset by rememberSaveable { mutableIntStateOf(0) }
    var expandPaused by rememberSaveable { mutableStateOf(false) }

    val plan = remember(
        uiState.poems,
        uiState.todayReviewCount,
        uiState.todayReadPracticePoemIds,
        uiState.settings.dailyReviewCap,
        uiState.settings.targetRetention,
        uiState.settings.dayCutoffHour,
        uiState.settings.maxIntervalDays,
        uiState.todayLogicalDate,
        horizon
    ) {
        FutureSchedulePlanner.buildPlan(
            poems = uiState.poems,
            todayReviewCount = uiState.todayReviewCount,
            todayReadPracticedIds = uiState.todayReadPracticePoemIds,
            settings = uiState.settings,
            horizon = horizon
        )
    }

    val safeOffset = selectedOffset.coerceIn(0, (plan.days.size - 1).coerceAtLeast(0))
    val selectedDay = plan.days[safeOffset]

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 左栏：周期与负荷总览 + 每日固定初学 + 已暂停分组
        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("未来复习负荷", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(PoetryColors.PaperBg)
                        .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(99.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScheduleHorizon.entries.forEach { h ->
                        val active = h == horizon
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) PoetryColors.ParentFilterActive else Color.Transparent)
                                .clickable {
                                    horizonName = h.name
                                    selectedOffset = selectedOffset.coerceIn(0, h.days - 1)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${h.days}天",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) Color.White else PoetryColors.Ink2
                            )
                        }
                    }
                }
            }

            // 4 格紧凑 KPI
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScheduleKpiBox(plan.totalScheduledReviews.toString(), "周期复习", PoetryColors.PrimaryDark, Modifier.weight(1f))
                ScheduleKpiBox("${plan.peakDayLoad} 首", "峰值负荷", PoetryColors.Warn, Modifier.weight(1f))
                ScheduleKpiBox("${plan.overloadedDaysCount} 天", "顺延/超限", PoetryColors.ParentCta, Modifier.weight(1f))
                ScheduleKpiBox("${plan.dailyLearningPoems.size} 首", "固定初学", PoetryColors.Primary, Modifier.weight(1f))
            }

            // 每日负荷柱状图 + 每日建议上限参考虚线
            ScheduleBarChartCard(
                days = plan.days,
                dailyCap = plan.dailyReviewCap,
                selectedOffset = safeOffset,
                onSelectDay = { selectedOffset = it }
            )

            // 节奏与远期说明条
            val rhythmLabel = if (plan.targetRetention >= 0.92) "稳固模式 93%" else "轻松模式 90%"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PoetryColors.PaperBg)
                    .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "当前节奏：$rhythmLabel · 每日建议复习上限 ${plan.dailyReviewCap} 首",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.Ink
                )
                if (plan.overflowBeyondHorizonCount > 0 || plan.beyondHorizonActiveCount > 0) {
                    Text(
                        text = buildString {
                            if (plan.overflowBeyondHorizonCount > 0) {
                                append("周期末仍有 ${plan.overflowBeyondHorizonCount} 首顺延待排")
                            }
                            if (plan.overflowBeyondHorizonCount > 0 && plan.beyondHorizonActiveCount > 0) {
                                append("；")
                            }
                            if (plan.beyondHorizonActiveCount > 0) {
                                append("另有 ${plan.beyondHorizonActiveCount} 首到期日在 ${horizon.days} 天之后")
                            }
                        },
                        fontSize = 11.sp,
                        color = PoetryColors.Ink2
                    )
                }
            }

            // 每日固定初学分组（LEARNING）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PoetryColors.PaperBg)
                    .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("每日固定初学（${plan.dailyLearningPoems.size} 首）", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    StatusTag("不占上限", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
                }
                Text(
                    text = "尚未首次独立背出通关前，每天均自动纳入今日诗卷计划。",
                    fontSize = 11.sp,
                    color = PoetryColors.Ink3
                )
                if (plan.dailyLearningPoems.isEmpty()) {
                    Text("暂无初学中诗目", fontSize = 12.sp, color = PoetryColors.Ink3)
                } else {
                    plan.dailyLearningPoems.forEach { p ->
                        val practicedToday = p.id in plan.todayReadPracticedIds
                        LearningQuickRow(
                            poem = p,
                            practicedToday = practicedToday,
                            onOpenRecite = { onOpenRecite(p.id) },
                            onOpenArchive = { onOpenArchive(p.id) }
                        )
                    }
                }
            }

            // 已暂停排期分组（PAUSED）
            if (plan.pausedPoems.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(PoetryColors.PaperBg)
                        .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("云中小憩 · 已暂停（${plan.pausedPoems.size} 首）", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        Text("不参与排期", fontSize = 11.sp, color = PoetryColors.Ink3)
                    }
                    val visiblePaused = if (expandPaused) plan.pausedPoems else plan.pausedPoems.take(3)
                    visiblePaused.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(PoetryColors.CardBg)
                                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "《${p.title}》 ${p.author.orEmpty()}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PoetryColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = { onTogglePause(p.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text("恢复排期", fontSize = 11.sp, color = PoetryColors.PrimaryDark)
                                }
                                TextButton(onClick = { onOpenArchive(p.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text("档案", fontSize = 11.sp, color = PoetryColors.Ink2)
                                }
                            }
                        }
                    }
                    if (plan.pausedPoems.size > 3) {
                        TextButton(onClick = { expandPaused = !expandPaused }) {
                            Text(if (expandPaused) "收起" else "展开全部 ${plan.pausedPoems.size} 首", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 右栏：选中日排期明细清单
        Column(
            modifier = Modifier
                .weight(1.2f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val relativeDayLabel = when (selectedDay.offset) {
                0 -> "今天"
                1 -> "明天"
                2 -> "后天"
                else -> "${selectedDay.offset} 天后"
            }
            val weekday = WEEKDAY_CN[selectedDay.date.dayOfWeek.value - 1]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${DATE_CN_FMT.format(selectedDay.date)} · $relativeDayLabel · $weekday",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val summaryText = buildString {
                        append("计划复习 ${selectedDay.plannedEntries.size} 首")
                        if (selectedDay.rolledOutCount > 0) {
                            append(" · ${selectedDay.rolledOutCount} 首因超上限顺延至次日")
                        } else if (selectedDay.plannedEntries.isNotEmpty()) {
                            append(" · 负荷适中")
                        }
                    }
                    Text(summaryText, fontSize = 12.sp, color = if (selectedDay.rolledOutCount > 0) PoetryColors.Warn else PoetryColors.Ink2)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { if (safeOffset > 0) selectedOffset = safeOffset - 1 },
                        enabled = safeOffset > 0,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("‹ 前一天", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { selectedOffset = 0 },
                        enabled = safeOffset != 0,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("今天", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { if (safeOffset < plan.days.lastIndex) selectedOffset = safeOffset + 1 },
                        enabled = safeOffset < plan.days.lastIndex,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("后一天 ›", fontSize = 12.sp)
                    }
                }
            }

            if (selectedDay.offset == 0 && selectedDay.alreadyCompletedTodayCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PoetryColors.SuccessSoft)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "✓ 今日已完成 ${selectedDay.alreadyCompletedTodayCount} 首复习（已计入今日配额），以下为今日余下待背队列",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PoetryColors.Success
                    )
                }
            }

            if (selectedDay.plannedEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(PoetryColors.PaperBg)
                        .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("这一天暂无到期复习古诗", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        if (plan.dailyLearningPoems.isNotEmpty()) {
                            Text(
                                text = "仍有 ${plan.dailyLearningPoems.size} 首初学古诗纳入每日计划",
                                fontSize = 12.sp,
                                color = PoetryColors.Ink2
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(selectedDay.plannedEntries, key = { it.poem.id }) { entry ->
                        ScheduledPoemCard(
                            entry = entry,
                            onOpenRecite = { onOpenRecite(entry.poem.id) },
                            onOpenArchive = { onOpenArchive(entry.poem.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleKpiBox(value: String, label: String, color: Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 11.sp, color = PoetryColors.Ink3)
    }
}

@Composable
private fun ScheduleBarChartCard(
    days: List<ScheduledDayPlan>,
    dailyCap: Int,
    selectedOffset: Int,
    onSelectDay: (Int) -> Unit
) {
    val maxCount = maxOf(dailyCap, days.maxOfOrNull { it.plannedEntries.size } ?: 1, 4)
    val chartHeight = 112.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("每日复习安排柱图（点击看当日）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
            Text("虚线 = 上限 $dailyCap 首", fontSize = 11.sp, color = PoetryColors.Warn)
        }
        Box(modifier = Modifier.fillMaxWidth().height(152.dp)) {
            // 上限参考虚线（对齐柱图底部区域）
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .align(Alignment.TopStart)
                    .padding(top = 18.dp)
            ) {
                val usableH = size.height
                val capRatio = (dailyCap.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                val y = usableH * (1f - capRatio)
                drawLine(
                    color = Color(0xFFD97706),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            }
            LazyRow(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(days, key = { _, d -> d.offset }) { idx, d ->
                    val count = d.plannedEntries.size
                    val selected = idx == selectedOffset
                    val barH = if (count == 0) 6.dp else (12f + (count.toFloat() / maxCount) * 76f).dp
                    val barColor = when {
                        count == 0 -> PoetryColors.BorderSoft
                        d.offset == 0 -> PoetryColors.ParentCta
                        d.isOverloaded || count >= dailyCap -> PoetryColors.Warn
                        else -> PoetryColors.ParentFilterActive.copy(alpha = 0.72f)
                    }
                    val dateLabel = if (d.offset == 0) "今" else DATE_MD_FMT.format(d.date).replace("-", "/")
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier
                            .width(42.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) PoetryColors.PrimarySoft else Color.Transparent)
                            .border(
                                width = if (selected) 1.5.dp else 0.dp,
                                color = if (selected) PoetryColors.PrimaryDark else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectDay(idx) }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = if (d.rolledOutCount > 0) "$count+${d.rolledOutCount}" else count.toString(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (d.rolledOutCount > 0) PoetryColors.Warn else PoetryColors.Ink2,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(barH)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                                .background(barColor)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = dateLabel,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) PoetryColors.PrimaryDark else PoetryColors.Ink3
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LearningQuickRow(
    poem: PoemEntity,
    practicedToday: Boolean,
    onOpenRecite: () -> Unit,
    onOpenArchive: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PoetryColors.CardBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("《${poem.title}》", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusTag(
                    text = if (practicedToday) "今日已熟读" else "今日待学",
                    bgColor = if (practicedToday) PoetryColors.SuccessSoft else PoetryColors.GoldLight.copy(alpha = 0.25f),
                    textColor = if (practicedToday) PoetryColors.Success else Color(0xFFB86B11)
                )
            }
            Text(
                text = "${poem.author.orEmpty()} · 已跟读 ${poem.learningReadDays} 天",
                fontSize = 11.sp,
                color = PoetryColors.Ink3
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onOpenRecite, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text("抽查", fontSize = 11.sp, color = PoetryColors.ParentCta)
            }
            TextButton(onClick = onOpenArchive, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text("档案", fontSize = 11.sp, color = PoetryColors.Ink2)
            }
        }
    }
}

@Composable
private fun ScheduledPoemCard(
    entry: ScheduledPoemEntry,
    onOpenRecite: () -> Unit,
    onOpenArchive: () -> Unit
) {
    val poem = entry.poem
    val rank = GrowthRankUi.resolve(poem.toScheduleState())
    val (kindBg, kindFg) = when (entry.arrangeKind) {
        ScheduleArrangeKind.RESCUE -> PoetryColors.RescueSoft to PoetryColors.Rescue
        ScheduleArrangeKind.EARLY_CONSOLIDATION -> PoetryColors.WarnSoft to Color(0xFFB86B11)
        ScheduleArrangeKind.LONG_TERM_REVIEW -> PoetryColors.GoldLight.copy(alpha = 0.22f) to Color(0xFF8A5A00)
        ScheduleArrangeKind.NORMAL_REVIEW -> PoetryColors.PrimarySoft to PoetryColors.PrimaryDark
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(rank.iconRes),
            contentDescription = rank.displayName,
            modifier = Modifier.size(34.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "《${poem.title}》",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!poem.author.isNullOrBlank()) {
                    Text(
                        text = "${poem.dynasty?.let { "〔$it〕" }.orEmpty()}${poem.author}",
                        fontSize = 11.sp,
                        color = PoetryColors.Ink3,
                        maxLines = 1
                    )
                }
                StatusTag(entry.arrangeKind.label, kindBg, kindFg)
                if (poem.isLeech) {
                    StatusTag("难诗", PoetryColors.RescueSoft, PoetryColors.Rescue)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${rank.displayName} · 预计保留率约 ${entry.estimatedRetentionOnDay}% · 稳过下轮 +${entry.nextGapIfGoodDays} 天",
                    fontSize = 11.sp,
                    color = PoetryColors.Ink2
                )
                if (entry.isRolledOver) {
                    StatusTag(
                        text = "顺延(原定 ${DATE_MD_FMT.format(entry.originalDueDate)})",
                        bgColor = PoetryColors.WarnSoft,
                        textColor = Color(0xFFB86B11)
                    )
                } else if (entry.overdueDays > 0) {
                    StatusTag(
                        text = "逾期 ${entry.overdueDays} 天",
                        bgColor = PoetryColors.RescueSoft,
                        textColor = PoetryColors.Rescue
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = onOpenRecite,
                colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("抽查", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onOpenArchive,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("档案", fontSize = 12.sp, color = PoetryColors.ParentInk)
            }
        }
    }
}
