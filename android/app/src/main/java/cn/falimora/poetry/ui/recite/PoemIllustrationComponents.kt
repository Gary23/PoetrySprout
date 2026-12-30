package cn.falimora.poetry.ui.recite

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PoemIllustrationEntity
import cn.falimora.poetry.ui.ReciteCompletionState
import cn.falimora.poetry.ui.theme.LocalReducedMotion
import cn.falimora.poetry.ui.theme.PoetryColors
import cn.falimora.poetry.ui.theme.pressFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.io.File

data class ResolvedIllustrationFrame(
    val entity: PoemIllustrationEntity,
    val file: File
)

/**
 * 仅在「看着读（FULL）」或「本轮已打卡结算（completionState != null）」时展示图外下方诗句字幕；
 * 看首字 / 挖空练 / 遮住背且未通关前严格隐藏，防止绕过盲背与偷看门控。
 */
internal fun shouldShowIllustrationCaption(
    assistMode: AssistMode,
    completionState: ReciteCompletionState?
): Boolean = assistMode == AssistMode.FULL || completionState != null

/**
 * 仅在「看着读（FULL）」或用户主动点击查看（manuallyRevealed == true）时展示背诵页右侧配图；
 * 看首字 / 挖空练 / 遮住背默认隐藏配图，避免配图成为背诵提示。
 */
internal fun shouldShowIllustrationPreview(
    assistMode: AssistMode,
    manuallyRevealed: Boolean
): Boolean = assistMode == AssistMode.FULL || manuallyRevealed

/**
 * 非「看着读」模式下未主动点击时的配图遮罩占位卡，保持与绘本小窗一致的 16:9 尺寸避免布局跳动。
 */
@Composable
fun PoemIllustrationHiddenCard(
    cardWidth: Dp,
    cardHeight: Dp,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .width(cardWidth)
            .height(cardHeight)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(PoetryColors.ScrollPanelTop, PoetryColors.ScrollPanelBottom)
                )
            )
            .border(1.5.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(18.dp))
            .pressFeedback(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onReveal
            )
            .semantics { contentDescription = "背诵模式下古诗配图已隐藏，点击查看配图" },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = "🖼️",
                fontSize = 20.sp
            )
            Text(
                text = "配图已遮罩 · 专注背诵",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = PoetryColors.GoldLight
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.75.dp, PoetryColors.GoldLight.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "点击查看配图",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = PoetryColors.GoldLight
                )
            }
        }
    }
}

@Composable
private fun IllustrationAsyncImage(
    frame: ResolvedIllustrationFrame,
    tier: IllustrationBitmapLoader.Tier,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val cacheKey = frame.entity.localPath ?: frame.entity.sha256
    val initialCached = remember(cacheKey, tier) {
        IllustrationBitmapLoader.getCached(cacheKey, tier)
    }
    val bitmap by produceState<Bitmap?>(
        initialValue = initialCached,
        key1 = cacheKey,
        key2 = tier
    ) {
        if (value == null || value?.isRecycled == true) {
            value = IllustrationBitmapLoader.load(frame.file, cacheKey, tier)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null && !currentBitmap.isRecycled) {
        val imgBitmap = remember(currentBitmap) { currentBitmap.asImageBitmap() }
        Image(
            bitmap = imgBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(PoetryColors.SeaDeep),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "画卷加载中",
                fontSize = 11.sp,
                color = PoetryColors.SeaTextMuted
            )
        }
    }
}

private const val MINI_CARD_LOOP_MULTIPLIER = 400

/**
 * 背诵页右栏顶部 16:9 绘本小窗（全程纯无字画面，支持左右滑动切图与自动轮播，与朗读完全独立）。
 */
@Composable
fun PoemIllustrationMiniCard(
    poemId: String,
    readyFrames: List<ResolvedIllustrationFrame>,
    cardWidth: Dp,
    cardHeight: Dp,
    isModalOpen: Boolean,
    onOpenModal: (initialIndex: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (readyFrames.isEmpty()) return

    val reducedMotion = LocalReducedMotion.current
    val canLoop = readyFrames.size > 1
    val pageCount = if (canLoop) readyFrames.size * MINI_CARD_LOOP_MULTIPLIER else 1
    val initialPage = if (canLoop) readyFrames.size * (MINI_CARD_LOOP_MULTIPLIER / 2) else 0

    key(poemId, readyFrames.size) {
        val pagerState = rememberPagerState(
            initialPage = initialPage,
            pageCount = { pageCount }
        )
        val safeIndex = if (canLoop) {
            ((pagerState.currentPage % readyFrames.size) + readyFrames.size) % readyFrames.size
        } else {
            0
        }
        val kenBurnsScale = remember(poemId) { Animatable(1.0f) }
        var manualDragSignal by remember(poemId) { mutableIntStateOf(0) }

        LaunchedEffect(pagerState) {
            pagerState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    manualDragSignal += 1
                }
            }
        }

        LaunchedEffect(poemId, readyFrames.size, isModalOpen, reducedMotion, manualDragSignal) {
            if (reducedMotion || isModalOpen) {
                kenBurnsScale.snapTo(1.0f)
                return@LaunchedEffect
            }
            while (true) {
                if (pagerState.isScrollInProgress) {
                    snapshotFlow { pagerState.isScrollInProgress }.first { !it }
                }
                kenBurnsScale.snapTo(1.0f)
                kenBurnsScale.animateTo(
                    targetValue = 1.06f,
                    animationSpec = tween(durationMillis = 5000, easing = LinearEasing)
                )
                if (canLoop && !pagerState.isScrollInProgress) {
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage < pageCount) {
                        pagerState.animateScrollToPage(
                            page = nextPage,
                            animationSpec = tween(durationMillis = 550)
                        )
                    } else {
                        pagerState.scrollToPage(initialPage)
                    }
                }
            }
        }

        val interactionSource = remember { MutableInteractionSource() }

        Box(
            modifier = modifier
                .width(cardWidth)
                .height(cardHeight)
                .clip(RoundedCornerShape(18.dp))
                .background(PoetryColors.SeaDeep)
                .border(1.5.dp, PoetryColors.XuanFrame.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
                .pressFeedback(interactionSource)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button
                ) { onOpenModal(safeIndex) }
                .semantics { contentDescription = "诗意绘本小窗，左右滑动切图，点击放大查看" }
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = canLoop,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize()
            ) { virtualPage ->
                val frameIdx = if (canLoop) {
                    ((virtualPage % readyFrames.size) + readyFrames.size) % readyFrames.size
                } else {
                    0
                }
                val frame = readyFrames[frameIdx]
                val isSettledCurrent = virtualPage == pagerState.currentPage && !pagerState.isScrollInProgress
                IllustrationAsyncImage(
                    frame = frame,
                    tier = IllustrationBitmapLoader.Tier.MINI_CARD,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val s = if (!reducedMotion && isSettledCurrent) kenBurnsScale.value else 1.0f
                            scaleX = s
                            scaleY = s
                        }
                )
            }

            // 右上角轻量放大提示
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.Black.copy(alpha = 0.44f))
                    .border(0.75.dp, PoetryColors.GoldLight.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = null,
                    tint = PoetryColors.GoldLight,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = "赏画",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PoetryColors.GoldLight
                )
            }

            // 底部轻盈渐变与分镜指示（无任何诗句文字）
            if (readyFrames.size > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(26.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (readyFrames.size <= 8) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(readyFrames.size) { idx ->
                                val selected = idx == safeIndex
                                Box(
                                    modifier = Modifier
                                        .width(if (selected) 14.dp else 5.dp)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(
                                            if (selected) PoetryColors.GoldLight
                                            else Color.White.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "${safeIndex + 1} / ${readyFrames.size}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PoetryColors.GoldLight
                        )
                    }
                }
            }
        }
    }
}

/**
 * 点击放大绘本赏析弹窗：大画幅纯图 + 图片外下方字幕（受辅助模式严格门控）+ 底部缩略图直选。
 */
@Composable
fun PoemIllustrationModal(
    poem: PoemEntity,
    readyFrames: List<ResolvedIllustrationFrame>,
    initialIndex: Int,
    assistMode: AssistMode,
    completionState: ReciteCompletionState?,
    showPinyin: Boolean,
    onDismiss: () -> Unit
) {
    if (readyFrames.isEmpty()) return

    val reducedMotion = LocalReducedMotion.current
    var currentIndex by remember(poem.id, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, readyFrames.lastIndex))
    }
    var autoPlay by remember(poem.id, reducedMotion) {
        mutableStateOf(!reducedMotion && readyFrames.size > 1)
    }
    val safeIndex = currentIndex.coerceIn(0, readyFrames.lastIndex)
    val currentFrame = readyFrames[safeIndex]
    val thumbListState = rememberLazyListState()

    LaunchedEffect(safeIndex) {
        thumbListState.animateScrollToItem(safeIndex)
    }

    LaunchedEffect(autoPlay, readyFrames.size, reducedMotion) {
        if (!autoPlay || reducedMotion || readyFrames.size <= 1) return@LaunchedEffect
        while (true) {
            delay(5000L)
            currentIndex = (currentIndex + 1) % readyFrames.size
        }
    }

    val showCaption = shouldShowIllustrationCaption(assistMode, completionState)
    val credit = remember(poem.dynasty, poem.author) {
        listOfNotNull(
            poem.dynasty?.takeIf { it.isNotBlank() }?.let { "〔$it〕" },
            poem.author?.takeIf { it.isNotBlank() }
        ).joinToString("")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .widthIn(max = 980.dp)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(24.dp))
                .background(PoetryColors.NavTop)
                .border(1.5.dp, PoetryColors.GoldLight.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 顶栏：诗名与分镜页码 + 自动轮播切换 + 关闭
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "《${poem.title}》",
                        fontFamily = FontFamily.Serif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = PoetryColors.GoldLight
                    )
                    if (credit.isNotEmpty() && showCaption) {
                        Text(
                            text = credit,
                            fontSize = 12.sp,
                            color = PoetryColors.SeaTextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(99.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "第 ${safeIndex + 1} / ${readyFrames.size} 句",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PoetryColors.SeaTextPrimary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (readyFrames.size > 1 && !reducedMotion) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(
                                    if (autoPlay) PoetryColors.GoldWarm.copy(alpha = 0.18f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .border(
                                    1.dp,
                                    if (autoPlay) PoetryColors.GoldLight.copy(alpha = 0.55f)
                                    else PoetryColors.ScrollPanelBorder,
                                    RoundedCornerShape(99.dp)
                                )
                                .clickable(role = Role.Button) { autoPlay = !autoPlay }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (autoPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = PoetryColors.GoldLight,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (autoPlay) "自动轮播" else "已暂停",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PoetryColors.GoldLight
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, PoetryColors.ScrollPanelBorder, CircleShape)
                            .clickable(role = Role.Button, onClick = onDismiss)
                            .semantics { contentDescription = "关闭绘本弹窗" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = PoetryColors.GoldLight,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 中央大画幅区域（左右滑动 + 左右切图按钮）
            var dragDeltaX by remember(poem.id) { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(poem.id, readyFrames.size) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragDeltaX = 0f },
                            onHorizontalDrag = { _, dragAmount -> dragDeltaX += dragAmount },
                            onDragEnd = {
                                if (readyFrames.size > 1) {
                                    if (dragDeltaX < -60f) {
                                        autoPlay = false
                                        currentIndex = (currentIndex + 1) % readyFrames.size
                                    } else if (dragDeltaX > 60f) {
                                        autoPlay = false
                                        currentIndex = (currentIndex - 1 + readyFrames.size) % readyFrames.size
                                    }
                                }
                                dragDeltaX = 0f
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(16.dp))
                        .background(PoetryColors.SeaDeep)
                        .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(16.dp))
                ) {
                    Crossfade(
                        targetState = safeIndex,
                        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 320),
                        label = "modalIllustrationCrossfade"
                    ) { idx ->
                        val frame = readyFrames[idx.coerceIn(0, readyFrames.lastIndex)]
                        IllustrationAsyncImage(
                            frame = frame,
                            tier = IllustrationBitmapLoader.Tier.MODAL_LARGE,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (readyFrames.size > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 6.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f))
                            .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.35f), CircleShape)
                            .clickable(role = Role.Button) {
                                autoPlay = false
                                currentIndex = (currentIndex - 1 + readyFrames.size) % readyFrames.size
                            }
                            .semantics { contentDescription = "上一张" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = "上一张",
                            tint = PoetryColors.GoldLight,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 6.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f))
                            .border(1.dp, PoetryColors.GoldLight.copy(alpha = 0.35f), CircleShape)
                            .clickable(role = Role.Button) {
                                autoPlay = false
                                currentIndex = (currentIndex + 1) % readyFrames.size
                            }
                            .semantics { contentDescription = "下一张" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "下一张",
                            tint = PoetryColors.GoldLight,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            // 图片外下方字幕区（严格与图片分离，并受辅助模式与通关门控）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PoetryColors.SeaDeep.copy(alpha = 0.85f))
                    .border(1.dp, PoetryColors.ScrollPanelBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                if (showCaption) {
                    val lineIdx = currentFrame.entity.lineIndex
                    val verseText = poem.contentLines.getOrNull(lineIdx)
                        ?.takeIf { it.isNotBlank() }
                        ?: currentFrame.entity.captionText
                    val linePinyin = if (showPinyin) {
                        poem.pinyinLines.getOrNull(lineIdx)
                            ?.filter { it.isNotBlank() }
                            ?.joinToString(" ")
                            ?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (linePinyin != null) {
                            Text(
                                text = linePinyin,
                                fontSize = 12.sp,
                                color = PoetryColors.SeaTextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                        Text(
                            text = verseText,
                            fontFamily = FontFamily.Serif,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = PoetryColors.GoldLight,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Text(
                        text = "🔒 练习/盲背模式暂隐诗句字幕，通关或切换「看着读」后可查看",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = PoetryColors.SeaTextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // 底部分镜缩略图条（仅缩略图与数字角标，绝不泄露诗句文字）
            if (readyFrames.size > 1) {
                LazyRow(
                    state = thumbListState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    itemsIndexed(readyFrames, key = { _, item -> item.entity.sceneIndex }) { idx, frame ->
                        val selected = idx == safeIndex
                        Box(
                            modifier = Modifier
                                .size(width = 76.dp, height = 43.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) PoetryColors.GoldLight else PoetryColors.ScrollPanelBorder,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable(role = Role.Button) {
                                    autoPlay = false
                                    currentIndex = idx
                                }
                        ) {
                            IllustrationAsyncImage(
                                frame = frame,
                                tier = IllustrationBitmapLoader.Tier.MINI_CARD,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.58f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) PoetryColors.GoldLight else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
