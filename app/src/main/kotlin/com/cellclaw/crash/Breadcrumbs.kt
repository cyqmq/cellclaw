package com.cellclaw.crash

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Breadcrumb(val timestamp: Long, val message: String) {
    fun formatted(): String = "${formatTime(timestamp)} $message"

    companion object {
        private fun formatTime(ts: Long): String =
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(ts))
    }
}

/**
 * 崩溃面包屑：纯内存环形缓冲，最多 100 条，每条 ≤200 字符（空白归一化后截断），最旧逐出。
 * 线程安全；启动时安装到崩溃处理器，崩溃报告里写入「崩溃前最后一刻在干什么」。
 */
object Breadcrumbs {
    const val MAX_ENTRIES = 100
    const val MAX_LENGTH = 200

    private val lock = Any()
    private val buffer = ArrayDeque<Breadcrumb>()

    fun add(message: String, now: Long = System.currentTimeMillis()) {
        val clean = normalize(message)
        if (clean.isEmpty()) return
        synchronized(lock) {
            buffer.addLast(Breadcrumb(now, clean))
            while (buffer.size > MAX_ENTRIES) buffer.removeFirst()
        }
    }

    fun snapshot(): List<Breadcrumb> = synchronized(lock) { buffer.toList() }

    fun size(): Int = synchronized(lock) { buffer.size }

    fun clear() = synchronized(lock) { buffer.clear() }

    fun format(): String = snapshot().joinToString("\n") { it.formatted() }

    private fun normalize(message: String): String {
        if (message.isBlank()) return ""
        val builder = StringBuilder(minOf(message.length, MAX_LENGTH))
        var lastSpace = false
        for (ch in message) {
            if (ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ') {
                if (!lastSpace && builder.isNotEmpty()) builder.append(' ')
                lastSpace = true
            } else {
                builder.append(ch)
                lastSpace = false
            }
            if (builder.length >= MAX_LENGTH) break
        }
        return builder.toString().trim().take(MAX_LENGTH)
    }
}
