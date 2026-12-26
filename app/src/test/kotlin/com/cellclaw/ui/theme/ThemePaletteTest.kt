package com.cellclaw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 主题色板约束：单主色 + 中性辅色；语义角色不借用会随主题交换的辅色。
 * 同时锁定主色 / onPrimary / 容器之间的对比度下限，防止低饱和粉彩主题发飘。
 */
class ThemePaletteTest {

    private fun channel(v: Float): Float =
        if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun luminance(c: Color): Float =
        0.2126f * channel(c.red) + 0.7152f * channel(c.green) + 0.0722f * channel(c.blue)

    private fun contrast(a: Color, b: Color): Float {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    private fun dark(accent: ClawAccent): ColorScheme = clawDarkColors(accent)
    private fun light(accent: ClawAccent): ColorScheme = clawLightColors(accent)

    @Test
    fun `secondary is one neutral palette shared by every accent`() {
        for (scheme in listOf(dark(ClawAccent.Mist), dark(ClawAccent.Blush), dark(ClawAccent.Sage), dark(ClawAccent.Iris))) {
            assertEquals(dark(ClawAccent.Mist).secondary, scheme.secondary)
            assertEquals(dark(ClawAccent.Mist).secondaryContainer, scheme.secondaryContainer)
            val spread = maxOf(scheme.secondary.red, scheme.secondary.green, scheme.secondary.blue) -
                minOf(scheme.secondary.red, scheme.secondary.green, scheme.secondary.blue)
            assertTrue("深色辅色应为中性灰，通道差过大：$spread", spread < 0.15f)
        }
        for (scheme in ClawAccent.entries.map { light(it) }) {
            assertEquals(light(ClawAccent.Mist).secondary, scheme.secondary)
            val spread = maxOf(scheme.secondary.red, scheme.secondary.green, scheme.secondary.blue) -
                minOf(scheme.secondary.red, scheme.secondary.green, scheme.secondary.blue)
            assertTrue("浅色辅色应为中性灰，通道差过大：$spread", spread < 0.15f)
        }
    }

    @Test
    fun `tertiary reuses primary instead of introducing a second hue`() {
        for (accent in ClawAccent.entries) {
            val d = dark(accent)
            assertEquals(d.primary, d.tertiary)
            assertEquals(d.primaryContainer, d.tertiaryContainer)
            assertEquals(d.onPrimary, d.onTertiary)
            assertEquals(d.onPrimaryContainer, d.onTertiaryContainer)

            val l = light(accent)
            assertEquals(l.primary, l.tertiary)
            assertEquals(l.primaryContainer, l.tertiaryContainer)
            assertEquals(l.onPrimary, l.onTertiary)
            assertEquals(l.onPrimaryContainer, l.onTertiaryContainer)
        }
    }

    @Test
    fun `every accent has its own primary in both modes`() {
        val darkPrimaries = ClawAccent.entries.map { dark(it).primary }
        val lightPrimaries = ClawAccent.entries.map { light(it).primary }
        assertEquals(darkPrimaries.size, darkPrimaries.toSet().size)
        assertEquals(lightPrimaries.size, lightPrimaries.toSet().size)
        for (accent in ClawAccent.entries) {
            assertNotEquals(dark(accent).primary, dark(accent).secondary)
            assertNotEquals(light(accent).primary, light(accent).secondary)
        }
    }

    @Test
    fun `dark mode primary pairs meet contrast spec`() {
        val navSurface = dark(ClawAccent.Mist).surfaceContainerHigh
        for (accent in ClawAccent.entries) {
            val s = dark(accent)
            assertTrue("${accent.label} dark onPrimary 对比度不足", contrast(s.primary, s.onPrimary) >= 7f)
            assertTrue("${accent.label} dark primary/container 对比度不足", contrast(s.primary, s.primaryContainer) >= 4.5f)
            assertTrue("${accent.label} dark onPrimaryContainer 对比度不足", contrast(s.onPrimaryContainer, s.primaryContainer) >= 7f)
            assertTrue(
                "${accent.label} dark primaryContainer 在底部导航上不可辨",
                contrast(s.primaryContainer, s.surfaceContainerHigh) >= 1.4f
            )
            assertTrue(
                "${accent.label} dark primaryContainer 亮度未统一",
                contrast(s.primaryContainer, navSurface) in 1.4f..1.6f
            )
        }
    }

    @Test
    fun `light mode primary pairs meet contrast spec`() {
        for (accent in ClawAccent.entries) {
            val s = light(accent)
            assertTrue("${accent.label} light onPrimary 对比度不足", contrast(s.primary, s.onPrimary) >= 4.5f)
            assertTrue("${accent.label} light primary 在背景上对比度不足", contrast(s.primary, s.background) >= 4.5f)
            assertTrue("${accent.label} light onPrimaryContainer 对比度不足", contrast(s.onPrimaryContainer, s.primaryContainer) >= 7f)
            assertTrue("${accent.label} light primaryContainer 与背景缺少层次", contrast(s.primaryContainer, s.background) >= 1.15f)
        }
    }
}
