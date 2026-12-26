package com.cellclaw.security

import com.cellclaw.provider.CompletionRequest
import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlinx.serialization.json.*
import java.net.URI

object LocalEndpoint {
    private val privatePrefixes = listOf("127.", "10.", "192.168.", "169.254.")

    fun isLocal(baseUrl: String): Boolean {
        val host = runCatching { URI(baseUrl.trim()).host }.getOrNull()?.lowercase() ?: return false
        if (host == "localhost" || host == "::1" || host == "0.0.0.0" || host == "10.0.2.2") return true
        if (host.endsWith(".local")) return true
        if (privatePrefixes.any { host.startsWith(it) }) return true
        if (host.startsWith("172.")) {
            val second = host.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        return false
    }
}

/**
 * 云端请求前的最后一道过滤：所有文本字段统一 Redaction；敏感记忆/知识在更早阶段已被排除。
 */
object CloudRequestSanitizer {

    fun sanitize(request: CompletionRequest): CompletionRequest {
        return request.copy(
            systemPrompt = Redaction.redact(request.systemPrompt),
            messages = request.messages.map { message ->
                message.copy(content = message.content.map { block ->
                    when (block) {
                        is ContentBlock.Text -> block.copy(text = Redaction.redact(block.text))
                        is ContentBlock.ToolResult -> block.copy(content = Redaction.redact(block.content))
                        is ContentBlock.ToolUse -> block.copy(input = redactJson(block.input) as JsonObject)
                        is ContentBlock.Image -> block
                    }
                })
            }
        )
    }

    fun sanitize(message: Message): Message =
        sanitize(CompletionRequest(systemPrompt = "", messages = listOf(message))).messages.first()

    fun redactJson(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (_, value) -> redactJson(value) })
        is JsonArray -> JsonArray(element.map { redactJson(it) })
        is JsonPrimitive -> if (element.isString) JsonPrimitive(Redaction.redact(element.content)) else element
        else -> element
    }

    /** 只检查当前用户轮（最后一条普通用户文本及其后的内容）是否含敏感原文，避免历史消息让每轮都被强制本地化。 */
    fun latestTurnContainsSensitive(messages: List<Message>): Boolean {
        val start = messages.indexOfLast { msg ->
            msg.role == Role.USER && msg.content.any { it is ContentBlock.Text }
        }
        if (start < 0) return false
        for (msg in messages.subList(start, messages.size)) {
            for (block in msg.content) {
                val text = when (block) {
                    is ContentBlock.Text -> if (block.thought) "" else block.text
                    is ContentBlock.ToolResult -> block.content
                    is ContentBlock.ToolUse -> block.input.toString()
                    is ContentBlock.Image -> ""
                }
                if (Redaction.containsSensitive(text)) return true
            }
        }
        return false
    }
}
