package cn.falimora.poetry.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.ForecastDay
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors
import com.google.gson.JsonParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LOG_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val WEEKDAY_CN = arrayOf("一", "二", "三", "四", "五", "六", "日")

private data class CurvePoint(
    val dipRatio: Float,
    val color: Color
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    poems: List<PoemEntity>,
    logs: List<ReviewLogEntity>,
    settings: AppSettingsEntity,
    forecast7Days: List<ForecastDay> = emptyList(),
    leechPoems: List<PoemEntity> = emptyList(),
    focusPoemId: String? = null,
    onConsumedFocusPoem: () -> Unit = {},
    onOpenRecite: (String) -> Unit,
    onUndoLast: (String) -> Unit,
    onTogglePause: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    var search by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf(poems.firstOrNull()?.id) }
    var rightPaneMode by remember { mutableStateOf(0) } // 0 = 单诗记忆曲线, 1 = 7天负荷与难诗榜
    var pendingDeletePoem by remember { mutableStateOf<PoemEntity?>(null) }

    LaunchedEffect(focusPoemId) {
        if (!focusPoemId.isNullOrBlank()) {
            filter = "ALL"
            search = ""
            selectedId = focusPoemId
            rightPaneMode = 0
            onConsumedFocusPoem()
        }
    }

    val filtered = remember(poems, filter, search) {
        val kw = search.trim().lowercase()
        poems.filter { p ->
            val okFilter = when (filter) {
                "ALL" -> true
                "RECOVER" -> p.status == PoemStatus.ACTIVE.name && p.subPhase == ActiveSubPhase.RECOVER.name
                "ACTIVE" -> p.status == PoemStatus.ACTIVE.name
                "LEARNING" -> p.status == PoemStatus.LEARNING.name
                "GRADUATED" -> p.graduatedAtMs != null
                "LEECH" -> p.isLeech
                else -> p.status == filter
            }
            val okSearch = kw.isEmpty() || p.title.lowercase().contains(kw) || (p.author ?: "").lowercase().contains(kw)
            okFilter && okSearch
        }
    }
    val selectedPoem = filtered.find { it.id == selectedId } ?: filtered.firstOrNull()

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 左侧书架列表
        Column(
            modifier = Modifier
                .weight(0.9f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(16.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("我的诗词书架", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Text("共 ${filtered.size} 首", fontSize = 12.sp, color = PoetryColors.Ink3)
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索诗名或作者...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LibFilterPill("全部", filter == "ALL") { filter = "ALL" }
                LibFilterPill("唤醒", filter == "RECOVER") { filter = "RECOVER" }
                LibFilterPill("巩固", filter == "ACTIVE") { filter = "ACTIVE" }
                LibFilterPill("初学", filter == "LEARNING") { filter = "LEARNING" }
                LibFilterPill("毕业", filter == "GRADUATED") { filter = "GRADUATED" }
                LibFilterPill("难诗(${poems.count { it.isLeech }})", filter == "LEECH") { filter = "LEECH" }
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无匹配的古诗，去「词库/录诗」添加吧", fontSize = 13.sp, color = PoetryColors.Ink3)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { p ->
                        val active = p.id == selectedPoem?.id
                        val (rank, subLabel, badgeInfo) = remember(p.id, p.version, p.updatedAtMs) {
                            val st = p.toScheduleState()
                            val r = GrowthRankUi.resolve(st)
                            val label = when (r) {
                                GrowthRankUi.LEARNING -> "${r.displayName} · 已读 ${p.learningReadDays} 天"
                                GrowthRankUi.PAUSED -> r.displayName
                                GrowthRankUi.RECOVER -> "${r.displayName} · S=${String.format("%.1f", st.stability)}天"
                                else -> "${r.displayName} · S=${String.format("%.1f", st.stability)}天"
                            }
                            val badge = when (r) {
                                GrowthRankUi.LEARNING -> Triple("初学", PoetryColors.WarnSoft, Color(0xFF9C5809))
                                GrowthRankUi.PAUSED -> Triple("暂停", PoetryColors.BorderSoft, PoetryColors.Ink3)
                                GrowthRankUi.RECOVER -> Triple("唤醒", PoetryColors.RescueSoft, PoetryColors.Rescue)
                                GrowthRankUi.TIER_5 -> Triple("五阶", PoetryColors.SuccessSoft, PoetryColors.Success)
                                else -> Triple(r.displayName, PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
                            }
                            Triple(r, label, badge)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) PoetryColors.ParentItemSelectedBg else PoetryColors.ParentItemBg)
                                .border(
                                    1.5.dp,
                                    if (active) PoetryColors.ParentItemSelectedBorder else PoetryColors.BorderSoft,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    selectedId = p.id
                                    rightPaneMode = 0
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(rank.iconRes),
                                contentDescription = rank.displayName,
                                modifier = Modifier.size(30.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                Text(
                                    text = "${p.author.orEmpty()} · $subLabel",
                                    fontSize = 11.sp,
                                    color = PoetryColors.Ink2
                                )
                            }
                            StatusTag(badgeInfo.first, badgeInfo.second, badgeInfo.third)
                        }
                    }
                }
            }
        }

        // 右侧单诗档案 + Canvas 艾宾浩斯记忆保留率曲线 / 7天负荷与难诗榜
        Column(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibFilterPill("📈 单诗记忆曲线", rightPaneMode == 0) { rightPaneMode = 0 }
                LibFilterPill("📊 7天负荷与难诗榜", rightPaneMode == 1) { rightPaneMode = 1 }
            }

            if (rightPaneMode == 1) {
                ForecastAndLeechPanel(
                    forecast7Days = forecast7Days,
                    leechPoems = leechPoems,
                    dailyCap = settings.dailyReviewCap,
                    onSelectPoem = { id ->
                        selectedId = id
                        rightPaneMode = 0
                    }
                )
            } else if (selectedPoem == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("从左侧选择一首古诗查看艾宾浩斯记忆曲线", color = PoetryColors.Ink3)
                }
            } else {
                val poemLogs = remember(logs, selectedPoem.id) {
                    logs.filter { it.poemId == selectedPoem.id }.sortedBy { it.reviewedAtMs }
                }
                val curvePoints = remember(poemLogs) {
                    poemLogs.map { log ->
                        val parsedR = runCatching {
                            val obj = JsonParser.parseString(log.afterSnapshotJson).asJsonObject
                            val el = obj.get("retrievabilityAtReview")
                            if (el != null && !el.isJsonNull) el.asFloat else null
                        }.getOrNull()
                        val dipRatio = if (parsedR != null) {
                            (1f - parsedR).coerceIn(0.03f, 0.85f)
                        } else {
                            when (log.rating) {
                                "FORGOT" -> 0.72f
                                "FUZZY" -> 0.45f
                                "READ_PRACTICE", "FIRST_RECITED" -> 0.10f
                                else -> 0.16f
                            }
                        }
                        val eff = log.effectiveRating ?: log.rating
                        val pointColor = when (eff) {
                            "FORGOT" -> PoetryColors.Rescue
                            "FUZZY" -> PoetryColors.Warn
                            "READ_PRACTICE", "FIRST_RECITED" -> Color(0xFFB86B11)
                            else -> PoetryColors.Primary
                        }
                        CurvePoint(dipRatio = dipRatio, color = pointColor)
                    }
                }
                val retention = remember(
                    selectedPoem.id,
                    selectedPoem.version,
                    selectedPoem.updatedAtMs,
                    settings.dayCutoffHour,
                    settings.targetRetention,
                    settings.maxIntervalDays
                ) {
                    val cfg = AlgoConfig(settings.dayCutoffHour, settings.targetRetention, settings.maxIntervalDays)
                    PoetryScheduler.estimateRetentionPercent(selectedPoem.toScheduleState(), System.currentTimeMillis(), cfg)
                }

                // 头部与操作
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("《${selectedPoem.title}》", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                            if (selectedPoem.isLeech) {
                                StatusTag("重点关照难诗", PoetryColors.RescueSoft, PoetryColors.Rescue)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "〔${selectedPoem.dynasty.orEmpty()}〕${selectedPoem.author.orEmpty()} · 难度 D=${String.format("%.2f", selectedPoem.difficulty)} · 稳定 S=${String.format("%.1f", selectedPoem.stability)}天 · 记忆约 $retention%",
                            fontSize = 12.sp,
                            color = PoetryColors.Ink2
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onOpenRecite(selectedPoem.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                        ) {
                            Text("背诵/抽查")
                        }
                        OutlinedButton(onClick = { onUndoLast(selectedPoem.id) }) {
                            Text("撤销上次")
                        }
                    }
                }

                // 幂律记忆保留率可视化曲线图（Native Canvas）
                val targetPct = (settings.targetRetention * 100).toInt()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(PoetryColors.PaperBg)
                        .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("📈 幂律记忆保留率轨迹 R(t) = (1 + F·t/S)^(-0.5)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        Text("绿虚线 = $targetPct% 目标保留线", fontSize = 11.sp, color = PoetryColors.Success)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    MemoryCurveCanvas(
                        points = curvePoints,
                        currentRetention = retention,
                        targetRetention = settings.targetRetention,
                        isRecovering = selectedPoem.subPhase == ActiveSubPhase.RECOVER.name,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                    )
                }

                // 底部复习时间轴与管理按钮
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🕰️ 复习与遗忘轨迹时间轴（共 ${poemLogs.size} 次）", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onTogglePause(selectedPoem.id) }) {
                            Text(if (selectedPoem.status == PoemStatus.PAUSED.name) "恢复排期" else "暂停排期", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { pendingDeletePoem = selectedPoem }) {
                            Text("删除", fontSize = 12.sp, color = PoetryColors.Rescue)
                        }
                    }
                }

                val zone = remember { ZoneId.systemDefault() }
                val reversedLogs = remember(poemLogs) { poemLogs.reversed() }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(reversedLogs, key = { it.id }) { log ->
                        val timeStr = remember(log.id, log.reviewedAtMs) {
                            LOG_TIME_FMT.format(Instant.ofEpochMilli(log.reviewedAtMs).atZone(zone))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(PoetryColors.PaperBg)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$timeStr  ·  ${ratingCn(log.rating)}",
                                fontSize = 12.sp,
                                color = PoetryColors.Ink
                            )
                            val (bg, fg) = when (log.rating) {
                                "FORGOT" -> PoetryColors.RescueSoft to PoetryColors.Rescue
                                "FUZZY" -> PoetryColors.WarnSoft to Color(0xFFB86B11)
                                else -> PoetryColors.SuccessSoft to PoetryColors.Success
                            }
                            StatusTag(log.rating, bg, fg)
                        }
                    }
                }
            }
        }
    }

    if (pendingDeletePoem != null) {
        val target = pendingDeletePoem!!
        AlertDialog(
            onDismissRequest = { pendingDeletePoem = null },
            containerColor = PoetryColors.CardBg,
            title = { Text("确认删除《${target.title}》？", fontWeight = FontWeight.Bold) },
            text = { Text("删除后将从书架和今日任务中移除，过往打卡热力图记录会保留。", fontSize = 13.sp, color = PoetryColors.Ink2) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeletePoem = null
                        onDelete(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Rescue)
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeletePoem = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun ForecastAndLeechPanel(
    forecast7Days: List<ForecastDay>,
    leechPoems: List<PoemEntity>,
    dailyCap: Int,
    onSelectPoem: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PoetryColors.PaperBg)
                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("未来 7 天复习负荷预报", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Text("每日建议上限 $dailyCap 首", fontSize = 11.sp, color = PoetryColors.Ink3)
            }
            Spacer(modifier = Modifier.height(14.dp))
            val maxCnt = (forecast7Days.maxOfOrNull { it.count } ?: 1).coerceAtLeast(4)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                forecast7Days.forEach { day ->
                    val barHeight = if (day.count == 0) 10.dp else (18 + (day.count.toFloat() / maxCnt) * 72).dp
                    val barColor = when {
                        day.offset == 0 -> PoetryColors.ParentCta
                        day.count >= dailyCap -> PoetryColors.Warn
                        else -> PoetryColors.ParentFilterActive.copy(alpha = 0.45f)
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
                                .width(28.dp)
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PoetryColors.PaperBg)
                .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("重点关照难诗榜（点击查看曲线）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
            if (leechPoems.isEmpty()) {
                Text("目前没有高频遗忘的古诗，记忆状态很稳哦 🎉", fontSize = 13.sp, color = PoetryColors.Ink3)
            } else {
                leechPoems.forEach { p ->
                    val weakLine = p.weakLineIndices.firstOrNull()?.let { p.contentLines.getOrNull(it) } ?: "暂无特定卡壳句"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PoetryColors.CardBg)
                            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
                            .clickable { onSelectPoem(p.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("《${p.title}》 ${p.author.orEmpty()}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                            Text("易错句：$weakLine", fontSize = 12.sp, color = PoetryColors.Ink2)
                        }
                        StatusTag("遗忘 ${p.totalLapses} 次", PoetryColors.RescueSoft, PoetryColors.Rescue)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryCurveCanvas(
    points: List<CurvePoint>,
    currentRetention: Int,
    targetRetention: Double,
    isRecovering: Boolean,
    modifier: Modifier
) {
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) }
    val curvePath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padL = 16f
        val padR = 16f
        val padT = 14f
        val padB = 18f
        val usableW = w - padL - padR
        val usableH = h - padT - padB

        // 目标保留率虚线（93% 或 90%）
        val yTarget = padT + usableH * (1f - targetRetention.toFloat().coerceIn(0.8f, 0.97f))
        drawLine(
            color = PoetryColors.Success,
            start = Offset(padL, yTarget),
            end = Offset(w - padR, yTarget),
            strokeWidth = 2f,
            pathEffect = dashEffect
        )
        // 底轴
        drawLine(
            color = PoetryColors.Border,
            start = Offset(padL, h - padB),
            end = Offset(w - padR, h - padB),
            strokeWidth = 2f
        )

        if (points.isEmpty()) return@Canvas

        val segments = points.size.coerceAtLeast(1)
        val stepW = usableW / (segments + 0.4f)
        curvePath.reset()
        var curX = padL
        curvePath.moveTo(curX, padT)

        points.forEachIndexed { idx, pt ->
            val nextX = padL + (idx + 1) * stepW
            val dipY = padT + usableH * pt.dipRatio
            val ctrlX = (curX + nextX) / 2f
            curvePath.quadraticTo(ctrlX, dipY + 6f, nextX, dipY)

            drawCircle(color = pt.color, radius = 6f, center = Offset(nextX, dipY))

            curvePath.lineTo(nextX + 2f, padT + 4f)
            curX = nextX + 2f
        }

        val endX = (w - padR).coerceAtLeast(curX + 20f)
        val curY = padT + usableH * (1f - currentRetention / 100f)
        curvePath.quadraticTo((curX + endX) / 2f, curY, endX, curY)

        drawPath(
            path = curvePath,
            color = if (isRecovering) PoetryColors.Rescue else PoetryColors.Primary,
            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
        )
        drawCircle(
            color = if (isRecovering) PoetryColors.Rescue else PoetryColors.Success,
            radius = 7f,
            center = Offset(endX, curY)
        )
    }
}

private fun ratingCn(r: String): String = when (r) {
    "READ_PRACTICE" -> "初学每日熟读打卡"
    "FIRST_RECITED" -> "首次独立背诵通关 → 开启 FSRS 曲线"
    "PERFECT" -> "脱口而出"
    "GOOD" -> "想了一下背出"
    "FUZZY" -> "有点模糊（触发唤醒巩固）"
    "FORGOT" -> "忘记了（当场唤醒 + 柔性恢复）"
    else -> r
}

@Composable
private fun LibFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) PoetryColors.Ink else PoetryColors.PaperBg)
            .border(1.dp, if (selected) PoetryColors.Ink else PoetryColors.Border, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(label, fontSize = 11.sp, color = if (selected) Color.White else PoetryColors.Ink2, fontWeight = FontWeight.SemiBold)
    }
}
