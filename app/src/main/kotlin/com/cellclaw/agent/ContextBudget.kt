package com.cellclaw.agent

import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlin.math.ceil

/**
 * 三层上下文预算（纯逻辑，便于单测）：
 * 1. 按「序列化字节 / 4」估算 token；CJK 占比较高时用 nonAsciiPercent 修正，避免中文被严重低估
 * 2. 本轮新消息必进；首个用户轮钉住；剩余预算从最近一条向前回填
 * 3. 单条工具结果截断，避免一次读取撑爆上下文
 */
object ContextBudget {

    const val MAX_TOOL_ITERATIONS = 5
    const val MAX_TOOL_RESULT_CHARS = 4000
    const val DEFAULT_CONTEXT_TOKENS = 32_000
    private const val SAFETY_TOKENS = 512
    private const val CJK_RATIO_THRESHOLD = 0.25

    fun truncateToolResult(text: String, maxChars: Int = MAX_TOOL_RESULT_CHARS): String {
        if (text.length <= maxChars) return text
        return text.take(maxChars) + "\n…[结果过长已截断，原长度 ${text.length} 字符]"
    }

    /** 非 ASCII 字符占比（0-100），用于识别中文等高字节密度文本。 */
    fun nonAsciiPercent(text: String): Int {
        if (text.isEmpty()) return 0
        var count = 0
        var ascii = 0
        for (ch in text) {
            if (ch.code > 0x7F) count++
            else if (!ch.isWhitespace()) ascii++
        }
        val visible = count + ascii
        if (visible == 0) return 0
        return (count * 100 / visible).coerceIn(0, 100)
    }

    /** 按 UTF-8 序列化字节 / 4 估算 token；CJK 占比较高时按比例上调，避免中文 token 低估。 */
    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        val bytes = text.toByteArray(Charsets.UTF_8).size
        val base = bytes / 4.0
        val nonAsciiRatio = nonAsciiPercent(text) / 100.0
        val adjusted = if (nonAsciiRatio >= CJK_RATIO_THRESHOLD) {
            base * (1.0 + nonAsciiRatio)
        } else {
            base
        }
        return ceil(adjusted).toInt().coerceAtLeast(1)
    }

    fun serializeMessage(message: Message): String = buildString {
        append(message.role.name).append(':')
        for ((index, block) in message.content.withIndex()) {
            if (index > 0) append('\n')
            when (block) {
                is ContentBlock.Text -> append(block.text)
                is ContentBlock.ToolUse -> {
                    append(block.id).append('|').append(block.name).append('|').append(block.input)
                }
                is ContentBlock.ToolResult -> {
                    append(block.toolUseId).append('|').append(block.content)
                }
                is ContentBlock.Image -> {
                    append("image:").append(block.mediaType).append(':').append(block.base64Data)
                }
            }
        }
    }

    fun estimateMessageTokens(message: Message): Int = estimateTokens(serializeMessage(message))

    fun trimHistory(
        history: List<Message>,
        contextLength: Int,
        maxOutputTokens: Int,
        systemPrompt: String = ""
    ): List<Message> {
        if (history.isEmpty()) return history
        val context = if (contextLength > 0) contextLength else DEFAULT_CONTEXT_TOKENS
        val systemTokens = estimateTokens(systemPrompt)
        val budgetTokens = (context - maxOutputTokens - systemTokens - SAFETY_TOKENS)
            .coerceAtLeast(MIN_TURN_BUDGET_TOKENS)

        val segments = splitIntoTurns(history)
        if (segments.isEmpty()) return history

        val newTurn = segments.last()
        val newTurnTokens = tokensOf(newTurn)
        val pinnedFirst = if (segments.size > 1 && isUserTextTurn(segments.first())) {
            segments.first()
        } else null
        val pinnedTokens = pinnedFirst?.let { tokensOf(it) } ?: 0

        var remaining = budgetTokens - newTurnTokens
        val selected = mutableListOf<Message>()
        if (pinnedFirst != null && pinnedTokens <= remaining) {
            selected.addAll(pinnedFirst)
            remaining -= pinnedTokens
        }

        // 向前回填：从最新一轮（不含本轮）往前尝试，放不下就停止，保持连续上下文
        val middle = mutableListOf<List<Message>>()
        for (i in segments.size - 2 downTo 1) {
            val turn = segments[i]
            val tokens = tokensOf(turn)
            if (tokens <= remaining) {
                middle.add(0, turn)
                remaining -= tokens
            } else {
                break
            }
        }
        for (turn in middle) selected.addAll(turn)
        // 本轮必须进入，即使单独已超预算也不丢弃
        selected.addAll(newTurn)
        return selected
    }

    private fun splitIntoTurns(history: List<Message>): List<List<Message>> {
        val segments = mutableListOf<MutableList<Message>>()
        var current = mutableListOf<Message>()
        for (msg in history) {
            if (isUserTextTurn(listOf(msg)) && current.isNotEmpty()) {
                segments.add(current)
                current = mutableListOf()
            }
            current.add(msg)
        }
        if (current.isNotEmpty()) segments.add(current)
        return segments
    }

    private fun isUserTextTurn(segment: List<Message>): Boolean {
        val first = segment.firstOrNull() ?: return false
        return first.role == Role.USER && first.content.any { it is ContentBlock.Text }
    }

    private fun tokensOf(segment: List<Message>): Int = segment.sumOf { estimateMessageTokens(it) }

    private const val MIN_TURN_BUDGET_TOKENS = 1024
}
