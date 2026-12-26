package com.cellclaw.tools

import com.cellclaw.agent.subagent.SubAgentManager
import com.cellclaw.agent.subagent.SubAgentTemplates
import com.cellclaw.agent.subagent.subAgentInfoToJson
import kotlinx.serialization.json.*
import javax.inject.Inject

class SpawnAgentTool @Inject constructor(
    private val manager: SubAgentManager
) : Tool {
    override val name = "spawn_agent"
    override val description = """Spawn a background sub-agent for long-running work and continue chatting immediately.
Templates (each fixes role prompt, model, tool whitelist, approval policy, max iterations and timeout):
${SubAgentTemplates.all.joinToString("\n") { "- ${it.id}（${it.name}）：${it.description}；工具白名单 ${it.toolWhitelist.joinToString(",")}；审批策略 ${it.approvalPolicy.wire}；最多 ${it.maxIterations} 轮；超时 ${it.timeoutSeconds}s" }}
Returns agent_id immediately. Use wait_agent(agent_id, timeout_seconds) to collect the result, list_agents to check progress, or cancel_agent to stop it."""
    override val parameters = ToolParameters(
        properties = mapOf(
            "template" to ParameterProperty("string", "Sub-agent template id", enum = SubAgentTemplates.ids()),
            "task" to ParameterProperty("string", "Self-contained task description for the sub-agent (max 4000 chars)"),
            "model" to ParameterProperty("string", "Optional model config id / modelId override; omit to follow the current default model")
        ),
        required = listOf("template", "task")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val template = params["template"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'template'")
        val task = params["task"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'task'")
        val model = params["model"]?.jsonPrimitive?.contentOrNull
        return try {
            val info = manager.spawn(template, task, model)
            ToolResult.success(buildJsonObject {
                put("agent", subAgentInfoToJson(info))
                put("note", "子代理已在后台运行，可继续对话；稍后用 wait_agent 获取结果，list_agents 查看列表，cancel_agent 取消。")
            })
        } catch (e: Exception) {
            ToolResult.error(e.message ?: "spawn_agent 失败")
        }
    }
}

class WaitAgentTool @Inject constructor(
    private val manager: SubAgentManager
) : Tool {
    override val name = "wait_agent"
    override val description = "Wait for a spawned sub-agent to finish (bounded by timeout_seconds, max 120). Returns timed_out=true and current status if still running."
    override val parameters = ToolParameters(
        properties = mapOf(
            "agent_id" to ParameterProperty("string", "Sub-agent id returned by spawn_agent"),
            "timeout_seconds" to ParameterProperty("integer", "Max seconds to wait (1-120, default 30)")
        ),
        required = listOf("agent_id")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val agentId = params["agent_id"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'agent_id'")
        val timeout = (params["timeout_seconds"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(1, 120)
        return try {
            val result = manager.waitFor(agentId, timeout)
            ToolResult.success(buildJsonObject {
                put("timed_out", result.timedOut)
                put("agent", subAgentInfoToJson(result.info))
            })
        } catch (e: Exception) {
            ToolResult.error(e.message ?: "wait_agent 失败")
        }
    }
}

class ListAgentsTool @Inject constructor(
    private val manager: SubAgentManager
) : Tool {
    override val name = "list_agents"
    override val description = "List sub-agents (running and finished) with status, result preview, steps and tools used."
    override val parameters = ToolParameters(
        properties = mapOf(
            "limit" to ParameterProperty("integer", "Max entries to return (1-50, default 20)")
        )
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val limit = (params["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 50)
        val agents = manager.list(limit)
        return ToolResult.success(buildJsonObject {
            put("running", manager.runningCount())
            put("count", agents.size)
            putJsonArray("agents") { agents.forEach { add(subAgentInfoToJson(it)) } }
            putJsonArray("templates") {
                SubAgentTemplates.all.forEach { template ->
                    add(buildJsonObject {
                        put("id", template.id)
                        put("name", template.name)
                        put("description", template.description)
                        put("max_iterations", template.maxIterations)
                        put("timeout_seconds", template.timeoutSeconds)
                        put("approval_policy", template.approvalPolicy.wire)
                    })
                }
            }
        })
    }
}

class CancelAgentTool @Inject constructor(
    private val manager: SubAgentManager
) : Tool {
    override val name = "cancel_agent"
    override val description = "Cancel a running sub-agent by agent_id. Returns the final status (cancelled or already finished)."
    override val parameters = ToolParameters(
        properties = mapOf(
            "agent_id" to ParameterProperty("string", "Sub-agent id")
        ),
        required = listOf("agent_id")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val agentId = params["agent_id"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'agent_id'")
        val info = manager.cancel(agentId) ?: return ToolResult.error("Unknown agent_id: $agentId")
        return ToolResult.success(buildJsonObject {
            put("cancelled", info.status == com.cellclaw.agent.subagent.SubAgentStatus.CANCELLED)
            put("agent", subAgentInfoToJson(info))
        })
    }
}
