package com.cellclaw.mcp

data class SseEvent(val event: String, val data: String)

/**
 * 极简 SSE 行解析器（按 WHATWG 事件流语义）：空行派发事件，多行 data 以 \n 连接，`:` 开头为注释。
 */
class SseParser {
    private val data = StringBuilder()
    private var event: String? = null
    private var hasData = false

    fun feedLine(line: String): SseEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "event" -> event = value
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
        }
        return null
    }

    fun dispatch(): SseEvent? {
        if (!hasData) {
            event = null
            return null
        }
        val result = SseEvent(event ?: "message", data.toString())
        data.setLength(0)
        hasData = false
        event = null
        return result
    }

    fun reset() {
        data.setLength(0)
        hasData = false
        event = null
    }
}

/** SSE 重连退避策略：初始 500ms、指数翻倍、上限 30s、最多 8 次。 */
data class ReconnectPolicy(
    val initialDelayMs: Long = 500L,
    val maxDelayMs: Long = 30_000L,
    val multiplier: Double = 2.0,
    val maxAttempts: Int = 8
) {
    fun delayFor(attempt: Int): Long {
        val a = attempt.coerceAtLeast(1)
        val raw = initialDelayMs * Math.pow(multiplier, (a - 1).toDouble())
        return raw.coerceAtMost(maxDelayMs.toDouble()).toLong().coerceAtLeast(0L)
    }

    fun exhausted(attempt: Int): Boolean = attempt >= maxAttempts
}
