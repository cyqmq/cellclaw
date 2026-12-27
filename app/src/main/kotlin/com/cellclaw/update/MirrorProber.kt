package com.cellclaw.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class MirrorProbeResult(
    val origin: String,
    val host: String,
    val latencyMs: Long,
    val bytesRead: Long = 0,
    val ok: Boolean,
    val stage: Int,
    val reason: String? = null
)

data class TwoStageReport(
    val quickCandidates: Int,
    val quickPassed: Int,
    val results: List<MirrorProbeResult>
)

/**
 * 镜像两轮分级测速：
 * - 第一轮 2.2s 快筛（并发）：对真实 APK 地址发起 `Range: bytes=0-65535` 请求，读 64KB 内内容；
 * - 第二轮 7s 复测：对快筛通过的前 N 名发起 `Range: bytes=0-262143`，读 256KB，按延迟升序保留；
 * - 只要返回非 2xx/3xx、text/html、HTML 文档开头、空响应、超时、DNS 失败、206 缺少匹配 Content-Range 即判不可用。
 */
class MirrorProber(
    private val quickClient: OkHttpClient = buildClient(MirrorDefaults.PROBE_QUICK_TIMEOUT_MS),
    private val retestClient: OkHttpClient = buildClient(MirrorDefaults.PROBE_RETEST_TIMEOUT_MS)
) {
    suspend fun twoStage(
        origins: List<String>,
        apkUrl: String,
        retestTop: Int = MirrorDefaults.MAX_RETAINED_MIRRORS,
        quickConcurrency: Int = 8,
        retestConcurrency: Int = 4
    ): TwoStageReport {
        val unique = origins.mapNotNull { MirrorNormalizer.normalizeOrigin(it) }.distinct()
        if (unique.isEmpty()) return TwoStageReport(0, 0, emptyList())
        val quick = probeConcurrent(unique, apkUrl, quickClient, MirrorDefaults.PROBE_QUICK_BYTES, stage = 1, quickConcurrency)
        val quickPassed = quick.filter { it.ok }.sortedBy { it.latencyMs }
        val finalists = quickPassed.take(retestTop.coerceAtLeast(1)).map { it.origin }
        val retested = if (finalists.isEmpty()) {
            emptyList()
        } else {
            probeConcurrent(finalists, apkUrl, retestClient, MirrorDefaults.PROBE_RETEST_BYTES, stage = 2, retestConcurrency)
        }
        val results = retested.filter { it.ok }.sortedBy { it.latencyMs }.take(retestTop.coerceAtLeast(1))
        return TwoStageReport(unique.size, quickPassed.size, results)
    }

    private suspend fun probeConcurrent(
        origins: List<String>,
        apkUrl: String,
        client: OkHttpClient,
        maxBytes: Long,
        stage: Int,
        concurrency: Int
    ): List<MirrorProbeResult> = coroutineScope {
        val semaphore = Semaphore(concurrency.coerceAtLeast(1))
        origins.map { origin ->
            async(Dispatchers.IO) {
                semaphore.withPermit { probeOne(client, origin, apkUrl, maxBytes, stage) }
            }
        }.awaitAll()
    }

    private suspend fun probeOne(
        client: OkHttpClient,
        origin: String,
        apkUrl: String,
        maxBytes: Long,
        stage: Int
    ): MirrorProbeResult {
        val host = MirrorNormalizer.hostOf(origin) ?: origin
        val url = MirrorNormalizer.buildMirrorUrl(origin, apkUrl)
            ?: return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "镜像地址无效")
        val started = System.nanoTime()
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-${maxBytes - 1}")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", MirrorDefaults.USER_AGENT)
                .get()
                .build()
            client.newCall(request).awaitResponse().use { resp ->
                if (resp.code != 200 && resp.code != 206) {
                    return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "HTTP ${resp.code}")
                }
                if (resp.code == 206) {
                    val range = HttpRange.parseContentRange(resp.header("Content-Range"))
                    if (range == null || range.start != 0L) {
                        return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "206 响应缺少匹配的 Content-Range")
                    }
                }
                val contentType = resp.header("Content-Type")
                if (isHtmlContentType(contentType)) {
                    return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "返回 text/html")
                }
                val source = resp.body?.source()
                    ?: return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "响应为空")
                val buffer = ByteArray(16 * 1024)
                var readTotal = 0L
                var sniffed = false
                val sniff = ByteArray(64)
                while (readTotal < maxBytes) {
                    val want = minOf(buffer.size.toLong(), maxBytes - readTotal).toInt()
                    val n = source.read(buffer, 0, want)
                    if (n < 0) break
                    if (!sniffed) {
                        sniffed = true
                        val copy = minOf(n, sniff.size)
                        System.arraycopy(buffer, 0, sniff, 0, copy)
                        if (HttpRange.looksLikeHtml(null, sniff, copy)) {
                            return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "返回 HTML 页面")
                        }
                    }
                    readTotal += n
                }
                if (readTotal <= 0L) {
                    return MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = "响应为空")
                }
                val latency = maxOf(1L, (System.nanoTime() - started) / 1_000_000L)
                MirrorProbeResult(origin, host, latency, readTotal, ok = true, stage = stage)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = when (e) {
                is SocketTimeoutException, is InterruptedIOException -> "超时"
                is UnknownHostException -> "DNS 解析失败"
                else -> (e.message ?: e.javaClass.simpleName).take(60)
            }
            MirrorProbeResult(origin, host, -1L, ok = false, stage = stage, reason = reason)
        }
    }

    private fun isHtmlContentType(contentType: String?): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        return ct.contains("text/html") || ct.contains("application/xhtml")
    }

    companion object {
        private fun buildClient(timeoutMs: Long): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
