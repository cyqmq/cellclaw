package com.cellclaw.agent

import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCompactorTest {

    private fun toolUse(id: String, name: String = "file.read") =
        ContentBlock.ToolUse(id, name, buildJsonObject {})

    private fun toolResult(id: String, content: String = "result") =
        ContentBlock.ToolResult(id, content)

    /** 典型历史：u0 / [tool_use, tool_result] / a0 / u1 / [tool_use, tool_result] / a1 / u2 / a2 */
    private fun toolHistory(): List<Message> = listOf(
        Message.user("u0 " + "x".repeat(4000)),
        Message(Role.ASSISTANT, listOf(toolUse("c0"))),
        Message(Role.USER, listOf(toolResult("c0", "r0 " + "y".repeat(4000)))),
        Message.assistant("a0 " + "z".repeat(2000)),
        Message.user("u1 " + "x".repeat(4000)),
        Message(Role.ASSISTANT, listOf(toolUse("c1"))),
        Message(Role.USER, listOf(toolResult("c1", "r1 " + "y".repeat(4000)))),
        Message.assistant("a1 " + "z".repeat(2000)),
        Message.user("u2 " + "x".repeat(4000)),
        Message.assistant("a2 final")
    )

    @Test
    fun `cut never splits tool_use and tool_result and tail starts at a user turn`() {
        val history = toolHistory()
        // keepTail = 3 → 名义切点是 7（assistant），7/6/5 都不安全，必须回退到 4（u1 用户轮）
        val plan = ContextCompactor.plan(history = history, keepTail = 3, contextLength = 500, maxOutputTokens = 100)
        assertEquals(4, plan.cutIndex)
        assertEquals(6, plan.keptMessages)
        assertEquals(4, plan.coveredMessages)
        assertTrue(plan.compacted)
        // 末尾 keepTail(3) 条永远原文保留；额外纳入的旧消息在超预算时允许内容级截短（不改变结构/配对）
        assertEquals(history.subList(history.size - 3, history.size), plan.messages.takeLast(3))
        assertTrue(plan.shrunkExtraMessages >= 1)
        assertTrue(plan.messages.first().content.first() is ContentBlock.Text)
        assertTrue((plan.messages.first().content.first() as ContentBlock.Text).text.contains("此前对话压缩摘要"))
        // 尾部第一条必须是普通用户消息，不是工具结果
        assertTrue(ContextCompactor.isSafeBoundary(plan.messages, 1))
        assertEquals(Role.USER, plan.messages[1].role)
        assertTrue(plan.messages[1].content.none { it is ContentBlock.ToolResult })
        // 摘要包含被折叠的工具调用与用户需求，不编造不存在的内容
        assertTrue(plan.summary.contains("file.read×1"))
        assertTrue(plan.summary.contains("u0"))
    }

    @Test
    fun `tail of at least keepTail messages is always kept verbatim`() {
        val history = toolHistory()
        // 预算极小也不能把尾部压到少于 keepTail；keepTail = 2 → 切点 8（u2 用户轮）安全
        val tight = ContextCompactor.plan(history = history, keepTail = 2, contextLength = 10, maxOutputTokens = 4096)
        assertEquals(8, tight.cutIndex)
        assertEquals(2, tight.keptMessages)
        assertEquals(history.subList(8, 10), tight.messages.drop(1))
        assertEquals(history[9], tight.messages.last())

        // 预算稍宽裕时只把切点前移到安全边界，尾部始终 ≥ keepTail 条原文
        val small = listOf(
            Message.user("a".repeat(1400)),
            Message.assistant("b".repeat(1400)),
            Message.user("c".repeat(1400)),
            Message.assistant("d".repeat(1400)),
            Message.user("e".repeat(40)),
            Message.assistant("f".repeat(40))
        )
        val plan = ContextCompactor.plan(history = small, keepTail = 2, contextLength = 762, maxOutputTokens = 100)
        assertEquals(2, plan.cutIndex)
        assertTrue(plan.keptMessages >= 2)
        assertEquals(small.subList(2, 6), plan.messages.drop(1))
    }

    @Test
    fun `no compaction when the only boundary would be a tool result`() {
        val history = listOf(
            Message.user("请读取文件"),
            Message(Role.ASSISTANT, listOf(toolUse("c1"))),
            Message(Role.USER, listOf(toolResult("c1", "huge result " + "r".repeat(5000))))
        )
        val plan = ContextCompactor.plan(history = history, keepTail = 1, contextLength = 500, maxOutputTokens = 100)
        assertFalse(plan.compacted)
        assertEquals(0, plan.cutIndex)
        assertSame(history, plan.messages)
        assertTrue(plan.summary.isEmpty())
    }

    @Test
    fun `existing checkpoint summary is reused verbatim when cut does not advance`() {
        val history = toolHistory()
        val existing = StoredCompactionSummary(text = "旧摘要：用户调研了文件读取流程", coveredMessages = 4, totalMessages = history.size, updatedAt = 1L)
        val plan = ContextCompactor.plan(
            history = history,
            existing = existing,
            keepTail = 3,
            contextLength = 500,
            maxOutputTokens = 100
        )
        assertEquals(4, plan.cutIndex)
        assertEquals("旧摘要：用户调研了文件读取流程", plan.summary)
        assertEquals(0, plan.newlyCompacted)
        assertFalse(plan.summaryChanged)
        assertTrue(plan.compacted)
        assertTrue((plan.messages.first().content.first() as ContentBlock.Text).text.contains("旧摘要：用户调研了文件读取流程"))
    }

    @Test
    fun `newly folded messages are appended to the reused summary`() {
        val history = toolHistory() + listOf(
            Message.user("u3 新问题"),
            Message(Role.ASSISTANT, listOf(toolUse("c3", "browser.search"))),
            Message(Role.USER, listOf(toolResult("c3", "search results"))),
            Message.assistant("a3 调研结论 " + "z".repeat(2000)),
            Message.user("u4 " + "q".repeat(4000)),
            Message.assistant("a4 最新回答")
        )
        val existing = StoredCompactionSummary(text = "旧摘要", coveredMessages = 4, totalMessages = 10, updatedAt = 1L)
        // keepTail = 2 → 切点 14（u4 用户轮）；预算不足以再吃下 a3，切点停在 14
        val plan = ContextCompactor.plan(
            history = history,
            existing = existing,
            keepTail = 2,
            contextLength = 500,
            maxOutputTokens = 100
        )
        assertEquals(14, plan.cutIndex)
        assertEquals(10, plan.newlyCompacted)
        assertTrue(plan.summary.startsWith("旧摘要\n（续）新增压缩 10 条"))
        assertTrue(plan.summary.contains("用户需求「u1"))
        assertTrue(plan.summary.contains("browser.search×1"))
        assertTrue(plan.summary.contains("a3 调研结论"))
        assertTrue(plan.summaryChanged)
        assertEquals(14, plan.coveredMessages)
        assertEquals(16, plan.historySize)
        assertEquals(history.subList(14, 16), plan.messages.drop(1))
    }

    @Test
    fun `reloaded truncated history realigns covered count using totalMessages`() {
        // 原始 14 条时摘要覆盖前 10 条；重新加载只剩最近 10 条（原始下标 4..13），旧覆盖对齐为前 6 条
        val loaded = toolHistory().mapIndexed { i, m -> if (i == 0) Message.user("u0 " + "x".repeat(4000)) else m }
        val existing = StoredCompactionSummary(text = "旧摘要", coveredMessages = 10, totalMessages = 14, updatedAt = 1L)
        val plan = ContextCompactor.plan(
            history = loaded,
            existing = existing,
            keepTail = 2,
            contextLength = 500,
            maxOutputTokens = 100
        )
        // keepTail=2 → 切点 8（u2）安全
        assertEquals(8, plan.cutIndex)
        assertEquals(2, plan.newlyCompacted)
        assertTrue(plan.summary.startsWith("旧摘要\n（续）新增压缩 2 条"))
        assertTrue(plan.summary.contains("助手结论"))
        assertTrue(plan.summaryChanged)
        assertEquals(8, plan.coveredMessages)
    }

    @Test
    fun `safe boundary backtracking rechecks budget and shrinks only extra messages`() {
        val history = listOf(
            Message.user("u0"),
            Message.assistant("a0"),
            Message.user("u1 任务"),
            Message(Role.ASSISTANT, listOf(toolUse("c1"))),
            Message(Role.USER, listOf(toolResult("c1", "r1 " + "y".repeat(3000)))),
            Message(Role.ASSISTANT, listOf(toolUse("c2"))),
            Message(Role.USER, listOf(toolResult("c2", "r2 " + "z".repeat(3000)))),
            Message.assistant("final")
        )
        // 预算 1300：切点安全修正到 2 后，尾部 6 条（含两段大工具结果）→ 超出预算
        val plan = ContextCompactor.plan(history = history, keepTail = 2, contextLength = 5908, maxOutputTokens = 4096)
        assertEquals(2, plan.cutIndex)
        assertEquals(6, plan.keptMessages)
        assertEquals(1300, plan.budgetTokens)
        assertEquals(1, plan.shrunkExtraMessages)
        assertFalse(plan.overBudget)
        assertTrue("estimated=${plan.estimatedTokens} budget=${plan.budgetTokens}", plan.estimatedTokens <= plan.budgetTokens)
        // 末尾 2 条（受保护）永远原文保留
        assertEquals(history[7], plan.messages.last())
        assertEquals(history[6], plan.messages[plan.messages.size - 2])
        // 额外纳入的旧工具结果被内容级截短，但消息结构/配对不变
        val extraResult = plan.messages[1 + (4 - 2)].content.single() as ContentBlock.ToolResult
        val originalResult = history[4].content.single() as ContentBlock.ToolResult
        assertTrue(extraResult.content.length < originalResult.content.length)
        assertEquals("c1", extraResult.toolUseId)
        // 没有把切点移到任何工具结果/assistant 上
        assertTrue(ContextCompactor.isSafeBoundary(plan.messages, 1))
    }

    @Test
    fun `over budget guaranteed tail is flagged but never made unsafe`() {
        val history = listOf(
            Message.user("u0"),
            Message.assistant("a0"),
            Message.user("u1 " + "x".repeat(5000)),
            Message.assistant("a1 " + "y".repeat(5000))
        )
        val plan = ContextCompactor.plan(history = history, keepTail = 2, contextLength = 10, maxOutputTokens = 4096)
        assertTrue(plan.compacted)
        assertEquals(2, plan.cutIndex)
        assertTrue(plan.overBudget)
        assertTrue(plan.estimatedTokens > plan.budgetTokens)
        assertEquals(1024, plan.budgetTokens)
        // 末尾两条必须原文保留，不因超预算被截断
        assertEquals(history[2], plan.messages[1])
        assertEquals(history[3], plan.messages[2])
        assertEquals(0, plan.shrunkExtraMessages)
    }

    @Test
    fun `summary stays within a bounded size across repeated compactions`() {
        val existing = StoredCompactionSummary(text = "很长的旧摘要".repeat(400), coveredMessages = 0, totalMessages = 0, updatedAt = 1L)
        val plan = ContextCompactor.plan(
            history = toolHistory(),
            existing = existing,
            keepTail = 2,
            contextLength = 500,
            maxOutputTokens = 100
        )
        assertTrue(plan.summary.length <= ContextCompactor.MAX_SUMMARY_CHARS)
        assertTrue(plan.summary.startsWith("…"))
    }
}
