package com.cellclaw.mcp

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class McpServerConfig(
    val name: String,
    val enabled: Boolean = true,
    /** http（Streamable HTTP）| sse（旧版 SSE）| stdio */
    val transport: String = "http",
    /** http / sse 端点地址 */
    val url: String = "",
    /** stdio 启动命令（含参数，支持单/双引号包裹含空格的参数） */
    val command: String = ""
)

data class McpToolDef(
    val name: String,
    val description: String,
    val inputSchema: JsonObject
)

data class McpToolCallResult(
    val content: List<JsonObject>,
    val structuredContent: JsonElement?,
    val isError: Boolean
) {
    fun text(): String = content.mapNotNull { (it["text"] as? JsonPrimitive)?.contentOrNull }.joinToString("\n")
}

enum class McpClientState(val wire: String) {
    DISCONNECTED("disconnected"),
    CONNECTING("connecting"),
    READY("ready"),
    RECONNECTING("reconnecting"),
    FAILED("failed")
}

data class McpServerStatus(
    val name: String,
    val transport: String,
    val state: McpClientState,
    val tools: Int = 0,
    val error: String? = null,
    val updatedAt: Long = 0L
)
