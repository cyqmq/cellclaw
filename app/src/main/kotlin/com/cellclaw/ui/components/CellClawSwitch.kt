package com.cellclaw.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * CellClaw Shade 开关：宽胶囊轨道 + 平滑滑动的圆形滑块。
 * 开启时轨道为当前主题主色、滑块为同色相 onPrimary（深色模式深色、浅色模式白色）；
 * 关闭时轨道为墨灰中性容器、滑块为中性灰。禁用时整体降低透明度，保留开关状态语义。
 */
@Composable
fun CellClawSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
            checked -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        label = "clawSwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
            checked -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.outline
        },
        label = "clawSwitchThumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 700f),
        label = "clawSwitchThumbOffset"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            checked -> Color.Transparent
            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        },
        label = "clawSwitchBorder"
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(width = 56.dp, height = 34.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, borderColor, CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && onCheckedChange != null,
                onClick = { onCheckedChange?.invoke(!checked) }
            )
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}
