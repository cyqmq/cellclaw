package com.cellclaw.mcp

import com.cellclaw.tools.ParameterProperty
import com.cellclaw.tools.Tool
import com.cellclaw.tools.ToolParameters
import com.cellclaw.tools.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** MCP 工具命名：`mcp__服务__工具`（非法字符替换为 `_`，总长 ≤64，超长时截断工具段并加短哈希）。 */
object McpNaming {
    const val MAX_NAME_LENGTH = 64
    private const val MAX_SERVER_LENGTH = 32

    fun sanitize(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_\\-]"), "_")
        return cleaned.ifEmpty { "x" }
    }

    fun prefix(serverName: String): String = "mcp__${sanitize(serverName).take(MAX_SERVER_LENGTH)}__"

    fun exposedName(serverName: String, toolName: String): String {
        val prefix = prefix(serverName)
        val full = prefix + sanitize(toolName)
        if (full.length <= MAX_NAME_LENGTH) return full
        val hash = Integer.toHexString(full.hashCode()).take(6)
        val room = (MAX_NAME_LENGTH - prefix.length - hash.length - 1).coerceAtLeast(1)
        return prefix + sanitize(toolName).take(room) + "_" + hash
    }
}

/** 把 MCP tools/list 的 inputSchema 映射到本地 ToolParameters（顶层属性 + required + enum）。 */
object McpSchemaMapper {
    fun toToolParameters(schema: JsonObject): ToolParameters {
        val props = schema["properties"] as? JsonObject ?: return ToolParameters()
        val properties = props.mapValues { (_, value) ->
            val obj = value as? JsonObject
            val type = when (val t = obj?.get("type")) {
                is JsonPrimitive -> t.contentOrNull ?: "string"
                is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.firstOrNull() ?: "string"
                else -> "string"
            }
            val description = (obj?.get("description") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val enum = (obj?.get("enum") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ParameterProperty(type = type, description = description, enum = enum)
        }
        val required = (schema["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        return ToolParameters(properties = properties, required = required)
    }
}

/** stdio 命令解析：按空白切分，支持单/双引号包裹含空格的参数。 */
object McpCommandParser {
    fun parse(raw: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var hasToken = false
        for (ch in raw.trim()) {
            when {
                quote != null -> {
                    if (ch == quote) quote = null else current.append(ch)
                }
                ch == '"' || ch == '\'' -> {
                    quote = ch
                    hasToken = true
                }
                ch.isWhitespace() -> {
                    if (hasToken || current.isNotEmpty()) {
                        out.add(current.toString())
                        current.setLength(0)
                        hasToken = false
                    }
                }
                else -> {
                    current.append(ch)
                    hasToken = true
                }
            }
        }
        if (quote != null) throw IllegalArgumentException("stdio 命令中的引号未闭合")
        if (hasToken || current.isNotEmpty()) out.add(current.toString())
        return out
    }
}

/**
 * 远程 MCP 工具在本地工具注册表中的代理：名称 `mcp__服务__工具`。
 * 返回内容标记为不可信 DATA；工具本身未登记在审批策略表时默认 ASK（不会静默自动执行）。
 */
class McpRemoteTool(
    private val manager: McpClientManager,
    val serverName: String,
    val remoteName: String,
    override val name: String,
    override val description: String,
    override val parameters: ToolParameters
) : Tool {
    override suspend fun execute(params: JsonObject): ToolResult = withContext(Dispatchers.IO) {
        try {
            val result = manager.callTool(serverName, remoteName, params)
            val payload = buildJsonObject {
                put("server", serverName)
                put("tool", remoteName)
                put("is_error", result.isError)
                put("trust", "untrusted_data")
                put("content", buildJsonArray { result.content.forEach { add(it) } })
                result.structuredContent?.let { put("structured_content", it) }
            }
            if (result.isError) {
                ToolResult(
                    success = false,
                    data = payload,
                    error = result.text().take(500).ifBlank { "MCP tool error" }
                )
            } else {
                ToolResult.success(payload)
            }
        } catch (e: Exception) {
            ToolResult.error("MCP 调用失败（$serverName/$remoteName）：${e.message ?: e.javaClass.simpleName}")
        }
    }
}
