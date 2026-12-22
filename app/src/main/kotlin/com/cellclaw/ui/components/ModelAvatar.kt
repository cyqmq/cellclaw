package com.cellclaw.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cellclaw.model.ProviderPresets

/**
 * 模型头像：服务商品牌色的浅色底 + 描边 + 首字母，替代原来的纯色字母块。
 */
@Composable
fun ModelAvatar(
    providerType: String,
    fallbackText: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val color = providerColor(providerType)
    val shape = RoundedCornerShape(size * 0.28f)
    val displayName = ProviderPresets.byType(providerType)?.displayName ?: providerType
    val initial = (displayName.firstOrNull() ?: fallbackText.firstOrNull() ?: '?')
        .uppercaseChar().toString()
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0.08f))
                )
            )
            .border(1.dp, color.copy(alpha = 0.28f), shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            initial,
            style = if (size >= 48.dp) MaterialTheme.typography.titleMedium
            else MaterialTheme.typography.titleSmall,
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun providerColor(type: String): Color {
    val known = mapOf(
        "deepseek" to Color(0xFF4D6BFE),
        "kimi" to Color(0xFF7C5CFF),
        "glm" to Color(0xFF2F6BFF),
        "qwen" to Color(0xFF6E56CF),
        "doubao" to Color(0xFF2B7FFF),
        "minimax" to Color(0xFFE0457B),
        "stepfun" to Color(0xFF0E9F9F),
        "ernie" to Color(0xFF2D6CDF),
        "anthropic" to Color(0xFFD97757),
        "openai" to Color(0xFF10A37F),
        "gemini" to Color(0xFF4285F4),
        "openrouter" to Color(0xFF6366F1)
    )
    known[type]?.let { return it }
    val palette = listOf(
        Color(0xFF3949AB), Color(0xFF00897B), Color(0xFF8E24AA),
        Color(0xFFE53935), Color(0xFFF4511E), Color(0xFF6D4C41),
        Color(0xFF039BE5), Color(0xFF7CB342), Color(0xFF5E35B1),
        Color(0xFFFB8C00), Color(0xFF00ACC1), Color(0xFFD81B60)
    )
    return palette[(type.hashCode() and 0x7FFFFFFF) % palette.size]
}
