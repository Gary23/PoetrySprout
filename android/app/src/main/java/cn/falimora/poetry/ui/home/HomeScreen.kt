package cn.falimora.poetry.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.R
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.TodayHomeState
import cn.falimora.poetry.ui.TodayScrollCompletionKind
import cn.falimora.poetry.ui.TodayScrollItem
import cn.falimora.poetry.ui.TodayTaskKind
import cn.falimora.poetry.ui.components.ChildAvatar
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.components.NezhaFlameIcon
import cn.falimora.poetry.ui.components.NezhaPoemCard
import cn.falimora.poetry.ui.components.NezhaScrollIcon
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback

@Composable
fun HomeScreen(
    uiState: PoetryUiState,
    onStartTodayChallenge: () -> Unit,
    onOpenTaskPoem: (String) -> Unit,
    onRevisitCompletedPoem: (String) -> Unit
) {
    val settings = uiState.settings
    val homeState = uiState.todayHomeState
    val pendingCount = uiState.todayPendingTasks.size
    val overflowCount = uiState.overflowDueCount
    val screenHeightDp = LocalConfiguration.current.screenHeightDp

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = (maxHeight * 0.54f).coerceIn(152.dp, 348.dp)
        val cardWidth = (maxWidth * 0.225f).coerceIn(156.dp, 252.dp)
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 共读横幅与今日任务入口
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(PoetryColors.CardDefaultBottom)
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(18.dp))
            ) {
                Image(
                    painter = painterResource(R.drawable.bg_nezha_hero),
                    contentDescription = "哪吒与敖丙共读",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopEnd,
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.65f)
                        .align(Alignment.CenterEnd)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to PoetryColors.NavTop,
                                    0.45f to PoetryColors.NavMid.copy(alpha = 0.96f),
                                    0.72f to PoetryColors.NavMid.copy(alpha = 0.65f),
                                    1.0f to Color.Transparent
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.60f)
                        .padding(horizontal = 22.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        NezhaFlameIcon(size = 14.dp)
                        Text(
                            text = if (settings.streakDays > 0) "连续打卡 ${settings.streakDays} 天" else "开启今日诗旅",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PoetryColors.GoldLight
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ChildAvatar(
                            avatarLocalPath = settings.avatarLocalPath,
                            nickname = settings.childNickname,
                            size = if (screenHeightDp < 600) 40.dp else 46.dp
                        )
                        Text(
                            text = "${settings.childNickname}，今天也一起背诗吧",
                            fontFamily = FontFamily.Serif,
                            fontSize = if (screenHeightDp < 600) 20.sp else 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = PoetryColors.SeaTextPrimary,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.height(3.dp))

                    Text(
                        text = when (homeState) {
                            TodayHomeState.EMPTY_LIBRARY -> "请爸爸妈妈点右上角「家长」，挑第一首古诗吧"
                            TodayHomeState.NO_TASKS_TODAY -> "今天没有待背古诗，可以去「陈塘诗阁」自由重温"
                            TodayHomeState.IN_PROGRESS -> "还有 $pendingCount 首待背，跟着哪吒一首一首点亮法宝"
                            TodayHomeState.ALL_DONE -> "太棒了！今日诗卷已全部通关，点诗卡随时重温"
                            TodayHomeState.QUOTA_EXHAUSTED_NO_PLAN_DONE ->
                                "今日复习配额已满，另有 $overflowCount 首留到明天"
                        },
                        fontSize = 12.sp,
                        color = PoetryColors.SeaTextSecondary,
                        maxLines = 1
                    )
                    if (homeState == TodayHomeState.IN_PROGRESS || homeState == TodayHomeState.ALL_DONE) {
                        Spacer(Modifier.height(10.dp))
                    }
                    when (homeState) {
                        TodayHomeState.IN_PROGRESS -> {
                            val ctaInteraction = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(PoetryColors.CtaRedTop, PoetryColors.CtaRedBottom)
                                        )
                                    )
                                    .border(1.dp, PoetryColors.CtaGoldBorder, RoundedCornerShape(99.dp))
                                    .pressFeedback(ctaInteraction)
                                    .clickable(
                                        interactionSource = ctaInteraction,
                                        indication = null,
                                        onClick = onStartTodayChallenge
                                    )
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = if (uiState.todayTaskDoneCount > 0) "继续今日背诵 →" else "开始今日背诵 →",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.CtaText
                                )
                            }
                        }

                        TodayHomeState.ALL_DONE -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(PoetryColors.GoldLight.copy(alpha = 0.20f))
                                    .border(1.dp, PoetryColors.GoldLight, RoundedCornerShape(99.dp))
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "✓ 今日通关",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PoetryColors.GoldLight
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            }

            // 「今日诗卷」主面板
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                        )
                    )
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 面板头部行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        NezhaScrollIcon(size = 22.dp)
                        Column {
                            Text(
                                text = "今日诗卷",
                                fontFamily = FontFamily.Serif,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = PoetryColors.GoldLight
                            )
                            val subText = when (homeState) {
                                TodayHomeState.EMPTY_LIBRARY -> "还没有加入古诗"
                                TodayHomeState.NO_TASKS_TODAY -> "今日无待背诗"
                                TodayHomeState.IN_PROGRESS -> {
                                    val base = if (uiState.todayTaskDoneCount == 0) {
                                        "还有 $pendingCount 首，按顺序一首首完成"
                                    } else {
                                        "还剩 $pendingCount 首，继续加油"
                                    }
                                    if (overflowCount > 0) "$base · 另有 $overflowCount 首留到明天" else base
                                }
                                TodayHomeState.ALL_DONE -> {
                                    if (overflowCount > 0) {
                                        "今日已全部完成，点诗卡可以重温 · 另有 $overflowCount 首留到明天"
                                    } else {
                                        "今日已全部完成，点诗卡可以重温"
                                    }
                                }
                                TodayHomeState.QUOTA_EXHAUSTED_NO_PLAN_DONE ->
                                    "今日复习配额已满，另有 $overflowCount 首待复习诗留到明天"
                            }
                            Text(
                                text = subText,
                                fontSize = 12.sp,
                                color = PoetryColors.SeaTextSecondary
                            )
                        }
                    }

                    if (uiState.todayTaskTotalCount > 0) {
                        val progress = (uiState.todayTaskDoneCount.toFloat() / uiState.todayTaskTotalCount)
                            .coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier.padding(start = 10.dp).width(116.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                "已完成 ${uiState.todayTaskDoneCount} / ${uiState.todayTaskTotalCount} 首",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PoetryColors.GoldMuted
                            )
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = PoetryColors.GoldWarm,
                                trackColor = Color.White.copy(alpha = 0.14f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }

                // 主体区域：5 态呈现
                when (homeState) {
                    TodayHomeState.EMPTY_LIBRARY -> {
                        HomeEmptyMessage(
                            title = "书架还是空的",
                            subtitle = "请爸爸妈妈点右上角「家长」，从预置词库挑第一首吧"
                        )
                    }

                    TodayHomeState.NO_TASKS_TODAY -> {
                        HomeEmptyMessage(
                            title = "今日无待背古诗",
                            subtitle = "今天没有待背古诗啦，可以点顶部「陈塘诗阁」重温已学古诗"
                        )
                    }

                    TodayHomeState.QUOTA_EXHAUSTED_NO_PLAN_DONE -> {
                        HomeEmptyMessage(
                            title = "今日复习配额已满",
                            subtitle = "今天的自由练习已达复习上限，另有 $overflowCount 首待复习诗留到明天，也可以点顶部「陈塘诗阁」自由重温"
                        )
                    }

                    TodayHomeState.IN_PROGRESS,
                    TodayHomeState.ALL_DONE -> {
                        LazyRow(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(uiState.todayScrollItems, key = { it.poem.id }) { item ->
                                TodayScrollCard(
                                    item = item,
                                    cardWidth = cardWidth,
                                    onClick = {
                                        if (item.isDoneToday) {
                                            onRevisitCompletedPoem(item.poem.id)
                                        } else {
                                            onOpenTaskPoem(item.poem.id)
                                        }
                                    }
                                )
                            }
                        }

                        if (uiState.todayScrollItems.isNotEmpty()) {
                            Text(
                                text = "左右滑动浏览，点诗卷开始或重温",
                                fontSize = 11.sp,
                                color = PoetryColors.SeaTextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayScrollCard(
    item: TodayScrollItem,
    cardWidth: Dp,
    onClick: () -> Unit
) {
    val rank = remember(
        item.poem.id,
        item.poem.status,
        item.poem.subPhase,
        item.poem.stability,
        item.poem.graduatedAtMs
    ) {
        GrowthRankUi.resolve(item.poem.toScheduleState())
    }
    val topLeftLabel = if (item.isDoneToday) {
        when (item.completionKind) {
            TodayScrollCompletionKind.FIRST_RECITED_DONE -> "✓ 今日已背出"
            TodayScrollCompletionKind.READ_PRACTICE_DONE -> "✓ 今日已熟读"
            TodayScrollCompletionKind.REVIEW_DONE, null -> "✓ 已完成"
        }
    } else {
        when {
            item.taskKind == TodayTaskKind.RESCUE -> "温故"
            item.taskKind == TodayTaskKind.LEARNING -> "新学"
            item.isGraduated -> "重温"
            else -> "复习"
        }
    }
    NezhaPoemCard(
        poem = item.poem,
        rank = rank,
        topLeftLabel = topLeftLabel,
        topLeftHighlight = !item.isDoneToday && item.taskKind == TodayTaskKind.RESCUE,
        isCompletedStyle = item.isDoneToday,
        compact = true,
        onClick = onClick,
        modifier = Modifier.width(cardWidth)
    )
}

@Composable
private fun HomeEmptyMessage(
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.GoldLight,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = PoetryColors.SeaTextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
fun StatusTag(
    text: String,
    bgColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bgColor)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
    }
}
