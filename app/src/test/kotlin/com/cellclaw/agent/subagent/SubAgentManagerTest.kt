package com.cellclaw.agent.subagent

import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.ToolApprovalPolicy
import com.cellclaw.provider.CompletionResponse
import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.StopReason
import com.cellclaw.tools.ParameterProperty
import com.cellclaw.tools.Tool
import com.cellclaw.tools.ToolApiDefinition
import com.cellclaw.tools.ToolParameters
import com.cellclaw.tools.ToolRegistry
import com.cellclaw.tools.ToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubAgentManagerTest {

    private fun fakeTool(name: String, handler: (JsonObject) -> ToolResult = { ToolResult.success(buildJsonObject { put("ok", true) }) }) =
        object : Tool {
            override val name = name
            override val description = "fake $name"
            override val parameters = ToolParameters(
                properties = mapOf("q" to ParameterProperty("string", "query")),
                required = emptyList()
            )
            var calls = 0
            override suspend fun execute(params: JsonObject): ToolResult {
                calls++
                return handler(params)
            }
        }

    private fun textResponse(text: String) = SubAgentLlmResult(
        CompletionResponse(listOf(ContentBlock.Text(text)), StopReason.END_TURN)
    )

    private fun toolResponse(vararg calls: ContentBlock.ToolUse) = SubAgentLlmResult(
        CompletionResponse(calls.toList(), StopReason.TOOL_USE)
    )

    private fun registry(vararg tools: Tool) = ToolRegistry().apply { register(*tools) }

    @Test
    fun `spawn returns immediately and wait collects sub-agent result after tool loop`() = runTest {
        val knowledge = fakeTool("knowledge.search") { ToolResult.success(buildJsonObject { put("answer", "42") }) }
        val browser = fakeTool("browser.search")
        var llmCalls = 0
        val seenMessages = mutableListOf<List<Message>>()
        val seenToolNames = mutableListOf<List<String>>()
        val llm = SubAgentLlm { _, _, messages, tools ->
            llmCalls++
            seenMessages += messages
            seenToolNames += tools.map { it.name }
            if (llmCalls == 1) {
                toolResponse(ContentBlock.ToolUse("c1", "knowledge.search", buildJsonObject { put("q", "生命宇宙及一切的答案") }))
            } else {
                textResponse("结论：答案是 42")
            }
        }
        val notified = mutableListOf<SubAgentInfo>()
        val manager = SubAgentManager(llm, registry(knowledge, browser), AutonomyPolicy(), { notified += it }, this)

        val spawned = manager.spawn("assistant", "查一下 42 是什么")
        assertEquals(SubAgentStatus.RUNNING, spawned.status)
        assertTrue(spawned.id.startsWith("sub_"))
        assertEquals(0, llmCalls) // spawn 立即返回，长活转后台

        val waited = manager.waitFor(spawned.id, timeoutSeconds = 10)
        assertFalse(waited.timedOut)
        assertEquals(SubAgentStatus.COMPLETED, waited.info.status)
        assertEquals("结论：答案是 42", waited.info.result)
        assertEquals(2, waited.info.steps)
        assertEquals(listOf("knowledge.search"), waited.info.toolsUsed)
        assertEquals(1, knowledge.calls)
        assertEquals(0, browser.calls)
        assertEquals(1, notified.size)
        assertEquals(spawned.id, notified.single().id)
        // 可用工具受模板白名单约束（只注册了 2 个）
        assertEquals(setOf("knowledge.search", "browser.search"), seenToolNames.first().toSet())
        // 第二次调用前，工具结果已作为 DATA 栅栏后的 tool_result 消息追加
        val toolMsg = seenMessages[1].last()
        val result = toolMsg.content.filterIsInstance<ContentBlock.ToolResult>().single()
        assertTrue(result.content.contains("DATA"))
        assertTrue(result.content.contains("42"))
        assertFalse(result.isError)
        // 已结束的子代理再次 wait 立即返回
        val again = manager.waitFor(spawned.id, 5)
        assertFalse(again.timedOut)
        assertEquals(SubAgentStatus.COMPLETED, again.info.status)
    }

    @Test
    fun `safe-only policy hides and rejects whitelisted tools that require approval`() = runTest {
        val sms = fakeTool("sms.send")
        val knowledge = fakeTool("knowledge.search")
        val browser = fakeTool("browser.search")
        var llmCalls = 0
        val seenMessages = mutableListOf<List<Message>>()
        val offered = mutableListOf<List<String>>()
        val llm = SubAgentLlm { _, _, messages, tools ->
            llmCalls++
            seenMessages += messages
            offered += tools.map { it.name }
            if (llmCalls == 1) {
                toolResponse(ContentBlock.ToolUse("c1", "knowledge.search", buildJsonObject { put("q", "x") }))
            } else {
                textResponse("该工具暂不可用，直接回答")
            }
        }
        // 用户把 knowledge.search 标成需要审批：SAFE_ONLY 模板不得静默放行，也不应再把它提供给模型
        val policy = AutonomyPolicy().apply { setPolicy("knowledge.search", ToolApprovalPolicy.ASK) }
        val manager = SubAgentManager(llm, registry(sms, knowledge, browser), policy, SubAgentResultNotifier.NONE, this)

        val info = manager.spawn("assistant", "查资料")
        val result = manager.waitFor(info.id, 10)
        assertEquals(SubAgentStatus.COMPLETED, result.info.status)
        assertEquals(listOf("browser.search"), offered.first())
        // 即使模型硬要调用，也不会执行
        assertEquals(0, knowledge.calls)
        val denied = seenMessages[1].last().content.filterIsInstance<ContentBlock.ToolResult>().single()
        assertTrue(denied.isError)
        assertTrue(denied.content.contains("tool_not_allowed"))
        assertTrue(result.info.toolsUsed.isEmpty())
    }

    @Test
    fun `timeout marks sub-agent timed_out`() = runTest {
        val llm = SubAgentLlm { _, _, _, _ ->
            delay(200_000)
            textResponse("too late")
        }
        val manager = SubAgentManager(llm, registry(), AutonomyPolicy(), SubAgentResultNotifier.NONE, this)
        val info = manager.spawn("assistant", "慢任务")
        runCurrent()
        advanceTimeBy(121_000)
        runCurrent()
        val current = manager.get(info.id)
        assertNotNull(current)
        assertEquals(SubAgentStatus.TIMED_OUT, current!!.status)
        assertTrue(current.error!!.contains("超时"))
    }

    @Test
    fun `cancel stops a running sub-agent and is reported in wait and list`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val llm = SubAgentLlm { _, _, _, _ ->
            gate.await()
            textResponse("never")
        }
        val manager = SubAgentManager(llm, registry(), AutonomyPolicy(), SubAgentResultNotifier.NONE, this)
        val first = manager.spawn("researcher", "任务 A")
        val second = manager.spawn("organizer", "任务 B")
        runCurrent()
        assertEquals(2, manager.runningCount())
        val cancelled = manager.cancel(first.id)
        assertEquals(SubAgentStatus.CANCELLED, cancelled?.status)
        assertEquals(1, manager.runningCount())
        val waited = manager.waitFor(first.id, 5)
        assertFalse(waited.timedOut)
        assertEquals(SubAgentStatus.CANCELLED, waited.info.status)

        val listed = manager.list()
        assertEquals(2, listed.size)
        assertEquals(setOf(first.id, second.id), listed.map { it.id }.toSet())
        assertTrue(listed.first { it.id == second.id }.running)
        // 未知 id
        assertTrue(runCatching { manager.waitFor("sub_missing", 1) }.isFailure)
        assertTrue(manager.cancel("sub_missing") == null)
    }

    @Test
    fun `spawn validates template task and concurrency limit`() = runTest {
        val llm = SubAgentLlm { _, _, _, _ ->
            awaitCancellation()
        }
        val manager = SubAgentManager(llm, registry(), AutonomyPolicy(), SubAgentResultNotifier.NONE, this)
        assertTrue(runCatching { manager.spawn("nope", "task") }.isFailure)
        assertTrue(runCatching { manager.spawn("assistant", "   ") }.isFailure)
        assertTrue(runCatching { manager.spawn("assistant", "x".repeat(5000)) }.isFailure)

        val ids = (1..SubAgentManager.MAX_CONCURRENT).map { manager.spawn("assistant", "task $it").id }
        assertEquals(SubAgentManager.MAX_CONCURRENT, manager.runningCount())
        val error = runCatching { manager.spawn("assistant", "one more") }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        ids.forEach { manager.cancel(it) }
        runCurrent()
        assertEquals(0, manager.runningCount())
        assertTrue(SubAgentTemplates.find("assistant") != null)
        assertTrue(SubAgentTemplates.find("RESEARCHER") != null)
        assertEquals(listOf("assistant", "researcher", "organizer"), SubAgentTemplates.ids())
    }

    @Test
    fun `failed llm call marks sub-agent failed with error`() = runTest {
        val llm = SubAgentLlm { _, _, _, _ -> throw IllegalStateException("provider down") }
        val notified = mutableListOf<SubAgentInfo>()
        val manager = SubAgentManager(llm, registry(), AutonomyPolicy(), { notified += it }, this)
        val info = manager.spawn("assistant", "任务")
        val waited = manager.waitFor(info.id, 5)
        assertEquals(SubAgentStatus.FAILED, waited.info.status)
        assertTrue(waited.info.error!!.contains("provider down"))
        assertEquals(1, notified.size)
        assertEquals(SubAgentStatus.FAILED, notified.single().status)
    }
}
