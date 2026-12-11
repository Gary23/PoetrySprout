package cn.falimora.poetry.ui.library

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.AlgoConfig
import cn.falimora.poetry.core.algorithm.EbbinghausScheduler
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun LibraryScreen(
    poems: List<PoemEntity>,
    logs: List<ReviewLogEntity>,
    settings: AppSettingsEntity,
    onOpenRecite: (String) -> Unit,
    onUndoLast: (String) -> Unit,
    onTogglePause: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    var search by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf(poems.firstOrNull()?.id) }

    val filtered = remember(poems, filter, search) {
        val kw = search.trim().lowercase()
        poems.filter { p ->
            val okFilter = filter == "ALL" || p.status == filter || (filter == "LEECH" && p.isLeech)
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LibFilterPill("全部", filter == "ALL") { filter = "ALL" }
                LibFilterPill("抢救", filter == "RELEARNING") { filter = "RELEARNING" }
                LibFilterPill("复习", filter == "REVIEWING") { filter = "REVIEWING" }
                LibFilterPill("初学", filter == "LEARNING") { filter = "LEARNING" }
                LibFilterPill("毕业", filter == "MASTERED") { filter = "MASTERED" }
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) PoetryColors.PrimarySoft else PoetryColors.PaperBg)
                                .border(1.5.dp, if (active) PoetryColors.Primary else PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
                                .clickable { selectedId = p.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                Text(
                                    text = "${p.author.orEmpty()} · ${statusLabel(p)}",
                                    fontSize = 11.sp,
                                    color = PoetryColors.Ink2
                                )
                            }
                            PoemStatusBadge(p.status)
                        }
                    }
                }
            }
        }

        // 右侧单诗档案 + Canvas 艾宾浩斯记忆保留率曲线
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
            if (selectedPoem == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("从左侧选择一首古诗查看艾宾浩斯记忆曲线", color = PoetryColors.Ink3)
                }
            } else {
                val poemLogs = remember(logs, selectedPoem.id) {
                    logs.filter { it.poemId == selectedPoem.id }.sortedBy { it.reviewedAtMs }
                }
                val cfg = AlgoConfig(settings.dayCutoffHour, settings.spotCheckFirstDays, settings.spotCheckLaterDays)
                val retention = EbbinghausScheduler.estimateRetentionPercent(selectedPoem.toScheduleState(), System.currentTimeMillis(), cfg)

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
                            text = "〔${selectedPoem.dynasty.orEmpty()}〕${selectedPoem.author.orEmpty()} · 难度系数 EF ${String.format("%.2f", selectedPoem.easeFactor)} · 累计遗忘 ${selectedPoem.totalLapses} 次 · 当前记忆约 $retention%",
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

                // 艾宾浩斯记忆保留率可视化曲线图（Native Canvas）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(PoetryColors.PaperBg)
                        .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("📈 艾宾浩斯记忆保留率轨迹 R(t) = e^(-t/S)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                        Text("绿虚线 = 80% 安全记忆线", fontSize = 11.sp, color = PoetryColors.Success)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    EbbinghausCurveCanvas(
                        logs = poemLogs,
                        currentRetention = retention,
                        isRelearning = selectedPoem.status == PoemStatus.RELEARNING.name,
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
                        OutlinedButton(onClick = { onDelete(selectedPoem.id) }) {
                            Text("删除", fontSize = 12.sp, color = PoetryColors.Rescue)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(poemLogs.reversed(), key = { it.id }) { log ->
                        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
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
                                text = "${fmt.format(Instant.ofEpochMilli(log.reviewedAtMs))}  ·  ${ratingCn(log.rating)}",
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
}

@Composable
private fun EbbinghausCurveCanvas(
    logs: List<ReviewLogEntity>,
    currentRetention: Int,
    isRelearning: Boolean,
    modifier: Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padL = 16f
        val padR = 16f
        val padT = 14f
        val padB = 18f
        val usableW = w - padL - padR
        val usableH = h - padT - padB

        // 80% 安全警戒线
        val y80 = padT + usableH * 0.20f
        drawLine(
            color = PoetryColors.Success,
            start = Offset(padL, y80),
            end = Offset(w - padR, y80),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        )
        // 底轴
        drawLine(
            color = PoetryColors.Border,
            start = Offset(padL, h - padB),
            end = Offset(w - padR, h - padB),
            strokeWidth = 2f
        )

        if (logs.isEmpty()) return@Canvas

        // 按历次复习记录生成艾宾浩斯锯齿曲线
        val segments = logs.size.coerceAtLeast(1)
        val stepW = usableW / (segments + 0.4f)
        val path = Path()
        var curX = padL
        path.moveTo(curX, padT)

        logs.forEachIndexed { idx, log ->
            val nextX = padL + (idx + 1) * stepW
            val dipRatio = when (log.rating) {
                "FORGOT" -> 0.72f
                "FUZZY" -> 0.45f
                else -> 0.24f
            }
            val dipY = padT + usableH * dipRatio
            val ctrlX = (curX + nextX) / 2f
            path.quadraticTo(ctrlX, dipY + 8f, nextX, dipY)

            val pointColor = when (log.rating) {
                "FORGOT" -> PoetryColors.Rescue
                "FUZZY" -> PoetryColors.Warn
                else -> PoetryColors.Primary
            }
            drawCircle(color = pointColor, radius = 6f, center = Offset(nextX, dipY))

            // 复习后记忆瞬间拉升回接近 100%
            path.lineTo(nextX + 2f, padT + 4f)
            curX = nextX + 2f
        }

        // 最后一段绘制到当前估算保留率
        val endX = (w - padR).coerceAtLeast(curX + 20f)
        val curY = padT + usableH * (1f - currentRetention / 100f)
        path.quadraticTo((curX + endX) / 2f, curY, endX, curY)

        drawPath(
            path = path,
            color = if (isRelearning) PoetryColors.Rescue else PoetryColors.Primary,
            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
        )
        drawCircle(
            color = if (isRelearning) PoetryColors.Rescue else PoetryColors.Success,
            radius = 7f,
            center = Offset(endX, curY)
        )
    }
}

private fun statusLabel(p: PoemEntity): String = when (p.status) {
    PoemStatus.LEARNING.name -> "初学中"
    PoemStatus.RELEARNING.name -> "抢救第 ${p.relearnStepIndex + 1}/${p.relearnSteps.size.coerceAtLeast(1)} 步"
    PoemStatus.MASTERED.name -> "已毕业（105天通关）"
    PoemStatus.PAUSED.name -> "已暂停"
    else -> "第 ${p.stage}/8 轮 · ${EbbinghausScheduler.getStageName(p.stage)}"
}

private fun ratingCn(r: String): String = when (r) {
    "FIRST_RECITED" -> "首次独立背诵通关 → 启动 8 轮曲线"
    "PERFECT" -> "脱口而出"
    "GOOD" -> "想了一下背出"
    "FUZZY" -> "有点模糊（触发轻度巩固）"
    "FORGOT" -> "忘记了（当场唤醒 + 启动抢救）"
    else -> r
}

@Composable
private fun PoemStatusBadge(status: String) {
    val (text, bg, fg) = when (status) {
        PoemStatus.RELEARNING.name -> Triple("抢救中", PoetryColors.RescueSoft, PoetryColors.Rescue)
        PoemStatus.REVIEWING.name -> Triple("复习中", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
        PoemStatus.LEARNING.name -> Triple("初学中", PoetryColors.WarnSoft, Color(0xFFB86B11))
        PoemStatus.MASTERED.name -> Triple("已毕业", PoetryColors.SuccessSoft, PoetryColors.Success)
        else -> Triple("已暂停", PoetryColors.BorderSoft, PoetryColors.Ink3)
    }
    StatusTag(text, bg, fg)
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
