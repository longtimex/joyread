package com.joyread.android.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlin.math.abs
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.ReadOnlyComposable

/**
 * 悦读云「墨韵书香」全局色彩令牌与程序化精装书封配色集
 */
object JoyReadPalette {
    // 品牌主色：松石青黛 & 琥珀暖金
    val PineDeep = Color(0xFF073B3A)
    val PinePrimary = Color(0xFF0F766E)
    val JadeBright = Color(0xFF14B8A6)
    val JadeMintLight = Color(0xFFCCFBF1)

    val AmberGold = Color(0xFFD97706)
    val AmberSoft = Color(0xFFFEF3C7)
    val AmberInk = Color(0xFF78350F)

    // 纸感浅色界面
    val PaperIvory = Color(0xFFFAF8F3)
    val PaperCard = Color(0xFFFFFFFF)
    val PaperWarmVariant = Color(0xFFF3EFE6)
    val PaperOutline = Color(0xFFE4DFD4)
    val PageBlockCream = Color(0xFFF8F3E6)
    val PageBlockEdge = Color(0xFFD9CFBC)

    // 夜读深色界面
    val NightInkBg = Color(0xFF0A121C)
    val NightInkCard = Color(0xFF131F2E)
    val NightInkVariant = Color(0xFF1C2C40)
    val NightOutline = Color(0xFF2B3E56)

    // 语义状态色
    val RoseAlert = Color(0xFFE11D48)
    val RoseSoft = Color(0xFFFFE4E6)
    val RoseDarkSoft = Color(0xFF3F1322)
    val SkyInfo = Color(0xFF0284C7)
    val SkySoft = Color(0xFFE0F2FE)
    val SkyDarkSoft = Color(0xFF0E2A42)
    val EmeraldOk = Color(0xFF059669)
    val EmeraldSoft = Color(0xFFD1FAE5)
    val EmeraldDarkSoft = Color(0xFF0B3227)
    val AmberDarkSoft = Color(0xFF3A240B)
    val VioletGraph = Color(0xFF8B5CF6)

    data class BookCoverStyle(
        val topColor: Color,
        val bottomColor: Color,
        val accentColor: Color
    )

    private val coverStyles = listOf(
        BookCoverStyle(Color(0xFF0D5C56), Color(0xFF073538), Color(0xFFFBBF24)), // 松石金线
        BookCoverStyle(Color(0xFF1E3A5F), Color(0xFF0F233D), Color(0xFF93C5FD)), // 靛青星辉
        BookCoverStyle(Color(0xFF7C3E29), Color(0xFF4C2215), Color(0xFFFDE68A)), // 赭石古典
        BookCoverStyle(Color(0xFF4A3560), Color(0xFF2B1D3A), Color(0xFFE9D5FF)), // 暮紫哲思
        BookCoverStyle(Color(0xFF2B4C3F), Color(0xFF182E25), Color(0xFFA7F3D0)), // 竹青人文
        BookCoverStyle(Color(0xFF334155), Color(0xFF1E293B), Color(0xFF38BDF8))  // 岩灰极客
    )

    fun coverFor(bookId: Long): BookCoverStyle {
        val idx = (abs(bookId) % coverStyles.size).toInt()
        return coverStyles[idx]
    }
}

private val LightColorScheme = lightColorScheme(
    primary = JoyReadPalette.PinePrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = JoyReadPalette.AmberGold,
    onSecondary = Color.White,
    secondaryContainer = JoyReadPalette.AmberSoft,
    onSecondaryContainer = JoyReadPalette.AmberInk,
    tertiary = Color(0xFF2563EB),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDBEAFE),
    onTertiaryContainer = Color(0xFF1E3A8A),
    background = JoyReadPalette.PaperIvory,
    onBackground = Color(0xFF1C242B),
    surface = JoyReadPalette.PaperCard,
    onSurface = Color(0xFF1C242B),
    surfaceVariant = JoyReadPalette.PaperWarmVariant,
    onSurfaceVariant = Color(0xFF565E66),
    outline = JoyReadPalette.PaperOutline,
    outlineVariant = Color(0xFFECE8DF),
    error = JoyReadPalette.RoseAlert,
    onError = Color.White,
    errorContainer = JoyReadPalette.RoseSoft,
    onErrorContainer = Color(0xFF881337)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF115E59),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFFBBF24),
    onSecondary = Color(0xFF451A03),
    secondaryContainer = Color(0xFF78350F),
    onSecondaryContainer = Color(0xFFFEF3C7),
    tertiary = Color(0xFF60A5FA),
    onTertiary = Color(0xFF0F2557),
    tertiaryContainer = Color(0xFF1E3A8A),
    onTertiaryContainer = Color(0xFFDBEAFE),
    background = JoyReadPalette.NightInkBg,
    onBackground = Color(0xFFE6EDF5),
    surface = JoyReadPalette.NightInkCard,
    onSurface = Color(0xFFE6EDF5),
    surfaceVariant = JoyReadPalette.NightInkVariant,
    onSurfaceVariant = Color(0xFFA0AEC0),
    outline = JoyReadPalette.NightOutline,
    outlineVariant = Color(0xFF223042),
    error = Color(0xFFFB7185),
    onError = Color(0xFF4C0519),
    errorContainer = Color(0xFF881337),
    onErrorContainer = Color(0xFFFFE4E6)
)

private val JoyReadTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.2.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.2.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp,
        // 正文段落两端对齐，右边缘不再参差；末行仍左对齐。显式指定 textAlign 的文字不受影响
        textAlign = TextAlign.Justify,
        lineBreak = LineBreak.Paragraph
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        // 正文段落两端对齐，右边缘不再参差；末行仍左对齐。显式指定 textAlign 的文字不受影响
        textAlign = TextAlign.Justify,
        lineBreak = LineBreak.Paragraph
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        // 正文段落两端对齐，右边缘不再参差；末行仍左对齐。显式指定 textAlign 的文字不受影响
        textAlign = TextAlign.Justify,
        lineBreak = LineBreak.Paragraph
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.3.sp
    )
)

/**
 * 输入框文字样式：沿用当前正文字号与行高，但固定左对齐。
 * 全局正文是两端对齐，用在正在编辑的文字上会让字距随输入不断变化、光标跳动，读写都别扭。
 */
@Composable
@ReadOnlyComposable
fun joyReadInputTextStyle(): TextStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Start)

private val JoyReadShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun JoyReadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findThemeActivity()?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = JoyReadTypography,
        shapes = JoyReadShapes,
        content = content
    )
}

private fun Context.findThemeActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
