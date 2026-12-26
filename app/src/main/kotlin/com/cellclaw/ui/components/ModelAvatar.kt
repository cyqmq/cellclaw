package com.cellclaw.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cellclaw.model.ProviderPresets

/**
 * 模型头像：服务商品牌色渐变 Squircle + 白色首字，像一枚精致的 App 图标。
 */
@Composable
fun ModelAvatar(
    providerType: String,
    fallbackText: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val color = providerColor(providerType)
    val shape = RoundedCornerShape(size * 0.32f)
    val displayName = ProviderPresets.byType(providerType)?.shortName
        ?: ProviderPresets.byType(providerType)?.displayName
        ?: providerType
    val initial = (displayName.firstOrNull() ?: fallbackText.firstOrNull() ?: '?')
        .uppercaseChar().toString()
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        lerp(color, Color.White, 0.18f),
                        color,
                        lerp(color, Color.Black, 0.16f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = if (size >= 48.dp) MaterialTheme.typography.titleLarge
            else MaterialTheme.typography.titleSmall,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

private fun providerColor(type: String): Color {
    val known = mapOf(
        "deepseek" to Color(0xFF4D6BFE),
        "kimi" to Color(0xFF6C4DFF),
        "glm" to Color(0xFF2563EB),
        "qwen" to Color(0xFF6E56CF),
        "doubao" to Color(0xFF2B7FFF),
        "minimax" to Color(0xFFE0457B),
        "stepfun" to Color(0xFF0E9F9F),
        "ernie" to Color(0xFF2D6CDF),
        "anthropic" to Color(0xFFD97757),
        "openai" to Color(0xFF10A37F),
        "gemini" to Color(0xFF4285F4),
        "openrouter" to Color(0xFF6366F1),
        "siliconflow" to Color(0xFF5B4DF5)
    )
    known[type]?.let { return it }
    val palette = listOf(
        Color(0xFF5B3DF5), Color(0xFF0E8C7C), Color(0xFF8E24AA),
        Color(0xFFE5484D), Color(0xFFF4511E), Color(0xFF6D4C41),
        Color(0xFF039BE5), Color(0xFF4C9A12), Color(0xFF7C3AED),
        Color(0xFFE08A00), Color(0xFF00ACC1), Color(0xFFD62F73)
    )
    return palette[(type.hashCode() and 0x7FFFFFFF) % palette.size]
}
