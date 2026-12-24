package cn.falimora.poetry.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.falimora.poetry.ui.theme.PoetryColors

/**
 * 品牌莲花图标（顶栏左侧 / 装饰）
 */
@Composable
fun NezhaLotusIcon(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    petalColor: Color = PoetryColors.GoldLight,
    accentColor: Color = PoetryColors.CtaRedTop
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f

        // 中心主花瓣
        val centerPetal = Path().apply {
            moveTo(cx, h * 0.10f)
            cubicTo(cx + w * 0.18f, h * 0.34f, cx + w * 0.18f, h * 0.62f, cx, h * 0.78f)
            cubicTo(cx - w * 0.18f, h * 0.62f, cx - w * 0.18f, h * 0.34f, cx, h * 0.10f)
            close()
        }
        drawPath(centerPetal, color = petalColor)

        // 左花瓣
        val leftPetal = Path().apply {
            moveTo(cx - w * 0.04f, h * 0.76f)
            cubicTo(w * 0.12f, h * 0.64f, w * 0.08f, h * 0.36f, w * 0.20f, h * 0.26f)
            cubicTo(w * 0.34f, h * 0.36f, w * 0.42f, h * 0.56f, cx - w * 0.04f, h * 0.76f)
            close()
        }
        drawPath(leftPetal, color = petalColor.copy(alpha = 0.85f))

        // 右花瓣
        val rightPetal = Path().apply {
            moveTo(cx + w * 0.04f, h * 0.76f)
            cubicTo(w * 0.88f, h * 0.64f, w * 0.92f, h * 0.36f, w * 0.80f, h * 0.26f)
            cubicTo(w * 0.66f, h * 0.36f, w * 0.58f, h * 0.56f, cx + w * 0.04f, h * 0.76f)
            close()
        }
        drawPath(rightPetal, color = petalColor.copy(alpha = 0.85f))

        // 莲座底托
        val base = Path().apply {
            moveTo(w * 0.18f, h * 0.82f)
            quadraticTo(cx, h * 0.94f, w * 0.82f, h * 0.82f)
        }
        drawPath(
            base,
            color = accentColor,
            style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        )
    }
}

/**
 * 诗卷图标（今日诗卷标题）
 */
@Composable
fun NezhaScrollIcon(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = PoetryColors.GoldLight
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.18f)
            lineTo(w * 0.78f, h * 0.18f)
            lineTo(w * 0.78f, h * 0.82f)
            lineTo(w * 0.22f, h * 0.82f)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        // 卷轴两端
        drawLine(tint, Offset(w * 0.14f, h * 0.22f), Offset(w * 0.14f, h * 0.78f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.86f, h * 0.22f), Offset(w * 0.86f, h * 0.78f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        // 诗行横线
        drawLine(tint, Offset(w * 0.34f, h * 0.38f), Offset(w * 0.66f, h * 0.38f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.54f), Offset(w * 0.66f, h * 0.54f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.68f), Offset(w * 0.54f, h * 0.68f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
    }
}

/**
 * 火焰图标（连续打卡徽章）
 */
@Composable
fun NezhaFlameIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    outerColor: Color = PoetryColors.CtaRedTop,
    innerColor: Color = PoetryColors.GoldWarm
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val outer = Path().apply {
            moveTo(w * 0.52f, h * 0.08f)
            cubicTo(w * 0.82f, h * 0.34f, w * 0.86f, h * 0.70f, w * 0.50f, h * 0.92f)
            cubicTo(w * 0.14f, h * 0.72f, w * 0.18f, h * 0.38f, w * 0.40f, h * 0.24f)
            cubicTo(w * 0.42f, h * 0.36f, w * 0.48f, h * 0.24f, w * 0.52f, h * 0.08f)
            close()
        }
        drawPath(outer, color = outerColor)
        val inner = Path().apply {
            moveTo(w * 0.50f, h * 0.44f)
            cubicTo(w * 0.66f, h * 0.58f, w * 0.66f, h * 0.78f, w * 0.50f, h * 0.86f)
            cubicTo(w * 0.34f, h * 0.78f, w * 0.34f, h * 0.58f, w * 0.50f, h * 0.44f)
            close()
        }
        drawPath(inner, color = innerColor)
    }
}

/**
 * 诗卡左上角红绫书签装饰
 */
@Composable
fun RedRibbonBookmark(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(width = 14.dp, height = 28.dp)) {
        val w = size.width
        val h = size.height
        val ribbon = Path().apply {
            moveTo(0f, 0f)
            lineTo(w, 0f)
            lineTo(w, h)
            lineTo(w * 0.5f, h * 0.76f)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = ribbon,
            brush = Brush.verticalGradient(
                listOf(PoetryColors.RibbonRed, PoetryColors.CtaRedBottom)
            )
        )
        drawLine(
            color = PoetryColors.RibbonGold,
            start = Offset(w * 0.22f, 0f),
            end = Offset(w * 0.22f, h * 0.82f),
            strokeWidth = 1.2.dp.toPx()
        )
    }
}

/**
 * 宣纸正文左上角静态"乾坤圈 + 红绫"角饰
 */
@Composable
fun XuanCornerOrnament(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        // 红绫弧带
        val ribbon = Path().apply {
            moveTo(w * 0.08f, h * 0.62f)
            cubicTo(w * 0.26f, h * 0.36f, w * 0.48f, h * 0.24f, w * 0.84f, h * 0.14f)
        }
        drawPath(
            path = ribbon,
            color = PoetryColors.RibbonRed.copy(alpha = 0.72f),
            style = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
        )
        // 乾坤圈双环
        val center = Offset(w * 0.34f, h * 0.34f)
        drawCircle(
            color = PoetryColors.XuanMaskBorder,
            radius = w * 0.20f,
            center = center,
            style = Stroke(width = w * 0.075f)
        )
        drawCircle(
            color = PoetryColors.GoldWarm.copy(alpha = 0.85f),
            radius = w * 0.14f,
            center = center,
            style = Stroke(width = w * 0.035f)
        )
    }
}
