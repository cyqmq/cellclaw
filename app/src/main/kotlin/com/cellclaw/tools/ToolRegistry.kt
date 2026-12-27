package com.cellclaw.tools

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central registry for all available tools. Tools register themselves here
 * and the agent loop queries this to know what tools are available.
 * 线程安全：MCP 客户端会在后台线程动态注册/注销 `mcp__服务__工具`。
 */
@Singleton
class ToolRegistry @Inject constructor() {

    private val tools = ConcurrentHashMap<String, Tool>()

    fun register(tool: Tool) {
        tools[tool.name] = tool
    }

    fun register(vararg toolList: Tool) {
        toolList.forEach { register(it) }
    }

    fun unregister(name: String): Boolean = tools.remove(name) != null

    /** 用给定工具整体替换某个前缀（如 `mcp__服务__`）下的动态工具；传入空列表即注销该服务全部工具。 */
    fun replaceWithPrefix(prefix: String, newTools: List<Tool>) {
        tools.keys.filter { it.startsWith(prefix) }.forEach { tools.remove(it) }
        newTools.forEach { tools[it.name] = it }
    }

    fun get(name: String): Tool? = tools[name]

    fun all(): List<Tool> = tools.values.toList()

    fun names(): Set<String> = tools.keys.toSet()

    /** Convert all registered tools to the format needed by AI provider APIs */
    fun toApiSchema(): List<ToolApiDefinition> = toApiSchema(all())

    /** Convert the given (e.g. runtime-available) tools to the format needed by AI provider APIs */
    fun toApiSchema(tools: List<Tool>): List<ToolApiDefinition> = tools.map { tool ->
        ToolApiDefinition(
            name = tool.name,
            description = tool.description,
            inputSchema = tool.parameters
        )
    }
}

data class ToolApiDefinition(
    val name: String,
    val description: String,
    val inputSchema: ToolParameters
)
