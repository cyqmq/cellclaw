package com.cellclaw.provider

import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class OpenRouterProvider @Inject constructor() : Provider {

    override val name = "openrouter"

    private var apiKey: String = ""
    private var model: String = DEFAULT_MODEL

    private val client = SharedProviderHttpClient.instance

    fun configure(apiKey: String, model: String = DEFAULT_MODEL) {
        this.apiKey = apiKey
        this.model = model
    }

    override suspend fun complete(request: CompletionRequest): CompletionResponse {
        val payload = OpenAiCompatibleSupport.buildPayload(model, request, stream = false)
        return OpenAiCompatibleSupport.complete(client, API_URL, apiKey, payload)
    }

    override fun stream(request: CompletionRequest): Flow<StreamEvent> {
        val payload = OpenAiCompatibleSupport.buildPayload(model, request, stream = true)
        return OpenAiCompatibleSupport.stream(client, API_URL, apiKey, payload)
    }

    companion object {
        const val API_URL = "https://openrouter.ai/api/v1/chat/completions"
        const val DEFAULT_MODEL = "google/gemini-2.5-flash"
    }
}
