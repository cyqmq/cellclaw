package com.cellclaw.provider

import com.cellclaw.tools.ToolApiDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Abstraction over cloud AI providers (Anthropic, OpenAI, Google, etc.)
 */
interface Provider {
    val name: String

    /** Send a message and get a complete response (non-streaming) */
    suspend fun complete(request: CompletionRequest): CompletionResponse

    /** Send a message and get a streaming response */
    fun stream(request: CompletionRequest): Flow<StreamEvent>
}

data class CompletionRequest(
    val systemPrompt: String,
    val messages: List<Message>,
    val tools: List<ToolApiDefinition> = emptyList(),
    val maxTokens: Int = 4096
)

@Serializable
data class Message(
    val role: Role,
    val content: List<ContentBlock>
) {
    companion object {
        fun user(text: String) = Message(Role.USER, listOf(ContentBlock.Text(text)))
        fun assistant(text: String) = Message(Role.ASSISTANT, listOf(ContentBlock.Text(text)))
        fun toolResult(toolUseId: String, result: String) = Message(
            Role.USER,
            listOf(ContentBlock.ToolResult(toolUseId, result))
        )
    }
}

@Serializable
enum class Role {
    USER, ASSISTANT
}

@Serializable
sealed class ContentBlock {
    @Serializable
    data class Text(
        val text: String,
        val thoughtSignature: String? = null,
        val thought: Boolean = false
    ) : ContentBlock()

    @Serializable
    data class ToolUse(
        val id: String,
        val name: String,
        val input: JsonObject,
        val thoughtSignature: String? = null
    ) : ContentBlock()

    @Serializable
    data class ToolResult(
        val toolUseId: String,
        val content: String,
        val isError: Boolean = false
    ) : ContentBlock()

    @Serializable
    data class Image(
        val base64Data: String,
        val mediaType: String = "image/png"
    ) : ContentBlock()
}

@Serializable
data class CompletionResponse(
    val content: List<ContentBlock>,
    val stopReason: StopReason,
    val usage: Usage? = null
)

@Serializable
enum class StopReason {
    END_TURN, TOOL_USE, MAX_TOKENS, ERROR
}

@Serializable
data class Usage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

sealed class StreamEvent {
    data class TextDelta(val text: String) : StreamEvent()
    data class ToolUseStart(val id: String, val name: String) : StreamEvent()
    data class ToolUseInputDelta(val delta: String) : StreamEvent()
    data class RateLimitHeaders(val info: RateLimitInfo) : StreamEvent()
    data class Complete(val response: CompletionResponse) : StreamEvent()
    data class Error(val message: String) : StreamEvent()
}

data class RateLimitInfo(
    val limit: Int? = null,
    val remaining: Int? = null,
    val resetAtMs: Long? = null,
    val retryAfterSeconds: Long? = null
)

/** 解析供应商限速响应头：兼容数值秒、epoch 秒与 OpenAI 的 1s / 6m0s 持续时间格式。 */
fun parseRateLimitInfo(headers: okhttp3.Headers, now: Long = System.currentTimeMillis()): RateLimitInfo? {
    val limit = headers["x-ratelimit-limit"]?.trim()?.toIntOrNull()
        ?: headers["x-ratelimit-limit-requests"]?.trim()?.toIntOrNull()
    val remaining = headers["x-ratelimit-remaining"]?.trim()?.toIntOrNull()
        ?: headers["x-ratelimit-remaining-requests"]?.trim()?.toIntOrNull()
    val resetAt = (headers["x-ratelimit-reset"] ?: headers["x-ratelimit-reset-requests"])
        ?.let { parseResetTimeMs(it, now) }
    val retryAfter = headers["retry-after"]?.let { parseRetryAfterSeconds(it, now) }
        ?: headers["retry-after-ms"]?.trim()?.toLongOrNull()?.let { ((it + 999) / 1000).coerceAtLeast(1) }
    if (limit == null && remaining == null && resetAt == null && retryAfter == null) return null
    return RateLimitInfo(limit, remaining, resetAt, retryAfter)
}

private fun parseRetryAfterSeconds(raw: String, now: Long): Long? {
    val trimmed = raw.trim()
    trimmed.toLongOrNull()?.let { return it.coerceAtLeast(0) }
    // 兼容 HTTP-date 格式的 Retry-After
    return runCatching {
        val date = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
            .parse(trimmed)
        ((date.time - now) / 1000).coerceAtLeast(0)
    }.getOrNull()
}

private fun parseResetTimeMs(raw: String, now: Long): Long? {
    val trimmed = raw.trim().lowercase()
    trimmed.toDoubleOrNull()?.let { value ->
        return if (value > 1_000_000_000) (value * 1000).toLong() else now + (value * 1000).toLong()
    }
    val match = Regex("""^(?:(\d+(?:\.\d+)?)h)?(?:(\d+(?:\.\d+)?)m)?(?:(\d+(?:\.\d+)?)s)?(?:(\d+)ms)?$""")
        .matchEntire(trimmed) ?: return null
    var totalMs = 0.0
    match.groupValues[1].toDoubleOrNull()?.let { totalMs += it * 3_600_000 }
    match.groupValues[2].toDoubleOrNull()?.let { totalMs += it * 60_000 }
    match.groupValues[3].toDoubleOrNull()?.let { totalMs += it * 1000 }
    match.groupValues[4].toLongOrNull()?.let { totalMs += it }
    if (totalMs <= 0.0) return null
    return now + totalMs.toLong()
}
