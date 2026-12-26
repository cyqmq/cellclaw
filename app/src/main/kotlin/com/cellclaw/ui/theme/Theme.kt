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

/**
 * 单主色设计规范（v0.5.3）
 * - 1 个强调色：每个主题只选一个 [ClawAccent]，primary / primaryContainer / tertiary 全部来自同一色相。
 * - 1 套中性辅色：secondary 固定为跨主题不变的中性灰，不随主题互换色相。
 * - 语义色独立：错误 / 高风险使用 ColorScheme.error，连接 / 待验证状态使用 [StatusColors]，
 *   不借用 secondary / tertiary，因此换肤时不会跟着反转。
 * - 对比度规则：深色模式 onPrimary 为同色相深色（与主色 ≥ 7:1、不使用近黑脏色），
 *   浅色模式 onPrimary 固定白色（与主色 ≥ 4.5:1）；深色 primaryContainer 统一亮度，
 *   保证四套主题的选中胶囊层级一致。
 */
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
    darkPrimary = Color(0xFFA9DCE8), darkOnPrimary = Color(0xFF17444E),
    darkPrimaryContainer = Color(0xFF23454D), darkOnPrimaryContainer = Color(0xFFCDECF3),
    lightPrimary = Color(0xFF2E7889), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFC8E6EE), lightOnPrimaryContainer = Color(0xFF184B57)
)

private val BlushTones = AccentTones(
    darkPrimary = Color(0xFFF2A9C0), darkOnPrimary = Color(0xFF54192C),
    darkPrimaryContainer = Color(0xFF672E40), darkOnPrimaryContainer = Color(0xFFF3CDD9),
    lightPrimary = Color(0xFFB9476C), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFF1D0DA), lightOnPrimaryContainer = Color(0xFF78233E)
)

private val SageTones = AccentTones(
    darkPrimary = Color(0xFFB4D8AE), darkOnPrimary = Color(0xFF1A4313),
    darkPrimaryContainer = Color(0xFF264820), darkOnPrimaryContainer = Color(0xFFD3F3CD),
    lightPrimary = Color(0xFF3B7D30), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFC9EBC3), lightOnPrimaryContainer = Color(0xFF1F5016)
)

private val IrisTones = AccentTones(
    darkPrimary = Color(0xFFBDB5F1), darkOnPrimary = Color(0xFF2B206E),
    darkPrimaryContainer = Color(0xFF40377A), darkOnPrimaryContainer = Color(0xFFD8D4F6),
    lightPrimary = Color(0xFF6F61C3), lightOnPrimary = Color(0xFFFFFFFF),
    lightPrimaryContainer = Color(0xFFD4D0F1), lightOnPrimaryContainer = Color(0xFF3B2C99)
)

/** 中性辅色：不参与换肤，只承担次级文字、未选中标签与中性容器。 */
private data class NeutralTones(
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color
)

private val NeutralDark = NeutralTones(
    secondary = Color(0xFFB7C2CA),
    onSecondary = Color(0xFF1A2228),
    secondaryContainer = Color(0xFF2A343D),
    onSecondaryContainer = Color(0xFFDDE5EA)
)

private val NeutralLight = NeutralTones(
    secondary = Color(0xFF55636D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDEE6EB),
    onSecondaryContainer = Color(0xFF1D272E)
)

private fun primaryTones(accent: ClawAccent): AccentTones = when (accent) {
    ClawAccent.Mist -> MistTones
    ClawAccent.Blush -> BlushTones
    ClawAccent.Sage -> SageTones
    ClawAccent.Iris -> IrisTones
}

/**
 * 额外的深色渐变：只用于 Hero / 引导等深色底板，不携带第二强调色。
 * Hero 卡片的柔光由当前 primary 叠加，因此换肤后底板仍是中性墨色、光晕跟随主色。
 */
object ClawAccents {
    val gradientHero = listOf(Color(0xFF1D2530), Color(0xFF11161C))
    val gradientDawn = listOf(Color(0xFF40232F), Color(0xFF19141A))
    val gradientLagoon = listOf(Color(0xFF1A3833), Color(0xFF111B1B))
    val gradientSunset = listOf(Color(0xFF3E2E1D), Color(0xFF1B1612))
}

internal fun clawDarkColors(accent: ClawAccent): androidx.compose.material3.ColorScheme {
    val p = primaryTones(accent)
    val n = NeutralDark
    return darkColorScheme(
        primary = p.darkPrimary,
        onPrimary = p.darkOnPrimary,
        primaryContainer = p.darkPrimaryContainer,
        onPrimaryContainer = p.darkOnPrimaryContainer,
        inversePrimary = p.lightPrimary,
        secondary = n.secondary,
        onSecondary = n.onSecondary,
        secondaryContainer = n.secondaryContainer,
        onSecondaryContainer = n.onSecondaryContainer,
        // 同一主色的别名：不再引入第三种色相
        tertiary = p.darkPrimary,
        onTertiary = p.darkOnPrimary,
        tertiaryContainer = p.darkPrimaryContainer,
        onTertiaryContainer = p.darkOnPrimaryContainer,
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

internal fun clawLightColors(accent: ClawAccent): androidx.compose.material3.ColorScheme {
    val p = primaryTones(accent)
    val n = NeutralLight
    return lightColorScheme(
        primary = p.lightPrimary,
        onPrimary = p.lightOnPrimary,
        primaryContainer = p.lightPrimaryContainer,
        onPrimaryContainer = p.lightOnPrimaryContainer,
        inversePrimary = p.darkPrimary,
        secondary = n.secondary,
        onSecondary = n.onSecondary,
        secondaryContainer = n.secondaryContainer,
        onSecondaryContainer = n.onSecondaryContainer,
        tertiary = p.lightPrimary,
        onTertiary = p.lightOnPrimary,
        tertiaryContainer = p.lightPrimaryContainer,
        onTertiaryContainer = p.lightOnPrimaryContainer,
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
