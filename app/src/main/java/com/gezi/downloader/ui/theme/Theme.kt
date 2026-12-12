package com.gezi.downloader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计令牌，逐项对齐原版 WPF 的 Colors.Light.xaml / Colors.Dark.xaml。
 * 键名沿用原版的语义命名，方便两边对照维护。
 */
@Immutable
data class GeZiColors(
    // 背景 / 表面
    val appBg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val surfaceSunken: Color,
    val dialogBg: Color,
    // 实心主按钮（主题安全的一对）
    val solidBtnBg: Color,
    val solidBtnFg: Color,
    // 主色
    val primary: Color,
    val primaryLight: Color,
    val primarySoft: Color,
    // 语义色
    val success: Color,
    val warning: Color,
    val warningLight: Color,
    val danger: Color,
    val dangerLight: Color,
    // 文字
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textOnPrimary: Color,
    // 描边
    val border: Color,
    val borderStrong: Color,
    // 遮罩
    val overlay: Color,
    // 头像散列底色
    val avatarTints: List<Color>,
    // 容量色阶
    val capacityLow: Color,
    val capacityMid: Color,
    val capacityHigh: Color,
    val isDark: Boolean
)

val LightGeZiColors = GeZiColors(
    appBg = Color(0xFFEBEEF5),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF9FAFC),
    surfaceSunken = Color(0xFFF1F3F8),
    dialogBg = Color(0xFFF6F8FC),
    solidBtnBg = Color(0xFF1F2430),
    solidBtnFg = Color(0xFFFFFFFF),
    primary = Color(0xFF4F6BED),
    primaryLight = Color(0xFFEEF1FE),
    primarySoft = Color(0xFFDDE3FB),
    success = Color(0xFF10B981),
    warning = Color(0xFFF59E0B),
    warningLight = Color(0xFFFEF3E0),
    danger = Color(0xFFEF4444),
    dangerLight = Color(0xFFFDECEC),
    textPrimary = Color(0xFF1F2430),
    textSecondary = Color(0xFF6B7280),
    textTertiary = Color(0xFF7B8496),
    textOnPrimary = Color(0xFFFFFFFF),
    border = Color(0xFFDDE1EA),
    borderStrong = Color(0xFFC8CEDC),
    overlay = Color(0x5C0F141E),
    avatarTints = listOf(
        Color(0xFF4F6BED), Color(0xFF7C5CE0), Color(0xFF0EA5A5),
        Color(0xFFE8845C), Color(0xFFD9527E)
    ),
    capacityLow = Color(0xFF10B981),
    capacityMid = Color(0xFFF59E0B),
    capacityHigh = Color(0xFFEF4444),
    isDark = false
)

val DarkGeZiColors = GeZiColors(
    appBg = Color(0xFF1A1D23),
    surface = Color(0xFF22262E),
    surfaceAlt = Color(0xFF282D36),
    surfaceSunken = Color(0xFF15181D),
    dialogBg = Color(0xFF1F232B),
    solidBtnBg = Color(0xFFE8EAF0),
    solidBtnFg = Color(0xFF1A1D23),
    primary = Color(0xFF5B74F0),
    primaryLight = Color(0xFF232A47),
    primarySoft = Color(0xFF2C3556),
    success = Color(0xFF10B981),
    warning = Color(0xFFF59E0B),
    warningLight = Color(0xFF33280F),
    danger = Color(0xFFEF4444),
    dangerLight = Color(0xFF3A1D1F),
    textPrimary = Color(0xFFE8EAF0),
    textSecondary = Color(0xFFA8B0C0),
    textTertiary = Color(0xFF8A93A6),
    textOnPrimary = Color(0xFFFFFFFF),
    border = Color(0xFF333844),
    borderStrong = Color(0xFF454C5C),
    overlay = Color(0xA6000000),
    avatarTints = listOf(
        Color(0xFF5B74F0), Color(0xFF8B6FE8), Color(0xFF14B8B8),
        Color(0xFFEE9070), Color(0xFFE0698F)
    ),
    capacityLow = Color(0xFF10B981),
    capacityMid = Color(0xFFF59E0B),
    capacityHigh = Color(0xFFEF4444),
    isDark = true
)

val LocalGeZiColors = staticCompositionLocalOf { LightGeZiColors }

/** 全局尺寸规范（原版：8px 栅格，卡片 12 / 按钮 8 / 输入框 10 / 徽章 6 / 导航项 8）。 */
object GeZiDimen {
    val pagePadding = 24.dp
    val pagePaddingCompact = 16.dp
    val gap4 = 4.dp
    val gap8 = 8.dp
    val gap12 = 12.dp
    val gap16 = 16.dp
    val gap24 = 24.dp
    val gap32 = 32.dp
    val cardRadius = 12.dp
    val buttonRadius = 8.dp
    val inputRadius = 10.dp
    val badgeRadius = 6.dp
    val navRadius = 8.dp
    val sidebarWidth = 220.dp
    val controlHeight = 40.dp
    val rowMinHeight = 44.dp
}

/** 原版 AppFontFamily = Microsoft YaHei UI；安卓用系统默认无衬线。 */
val AppFontFamily: FontFamily = FontFamily.Default
val MonoFontFamily: FontFamily = FontFamily.Monospace

val GeZiTypography = Typography(
    // PageTitleText：20 / SemiBold
    titleLarge = TextStyle(
        fontFamily = AppFontFamily, fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold, lineHeight = 28.sp
    ),
    // CardTitleText：14 / SemiBold
    titleSmall = TextStyle(
        fontFamily = AppFontFamily, fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold, lineHeight = 20.sp
    ),
    // BodyText：13 / Regular
    bodyMedium = TextStyle(
        fontFamily = AppFontFamily, fontSize = 13.sp,
        fontWeight = FontWeight.Normal, lineHeight = 19.sp
    ),
    // SecondaryText：12 / 次要
    bodySmall = TextStyle(
        fontFamily = AppFontFamily, fontSize = 12.sp,
        fontWeight = FontWeight.Normal, lineHeight = 17.sp
    ),
    // TertiaryText：12 / 弱化
    labelSmall = TextStyle(
        fontFamily = AppFontFamily, fontSize = 12.sp,
        fontWeight = FontWeight.Normal, lineHeight = 17.sp
    ),
    labelMedium = TextStyle(
        fontFamily = AppFontFamily, fontSize = 13.sp,
        fontWeight = FontWeight.Medium
    )
)

private fun colorSchemeOf(c: GeZiColors) = if (c.isDark) {
    darkColorScheme(
        primary = c.primary, onPrimary = c.textOnPrimary,
        primaryContainer = c.primaryLight, onPrimaryContainer = c.textPrimary,
        secondary = c.textSecondary, onSecondary = c.surface,
        background = c.appBg, onBackground = c.textPrimary,
        surface = c.surface, onSurface = c.textPrimary,
        surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.textSecondary,
        outline = c.border, outlineVariant = c.borderStrong,
        error = c.danger, onError = Color.White,
        scrim = c.overlay
    )
} else {
    lightColorScheme(
        primary = c.primary, onPrimary = c.textOnPrimary,
        primaryContainer = c.primaryLight, onPrimaryContainer = c.textPrimary,
        secondary = c.textSecondary, onSecondary = c.surface,
        background = c.appBg, onBackground = c.textPrimary,
        surface = c.surface, onSurface = c.textPrimary,
        surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.textSecondary,
        outline = c.border, outlineVariant = c.borderStrong,
        error = c.danger, onError = Color.White,
        scrim = c.overlay
    )
}

@Composable
fun GeZiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkGeZiColors else LightGeZiColors
    CompositionLocalProvider(LocalGeZiColors provides colors) {
        MaterialTheme(
            colorScheme = colorSchemeOf(colors),
            typography = GeZiTypography,
            content = content
        )
    }
}

/** 便捷访问当前颜色令牌。 */
val geziColors: GeZiColors
    @Composable get() = LocalGeZiColors.current
