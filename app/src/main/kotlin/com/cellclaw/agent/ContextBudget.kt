package com.cellclaw.agent

import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role

/**
 * 上下文预算与裁剪（纯逻辑，便于单测）：
 * - 单条工具结果截断，避免一次网页/文件读取撑爆上下文
 * - 按模型 contextLength 估算字符预算，按「用户消息」为边界丢弃最早的整轮工具链
 */
object ContextBudget {

    const val DEFAULT_MAX_ITERATIONS = 25
    const val MAX_TOOL_RESULT_CHARS = 4000
    const val MAX_HISTORY_MESSAGES = 60
    const val DEFAULT_CONTEXT_TOKENS = 32_000

    fun truncateToolResult(text: String, maxChars: Int = MAX_TOOL_RESULT_CHARS): String {
        if (text.length <= maxChars) return text
        return text.take(maxChars) + "\n…[结果过长已截断，原长度 ${text.length} 字符]"
    }

    fun trimHistory(
        history: List<Message>,
        contextLength: Int,
        maxOutputTokens: Int
    ): List<Message> {
        if (history.isEmpty()) return history
        val context = if (contextLength > 0) contextLength else DEFAULT_CONTEXT_TOKENS
        val budgetChars = ((context - maxOutputTokens - 1024).coerceAtLeast(2048)) * 2

        val segments = mutableListOf<MutableList<Message>>()
        var current = mutableListOf<Message>()
        for (msg in history) {
            val startsNewTurn = msg.role == Role.USER && msg.content.any { it is ContentBlock.Text }
            if (startsNewTurn && current.isNotEmpty()) {
                segments.add(current)
                current = mutableListOf()
            }
            current.add(msg)
        }
        if (current.isNotEmpty()) segments.add(current)

        var totalChars = segments.sumOf { segment -> segment.sumOf { messageChars(it) } }
        var totalMessages = segments.sumOf { it.size }
        while (segments.size > 1 &&
            (totalChars > budgetChars || totalMessages > MAX_HISTORY_MESSAGES)
        ) {
            val removed = segments.removeAt(0)
            totalChars -= removed.sumOf { messageChars(it) }
            totalMessages -= removed.size
        }
        return segments.flatten()
    }

    private fun messageChars(message: Message): Int {
        var chars = 16
        for (block in message.content) {
            chars += when (block) {
                is ContentBlock.Text -> block.text.length
                is ContentBlock.ToolUse -> block.name.length + block.input.toString().length
                is ContentBlock.ToolResult -> block.content.length
                // 图片按约 1/4 base64 字符数估算，实际 token 更高但仍受预算约束
                is ContentBlock.Image -> block.base64Data.length / 4
            }
        }
        return chars
    }
}
