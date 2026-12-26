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
    fun `trim history drops oldest complete turns to fit budget`() {
        val history = mutableListOf<Message>()
        repeat(10) { turn ->
            history.add(Message.user("u$turn " + "a".repeat(120)))
            val call = ContentBlock.ToolUse("id$turn", "sms.read", buildJsonObject { put("x", "y") })
            history.add(Message(Role.ASSISTANT, listOf(call)))
            history.add(Message(Role.USER, listOf(ContentBlock.ToolResult("id$turn", "r".repeat(120)))))
            history.add(Message.assistant("a$turn " + "b".repeat(120)))
        }
        // 预算约 2048 token = 4096 字符，远小于 10 轮
        val trimmed = ContextBudget.trimHistory(history, contextLength = 4096, maxOutputTokens = 1024)
        assertTrue(trimmed.size < history.size)
        // 保留的轮次从一条普通用户文本开始，且不残留被截断的 tool_result 孤儿
        assertTrue(trimmed.isNotEmpty())
        assertEquals(Role.USER, trimmed.first().role)
        assertTrue(trimmed.first().content.any { it is ContentBlock.Text })
        // 最后一条消息必须保留
        assertEquals(history.last(), trimmed.last())
    }

    @Test
    fun `short history is unchanged`() {
        val history = listOf(
            Message.user("你好"),
            Message.assistant("你好，有什么可以帮你？")
        )
        val trimmed = ContextBudget.trimHistory(history, contextLength = 32_000, maxOutputTokens = 4096)
        assertEquals(history, trimmed)
    }
}
