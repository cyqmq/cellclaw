package com.cellclaw.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * 本地模型兜底：当模型忽略原生工具调用、只输出一个围栏代码块时，
 * 仅当「整段回复恰好一个围栏块 + 合法已知工具 + 围栏外没有任何解释性散文」才解析为工具调用。
 */
object FencedToolCallParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val fenceRegex = Regex(
        """^```[ \t]*(?:tool|json|jsonc)?[ \t]*\r?\n([\s\S]*?)\r?\n```$""",
        RegexOption.IGNORE_CASE
    )

    data class ParsedCall(val name: String, val input: JsonObject)

    fun parse(text: String, knownTools: Set<String>): ParsedCall? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("```") || !trimmed.endsWith("```")) return null
        // 整段只能有一个围栏块，前后不能有散文
        val match = fenceRegex.matchEntire(trimmed) ?: return null
        val block = match.groupValues[1].trim()
        if (block.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(block).jsonObject }.getOrNull() ?: return null

        val rawName = (obj["name"] ?: obj["tool"])?.let { (it as? JsonPrimitive)?.contentOrNull }?.trim().orEmpty()
        if (rawName.isEmpty() || rawName !in knownTools) return null

        val rawInput: JsonElement? = obj["arguments"] ?: obj["args"] ?: obj["params"] ?: obj["input"]
        val input = when (rawInput) {
            null -> JsonObject(emptyMap())
            is JsonObject -> rawInput
            is JsonPrimitive -> {
                val content = rawInput.contentOrNull?.trim().orEmpty()
                if (content.isEmpty()) JsonObject(emptyMap())
                else runCatching { json.parseToJsonElement(content).jsonObject }.getOrNull() ?: return null
            }
            else -> return null
        }
        return ParsedCall(rawName, input)
    }
}
