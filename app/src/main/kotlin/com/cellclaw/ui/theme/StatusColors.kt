package com.cellclaw.ui.theme

import androidx.compose.ui.graphics.Color
import com.cellclaw.model.ModelStatus

/** 全局统一的模型连接状态色：绿=已连接，黄=待验证，红=配置问题/失败。 */
val StatusConnected = Color(0xFF22C55E)
val StatusPending = Color(0xFFF59E0B)
val StatusError = Color(0xFFEF4444)

/** 按统一语义取状态色。 */
fun modelStatusColor(status: ModelStatus?): Color = when {
    status == null -> StatusPending
    status.needsConfig -> StatusError
    !status.tested -> StatusPending
    else -> StatusConnected
}

/** 按统一语义取状态文案。 */
fun modelStatusLabel(status: ModelStatus?): String = status?.stateLabel ?: "未配置"
