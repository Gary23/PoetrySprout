package cn.falimora.poetry.ui.garden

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors

private enum class GardenFilter {
    ALL,
    GRADUATED,
    GROWING,
    LEARNING
}

@Composable
fun GardenScreen(
    poems: List<PoemEntity>,
    onOpenPractice: (String) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf(GardenFilter.ALL) }

    val graduatedCount = remember(poems) {
        poems.count { it.status == PoemStatus.ACTIVE.name && (it.graduatedAtMs != null || it.stability >= 90.0) }
    }
    val growingCount = remember(poems) {
        poems.count { it.status == PoemStatus.ACTIVE.name && it.graduatedAtMs == null && it.stability < 90.0 }
    }
    val learningCount = remember(poems) {
        poems.count { it.status == PoemStatus.LEARNING.name }
    }

    val filtered = remember(poems, filter) {
        when (filter) {
            GardenFilter.ALL -> poems
            GardenFilter.GRADUATED -> poems.filter {
                it.status == PoemStatus.ACTIVE.name && (it.graduatedAtMs != null || it.stability >= 90.0)
            }
            GardenFilter.GROWING -> poems.filter {
                it.status == PoemStatus.ACTIVE.name && it.graduatedAtMs == null && it.stability < 90.0
            }
            GardenFilter.LEARNING -> poems.filter { it.status == PoemStatus.LEARNING.name }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶部果实统计条（3+1 可点击轻筛选，无星星）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GardenFilterCard(
                emoji = "🌳",
                title = "全部古诗",
                count = poems.size,
                selected = filter == GardenFilter.ALL,
                accentBg = PoetryColors.PrimarySoft,
                accentBorder = PoetryColors.Primary,
                onClick = { filter = GardenFilter.ALL },
                modifier = Modifier.weight(1f)
            )
            GardenFilterCard(
                emoji = "🍎",
                title = "大苹果毕业",
                count = graduatedCount,
                selected = filter == GardenFilter.GRADUATED,
                accentBg = PoetryColors.SuccessSoft,
                accentBorder = PoetryColors.Success,
                onClick = {
                    filter = if (filter == GardenFilter.GRADUATED) GardenFilter.ALL else GardenFilter.GRADUATED
                },
                modifier = Modifier.weight(1f)
            )
            GardenFilterCard(
                emoji = "🌸",
                title = "成长巩固中",
                count = growingCount,
                selected = filter == GardenFilter.GROWING,
                accentBg = PoetryColors.PrimarySoft,
                accentBorder = PoetryColors.Primary,
                onClick = {
                    filter = if (filter == GardenFilter.GROWING) GardenFilter.ALL else GardenFilter.GROWING
                },
                modifier = Modifier.weight(1f)
            )
            GardenFilterCard(
                emoji = "📖",
                title = "初学跟读",
                count = learningCount,
                selected = filter == GardenFilter.LEARNING,
                accentBg = PoetryColors.WarnSoft,
                accentBorder = PoetryColors.Warn,
                onClick = {
                    filter = if (filter == GardenFilter.LEARNING) GardenFilter.ALL else GardenFilter.LEARNING
                },
                modifier = Modifier.weight(1f)
            )
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (poems.isEmpty()) "诗芽园还是空的，请爸爸妈妈点左下角「家长」挑诗吧" else "这个分类里还没有古诗哦",
                    fontSize = 15.sp,
                    color = PoetryColors.Ink3
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { p ->
                    GardenPoemCard(
                        poem = p,
                        onClick = { onOpenPractice(p.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GardenFilterCard(
    emoji: String,
    title: String,
    count: Int,
    selected: Boolean,
    accentBg: Color,
    accentBorder: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) accentBg else PoetryColors.CardBg)
            .border(1.5.dp, if (selected) accentBorder else PoetryColors.Border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(emoji, fontSize = 24.sp)
        Column {
            Text("$count 首", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
            Text(title, fontSize = 11.sp, color = PoetryColors.Ink2)
        }
    }
}

@Composable
private fun GardenPoemCard(
    poem: PoemEntity,
    onClick: () -> Unit
) {
    val isPaused = poem.status == PoemStatus.PAUSED.name
    val st = remember(poem.id, poem.version, poem.updatedAtMs) { poem.toScheduleState() }
    val growth = remember(st) { PoetryScheduler.deriveGrowthTier(st) }

    val icon = if (isPaused) "⏸️" else growth.icon
    val tagText = when {
        isPaused -> "已暂停"
        st.status == PoemStatus.LEARNING -> "初学跟读"
        st.subPhase == ActiveSubPhase.RECOVER -> "露珠温故"
        else -> growth.label
    }
    val (tagBg, tagFg) = when {
        isPaused -> PoetryColors.BorderSoft to PoetryColors.Ink3
        st.status == PoemStatus.LEARNING -> PoetryColors.WarnSoft to Color(0xFFB86B11)
        st.subPhase == ActiveSubPhase.RECOVER -> PoetryColors.RescueSoft to PoetryColors.Rescue
        st.graduatedAtMs != null || st.stability >= 90.0 -> PoetryColors.SuccessSoft to PoetryColors.Success
        else -> PoetryColors.PrimarySoft to PoetryColors.PrimaryDark
    }

    val authorText = listOfNotNull(
        poem.dynasty?.takeIf { it.isNotBlank() }?.let { "〔$it〕" },
        poem.author?.takeIf { it.isNotBlank() }
    ).joinToString("")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(PoetryColors.CardBg)
            .border(1.dp, PoetryColors.Border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = poem.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (authorText.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = authorText,
                        fontSize = 12.sp,
                        color = PoetryColors.Ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(icon, fontSize = 26.sp)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusTag(tagText, tagBg, tagFg)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(PoetryColors.PrimarySoft)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "🔊 听/练 ›",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.PrimaryDark
                )
            }
        }
    }
}
