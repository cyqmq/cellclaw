package com.cellclaw.ui.theme

import androidx.compose.ui.graphics.Color
import com.cellclaw.model.ModelStatus

/**
 * 全局统一的语义状态色，独立于主题主色，不随换肤反转：
 * 绿=已连接 / 正在后台运行，暖沙=待验证 / 等待确认，粉红=配置问题 / 高风险 / 出错。
 */
val StatusConnected = Color(0xFF7BCB9E)
val StatusPending = Color(0xFFE6B566)
val StatusError = Color(0xFFF08C8C)

/** 暖沙色底上的深色文字，用于选中的「询问」策略胶囊。 */
val StatusOnPending = Color(0xFF3A2A0E)

/** 按统一语义取状态色。 */
fun modelStatusColor(status: ModelStatus?): Color = when {
    status == null -> StatusPending
    status.needsConfig -> StatusError
    !status.tested -> StatusPending
    else -> StatusConnected
}

/** 按统一语义取状态文案。 */
fun modelStatusLabel(status: ModelStatus?): String = status?.stateLabel ?: "未配置"
