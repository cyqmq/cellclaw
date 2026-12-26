package com.cellclaw.agent

import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextBudgetTest {

    @Test
    fun `long tool result is truncated with marker`() {
        val text = "x".repeat(5000)
        val truncated = ContextBudget.truncateToolResult(text)
        assertTrue(truncated.length < text.length)
        assertTrue(truncated.startsWith("x".repeat(100)))
        assertTrue(truncated.contains("已截断"))
    }

    @Test
    fun `byte based token estimate penalizes cjk underestimation`() {
        val ascii = "a".repeat(120)
        val chinese = "中".repeat(120)
        val asciiTokens = ContextBudget.estimateTokens(ascii)
        val chineseTokens = ContextBudget.estimateTokens(chinese)
        assertEquals(30, asciiTokens) // 120 bytes / 4
        assertTrue("中文 token 必须显著高于 ASCII 同字符数", chineseTokens >= 150)
        assertTrue(ContextBudget.nonAsciiPercent(chinese) == 100)
        assertTrue(ContextBudget.nonAsciiPercent("abc中文") == 40)
    }

    @Test
    fun `new turn always kept`() {
        val hugeNewTurn = listOf(
            Message.user("n".repeat(6000)),
            Message.assistant("a".repeat(6000))
        )
        val history = listOf(
            Message.user("first turn ".repeat(80)),
            Message.assistant("first answer ".repeat(80))
        ) + hugeNewTurn
        val trimmed = ContextBudget.trimHistory(
            history = history,
            contextLength = 1000,
            maxOutputTokens = 200
        )
        // 本轮超出预算也必须保留，不能丢用户问题
        assertEquals(hugeNewTurn, trimmed.takeLast(2))
        assertTrue(trimmed.any { it.content.firstOrNull() is ContentBlock.Text && (it.content.first() as ContentBlock.Text).text.startsWith("n") })
    }

    @Test
    fun `first user turn is pinned and recent turns are backfilled`() {
        val history = mutableListOf<Message>()
        repeat(8) { turn ->
            history.add(Message.user("u$turn " + "x".repeat(900)))
            val call = ContentBlock.ToolUse("id$turn", "sms.read", buildJsonObject { put("x", "y") })
            history.add(Message(Role.ASSISTANT, listOf(call)))
            history.add(Message(Role.USER, listOf(ContentBlock.ToolResult("id$turn", "r".repeat(900)))))
            history.add(Message.assistant("a$turn " + "y".repeat(900)))
        }
        val trimmed = ContextBudget.trimHistory(history, contextLength = 3600, maxOutputTokens = 200)
        assertTrue(trimmed.size < history.size)
        assertEquals(history.first(), trimmed.first())
        assertEquals(history.last(), trimmed.last())
        // 不会残留没有对应 assistant tool_use 的孤立 tool_result
        val firstIsUserText = trimmed.first().role == Role.USER &&
            trimmed.first().content.any { it is ContentBlock.Text }
        assertTrue(firstIsUserText)
        // 保留的各轮连续且从边界开始
        val lastTurnStart = history.indexOfLast { it.role == Role.USER && it.content.any { b -> b is ContentBlock.Text } }
        assertTrue(trimmed.contains(history[lastTurnStart]))
    }

    @Test
    fun `short history is unchanged`() {
        val history = listOf(
            Message.user("你好"),
            Message.assistant("你好，有什么可以帮你？")
        )
        val trimmed = ContextBudget.trimHistory(
            history,
            contextLength = 32_000,
            maxOutputTokens = 4096,
            systemPrompt = "system"
        )
        assertEquals(history, trimmed)
    }
}
