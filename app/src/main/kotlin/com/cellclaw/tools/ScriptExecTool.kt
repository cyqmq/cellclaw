package com.cellclaw.tools

import android.content.Context
import android.util.Log
import com.cellclaw.security.FieldCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class ScriptExecTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fieldCipher: FieldCipher
) : Tool {
    override val name = "script.exec"
    override val description = "Execute a shell command on the device. Use with caution."
    override val parameters = ToolParameters(
        properties = mapOf(
            "command" to ParameterProperty("string", "Shell command to execute"),
            "timeout_seconds" to ParameterProperty("integer", "Execution timeout in seconds (default 30, max 120)")
        ),
        required = listOf("command")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val command = params["command"]?.jsonPrimitive?.content
            ?: return ToolResult.error("Missing 'command' parameter")
        val validation = ShellCommandPolicy.validate(command)
        val argv = validation.argv
        if (validation.reason != null || argv == null) {
            val reason = validation.reason ?: "命令不合法"
            appendAudit(command, "blocked", null, reason)
            return ToolResult.error(reason)
        }
        val timeoutSeconds = (params["timeout_seconds"]?.jsonPrimitive?.intOrNull ?: 30)
            .coerceIn(1, 120)

        return withContext(Dispatchers.IO) {
            try {
                withTimeout(timeoutSeconds * 1000L) {
                    // 直接 argv 执行，不经过 sh -c：引号、分号、$() 都只是普通参数
                    val process = ProcessBuilder(argv)
                        .redirectErrorStream(true)
                        .start()

                    val output = process.inputStream.bufferedReader().readText()
                    val exitCode = process.waitFor()
                    appendAudit(command, "exit=$exitCode", exitCode, null)

                    ToolResult.success(buildJsonObject {
                        put("exit_code", exitCode)
                        put("output", output.take(MAX_OUTPUT_LENGTH))
                        put("truncated", output.length > MAX_OUTPUT_LENGTH)
                    })
                }
            } catch (e: Exception) {
                appendAudit(command, "error", null, e.message)
                ToolResult.error("Script execution failed: ${e.message}")
            }
        }
    }

    /** 本地审计日志：记录执行时间、命令与结果，不上传任何服务器。 */
    private fun appendAudit(command: String, status: String, exitCode: Int?, detail: String?) {
        runCatching {
            val dir = File(context.filesDir, "audit").apply { mkdirs() }
            val file = File(dir, "script_exec.log")
            if (file.exists() && file.length() > MAX_AUDIT_BYTES) {
                file.writeText("")
            }
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val safeCommand = command.replace("\n", " ").take(500)
            val line = buildString {
                append("$time | $status")
                if (exitCode != null) append(" | exit=$exitCode")
                if (!detail.isNullOrBlank()) append(" | ${detail.replace("\n", " ").take(200)}")
                append(" | cmd=$safeCommand\n")
            }
            file.appendText(fieldCipher.encrypt("audit", line) + "\n")
        }.onFailure { Log.w(TAG, "Audit log failed: ${it.message}") }
    }

    companion object {
        private const val TAG = "ScriptExecTool"
        private const val MAX_OUTPUT_LENGTH = 10_000
        private const val MAX_AUDIT_BYTES = 512 * 1024L
    }
}
