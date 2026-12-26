package com.cellclaw.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

internal data class OpenAiPayload(
    val body: String,
    val toolNameMap: Map<String, String>
)

/**
 * OpenAI 兼容协议（OpenAI / OpenRouter / 国内厂商 / 自定义中转）的统一实现：
 * - 请求体与工具 schema 只维护一份
 * - complete() 非流式
 * - stream() 使用真实 SSE 流，支持 content 与 tool_calls 增量
 */
internal object OpenAiCompatibleSupport {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun buildPayload(model: String, request: CompletionRequest, stream: Boolean): OpenAiPayload {
        val toolNameMap = mutableMapOf<String, String>()
        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", request.systemPrompt)
            })
            for (msg in request.messages) addMessage(msg)
        }

        val body = json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("model", model)
            put("messages", messages)
            put("max_tokens", request.maxTokens)
            if (stream) put("stream", true)
            if (request.tools.isNotEmpty()) {
                put("tools", ToolSchema.toOpenAIFormat(request.tools, toolNameMap))
            }
        })
        return OpenAiPayload(body, toolNameMap)
    }

    private fun JsonArrayBuilder.addMessage(msg: Message) {
        val toolResults = msg.content.filterIsInstance<ContentBlock.ToolResult>()
        val toolCalls = msg.content.filterIsInstance<ContentBlock.ToolUse>()

        if (toolResults.isNotEmpty()) {
            for (result in toolResults) {
                add(buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", result.toolUseId)
                    put("content", result.content)
                })
            }
        } else if (toolCalls.isNotEmpty()) {
            add(buildJsonObject {
                put("role", "assistant")
                val textContent = msg.content.filterIsInstance<ContentBlock.Text>()
                    .joinToString("") { it.text }
                if (textContent.isNotBlank()) put("content", textContent) else put("content", JsonNull)
                putJsonArray("tool_calls") {
                    for (call in toolCalls) {
                        add(buildJsonObject {
                            put("id", call.id)
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", ToolSchema.sanitizeName(call.name))
                                put("arguments", json.encodeToString(JsonObject.serializer(), call.input))
                            }
                        })
                    }
                }
            })
        } else {
            add(buildJsonObject {
                put("role", msg.role.name.lowercase())
                val hasImages = msg.content.any { it is ContentBlock.Image }
                if (hasImages) {
                    putJsonArray("content") {
                        for (block in msg.content) {
                            when (block) {
                                is ContentBlock.Text -> add(buildJsonObject {
                                    put("type", "text")
                                    put("text", block.text)
                                })
                                is ContentBlock.Image -> add(buildJsonObject {
                                    put("type", "image_url")
                                    putJsonObject("image_url") {
                                        put("url", "data:${block.mediaType};base64,${block.base64Data}")
                                    }
                                })
                                else -> {}
                            }
                        }
                    }
                } else {
                    put("content", msg.content.filterIsInstance<ContentBlock.Text>().joinToString("") { it.text })
                }
            })
        }
    }

    private fun buildHttpRequest(url: String, apiKey: String, payload: OpenAiPayload): Request =
        Request.Builder()
            .url(url)
            .apply { if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey") }
            .addHeader("Content-Type", "application/json")
            .post(payload.body.toRequestBody("application/json".toMediaType()))
            .build()

    suspend fun complete(
        client: OkHttpClient,
        url: String,
        apiKey: String,
        payload: OpenAiPayload
    ): CompletionResponse = withContext(Dispatchers.IO) {
        val call = client.newCall(buildHttpRequest(url, apiKey, payload))
        call.execute().use { response ->
            val responseBody = response.body?.string() ?: throw ProviderException("Empty response body")
            if (!response.isSuccessful) {
                throw ProviderException("API error ${response.code}: $responseBody")
            }
            parseCompletion(json.parseToJsonElement(responseBody).jsonObject, payload.toolNameMap)
        }
    }

    fun stream(
        client: OkHttpClient,
        url: String,
        apiKey: String,
        payload: OpenAiPayload
    ): Flow<StreamEvent> = sseFlow(client, buildHttpRequest(url, apiKey, payload)) { scope, response ->
        val source = response.body?.source() ?: throw ProviderException("Empty response stream")
        val content = StringBuilder()
        val toolCalls = sortedMapOf<Int, ToolCallAccumulator>()
        var finishReason: String? = null

        while (scope.isActive) {
            val line = source.readUtf8Line() ?: break
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty()) continue
            if (data == "[DONE]") break

            val obj = try {
                json.parseToJsonElement(data).jsonObject
            } catch (_: Exception) {
                continue
            }

            obj["error"]?.let { err ->
                val message = if (err is JsonObject) {
                    err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString()
                } else err.toString()
                scope.trySend(StreamEvent.Error("API stream error: $message"))
                return@sseFlow
            }

            val choice = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: continue
            val delta = choice["delta"]?.jsonObject
            if (delta != null) {
                delta["content"]?.jsonPrimitive?.contentOrNull?.let { text ->
                    if (text.isNotEmpty()) {
                        content.append(text)
                        scope.trySend(StreamEvent.TextDelta(text))
                    }
                }
                delta["tool_calls"]?.jsonArray?.forEach { element ->
                    val tc = element.jsonObject
                    val index = tc["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val acc = toolCalls.getOrPut(index) { ToolCallAccumulator(index) }
                    tc["id"]?.jsonPrimitive?.contentOrNull?.let { id ->
                        if (id.isNotBlank() && acc.id.isBlank()) acc.id = id
                    }
                    tc["function"]?.jsonObject?.let { fn ->
                        fn["name"]?.jsonPrimitive?.contentOrNull?.let { rawName ->
                            if (rawName.isNotBlank() && acc.name.isBlank()) {
                                acc.name = rawName
                                val resolved = payload.toolNameMap[rawName] ?: rawName.replace("_", ".")
                                scope.trySend(StreamEvent.ToolUseStart(acc.id.ifBlank { "call_$index" }, resolved))
                            }
                        }
                        fn["arguments"]?.jsonPrimitive?.contentOrNull?.let { deltaArgs ->
                            if (deltaArgs.isNotEmpty()) {
                                acc.arguments.append(deltaArgs)
                                scope.trySend(StreamEvent.ToolUseInputDelta(deltaArgs))
                            }
                        }
                    }
                }
            }
            choice["finish_reason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }
        }

        val blocks = mutableListOf<ContentBlock>()
        if (content.isNotBlank()) blocks.add(ContentBlock.Text(content.toString()))
        for (acc in toolCalls.values) {
            if (acc.name.isBlank()) continue
            val input = try {
                json.parseToJsonElement(acc.arguments.toString().ifBlank { "{}" }).jsonObject
            } catch (_: Exception) {
                JsonObject(emptyMap())
            }
            val resolved = payload.toolNameMap[acc.name] ?: acc.name.replace("_", ".")
            blocks.add(ContentBlock.ToolUse(
                id = acc.id.ifBlank { "call_${acc.index}" },
                name = resolved,
                input = input
            ))
        }
        val stopReason = when {
            toolCalls.values.any { it.name.isNotBlank() } -> StopReason.TOOL_USE
            finishReason == "length" -> StopReason.MAX_TOKENS
            else -> StopReason.END_TURN
        }
        scope.trySend(StreamEvent.Complete(CompletionResponse(blocks, stopReason)))
    }

    private fun parseCompletion(obj: JsonObject, toolNameMap: Map<String, String>): CompletionResponse {
        val choices = obj["choices"]?.jsonArray ?: return CompletionResponse(emptyList(), StopReason.ERROR)
        val choice = choices.firstOrNull()?.jsonObject ?: return CompletionResponse(emptyList(), StopReason.ERROR)
        val message = choice["message"]?.jsonObject ?: return CompletionResponse(emptyList(), StopReason.ERROR)
        val blocks = mutableListOf<ContentBlock>()

        message["content"]?.jsonPrimitive?.contentOrNull?.let {
            if (it.isNotBlank()) blocks.add(ContentBlock.Text(it))
        }
        message["tool_calls"]?.jsonArray?.forEach { element ->
            val toolCall = element.jsonObject
            val function = toolCall["function"]?.jsonObject ?: return@forEach
            val input = try {
                json.parseToJsonElement(function["arguments"]?.jsonPrimitive?.content ?: "{}").jsonObject
            } catch (_: Exception) {
                JsonObject(emptyMap())
            }
            val rawName = function["name"]?.jsonPrimitive?.content ?: ""
            blocks.add(ContentBlock.ToolUse(
                id = toolCall["id"]?.jsonPrimitive?.content ?: "",
                name = toolNameMap[rawName] ?: rawName.replace("_", "."),
                input = input
            ))
        }
        val stopReason = when (choice["finish_reason"]?.jsonPrimitive?.content) {
            "tool_calls" -> StopReason.TOOL_USE
            "length" -> StopReason.MAX_TOKENS
            else -> StopReason.END_TURN
        }
        return CompletionResponse(blocks, stopReason)
    }

    private data class ToolCallAccumulator(
        val index: Int,
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder()
    )
}

/** 用 OkHttp 异步回调实现真正可取消的 SSE 流，取消收集时会立即取消网络请求。 */
internal fun sseFlow(
    client: OkHttpClient,
    request: Request,
    parse: (ProducerScope<StreamEvent>, Response) -> Unit
): Flow<StreamEvent> = callbackFlow {
    val call = client.newCall(request)
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!call.isCanceled()) {
                trySend(StreamEvent.Error(e.message ?: "Network error"))
            }
            close()
        }

        override fun onResponse(call: Call, response: Response) {
            response.use { resp ->
                try {
                    parseRateLimitInfo(resp.headers)?.let { info ->
                        trySend(StreamEvent.RateLimitHeaders(info))
                    }
                    if (!resp.isSuccessful) {
                        val errorBody = resp.body?.string().orEmpty()
                        trySend(StreamEvent.Error("API error ${resp.code}: ${errorBody.take(2000)}"))
                    } else {
                        parse(this@callbackFlow, resp)
                    }
                } catch (e: Exception) {
                    if (!call.isCanceled()) {
                        trySend(StreamEvent.Error(e.message ?: "Stream parse error"))
                    }
                } finally {
                    close()
                }
            }
        }
    })
    awaitClose { call.cancel() }
}.buffer(Channel.UNLIMITED)
