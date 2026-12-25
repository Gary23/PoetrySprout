package cn.falimora.poetry.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.AppTab
import cn.falimora.poetry.ui.theme.LocalReducedMotion
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NezhaTopNavBar(
    currentTab: AppTab,
    pendingCount: Int,
    isCloudConnected: Boolean,
    syncing: Boolean,
    onSelectTab: (AppTab) -> Unit,
    onEnterParent: () -> Unit,
    onSyncClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    listOf(PoetryColors.NavTop, PoetryColors.NavMid, PoetryColors.NavBottom)
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧品牌区：莲花 + 诗芽
            val brandInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .pressFeedback(brandInteraction)
                    .clickable(
                        interactionSource = brandInteraction,
                        indication = null
                    ) { onSelectTab(AppTab.HOME) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NezhaLotusIcon(size = 26.dp)
                Text(
                    text = "诗芽",
                    fontFamily = FontFamily.Serif,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.GoldLight
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // 居中主导航：今天背 / 陈塘诗阁 / 成长图鉴
            Row(
                modifier = Modifier.fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(AppTab.HOME, AppTab.GARDEN, AppTab.RANKS).forEach { tab ->
                    val selected = tab == currentTab
                    val tabInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .pressFeedback(tabInteraction)
                            .clickable(
                                interactionSource = tabInteraction,
                                indication = null
                            ) { onSelectTab(tab) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) PoetryColors.GoldLight else PoetryColors.SeaTextSecondary
                            )
                            if (tab == AppTab.HOME && pendingCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(PoetryColors.CtaRedTop, PoetryColors.CtaRedBottom)
                                            )
                                        )
                                        .padding(horizontal = 7.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (pendingCount > 99) "99+" else pendingCount.toString(),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PoetryColors.CtaText
                                    )
                                }
                            }
                        }
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .width(42.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(PoetryColors.GoldWarm, PoetryColors.GoldLight)
                                        )
                                    )
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // 右侧：云同步胶囊 + 家长入口
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val syncInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                        .pressFeedback(syncInteraction, enabled = !syncing)
                        .clickable(
                            interactionSource = syncInteraction,
                            indication = null,
                            enabled = !syncing,
                            onClick = onSyncClick
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = when {
                            syncing -> Icons.Rounded.Sync
                            isCloudConnected -> Icons.Rounded.CloudDone
                            else -> Icons.Rounded.CloudOff
                        },
                        contentDescription = "云同步",
                        tint = if (isCloudConnected) PoetryColors.GoldLight else PoetryColors.SeaTextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (syncing) "同步中" else if (isCloudConnected) "已同步" else "本地",
                        fontSize = 12.sp,
                        color = PoetryColors.SeaTextSecondary
                    )
                }

                val parentSelected = currentTab == AppTab.PARENT
                val parentInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(
                            if (parentSelected) PoetryColors.GoldLight.copy(alpha = 0.18f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .border(
                            1.dp,
                            if (parentSelected) PoetryColors.GoldLight else PoetryColors.ScrollPanelBorder,
                            RoundedCornerShape(99.dp)
                        )
                        .pressFeedback(parentInteraction)
                        .clickable(
                            interactionSource = parentInteraction,
                            indication = null,
                            onClick = onEnterParent
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SupervisorAccount,
                        contentDescription = "家长",
                        tint = if (parentSelected) PoetryColors.GoldLight else PoetryColors.SeaTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "家长",
                        fontSize = 12.sp,
                        fontWeight = if (parentSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (parentSelected) PoetryColors.GoldLight else PoetryColors.SeaTextSecondary
                    )
                }
            }
        }

        // 底边金线
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(PoetryColors.NavGoldLine)
        )
    }
}

@Composable
fun NezhaPoemCard(
    poem: PoemEntity,
    rank: GrowthRankUi,
    topLeftLabel: String,
    topLeftHighlight: Boolean = false,
    isCompletedStyle: Boolean = false,
    actionHint: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val gradientColors = when (rank.tone) {
        NezhaCardTone.DEFAULT -> listOf(PoetryColors.CardDefaultTop, PoetryColors.CardDefaultBottom)
        NezhaCardTone.WARM -> listOf(PoetryColors.CardWarmTop, PoetryColors.CardWarmBottom)
        NezhaCardTone.JADE -> listOf(PoetryColors.CardJadeTop, PoetryColors.CardJadeBottom)
        NezhaCardTone.CLOUD -> listOf(PoetryColors.CardCloudTop, PoetryColors.CardCloudBottom)
    }
    val borderColor = when {
        isCompletedStyle -> PoetryColors.GoldLight.copy(alpha = 0.55f)
        rank.tone == NezhaCardTone.JADE -> PoetryColors.GoldWarm.copy(alpha = 0.50f)
        else -> PoetryColors.ScrollPanelBorder
    }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(gradientColors))
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .pressFeedback(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        // 左上角红绫书签
        RedRibbonBookmark(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 9.dp else 17.dp, vertical = if (compact) 6.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = if (compact) 2.dp else 18.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(
                            when {
                                isCompletedStyle -> PoetryColors.GoldLight.copy(alpha = 0.22f)
                                topLeftHighlight -> PoetryColors.CtaRedTop.copy(alpha = 0.28f)
                                else -> Color.White.copy(alpha = 0.12f)
                            }
                        )
                        .border(
                            1.dp,
                            if (isCompletedStyle) PoetryColors.GoldLight.copy(alpha = 0.6f) else Color.Transparent,
                            RoundedCornerShape(99.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = topLeftLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCompletedStyle) PoetryColors.GoldLight else PoetryColors.SeaTextPrimary
                    )
                }

                Image(
                    painter = painterResource(rank.iconRes),
                    contentDescription = rank.displayName,
                    modifier = Modifier.size(if (compact) 35.dp else 44.dp)
                )
            }

            Text(
                text = "《${poem.title}》",
                fontFamily = FontFamily.Serif,
                fontSize = if (compact) 16.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.SeaTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val meta = listOfNotNull(
                poem.dynasty?.takeIf { it.isNotBlank() },
                poem.author?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            Text(
                text = meta.ifBlank { "传统古诗" },
                fontFamily = FontFamily.Serif,
                fontSize = 12.sp,
                color = PoetryColors.SeaTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = rank.displayName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.GoldMuted
                )
                if (actionHint != null) {
                    Text(
                        text = actionHint,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCompletedStyle) PoetryColors.GoldLight else PoetryColors.SeaTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun RankDetailDialog(
    rank: GrowthRankUi,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PoetryColors.XuanTop,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(rank.iconRes),
                    contentDescription = rank.displayName,
                    modifier = Modifier.size(56.dp)
                )
                Column {
                    Text(
                        text = rank.displayName,
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.XuanInk
                    )
                    Text(
                        text = if (rank.isTiered) "五阶成长印记" else "学习状态印记",
                        fontSize = 12.sp,
                        color = PoetryColors.XuanPinyin
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = rank.meaning,
                    fontFamily = FontFamily.Serif,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.XuanInk,
                    lineHeight = 22.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PoetryColors.XuanMaskFill)
                        .border(1.dp, PoetryColors.XuanFrame, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = rank.ruleDescription,
                        fontSize = 13.sp,
                        color = PoetryColors.ParentInk,
                        lineHeight = 20.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
            ) {
                Text("知道了", color = PoetryColors.ParentCtaText, fontWeight = FontWeight.Bold)
            }
        }
    )
}

/**
 * 打卡成功单次金色火花散射（非阻塞，不消费触摸事件；低动画模式下跳过）。
 */
@Composable
fun SparkCelebrationOverlay(
    triggerKey: Any?,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion || triggerKey == null) return

    val progress = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing)
        )
    }

    val t = progress.value
    if (t >= 1f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height * 0.35f
        val maxRadius = size.minDimension * 0.45f
        val alpha = (1f - t).coerceIn(0f, 1f)
        val beamCount = 12

        for (i in 0 until beamCount) {
            val angle = (2.0 * PI * i) / beamCount
            val innerR = maxRadius * (0.15f + 0.45f * t)
            val outerR = maxRadius * (0.32f + 0.65f * t)
            val sx = cx + (cos(angle) * innerR).toFloat()
            val sy = cy + (sin(angle) * innerR).toFloat()
            val ex = cx + (cos(angle) * outerR).toFloat()
            val ey = cy + (sin(angle) * outerR).toFloat()
            val beamColor = if (i % 2 == 0) PoetryColors.GoldWarm else PoetryColors.CtaRedTop
            drawLine(
                color = beamColor.copy(alpha = alpha),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = (4.dp.toPx() * (1f - t * 0.5f)).coerceAtLeast(1.5f),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = PoetryColors.GoldLight.copy(alpha = alpha),
                radius = 3.dp.toPx() * (1f - t * 0.4f),
                center = Offset(ex, ey)
            )
        }
    }
}
