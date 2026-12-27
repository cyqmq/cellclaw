package com.cellclaw.tools

/**
 * 工具前置条件的用户可读提示与纯函数判定（便于单测）。
 * 入口预检在走系统能力之前直接返回带修复指引的错误，避免阻塞等待或抛出系统异常文案。
 */
object ToolPreconditions {
    const val ACCESSIBILITY_DISABLED_MESSAGE =
        "无障碍服务未开启：请到 系统设置 → 无障碍 → 已下载的服务 → CellClaw 开启后重试（开启后回到应用即可）。"
    const val ACCESSIBILITY_DISCONNECTED_MESSAGE =
        "暂时无法连接无障碍服务：请确认 系统设置 → 无障碍 → CellClaw 已开启；若刚开启，请重新开关一次无障碍服务后重试。"
    const val CAMERA_PERMISSION_MESSAGE =
        "相机权限未授予：请到 系统设置 → 应用 → CellClaw → 权限 → 相机 选择「允许」后重试。"
    const val CAMERA_NO_HARDWARE_MESSAGE = "设备没有可用的摄像头，无法使用相机功能。"
    const val LOCATION_PERMISSION_MESSAGE =
        "位置权限未授予：请到 系统设置 → 应用 → CellClaw → 权限 → 位置信息 选择「允许」后重试。"
    const val SENSOR_UNAVAILABLE_MESSAGE = "设备没有可用的传感器，无法读取传感器数据。"

    fun cameraBlocker(hasCamera: Boolean, cameraGranted: Boolean): String? = when {
        !hasCamera -> CAMERA_NO_HARDWARE_MESSAGE
        !cameraGranted -> CAMERA_PERMISSION_MESSAGE
        else -> null
    }

    fun locationBlocker(fineGranted: Boolean, coarseGranted: Boolean): String? =
        if (fineGranted || coarseGranted) null else LOCATION_PERMISSION_MESSAGE

    fun sensorBlocker(hasSensors: Boolean): String? = if (hasSensors) null else SENSOR_UNAVAILABLE_MESSAGE

    /** 把底层的无障碍超时错误翻译成带修复指引的提示；其他错误原样返回。 */
    fun accessibilityError(raw: String?): String {
        if (raw.isNullOrBlank()) return ACCESSIBILITY_DISCONNECTED_MESSAGE
        return if (raw.contains("Timeout waiting for accessibility", ignoreCase = true)) {
            ACCESSIBILITY_DISCONNECTED_MESSAGE
        } else {
            raw
        }
    }

    fun permissionDeniedMessage(featureLabel: String, permissionLabel: String): String =
        "${featureLabel}权限未授予：请到 系统设置 → 应用 → CellClaw → 权限 中允许「${permissionLabel}」后重试。"
}
