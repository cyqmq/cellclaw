package com.cellclaw.provider

import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class OpenAIProvider @Inject constructor() : Provider {

    override val name = "openai"

    private var apiKey: String = ""
    private var model: String = DEFAULT_MODEL
    private var baseUrl: String = DEFAULT_BASE_URL

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun configure(apiKey: String, model: String = DEFAULT_MODEL, baseUrl: String = DEFAULT_BASE_URL) {
        this.apiKey = apiKey
        this.model = model
        this.baseUrl = baseUrl
    }

    override suspend fun complete(request: CompletionRequest): CompletionResponse {
        val payload = OpenAiCompatibleSupport.buildPayload(model, request, stream = false)
        return OpenAiCompatibleSupport.complete(client, endpoint(), apiKey, payload)
    }

    override fun stream(request: CompletionRequest): Flow<StreamEvent> {
        val payload = OpenAiCompatibleSupport.buildPayload(model, request, stream = true)
        return OpenAiCompatibleSupport.stream(client, endpoint(), apiKey, payload)
    }

    private fun endpoint() = "${baseUrl.trimEnd('/')}/chat/completions"

    companion object {
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "gpt-5.2"
    }
}
