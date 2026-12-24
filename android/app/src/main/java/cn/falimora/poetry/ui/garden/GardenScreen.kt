package cn.falimora.poetry.ui.garden

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.R
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.components.GrowthRankUi
import cn.falimora.poetry.ui.components.NezhaPoemCard
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback

@Composable
fun GardenScreen(
    poems: List<PoemEntity>,
    onOpenPractice: (String) -> Unit,
    onOpenRankGuide: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedRankName by rememberSaveable { mutableStateOf<String?>(null) }
    var filterExpanded by remember { mutableStateOf(false) }

    val selectedRank = remember(selectedRankName) {
        selectedRankName?.let { name -> GrowthRankUi.entries.find { it.name == name } }
    }

    val poemsWithRank = remember(poems) {
        poems.map { poem -> poem to GrowthRankUi.resolve(poem.toScheduleState()) }
    }

    val filtered = remember(poemsWithRank, query, selectedRank) {
        val q = query.trim().lowercase()
        poemsWithRank.filter { (poem, rank) ->
            val matchRank = selectedRank == null || rank == selectedRank
            val matchQuery = q.isEmpty() ||
                poem.title.lowercase().contains(q) ||
                (poem.author?.lowercase()?.contains(q) == true)
            matchRank && matchQuery
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶部标题行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "陈塘诗阁",
                    fontFamily = FontFamily.Serif,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.GoldLight
                )
                Text(
                    text = "每首诗，都有自己的成长印记。",
                    fontSize = 13.sp,
                    color = PoetryColors.SeaTextSecondary
                )
            }

            val guideInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(PoetryColors.ScrollPanelTop)
                    .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
                    .pressFeedback(guideInteraction)
                    .clickable(
                        interactionSource = guideInteraction,
                        indication = null,
                        onClick = onOpenRankGuide
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_rank_tier5),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "查看成长图鉴",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.GoldLight
                )
            }
        }

        // 搜索与阶段筛选工具栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                    )
                )
                .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 搜索框
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PoetryColors.SeaDeep.copy(alpha = 0.65f))
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = PoetryColors.SeaTextMuted,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "按诗名或作者搜索已加入古诗...",
                            fontSize = 13.sp,
                            color = PoetryColors.SeaTextMuted
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = PoetryColors.SeaTextPrimary,
                            fontSize = 13.sp
                        ),
                        cursorBrush = SolidColor(PoetryColors.GoldLight),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空搜索",
                        tint = PoetryColors.SeaTextMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { query = "" }
                    )
                }
            }

            // 8 项成长筛选下拉
            Box {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PoetryColors.SeaDeep.copy(alpha = 0.65f))
                        .border(
                            1.dp,
                            if (selectedRank != null) PoetryColors.GoldLight else PoetryColors.ScrollPanelBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { filterExpanded = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selectedRank != null) {
                        Image(
                            painter = painterResource(selectedRank.iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = selectedRank?.displayName ?: "全部阶段",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedRank != null) PoetryColors.GoldLight else PoetryColors.SeaTextPrimary
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = PoetryColors.SeaTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = filterExpanded,
                    onDismissRequest = { filterExpanded = false },
                    modifier = Modifier.background(PoetryColors.ParentPanel)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "全部阶段（${poems.size}）",
                                fontWeight = if (selectedRank == null) FontWeight.Bold else FontWeight.Normal,
                                color = PoetryColors.ParentInk
                            )
                        },
                        onClick = {
                            selectedRankName = null
                            filterExpanded = false
                        }
                    )
                    GrowthRankUi.FILTER_ORDER.forEach { rank ->
                        val count = poemsWithRank.count { it.second == rank }
                        DropdownMenuItem(
                            leadingIcon = {
                                Image(
                                    painter = painterResource(rank.iconRes),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            text = {
                                Text(
                                    text = "${rank.displayName}（$count）",
                                    fontWeight = if (selectedRank == rank) FontWeight.Bold else FontWeight.Normal,
                                    color = PoetryColors.ParentInk
                                )
                            },
                            onClick = {
                                selectedRankName = rank.name
                                filterExpanded = false
                            }
                        )
                    }
                }
            }

            // 数量统计
            Text(
                text = if (query.isBlank() && selectedRank == null) {
                    "已加入 ${poems.size} 首"
                } else {
                    "找到 ${filtered.size} / ${poems.size} 首"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = PoetryColors.GoldMuted
            )
        }

        // 连续滚动诗卡网格
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                        )
                    )
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = if (poems.isEmpty()) {
                            "陈塘诗阁还是空的，请爸爸妈妈点右上角「家长」，从预置词库挑第一首吧"
                        } else {
                            "没有找到符合条件的古诗"
                        },
                        fontSize = 15.sp,
                        color = PoetryColors.SeaTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (poems.isNotEmpty()) {
                        Button(
                            onClick = {
                                query = ""
                                selectedRankName = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PoetryColors.ParentCta,
                                contentColor = PoetryColors.ParentCtaText
                            )
                        ) {
                            Text("清空筛选", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 250.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.first.id }) { (poem, rank) ->
                    NezhaPoemCard(
                        poem = poem,
                        rank = rank,
                        topLeftLabel = rank.displayName,
                        topLeftHighlight = rank == GrowthRankUi.RECOVER,
                        actionHint = "自由练习 →",
                        onClick = { onOpenPractice(poem.id) }
                    )
                }
            }
        }
    }
}
