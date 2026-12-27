package com.cellclaw.service

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * 主进程可用的无障碍服务可用性检测：只读系统设置里是否启用了 CellClaw 无障碍服务。
 * 注意：CellClawAccessibility 运行在独立的 :a11y 进程，主进程里的 AccessibilityBridge.isServiceConnected
 * 不会随服务连接而变化，因此主进程工具的前置检查与能力快照都以这里为准。
 */
object AccessibilityAvailability {
    fun isEnabled(context: Context): Boolean {
        val expected = ComponentName(context, CellClawAccessibility::class.java)
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        if (enabled.isEmpty()) return false
        return enabled.split(':').any { entry ->
            entry.equals(expected.flattenToString(), ignoreCase = true) ||
                entry.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }
}
