package com.cellclaw.tools

import android.content.Context
import android.util.Log
import com.cellclaw.security.FieldCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

class ScriptExecTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fieldCipher: FieldCipher
) : Tool {
    override val name = "script.exec"
    override val description = "Execute a read-only diagnostic shell command on the device. Use with caution."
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
        val validation = ShellCommandPolicy.validate(command, allowedReadRoots())
        val argv = validation.argv
        if (validation.reason != null || argv == null) {
            val reason = validation.reason ?: "命令不合法"
            appendAudit(command, "blocked", null, reason)
            return ToolResult.error(reason)
        }
        val timeoutSeconds = (params["timeout_seconds"]?.jsonPrimitive?.intOrNull ?: 30)
            .coerceIn(1, 120)

        return withContext(Dispatchers.IO) {
            var process: Process? = null
            try {
                // 直接 argv 执行，不经过 sh -c：引号、分号、$() 都只是普通参数
                val proc = ProcessBuilder(argv)
                    .redirectErrorStream(true)
                    .start()
                process = proc

                // 独立读线程持续排空 stdout/stderr（超过上限只丢弃不再累积），避免子进程写满管道阻塞；
                // 主流程按小时间片等待退出，超时或协程取消都能立即 destroy 子进程，不留孤儿进程。
                val output = StringBuilder()
                val overflowed = AtomicBoolean(false)
                val reader = Thread({
                    runCatching {
                        proc.inputStream.bufferedReader().use { input ->
                            val buffer = CharArray(4096)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                synchronized(output) {
                                    val room = MAX_OUTPUT_LENGTH + 4096 - output.length
                                    if (room > 0) output.append(buffer, 0, minOf(read, room))
                                    if (read > room) overflowed.set(true)
                                }
                            }
                        }
                    }
                }, "script-exec-reader").apply { isDaemon = true; start() }

                val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds.toLong())
                var exited = false
                while (true) {
                    if (proc.waitFor(100, TimeUnit.MILLISECONDS)) {
                        exited = true
                        break
                    }
                    ensureActive()
                    if (System.nanoTime() >= deadlineNanos) break
                }
                if (!exited) {
                    destroyProcess(proc)
                    appendAudit(command, "timeout", null, "超过 ${timeoutSeconds}s 未结束，已终止子进程")
                    return@withContext ToolResult.error("Script execution timed out after ${timeoutSeconds}s; process terminated")
                }
                runCatching { reader.join(500) }
                val exitCode = proc.exitValue()
                val outText = synchronized(output) { output.toString() }
                appendAudit(command, "exit=$exitCode", exitCode, null)
                ToolResult.success(buildJsonObject {
                    put("exit_code", exitCode)
                    put("output", outText.take(MAX_OUTPUT_LENGTH))
                    put("truncated", outText.length > MAX_OUTPUT_LENGTH || overflowed.get())
                })
            } catch (e: CancellationException) {
                process?.let { destroyProcess(it) }
                throw e
            } catch (e: Exception) {
                process?.let { destroyProcess(it) }
                appendAudit(command, "error", null, e.message)
                ToolResult.error("Script execution failed: ${e.message}")
            }
        }
    }

    /** app 可读根：/sdcard 族 + 本应用目录（对应 FsPolicy 的读白名单）。 */
    private fun allowedReadRoots(): List<String> = buildList {
        addAll(ShellCommandPolicy.DEFAULT_ALLOWED_ROOTS)
        add(context.filesDir.absolutePath)
        add(context.cacheDir.absolutePath)
        add(context.noBackupFilesDir.absolutePath)
        runCatching { context.codeCacheDir?.absolutePath }.getOrNull()?.let { add(it) }
        runCatching { context.getExternalFilesDir(null)?.absolutePath }.getOrNull()?.let { add(it) }
    }

    private fun destroyProcess(proc: Process) {
        runCatching { proc.destroy() }
        runCatching {
            if (!proc.waitFor(300, TimeUnit.MILLISECONDS)) {
                runCatching { proc.destroyForcibly() }
                proc.waitFor(300, TimeUnit.MILLISECONDS)
            }
        }
    }

    /**
     * 本地审计日志：记录执行时间、命令与结果，不上传任何服务器。
     * 同一把锁内完成“按大小轮转 + 单次写入整条加密记录”，避免并发 appendText 交错或写到一半。
     */
    private fun appendAudit(command: String, status: String, exitCode: Int?, detail: String?) {
        runCatching {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val safeCommand = command.replace("\n", " ").take(500)
            val line = buildString {
                append("$time | $status")
                if (exitCode != null) append(" | exit=$exitCode")
                if (!detail.isNullOrBlank()) append(" | ${detail.replace("\n", " ").take(200)}")
                append(" | cmd=$safeCommand\n")
            }
            val record = fieldCipher.encrypt("audit", line) + "\n"
            synchronized(AUDIT_LOCK) {
                val dir = File(context.filesDir, "audit").apply { mkdirs() }
                val file = File(dir, "script_exec.log")
                if (file.exists() && file.length() > MAX_AUDIT_BYTES) {
                    file.writeText("")
                }
                FileOutputStream(file, true).use { out ->
                    out.write(record.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
        }.onFailure { Log.w(TAG, "Audit log failed: ${it.message}") }
    }

    companion object {
        private const val TAG = "ScriptExecTool"
        private const val MAX_OUTPUT_LENGTH = 10_000
        private const val MAX_AUDIT_BYTES = 512 * 1024L
        private val AUDIT_LOCK = Any()
    }
}
