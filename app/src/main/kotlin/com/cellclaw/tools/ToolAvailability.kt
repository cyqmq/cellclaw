package com.cellclaw.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import com.cellclaw.capability.CapabilityGate
import com.cellclaw.capability.CapabilityTier
import com.cellclaw.capability.ToolCapability
import com.cellclaw.service.AccessibilityAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 工具运行时可用性（UX-1 / UX-2）：
 * - 把“能力档被锁 / 无障碍未开启 / 缺运行时权限 / 无硬件”的工具从发给模型的工具 schema 与系统提示中过滤掉，
 *   避免模型对着本机不可用的工具反复试错；
 * - 若模型仍硬调用不可用工具，返回带修复指引的阻断信息而不是让工具阻塞数秒后报技术性错误。
 */
@Singleton
class ToolAvailability @Inject constructor(
    @ApplicationContext private val context: Context,
    private val capabilityGate: CapabilityGate
) {
    private data class PermissionRule(val anyOf: List<String>, val featureLabel: String, val permissionLabel: String)

    private val permissionRules: Map<String, PermissionRule> = mapOf(
        "camera.snap" to PermissionRule(listOf(Manifest.permission.CAMERA), "相机", "相机"),
        "camera.record" to PermissionRule(listOf(Manifest.permission.CAMERA), "相机", "相机"),
        "location.get" to PermissionRule(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            "位置信息", "位置信息"
        ),
        "sms.read" to PermissionRule(listOf(Manifest.permission.READ_SMS), "读取短信", "短信"),
        "sms.send" to PermissionRule(listOf(Manifest.permission.SEND_SMS), "发送短信", "短信"),
        "phone.call" to PermissionRule(listOf(Manifest.permission.CALL_PHONE), "拨打电话", "电话"),
        "phone.log" to PermissionRule(listOf(Manifest.permission.READ_CALL_LOG), "读取通话记录", "通话记录"),
        "contacts.search" to PermissionRule(listOf(Manifest.permission.READ_CONTACTS), "读取联系人", "联系人"),
        "contacts.add" to PermissionRule(listOf(Manifest.permission.WRITE_CONTACTS), "修改联系人", "联系人"),
        "calendar.query" to PermissionRule(listOf(Manifest.permission.READ_CALENDAR), "读取日历", "日历"),
        "calendar.create" to PermissionRule(listOf(Manifest.permission.WRITE_CALENDAR), "写入日历", "日历")
    )

    private val accessibilityTools = setOf(
        "app.automate", "screen.read", "screen.capture", "messaging.read", "messaging.reply", "email.send"
    )

    /** null = 当前可用；否则返回面向用户的不可用原因（含修复指引）。 */
    fun unavailableReason(tool: Tool): String? {
        val decision = capabilityGate.check(tool.capability)
        if (!decision.allowed) return decision.message
        if (tool.capability == ToolCapability.SCREEN_OPERATION && decision.via == CapabilityTier.ACCESSIBILITY) {
            if (!AccessibilityAvailability.isEnabled(context)) return ToolPreconditions.ACCESSIBILITY_DISABLED_MESSAGE
        }
        if (tool.name in accessibilityTools && !AccessibilityAvailability.isEnabled(context)) {
            return ToolPreconditions.ACCESSIBILITY_DISABLED_MESSAGE
        }
        permissionRules[tool.name]?.let { rule ->
            val granted = rule.anyOf.any { permission ->
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            }
            if (!granted) {
                return ToolPreconditions.permissionDeniedMessage(rule.featureLabel, rule.permissionLabel)
            }
        }
        return when (tool.name) {
            "camera.snap", "camera.record" ->
                if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) null
                else ToolPreconditions.CAMERA_NO_HARDWARE_MESSAGE
            "sensor.read" -> sensorBlocker()
            else -> null
        }
    }

    fun isAvailable(tool: Tool): Boolean = unavailableReason(tool) == null

    fun filterAvailable(tools: List<Tool>): List<Tool> = tools.filter { isAvailable(it) }

    private fun sensorBlocker(): String? {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return ToolPreconditions.SENSOR_UNAVAILABLE_MESSAGE
        val hasSensors = runCatching { manager.getSensorList(Sensor.TYPE_ALL).isNotEmpty() }.getOrDefault(false)
        return ToolPreconditions.sensorBlocker(hasSensors)
    }
}
