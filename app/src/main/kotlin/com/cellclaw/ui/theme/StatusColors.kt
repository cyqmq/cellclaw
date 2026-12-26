package com.cellclaw.ui.theme

import androidx.compose.ui.graphics.Color
import com.cellclaw.model.ModelStatus

/** 全局统一的模型连接状态色：粉绿=已连接，暖沙=待验证，粉红=配置问题/失败。 */
val StatusConnected = Color(0xFF7BCB9E)
val StatusPending = Color(0xFFE6B566)
val StatusError = Color(0xFFF08C8C)

/** 按统一语义取状态色。 */
fun modelStatusColor(status: ModelStatus?): Color = when {
    status == null -> StatusPending
    status.needsConfig -> StatusError
    !status.tested -> StatusPending
    else -> StatusConnected
}

/** 按统一语义取状态文案。 */
fun modelStatusLabel(status: ModelStatus?): String = status?.stateLabel ?: "未配置"
