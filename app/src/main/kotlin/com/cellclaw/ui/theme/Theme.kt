package com.cellclaw.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 品牌色：低饱和靛蓝（工具灰黑为主，紫色只用于主按钮/选中态/关键状态）。
 * 关闭 Material You 动态取色，避免壁纸色导致按钮、开关、背景各说各话。
 */
private val BrandIndigo = Color(0xFF5A63C0)
private val BrandIndigoLight = Color(0xFF4E57B0)
private val IndigoContainerDark = Color(0xFF26294A)
private val IndigoContainerLight = Color(0xFFE2E5F5)

private val DarkColorScheme = darkColorScheme(
    primary = BrandIndigo,
    onPrimary = Color.White,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = Color(0xFFE3E6F6),
    secondary = Color(0xFF9AA2CF),
    onSecondary = Color(0xFF1E2140),
    secondaryContainer = Color(0xFF2C2F52),
    onSecondaryContainer = Color(0xFFE3E6F6),
    tertiary = Color(0xFF5A9BC0),
    onTertiary = Color(0xFF0A2A3A),
    tertiaryContainer = Color(0xFF16425A),
    onTertiaryContainer = Color(0xFFD7ECF7),
    background = Color(0xFF0C0E13),
    onBackground = Color(0xFFE6E8EF),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE6E8EF),
    surfaceVariant = Color(0xFF1E2129),
    onSurfaceVariant = Color(0xFF9EA4B4),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF12141B),
    surfaceContainer = Color(0xFF161920),
    surfaceContainerHigh = Color(0xFF1C1F27),
    surfaceContainerHighest = Color(0xFF22252F),
    outline = Color(0xFF39404F),
    outlineVariant = Color(0xFF252933),
    error = Color(0xFFF2716F),
    onError = Color(0xFF43110E),
    errorContainer = Color(0xFF6F1D1D),
    onErrorContainer = Color(0xFFFBDDDD)
)

private val LightColorScheme = lightColorScheme(
    primary = BrandIndigoLight,
    onPrimary = Color.White,
    primaryContainer = IndigoContainerLight,
    onPrimaryContainer = Color(0xFF23264A),
    secondary = Color(0xFF5A63B0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E6F6),
    onSecondaryContainer = Color(0xFF2A2D52),
    tertiary = Color(0xFF3E7FA6),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD7ECF7),
    onTertiaryContainer = Color(0xFF0A2A3A),
    background = Color(0xFFF4F5F9),
    onBackground = Color(0xFF14161C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14161C),
    surfaceVariant = Color(0xFFEDEFF5),
    onSurfaceVariant = Color(0xFF565C6C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F2F7),
    surfaceContainerHighest = Color(0xFFE8EAF1),
    outline = Color(0xFFC3C8D4),
    outlineVariant = Color(0xFFE0E3EB),
    error = Color(0xFFD64545),
    onError = Color.White,
    errorContainer = Color(0xFFFBDDDD),
    onErrorContainer = Color(0xFF6F1D1D)
)

private val CellClawShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CellClawTheme(
    themeMode: String = "system",
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = CellClawShapes,
        content = content
    )
}
