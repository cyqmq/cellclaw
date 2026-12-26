package com.cellclaw.provider

import com.cellclaw.tools.ToolApiDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

import java.util.concurrent.TimeUnit
import javax.inject.Inject

class AnthropicProvider @Inject constructor() : Provider {

    override val name = "anthropic"

    private var apiKey: String = ""
    private var model: String = DEFAULT_MODEL

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun configure(apiKey: String, model: String = DEFAULT_MODEL) {
        this.apiKey = apiKey
        this.model = model
    }

    override suspend fun complete(request: CompletionRequest): CompletionResponse =
        withContext(Dispatchers.IO) {
            val body = buildRequestBody(request, stream = false)
            val httpRequest = buildHttpRequest(body)
            val response = client.newCall(httpRequest).execute()
            val responseBody = response.body?.string()
                ?: throw ProviderException("Empty response body")

            if (!response.isSuccessful) {
                throw ProviderException("API error ${response.code}: $responseBody")
            }

            parseCompletionResponse(json.parseToJsonElement(responseBody).jsonObject)
        }

    private class StreamBlock(val type: String) {
        var id: String = ""
        var name: String = ""
        val text = StringBuilder()
        val thinking = StringBuilder()
        val signature = StringBuilder()
        val input = StringBuilder()
    }

    override fun stream(request: CompletionRequest): Flow<StreamEvent> = flow {
        val body = buildRequestBody(request, stream = true)
        val httpRequest = buildHttpRequest(body)
        val call = client.newCall(httpRequest)
        var response: okhttp3.Response? = null
        try {
            response = call.execute()
            parseRateLimitInfo(response.headers)?.let { info ->
                emit(StreamEvent.RateLimitHeaders(info))
            }
            if (!response.isSuccessful) {
                val errorBody = response.body?.string() ?: "Unknown error"
                emit(StreamEvent.Error("API error ${response.code}: $errorBody"))
                return@flow
            }

            val reader = response.body?.byteStream()?.bufferedReader()
                ?: throw ProviderException("Empty response stream")

            val blocksByIndex = sortedMapOf<Int, StreamBlock>()
            var stopReason = StopReason.END_TURN
            var usage: Usage? = null

            try {
                var sseEvent = ""
                val sseData = StringBuilder()
                while (true) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("event:") -> sseEvent = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> {
                            if (sseData.isNotEmpty()) sseData.append("\n")
                            sseData.append(line.removePrefix("data:").trim())
                        }
                        line.isBlank() -> {
                            if (sseEvent.isNotEmpty() && sseData.isNotEmpty()) {
                                val data = sseData.toString()
                                val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull()
                                if (obj != null) {
                                    when (sseEvent) {
                                        "content_block_start" -> {
                                            val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                                            val cb = obj["content_block"]?.jsonObject
                                            val type = cb?.get("type")?.jsonPrimitive?.content ?: "text"
                                            val block = StreamBlock(type)
                                            if (type == "tool_use") {
                                                block.id = cb?.get("id")?.jsonPrimitive?.content ?: ""
                                                block.name = cb?.get("name")?.jsonPrimitive?.content ?: ""
                                                emit(StreamEvent.ToolUseStart(block.id, block.name))
                                            } else if (type == "thinking") {
                                                block.thinking.append(cb?.get("thinking")?.jsonPrimitive?.content ?: "")
                                            } else if (type == "text") {
                                                block.text.append(cb?.get("text")?.jsonPrimitive?.content ?: "")
                                            }
                                            blocksByIndex[index] = block
                                        }
                                        "content_block_delta" -> {
                                            val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                                            val block = blocksByIndex[index] ?: StreamBlock("text").also { blocksByIndex[index] = it }
                                            val delta = obj["delta"]?.jsonObject
                                            if (delta != null) {
                                                when (delta["type"]?.jsonPrimitive?.content) {
                                                    "text_delta" -> {
                                                        val text = delta["text"]?.jsonPrimitive?.content ?: ""
                                                        block.text.append(text)
                                                        if (text.isNotEmpty()) emit(StreamEvent.TextDelta(text))
                                                    }
                                                    "thinking_delta" -> {
                                                        block.thinking.append(delta["thinking"]?.jsonPrimitive?.content ?: "")
                                                    }
                                                    "signature_delta" -> {
                                                        block.signature.append(delta["signature"]?.jsonPrimitive?.content ?: "")
                                                    }
                                                    "input_json_delta" -> {
                                                        val partial = delta["partial_json"]?.jsonPrimitive?.content ?: ""
                                                        block.input.append(partial)
                                                        if (partial.isNotEmpty()) emit(StreamEvent.ToolUseInputDelta(partial))
                                                    }
                                                }
                                            }
                                        }
                                        "message_delta" -> {
                                            val delta = obj["delta"]?.jsonObject
                                            val reason = delta?.get("stop_reason")?.jsonPrimitive?.content
                                            stopReason = when (reason) {
                                                "tool_use" -> StopReason.TOOL_USE
                                                "max_tokens" -> StopReason.MAX_TOKENS
                                                else -> StopReason.END_TURN
                                            }
                                            obj["usage"]?.jsonObject?.let { u ->
                                                usage = Usage(
                                                    inputTokens = u["input_tokens"]?.jsonPrimitive?.intOrNull ?: 0,
                                                    outputTokens = u["output_tokens"]?.jsonPrimitive?.intOrNull ?: 0
                                                )
                                            }
                                        }
                                        "message_stop" -> {
                                            val contentBlocks = mutableListOf<ContentBlock>()
                                            for (block in blocksByIndex.values) {
                                                when (block.type) {
                                                    "thinking" -> {
                                                        contentBlocks.add(ContentBlock.Text(
                                                            text = block.thinking.toString(),
                                                            thoughtSignature = block.signature.toString().ifBlank { null },
                                                            thought = true
                                                        ))
                                                    }
                                                    "text" -> {
                                                        if (block.text.isNotEmpty()) {
                                                            contentBlocks.add(ContentBlock.Text(block.text.toString()))
                                                        }
                                                    }
                                                    "tool_use" -> {
                                                        val inputJson = runCatching {
                                                            json.parseToJsonElement(block.input.toString().ifBlank { "{}" }).jsonObject
                                                        }.getOrDefault(JsonObject(emptyMap()))
                                                        contentBlocks.add(ContentBlock.ToolUse(block.id, block.name, inputJson))
                                                    }
                                                }
                                            }
                                            if (contentBlocks.any { it is ContentBlock.ToolUse }) {
                                                stopReason = StopReason.TOOL_USE
                                            }
                                            emit(StreamEvent.Complete(CompletionResponse(contentBlocks, stopReason, usage)))
                                        }
                                        "error" -> {
                                            val error = obj["error"]?.jsonObject
                                            val message = error?.get("message")?.jsonPrimitive?.content ?: data
                                            emit(StreamEvent.Error(message))
                                        }
                                    }
                                }
                                sseEvent = ""
                                sseData.clear()
                            }
                        }
                    }
                }
            } finally {
                reader.close()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            call.cancel()
            throw e
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                emit(StreamEvent.Error(e.message ?: "Unknown stream error"))
            }
        } finally {
            call.cancel()
            response?.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun buildRequestBody(request: CompletionRequest, stream: Boolean): String {
        val messagesArray = buildJsonArray {
            for (msg in request.messages) {
                add(buildJsonObject {
                    put("role", msg.role.name.lowercase())
                    putJsonArray("content") {
                        for (block in msg.content) {
                            add(contentBlockToJson(block))
                        }
                    }
                })
            }
        }

        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", request.maxTokens)
            put("system", request.systemPrompt)
            put("messages", messagesArray)
            if (stream) put("stream", true)

            // Enable extended thinking
            putJsonObject("thinking") {
                put("type", "enabled")
                put("budget_tokens", request.maxTokens.coerceAtMost(8000))
            }

            if (request.tools.isNotEmpty()) {
                put("tools", ToolSchema.toAnthropicFormat(request.tools))
            }
        }

        return json.encodeToString(JsonObject.serializer(), body)
    }

    private fun contentBlockToJson(block: ContentBlock): JsonObject = when (block) {
        is ContentBlock.Text -> if (block.thought) {
            buildJsonObject {
                put("type", "thinking")
                put("thinking", block.text)
                block.thoughtSignature?.let { put("signature", it) }
            }
        } else {
            buildJsonObject {
                put("type", "text")
                put("text", block.text)
            }
        }
        is ContentBlock.ToolUse -> buildJsonObject {
            put("type", "tool_use")
            put("id", block.id)
            put("name", block.name)
            put("input", block.input)
        }
        is ContentBlock.ToolResult -> buildJsonObject {
            put("type", "tool_result")
            put("tool_use_id", block.toolUseId)
            put("content", block.content)
            if (block.isError) put("is_error", true)
        }
        is ContentBlock.Image -> buildJsonObject {
            put("type", "image")
            putJsonObject("source") {
                put("type", "base64")
                put("media_type", block.mediaType)
                put("data", block.base64Data)
            }
        }
    }

    private fun buildHttpRequest(body: String): Request = Request.Builder()
        .url(API_URL)
        .addHeader("x-api-key", apiKey)
        .addHeader("anthropic-version", API_VERSION)
        .addHeader("content-type", "application/json")
        .post(body.toRequestBody("application/json".toMediaType()))
        .build()

    private fun parseCompletionResponse(obj: JsonObject): CompletionResponse {
        val contentArray = obj["content"]?.jsonArray ?: JsonArray(emptyList())
        val blocks = contentArray.map { element ->
            val block = element.jsonObject
            when (block["type"]?.jsonPrimitive?.content) {
                "thinking" -> ContentBlock.Text(
                    text = block["thinking"]?.jsonPrimitive?.content ?: "",
                    thoughtSignature = block["signature"]?.jsonPrimitive?.content,
                    thought = true
                )
                "text" -> ContentBlock.Text(
                    block["text"]?.jsonPrimitive?.content ?: ""
                )
                "tool_use" -> ContentBlock.ToolUse(
                    id = block["id"]?.jsonPrimitive?.content ?: "",
                    name = block["name"]?.jsonPrimitive?.content ?: "",
                    input = block["input"]?.jsonObject ?: JsonObject(emptyMap())
                )
                else -> ContentBlock.Text("")
            }
        }

        val stopReason = when (obj["stop_reason"]?.jsonPrimitive?.content) {
            "tool_use" -> StopReason.TOOL_USE
            "max_tokens" -> StopReason.MAX_TOKENS
            else -> StopReason.END_TURN
        }

        val usageObj = obj["usage"]?.jsonObject
        val usage = usageObj?.let {
            Usage(
                inputTokens = it["input_tokens"]?.jsonPrimitive?.int ?: 0,
                outputTokens = it["output_tokens"]?.jsonPrimitive?.int ?: 0
            )
        }

        return CompletionResponse(blocks, stopReason, usage)
    }

    companion object {
        const val API_URL = "https://api.anthropic.com/v1/messages"
        const val API_VERSION = "2025-04-14"
        const val DEFAULT_MODEL = "claude-sonnet-4-6"
    }
}

class ProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)
