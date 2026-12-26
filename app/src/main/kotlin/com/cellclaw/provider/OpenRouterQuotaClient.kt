package com.cellclaw.provider

import com.cellclaw.agent.AdaptiveRateController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

data class OpenRouterQuota(
    val remaining: Int?,
    val limit: Int?,
    val resetAtMs: Long,
    val requestsPerInterval: Int? = null,
    val intervalSeconds: Double? = null
)

/** 读取 OpenRouter `/api/v1/key` 的额度与速率上限；免费模型恢复点固定为 UTC 00:00。 */
@Singleton
class OpenRouterQuotaClient @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = AtomicReference<Pair<Long, OpenRouterQuota?>>(0L to null)

    suspend fun fetchCached(
        apiKey: String,
        now: Long = System.currentTimeMillis()
    ): OpenRouterQuota? {
        val cached = cache.get()
        if (now - cached.first < CACHE_TTL_MS) return cached.second
        val fetched = fetch(apiKey, now)
        cache.set(now to fetched)
        return fetched
    }

    private suspend fun fetch(apiKey: String, now: Long): OpenRouterQuota? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body?.string().orEmpty()
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                    ?: return@runCatching null
                val limitRemaining = data["limit_remaining"]?.jsonPrimitive?.intOrNull
                val limit = data["limit"]?.jsonPrimitive?.intOrNull
                val rate = data["rate_limit"]?.jsonObject
                val requests = rate?.get("requests")?.jsonPrimitive?.intOrNull
                val intervalSeconds = rate?.get("interval")?.jsonPrimitive?.contentOrNull
                    ?.let { parseIntervalSeconds(it) }
                OpenRouterQuota(
                    remaining = limitRemaining,
                    limit = limit,
                    resetAtMs = AdaptiveRateController.nextUtcMidnight(now),
                    requestsPerInterval = requests,
                    intervalSeconds = intervalSeconds
                )
            }
        }.getOrNull()
    }

    private fun parseIntervalSeconds(raw: String): Double? {
        val trimmed = raw.trim().lowercase()
        trimmed.toDoubleOrNull()?.let { return it }
        val match = Regex("""^(?:(\d+(?:\.\d+)?)h)?(?:(\d+(?:\.\d+)?)m)?(?:(\d+(?:\.\d+)?)s)?(?:(\d+)ms)?$""")
            .matchEntire(trimmed) ?: return null
        var seconds = 0.0
        match.groupValues[1].toDoubleOrNull()?.let { seconds += it * 3600 }
        match.groupValues[2].toDoubleOrNull()?.let { seconds += it * 60 }
        match.groupValues[3].toDoubleOrNull()?.let { seconds += it }
        match.groupValues[4].toDoubleOrNull()?.let { seconds += it / 1000.0 }
        return seconds.takeIf { it > 0 }
    }

    companion object {
        private const val CACHE_TTL_MS = 10 * 60_000L
    }
}
