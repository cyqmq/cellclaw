package com.cellclaw.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * CellClaw · Shade 设计系统
 *
 * 深色优先的静谧墨黑界面：近黑背景、墨灰卡片、雾面粉彩点缀（雾青 / 樱粉 / 薄荷 / 鸢尾），
 * 大圆角卡片、胶囊按钮与开关、克制的描边与留白——像一栏安静、顺手的通知中心。
 */
object ClawPalette {
    val Mist = Color(0xFFA9DCE8)
    val Blush = Color(0xFFF2A9C0)
    val Sage = Color(0xFFB4D8AE)
    val Iris = Color(0xFFBDB5F1)
    val Sand = Color(0xFFE8C58F)

    val Ink = Color(0xFF0A0C0F)
    val CardDark = Color(0xFF14191F)
    val CardDarkHigh = Color(0xFF1E252D)
    val Paper = Color(0xFFF3F6F8)

    val MistDeep = Color(0xFF2B6E80)
    val BlushDeep = Color(0xFFA8446A)
    val SageDeep = Color(0xFF47774A)
    val IrisDeep = Color(0xFF5C51A8)
}

/** 4 套内置主题色：在「设置 → 外观与主题」中用圆形色板切换。 */
enum class ClawAccent(val id: String, val label: String, val swatch: Color) {
    Mist("mist", "雾青", Color(0xFFA9DCE8)),
    Blush("blush", "樱粉", Color(0xFFF2A9C0)),
    Sage("sage", "薄荷", Color(0xFFB4D8AE)),
    Iris("iris", "鸢尾", Color(0xFFBDB5F1));

    companion object {
        fun fromId(id: String?): ClawAccent = entries.firstOrNull { it.id == id } ?: Mist
    }
}

private data class AccentTones(
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color
)

private val MistTones = AccentTones(
    darkPrimary = Color(0xFFA9DCE8), darkOnPrimary = Color(0xFF0A2A33),
    darkPrimaryContainer = Color(0xFF1C3D47), darkOnPrimaryContainer = Color(0xFFCDEDF4),
    lightPrimary = Color(0xFF2B6E80), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFC6E7EF), lightOnPrimaryContainer = Color(0xFF0A2B34)
)

private val BlushTones = AccentTones(
    darkPrimary = Color(0xFFF2A9C0), darkOnPrimary = Color(0xFF3C1222),
    darkPrimaryContainer = Color(0xFF43232F), darkOnPrimaryContainer = Color(0xFFFBD3E0),
    lightPrimary = Color(0xFFA8446A), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFFAD3DF), lightOnPrimaryContainer = Color(0xFF3E0E22)
)

private val SageTones = AccentTones(
    darkPrimary = Color(0xFFB4D8AE), darkOnPrimary = Color(0xFF14280F),
    darkPrimaryContainer = Color(0xFF243A26), darkOnPrimaryContainer = Color(0xFFD6EBCF),
    lightPrimary = Color(0xFF47774A), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFD2EACB), lightOnPrimaryContainer = Color(0xFF10260F)
)

private val IrisTones = AccentTones(
    darkPrimary = Color(0xFFBDB5F1), darkOnPrimary = Color(0xFF1E1A44),
    darkPrimaryContainer = Color(0xFF2C2A48), darkOnPrimaryContainer = Color(0xFFE4E0FB),
    lightPrimary = Color(0xFF5C51A8), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFE3DFFB), lightOnPrimaryContainer = Color(0xFF1E1A44)
)

private val SandTones = AccentTones(
    darkPrimary = Color(0xFFE8C58F), darkOnPrimary = Color(0xFF3A2A10),
    darkPrimaryContainer = Color(0xFF3A2E1C), darkOnPrimaryContainer = Color(0xFFF6E2C2),
    lightPrimary = Color(0xFF8A5A16), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFF7E0BE), lightOnPrimaryContainer = Color(0xFF2E1F06)
)

private fun primaryTones(accent: ClawAccent): AccentTones = when (accent) {
    ClawAccent.Mist -> MistTones
    ClawAccent.Blush -> BlushTones
    ClawAccent.Sage -> SageTones
    ClawAccent.Iris -> IrisTones
}

/** 额外的品牌暗色渐变：用于 Hero 卡片的底色，保持白字可读。 */
object ClawAccents {
    val gradientHero = listOf(Color(0xFF1B3C46), Color(0xFF121A20))
    val gradientDawn = listOf(Color(0xFF40232F), Color(0xFF19141A))
    val gradientLagoon = listOf(Color(0xFF1A3833), Color(0xFF111B1B))
    val gradientSunset = listOf(Color(0xFF3E2E1D), Color(0xFF1B1612))
}

private fun clawDarkColors(accent: ClawAccent): androidx.compose.material3.ColorScheme {
    val p = primaryTones(accent)
    val s = if (accent == ClawAccent.Blush) MistTones else BlushTones
    val t = SandTones
    return darkColorScheme(
        primary = p.darkPrimary,
        onPrimary = p.darkOnPrimary,
        primaryContainer = p.darkPrimaryContainer,
        onPrimaryContainer = p.darkOnPrimaryContainer,
        inversePrimary = p.lightPrimary,
        secondary = s.darkPrimary,
        onSecondary = s.darkOnPrimary,
        secondaryContainer = s.darkPrimaryContainer,
        onSecondaryContainer = s.darkOnPrimaryContainer,
        tertiary = t.darkPrimary,
        onTertiary = t.darkOnPrimary,
        tertiaryContainer = t.darkPrimaryContainer,
        onTertiaryContainer = t.darkOnPrimaryContainer,
        error = Color(0xFFF3A9A9),
        onError = Color(0xFF4C0F12),
        errorContainer = Color(0xFF4B2024),
        onErrorContainer = Color(0xFFFFDAD9),
        background = Color(0xFF0A0C0F),
        onBackground = Color(0xFFE8EDF0),
        surface = Color(0xFF0E1115),
        onSurface = Color(0xFFE8EDF0),
        surfaceVariant = Color(0xFF1A2027),
        onSurfaceVariant = Color(0xFF98A5AE),
        surfaceTint = p.darkPrimary,
        inverseSurface = Color(0xFFE2E8EB),
        inverseOnSurface = Color(0xFF1B2228),
        outline = Color(0xFF5C6A74),
        outlineVariant = Color(0xFF28323A),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF262E36),
        surfaceDim = Color(0xFF0A0C0F),
        surfaceContainerLowest = Color(0xFF090B0E),
        surfaceContainerLow = Color(0xFF14191F),
        surfaceContainer = Color(0xFF181E25),
        surfaceContainerHigh = Color(0xFF1E252D),
        surfaceContainerHighest = Color(0xFF252D36)
    )
}

private fun clawLightColors(accent: ClawAccent): androidx.compose.material3.ColorScheme {
    val p = primaryTones(accent)
    val s = if (accent == ClawAccent.Blush) MistTones else BlushTones
    val t = SandTones
    return lightColorScheme(
        primary = p.lightPrimary,
        onPrimary = p.lightOnPrimary,
        primaryContainer = p.lightPrimaryContainer,
        onPrimaryContainer = p.lightOnPrimaryContainer,
        inversePrimary = p.darkPrimary,
        secondary = s.lightPrimary,
        onSecondary = s.lightOnPrimary,
        secondaryContainer = s.lightPrimaryContainer,
        onSecondaryContainer = s.lightOnPrimaryContainer,
        tertiary = t.lightPrimary,
        onTertiary = t.lightOnPrimary,
        tertiaryContainer = t.lightPrimaryContainer,
        onTertiaryContainer = t.lightOnPrimaryContainer,
        error = Color(0xFFB3262E),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD9),
        onErrorContainer = Color(0xFF410006),
        background = Color(0xFFF3F6F8),
        onBackground = Color(0xFF131A1F),
        surface = Color(0xFFF8FAFC),
        onSurface = Color(0xFF131A1F),
        surfaceVariant = Color(0xFFE0E7EC),
        onSurfaceVariant = Color(0xFF4E5C66),
        surfaceTint = p.lightPrimary,
        inverseSurface = Color(0xFF2A3239),
        inverseOnSurface = Color(0xFFF0F4F6),
        outline = Color(0xFF76858F),
        outlineVariant = Color(0xFFC6D0D7),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFD8DFE4),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFEDF2F5),
        surfaceContainerHigh = Color(0xFFE7EDF1),
        surfaceContainerHighest = Color(0xFFE0E7EC)
    )
}

/** Shade 字体层级：大标题醒目、卡片标题干净、辅助文字克制。 */
private val ClawFont = FontFamily.SansSerif

private val ClawTypography = Typography(
    displayLarge = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Bold, fontSize = 46.sp, lineHeight = 52.sp, letterSpacing = (-1.2).sp),
    displayMedium = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.8).sp),
    displaySmall = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = 0.sp),
    titleSmall = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.05.sp),
    bodyLarge = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.1.sp),
    bodyMedium = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.15.sp),
    bodySmall = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = ClawFont, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp)
)

/** 大圆角：Shade 的标志。 */
private val ClawShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun CellClawTheme(
    themeMode: String = "system",
    dynamicColor: Boolean = false,
    accentId: String = ClawAccent.Mist.id,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val accent = ClawAccent.fromId(accentId)
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> clawDarkColors(accent)
        else -> clawLightColors(accent)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ClawShapes,
        typography = ClawTypography,
        content = content
    )
}
