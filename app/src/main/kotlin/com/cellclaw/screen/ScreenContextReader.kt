package com.cellclaw.screen

import android.content.Context
import android.content.Intent
import com.cellclaw.service.AccessibilityAvailability
import com.cellclaw.service.AccessibilityBridge
import com.cellclaw.service.CellClawAccessibility
import com.cellclaw.tools.ToolPreconditions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 识屏提问的数据来源：通过无障碍服务读取当前屏幕可见文字。
 * 只返回界面文字摘要，不返回密码输入内容（AccessibilityNodeInfo.isPassword 的节点会被忽略）。
 */
@Singleton
class ScreenContextReader @Inject constructor(
    @ApplicationContext private val context: Context
) {

    data class ScreenContext(
        val packageName: String,
        val appLabel: String,
        val summary: String
    )

    suspend fun read(): Result<ScreenContext> = withContext(Dispatchers.IO) {
        if (!AccessibilityAvailability.isEnabled(context)) {
            return@withContext Result.failure(IllegalStateException(ToolPreconditions.ACCESSIBILITY_DISABLED_MESSAGE))
        }
        try {
            val (receiver, deferred) = AccessibilityBridge.createReceiver()
            val intent = Intent(CellClawAccessibility.ACTION_COMMAND).apply {
                putExtra("result_receiver", receiver)
                putExtra("action", "read_screen")
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
            val result = AccessibilityBridge.awaitResult(deferred, 3000)
            val error = result["error"]?.jsonPrimitive?.contentOrNull
            if (error != null) {
                return@withContext Result.failure(
                    IllegalStateException(
                        if (error.contains("Timeout", ignoreCase = true)) {
                            ToolPreconditions.ACCESSIBILITY_DISCONNECTED_MESSAGE
                        } else {
                            error
                        }
                    )
                )
            }
            val pkg = result["package"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val elements = result["elements"]?.jsonArray ?: JsonArray(emptyList())
            val lines = mutableListOf<String>()
            for (el in elements) {
                val obj = el.jsonObject
                if (obj["password"]?.jsonPrimitive?.contentOrNull == "true") continue
                val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val desc = obj["desc"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val value = text.ifEmpty { desc }
                if (value.length > 1 && lines.lastOrNull() != value) {
                    lines.add(value)
                }
                if (lines.size >= 60) break
            }
            if (lines.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("当前屏幕没有可读文字"))
            }
            Result.success(
                ScreenContext(
                    packageName = pkg,
                    appLabel = appLabel(pkg),
                    summary = lines.joinToString("\n").take(1600)
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun appLabel(pkg: String): String {
        if (pkg.isBlank()) return "当前屏幕"
        if (pkg == context.packageName) return "CellClaw"
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
