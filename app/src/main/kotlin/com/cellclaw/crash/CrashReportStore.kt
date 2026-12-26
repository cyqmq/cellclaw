package com.cellclaw.crash

import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CrashReport(
    val fileName: String,
    val threadName: String,
    val exceptionType: String,
    val summaryLine: String,
    val content: String,
    val createdAt: Long
)

/**
 * 崩溃报告文件存储：
 * - 崩溃发生时同步写入「时间 + 线程 + 异常 + 堆栈 + 面包屑 + customData」，整份报告先经 [sanitizeSensitiveInfo] 脱敏
 * - 先写临时文件再原子替换，避免二次崩溃留下半截文件
 * - 最多保留 [maxReports]=20 份，最旧自动清理
 * - 用 pending 标记记录最近一次尚未被清除的崩溃，供下次启动 [pendingReport] / [clearReport]
 */
class CrashReportStore(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxReports: Int = MAX_REPORTS
) {
    private val lock = Any()

    private val pendingMarker: File
        get() = File(dir, PENDING_MARKER)

    fun writeCrash(
        threadName: String,
        throwable: Throwable,
        breadcrumbs: List<Breadcrumb> = emptyList(),
        customData: Map<String, String> = emptyMap(),
        now: Long = clock()
    ): CrashReport = synchronized(lock) {
        if (!dir.exists()) dir.mkdirs()
        val exceptionType = throwable.javaClass.name
        val rawMessage = throwable.message?.take(300).orEmpty()
        val summary = buildString {
            append(exceptionType)
            if (rawMessage.isNotBlank()) append(": ").append(rawMessage)
        }
        val stack = throwable.stackTraceToString()
        val crumbText = if (breadcrumbs.isEmpty()) {
            "（无面包屑）"
        } else {
            breadcrumbs.joinToString("\n") { it.formatted() }
        }
        val customText = if (customData.isEmpty()) {
            "（无）"
        } else {
            customData.entries.joinToString("\n") { (k, v) -> "$k: ${v.replace(Regex("\\s+"), " ").take(200)}" }
        }
        val raw = buildString {
            appendLine("CellClaw Crash Report")
            appendLine("time: ${isoTime(now)}")
            appendLine("thread: ${threadName.ifBlank { "unknown" }}")
            appendLine("exception: $summary")
            appendLine("--- stack trace ---")
            appendLine(stack.trimEnd())
            appendLine("--- breadcrumbs (${breadcrumbs.size}, oldest first) ---")
            appendLine(crumbText)
            appendLine("--- custom data ---")
            appendLine(customText)
        }
        val sanitized = sanitizeSensitiveInfo(raw)
        val safeSummary = sanitizeSensitiveInfo(summary).replace(Regex("\\s+"), " ").take(200)
        val fileName = "crash-$now-${(now xor (now ushr 13)) and 0xFFFFF}.txt"
        val target = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        runCatching {
            FileOutputStream(tmp).use { out ->
                out.write(sanitized.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.writeBytes(sanitized.toByteArray(Charsets.UTF_8))
                tmp.delete()
            }
        }
        writeAtomic(pendingMarker, fileName)
        pruneLocked()
        CrashReport(
            fileName = fileName,
            threadName = threadName.ifBlank { "unknown" },
            exceptionType = exceptionType,
            summaryLine = safeSummary,
            content = sanitized,
            createdAt = now
        )
    }

    /** 最近一次尚未确认的崩溃报告；没有则返回 null。 */
    fun pendingReport(): CrashReport? = synchronized(lock) {
        val marker = pendingMarker
        if (!marker.isFile) return null
        val fileName = runCatching { marker.readText(Charsets.UTF_8).trim() }.getOrNull().orEmpty()
        val report = loadLocked(fileName)
        if (report == null) {
            marker.delete()
            return null
        }
        report
    }

    /** 清除 pending 标记（归档报告仍按 20 份上限保留，不会立刻丢失）。 */
    fun clearPending() = synchronized(lock) {
        runCatching { pendingMarker.delete() }
        Unit
    }

    fun archivedReports(): List<CrashReport> = synchronized(lock) {
        if (!dir.exists()) return emptyList()
        dir.listFiles()
            .orEmpty()
            .filter { it.isFile && REPORT_NAME.matches(it.name) }
            .sortedByDescending { it.name }
            .take(maxReports)
            .mapNotNull { loadLocked(it.name) }
    }

    private fun loadLocked(fileName: String): CrashReport? {
        if (!REPORT_NAME.matches(fileName)) return null
        val file = File(dir, fileName)
        if (!file.isFile) return null
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val thread = Regex("""(?m)^thread:\s*(.+)$""").find(content)?.groupValues?.get(1)?.trim().orEmpty()
        val exception = Regex("""(?m)^exception:\s*(.+)$""").find(content)?.groupValues?.get(1)?.trim().orEmpty()
        val type = exception.substringBefore(':').trim()
        val created = Regex("""^crash-(\d+)-""").find(fileName)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return CrashReport(fileName, thread, type, exception.take(200), content, created)
    }

    private fun writeAtomic(target: File, text: String) {
        runCatching {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeBytes(text.toByteArray(Charsets.UTF_8))
            if (!tmp.renameTo(target)) {
                target.writeBytes(text.toByteArray(Charsets.UTF_8))
                tmp.delete()
            }
        }
    }

    private fun pruneLocked() {
        val reports = dir.listFiles()
            .orEmpty()
            .filter { it.isFile && REPORT_NAME.matches(it.name) }
            .sortedByDescending { it.name }
        reports.drop(maxReports).forEach { runCatching { it.delete() } }
        // 清理残留临时文件
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".txt.tmp") }
            .forEach { runCatching { it.delete() } }
    }

    private fun isoTime(now: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(now))
    }

    companion object {
        const val MAX_REPORTS = 20
        private const val PENDING_MARKER = "pending.txt"
        private val REPORT_NAME = Regex("""^crash-\d+-\d+\.txt$""")
    }
}
