package cn.falimora.poetry.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 诗芽 · 哪吒闹诗海双色域色彩系统（儿童深海暖金 + 家长宣纸工作台）
object PoetryColors {
    // --- 儿童侧：深海青蓝 + 暖金 + 宣纸正文 ---
    val SeaDeep = Color(0xFF082637)
    val SeaMid = Color(0xFF0C2C3B)
    val NavTop = Color(0xFF0C2D40)
    val NavMid = Color(0xFF123C50)
    val NavBottom = Color(0xFF0B2A3C)
    val NavGoldLine = Color(0x4DE8CB86)

    val ScrollPanelTop = Color(0xFF1D4350)
    val ScrollPanelBottom = Color(0xFF133646)
    val ScrollPanelBorder = Color(0x54AE9867)

    val CtaRedTop = Color(0xFFF76337)
    val CtaRedBottom = Color(0xFFC8311C)
    val CtaGoldBorder = Color(0xFFFFCF82)
    val CtaText = Color(0xFFFFF6DB)

    val GoldLight = Color(0xFFFFE2A1)
    val GoldWarm = Color(0xFFFFD17B)
    val GoldMuted = Color(0xFFEDCF94)
    val SeaTextPrimary = Color(0xFFF7F2E3)
    val SeaTextSecondary = Color(0xFFD3E4E6)
    val SeaTextMuted = Color(0xFFC6D8D5)

    // 通用诗卡 4 档渐变（不依赖具体诗篇）
    val CardDefaultTop = Color(0xFF1C4B5B)
    val CardDefaultBottom = Color(0xFF092C3E)
    val CardWarmTop = Color(0xFF573530)
    val CardWarmBottom = Color(0xFF202A34)
    val CardJadeTop = Color(0xFF315355)
    val CardJadeBottom = Color(0xFF133A47)
    val CardCloudTop = Color(0xFF324757)
    val CardCloudBottom = Color(0xFF1E3349)

    val RibbonRed = Color(0xFFE03D27)
    val RibbonGold = Color(0xFFFFCF82)

    // 宣纸正文纸笺
    val XuanTop = Color(0xFFFFFDF6)
    val XuanBottom = Color(0xFFFFF4DC)
    val XuanFrame = Color(0xFFDABC8A)
    val XuanInk = Color(0xFF143541)
    val XuanPinyin = Color(0xFF80644B)
    val XuanMaskFill = Color(0xFFF6E9CB)
    val XuanMaskBorder = Color(0xFFC5975A)

    // --- 家长侧：宣纸暖白工作台 ---
    val ParentBg = Color(0xFFF4EFDF)
    val ParentPanel = Color(0xFFFFFCF4)
    val ParentBorder = Color(0xFFD7C8A7)
    val ParentInk = Color(0xFF223F47)
    val ParentInk2 = Color(0xFF6B786C)

    val ParentSubNavBg = Color(0xFF153B48)
    val ParentSubNavActiveBg = Color(0xFFFFE6AE)
    val ParentSubNavActiveText = Color(0xFF163E49)
    val ParentSubNavText = Color(0xFFE7E6CF)

    val ParentItemBg = Color(0xFFF6F1E4)
    val ParentItemSelectedBg = Color(0xFFE3EEE8)
    val ParentItemSelectedBorder = Color(0xFF729B8A)
    val ParentCta = Color(0xFFAF5435)
    val ParentCtaText = Color(0xFFFFF9E9)
    val ParentFilterActive = Color(0xFF205663)
    val ParentDanger = Color(0xFFA3402C)

    // --- 兼容旧命名语义色（随家长工作台与逐步重构收敛） ---
    val PaperBg = ParentBg
    val CardBg = ParentPanel
    val RailBg = Color(0xFFEDE6D4)
    val Border = ParentBorder
    val BorderSoft = Color(0xFFE6DEC9)

    val Primary = ParentFilterActive
    val PrimaryDark = Color(0xFF153B48)
    val PrimarySoft = Color(0xFFE3EEE8)

    val Success = Color(0xFF3E7866)
    val SuccessSoft = Color(0xFFE5F0E8)

    val Warn = Color(0xFFC78E44)
    val WarnSoft = Color(0xFFFDF3DF)

    val Rescue = ParentCta
    val RescueSoft = Color(0xFFFBEAE4)

    val Purple = Color(0xFF5D578F)
    val PurpleSoft = Color(0xFFEFEDF7)

    val Ink = ParentInk
    val Ink2 = ParentInk2
    val Ink3 = Color(0xFF7F8A82)
    val Pinyin = XuanPinyin
    val MaskFill = XuanMaskFill
    val MaskBorder = XuanMaskBorder

    // 近 30 天打卡热力图 5 档宣纸青绿色阶
    val Heatmap0 = Color(0xFFF1EDE1)
    val Heatmap0Border = Color(0xFFDCD3BF)
    val Heatmap1 = Color(0xFFDCE8D4)
    val Heatmap1Border = Color(0xFFBDCEB3)
    val Heatmap2 = Color(0xFFACC4A2)
    val Heatmap2Border = Color(0xFF8EAE84)
    val Heatmap3 = Color(0xFF79A080)
    val Heatmap3Border = Color(0xFF5E8866)
    val Heatmap4 = Color(0xFF3E7866)
    val Heatmap4Border = Color(0xFF2C5A4C)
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
