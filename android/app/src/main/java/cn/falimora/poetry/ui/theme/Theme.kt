package cn.falimora.poetry.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 诗芽 · 雅致宣纸护眼色彩系统
object PoetryColors {
    val PaperBg = Color(0xFFFAF6EE)
    val CardBg = Color(0xFFFFFDF9)
    val RailBg = Color(0xFFF4EDE1)
    val Border = Color(0xFFE7DFCF)
    val BorderSoft = Color(0xFFEFE8DA)

    val Primary = Color(0xFF2D8A7B)
    val PrimaryDark = Color(0xFF226E62)
    val PrimarySoft = Color(0xFFE6F4F1)

    val Success = Color(0xFF389E5C)
    val SuccessSoft = Color(0xFFE9F7EE)

    val Warn = Color(0xFFE08E26)
    val WarnSoft = Color(0xFFFDF3E2)

    val Rescue = Color(0xFFD95B43)
    val RescueSoft = Color(0xFFFDECE8)

    val Purple = Color(0xFF6E62B8)
    val PurpleSoft = Color(0xFFF0EEFA)

    val Ink = Color(0xFF2A2C2E)
    val Ink2 = Color(0xFF5A6066)
    val Ink3 = Color(0xFF8B9196)
    val Pinyin = Color(0xFF4F6F69)
    val MaskFill = Color(0xFFEFE7D8)
    val MaskBorder = Color(0xFFCBBBA0)
}

private val LightColors = lightColorScheme(
    primary = PoetryColors.Primary,
    onPrimary = Color.White,
    primaryContainer = PoetryColors.PrimarySoft,
    onPrimaryContainer = PoetryColors.PrimaryDark,
    secondary = PoetryColors.Warn,
    onSecondary = Color.White,
    background = PoetryColors.PaperBg,
    onBackground = PoetryColors.Ink,
    surface = PoetryColors.CardBg,
    onSurface = PoetryColors.Ink,
    surfaceVariant = PoetryColors.RailBg,
    onSurfaceVariant = PoetryColors.Ink2,
    outline = PoetryColors.Border,
    error = PoetryColors.Rescue,
    onError = Color.White
)

@Composable
fun PoetrySproutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
