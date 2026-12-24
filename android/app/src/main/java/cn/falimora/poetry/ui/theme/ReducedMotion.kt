package cn.falimora.poetry.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * 读取系统"移除/关闭动画"设置（ANIMATOR_DURATION_SCALE <= 0f）。
 */
fun isSystemReducedMotion(context: Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1.0f
        ) <= 0f
    }.getOrDefault(false)
}

/**
 * 通用按压缩放反馈：标准态按压缩放至 0.96f（150ms），低动画态跳过缩放仅保留点击态。
 */
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    if (!enabled || reducedMotion || interactionSource == null) {
        return@composed this
    }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "pressFeedbackScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
