package com.cellclaw.notifications

import com.cellclaw.config.SecureKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** SerpApi 结果解析（纯函数，便于单测）。 */
object SerpApiParser {
    fun parse(body: String): List<EvidenceSource> {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw IOException("serpapi_invalid_json")
        root["error"]?.jsonPrimitive?.contentOrNull?.let { throw IOException("serpapi_error: ${it.take(80)}") }
        val results = root["organic_results"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val link = obj["link"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (link.isEmpty() || !link.startsWith("http")) return@mapNotNull null
            val snippet = obj["snippet"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            EvidenceSource(title = title, url = link, snippet = snippet)
        }
    }
}

/** 使用 SerpApi Google 实时检索结果作为通知声明的核验证据。 */
@Singleton
class SerpApiSearcher @Inject constructor(
    private val secureKeyStore: SecureKeyStore
) : EvidenceSearcher {
    private val client = defaultClient()

    fun isConfigured(): Boolean = secureKeyStore.hasApiKey(KEY_NAME)

    override suspend fun search(query: String): List<EvidenceSource> = withContext(Dispatchers.IO) {
        val apiKey = secureKeyStore.getApiKey(KEY_NAME)?.trim().orEmpty()
        if (apiKey.isEmpty()) throw IOException("serpapi_key_missing")
        val url = "https://serpapi.com/search.json".toHttpUrl().newBuilder()
            .addQueryParameter("engine", "google")
            .addQueryParameter("q", query)
            .addQueryParameter("hl", "zh-cn")
            .addQueryParameter("gl", "cn")
            .addQueryParameter("num", "5")
            .addQueryParameter("api_key", apiKey)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "CellClaw/0.12")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("serpapi_http_${response.code}")
                val body = response.body?.string().orEmpty()
                return@withContext SerpApiParser.parse(body)
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            // 不把含 api_key 的 URL 写进日志
            throw IOException("serpapi_request_failed: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        const val KEY_NAME = "serpapi"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
