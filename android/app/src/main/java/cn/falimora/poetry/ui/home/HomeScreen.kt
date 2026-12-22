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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.TodayTaskItem
import cn.falimora.poetry.ui.TodayTaskKind
import cn.falimora.poetry.ui.theme.PoetryColors

@Composable
fun HomeScreen(
    uiState: PoetryUiState,
    onStartTodayChallenge: () -> Unit,
    onOpenTaskPoem: (String) -> Unit,
    onGoGarden: () -> Unit
) {
    val settings = uiState.settings
    val todayQueue = uiState.todayQueue
    val pendingTasks = uiState.todayPendingTasks
    val overflowCount = uiState.overflowDueCount

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶部儿童友好欢迎横幅（隐藏诗芽星星与成人算法术语）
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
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
                            uiState.poems.isEmpty() ->
                                "${settings.childNickname}，欢迎来到诗芽小课堂！"
                            pendingTasks.isNotEmpty() ->
                                "${settings.childNickname}，今天有 ${pendingTasks.size} 首古诗等你点亮！"
                            else ->
                                "${settings.childNickname}太棒了！今日古诗全部通关 🎉"
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = when {
                            uiState.poems.isEmpty() -> "请爸爸妈妈点左下角「家长」挑第一首古诗吧"
                            pendingTasks.isNotEmpty() -> "点下面大按钮就能一首接一首闯关，不用来回找啦"
                            else -> "今天的任务都完成啦，可以去「诗芽园」逛逛哦"
                        },
                        fontSize = 13.sp,
                        color = PoetryColors.Ink2
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroStatPill(
                    value = "${uiState.todayDoneCount}/${uiState.todayTotalCount}",
                    label = "今日通关",
                    valueColor = PoetryColors.Primary
                )
                HeroStatPill(
                    value = "${settings.streakDays} 天",
                    label = "连续打卡",
                    valueColor = PoetryColors.Warn
                )
            }
        }

        // 置顶主行动区
        if (pendingTasks.isNotEmpty()) {
            Button(
                onClick = onStartTodayChallenge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (uiState.todayDoneCount > 0) {
                                "▶ 继续今日背诵闯关（还剩 ${pendingTasks.size} 首）"
                            } else {
                                "▶ 开始今日背诵闯关（共 ${pendingTasks.size} 首）"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "按「温故 → 复习 → 新学」排好了顺序，背完一首直接进下一首",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.22f))
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Text("出发 →", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        } else if (uiState.poems.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PoetryColors.SuccessSoft)
                    .border(1.dp, Color(0xFFBFE6CC), RoundedCornerShape(18.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "🏆 今日古诗全部通关！",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Success
                    )
                    Text(
                        text = if (overflowCount > 0) {
                            "另外还有 $overflowCount 首留到明天再背，今天安心休息啦"
                        } else {
                            "今天表现超棒，可以去「诗芽园」听听已经背过的诗"
                        },
                        fontSize = 12.sp,
                        color = PoetryColors.Ink2
                    )
                }
                OutlinedButton(onClick = onGoGarden, shape = RoundedCornerShape(12.dp)) {
                    Text("去诗芽园逛逛", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 统一「今日古诗卡片」清单（2 列网格）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "今日古诗卡片（点哪张都可以直接开始）",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.Ink2
            )
            if (overflowCount > 0 && pendingTasks.isNotEmpty()) {
                Text(
                    text = "其余 $overflowCount 首明天再来",
                    fontSize = 12.sp,
                    color = PoetryColors.Ink3
                )
            }
        }

        if (todayQueue.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (uiState.poems.isEmpty()) "📖 还没有加入古诗哦" else "✨ 今天没有待背古诗啦",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.Ink2
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (uiState.poems.isEmpty()) {
                            "请爸爸妈妈点左下角「家长」，从斗半匠 75+80 词库挑第一首吧"
                        } else {
                            "可以去「诗芽园」重温已经学会的古诗"
                        },
                        fontSize = 13.sp,
                        color = PoetryColors.Ink3
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(todayQueue, key = { it.poem.id }) { item ->
                    val isDone = item.poem.id in uiState.todayActionedPoemIds &&
                        !(item.kind == TodayTaskKind.LEARNING && !item.readPracticedToday)
                    TodayPoemCard(
                        item = item,
                        isDoneToday = isDone,
                        onClick = { onOpenTaskPoem(item.poem.id) }
                    )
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
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = valueColor)
        Text(label, fontSize = 11.sp, color = PoetryColors.Ink3)
    }
}

@Composable
private fun TodayPoemCard(
    item: TodayTaskItem,
    isDoneToday: Boolean,
    onClick: () -> Unit
) {
    val p = item.poem
    val (bgColor, borderColor, accentColor) = when {
        isDoneToday -> Triple(Color(0xFFF4FBF6), Color(0xFFBFE6CC), PoetryColors.Success)
        item.kind == TodayTaskKind.RESCUE -> Triple(Color(0xFFFFF7F5), Color(0xFFF2C5BC), PoetryColors.Rescue)
        item.kind == TodayTaskKind.LEARNING -> Triple(Color(0xFFFFFBF2), Color(0xFFF2D2A2), PoetryColors.Warn)
        else -> Triple(PoetryColors.CardBg, PoetryColors.Border, PoetryColors.Primary)
    }
    val (tagText, tagBg, tagFg) = when {
        isDoneToday && item.kind == TodayTaskKind.LEARNING -> Triple("✓ 今日已熟读", PoetryColors.SuccessSoft, PoetryColors.Success)
        isDoneToday -> Triple("✓ 今日已完成", PoetryColors.SuccessSoft, PoetryColors.Success)
        item.kind == TodayTaskKind.RESCUE -> Triple("💧 温故", PoetryColors.RescueSoft, PoetryColors.Rescue)
        item.kind == TodayTaskKind.LEARNING -> Triple("📖 新学", PoetryColors.WarnSoft, Color(0xFFB86B11))
        item.isGraduated -> Triple("🍎 重温", PoetryColors.SuccessSoft, PoetryColors.Success)
        else -> Triple("🔄 复习", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
    }

    val authorText = listOfNotNull(
        p.dynasty?.takeIf { it.isNotBlank() }?.let { "〔$it〕" },
        p.author?.takeIf { it.isNotBlank() }
    ).joinToString("")

    val friendlyHint = when {
        item.kind == TodayTaskKind.LEARNING && item.readPracticedToday ->
            "今天已经熟读啦，也可以挑战脱稿背诵哦"
        item.kind == TodayTaskKind.LEARNING ->
            "已熟读 ${p.learningReadDays} 天 · 跟着读熟就能试着背啦"
        item.kind == TodayTaskKind.RESCUE ->
            "昨天有点模糊，今天再来温柔巩固一遍"
        item.isGraduated ->
            "已经是大苹果毕业诗啦，轻松抽查一下"
        else ->
            "已经长成「${item.growthTier.label}」，再来巩固一遍"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(1.5.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(tagBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isDoneToday) "✅" else item.growthTier.icon,
                fontSize = 24.sp
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = p.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusTag(tagText, tagBg, tagFg)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (authorText.isNotEmpty()) "$authorText · $friendlyHint" else friendlyHint,
                fontSize = 12.sp,
                color = PoetryColors.Ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(11.dp))
                .background(accentColor)
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Text(
                text = when {
                    isDoneToday && item.kind == TodayTaskKind.LEARNING -> "去背诵"
                    isDoneToday -> "再背一遍"
                    item.kind == TodayTaskKind.LEARNING -> "去跟读"
                    else -> "去背诵"
                },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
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
