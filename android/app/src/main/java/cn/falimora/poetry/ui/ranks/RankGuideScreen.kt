package cn.falimora.poetry.ui.ranks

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.components.RankDetailDialog
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback

@Composable
fun RankGuideScreen(
    onGoGarden: () -> Unit
) {
    var selectedRank by remember { mutableStateOf<GrowthRankUi?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 顶部标题行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "一首诗的成长之旅",
                    fontFamily = FontFamily.Serif,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.GoldLight
                )
                Text(
                    text = "跟着哪吒，慢慢把每首诗记在心里。",
                    fontSize = 13.sp,
                    color = PoetryColors.SeaTextSecondary
                )
            }

            val goGardenInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(PoetryColors.ScrollPanelTop)
                    .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
                    .pressFeedback(goGardenInteraction)
                    .clickable(
                        interactionSource = goGardenInteraction,
                        indication = null,
                        onClick = onGoGarden
                    )
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    text = "去陈塘诗阁 →",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.GoldLight
                )
            }
        }

        // 五阶成长主轨
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                    )
                )
                .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "五阶成长印记（随记忆稳定性 S 进阶）",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.GoldMuted
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                // 贯穿卡片的暖金渐变连接线
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 48.dp)
                        .height(3.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    PoetryColors.GoldMuted.copy(alpha = 0.35f),
                                    PoetryColors.GoldWarm,
                                    PoetryColors.GoldLight
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GrowthRankUi.TIER_ORDER.forEach { rank ->
                        RankCardItem(
                            rank = rank,
                            onClick = { selectedRank = rank },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 三态独立区
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                    )
                )
                .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "学习状态（与等阶独立，优先展示）",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.SeaTextSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GrowthRankUi.STATE_ORDER.forEach { rank ->
                    RankCardItem(
                        rank = rank,
                        onClick = { selectedRank = rank },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Text(
            text = "达到「五阶·莲花重生」后，仍会按科学记忆规律偶尔回来长期复习保鲜；点击任意图标可查看成长说明。",
            fontSize = 12.sp,
            color = PoetryColors.SeaTextMuted
        )
        Spacer(modifier = Modifier.height(4.dp))
    }

    selectedRank?.let { rank ->
        RankDetailDialog(
            rank = rank,
            onDismiss = { selectedRank = null }
        )
    }
}

@Composable
private fun RankCardItem(
    rank: GrowthRankUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(PoetryColors.CardDefaultTop, PoetryColors.CardDefaultBottom)
                )
            )
            .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(16.dp))
            .pressFeedback(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Image(
            painter = painterResource(rank.iconRes),
            contentDescription = rank.displayName,
            modifier = Modifier.size(64.dp)
        )
        Text(
            text = rank.displayName,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = PoetryColors.GoldLight,
            textAlign = TextAlign.Center
        )
        Text(
            text = rank.meaning,
            fontSize = 11.sp,
            color = PoetryColors.SeaTextSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 16.sp
        )
    }
}
