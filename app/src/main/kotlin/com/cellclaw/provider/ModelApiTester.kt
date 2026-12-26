package com.cellclaw.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用于「添加模型」页的接口探测：拉取模型列表、测试连接。
 */
@Singleton
class ModelApiTester @Inject constructor() {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    /** 拉取模型 ID 列表 */
    suspend fun fetchModels(baseUrl: String, apiKey: String, apiFormat: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = when (apiFormat) {
                    "anthropic" -> Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/models")
                        .addHeader("x-api-key", apiKey)
                        .addHeader("anthropic-version", "2023-06-01")
                        .get().build()
                    "gemini" -> Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/models?key=$apiKey")
                        .get().build()
                    else -> Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/models")
                        .apply { if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey") }
                        .get().build()
                }
                val resp = client.newCall(req).execute()
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${body.take(200)}")
                }
                val root = json.parseToJsonElement(body).jsonObject
                when (apiFormat) {
                    "anthropic" -> parseOpenAiList(root)
                    "gemini" -> root["models"]?.jsonArray?.mapNotNull {
                        it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                            ?.removePrefix("models/")?.takeIf { s -> s.isNotBlank() }
                    } ?: emptyList()
                    else -> parseOpenAiList(root)
                }.distinct()
            }
        }

    private fun parseOpenAiList(root: JsonObject): List<String> =
        root["data"]?.jsonArray?.mapNotNull {
            it.jsonObject["id"]?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotBlank() }
        } ?: emptyList()

    /** 发送一个最小请求验证连接与密钥 */
    suspend fun test(
        baseUrl: String,
        apiKey: String,
        apiFormat: String,
        modelId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = when (apiFormat) {
                "anthropic" -> {
                    val body = buildJsonObject {
                        put("model", modelId)
                        put("max_tokens", 16)
                        put("messages", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", "hi")
                            })
                        })
                    }
                    Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/messages")
                        .addHeader("x-api-key", apiKey)
                        .addHeader("anthropic-version", "2023-06-01")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                "gemini" -> {
                    val body = buildJsonObject {
                        putJsonArray("contents") {
                            add(buildJsonObject {
                                putJsonArray("parts") {
                                    add(buildJsonObject { put("text", "hi") })
                                }
                            })
                        }
                    }
                    Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/models/${modelId}:generateContent?key=$apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
                else -> {
                    val body = buildJsonObject {
                        put("model", modelId)
                        putJsonArray("messages") {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", "hi")
                            })
                        }
                        put("max_tokens", 16)
                    }
                    Request.Builder()
                        .url("${baseUrl.trimEnd('/')}/chat/completions")
                        .apply { if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey") }
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                }
            }
            val resp = client.newCall(req).execute()
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
                "连接成功（HTTP ${resp.code}）"
            } else {
                error("HTTP ${resp.code}: ${body.take(200)}")
            }
        }
    }
}
