package com.cellclaw.update

import com.cellclaw.crash.Breadcrumbs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 单次候选源下载结果（文件只在完整性校验通过并 rename 后才存在）。 */
data class DownloadAttemptResult(
    val success: Boolean,
    val reason: String? = null,
    val file: File? = null,
    val sha256: String? = null
)

/**
 * 应用内更新下载器（OkHttp 流式 + Range，替代系统 DownloadManager）：
 * - 只写 `<名称>.<任务ID>.part`；`fsync` 后通过交付层完整性校验（魔数/EOCD/逐条 CRC/sha256）才 rename 为正式 APK；失败即删除
 * - 非 2xx 判失败并带上状态码；206 必须带匹配的 Content-Range；服务端忽略 Range 回 200 时自动降级单连接重下；
 *   响应体被截断判失败并按同节点重试一次
 * - 约 8MB/段（40MB → 5 段），最多 5 段并发；每段在内存攒 256KB 再进锁落盘；逐段字节精确匹配，缺口作废
 * - 同节点内 DNS 抖动/断流用 Range 从当前偏移续传重试（不换源）
 */
class UpdateDownloader(private val client: OkHttpClient = defaultClient()) {

    suspend fun attempt(
        url: String,
        finalFile: File,
        expectedSize: Long,
        expectedSha256: String? = null,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): DownloadAttemptResult = withContext(Dispatchers.IO) {
        val dir = finalFile.parentFile ?: return@withContext DownloadAttemptResult(false, "下载目录不存在")
        if (!dir.exists() && !dir.mkdirs()) return@withContext DownloadAttemptResult(false, "无法创建下载目录")
        // 清掉同名遗留 .part，只保留本任务自己的 <name>.<taskId>.part
        val taskId = java.lang.Long.toHexString(System.nanoTime())
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("${finalFile.name}.") && it.name.endsWith(".part") }
            ?.forEach { runCatching { it.delete() } }
        val part = File(dir, "${finalFile.name}.$taskId.part")
        var lastReason: String? = null
        var nodeAttempt = 0
        val maxNodeAttempts = 2 // 首次 + DNS/网络抖动同节点重试 1 次
        var forceSingle = false

        while (nodeAttempt < maxNodeAttempts) {
            nodeAttempt++
            try {
                val probe = probeSource(url, expectedSize)
                if (expectedSize > 0 && probe.total > 0 && expectedSize != probe.total) {
                    throw UpdateNodeException("安装包大小不一致（期望 $expectedSize，源声明 ${probe.total}）")
                }
                val total = if (expectedSize > 0) expectedSize else probe.total
                val chunked = !forceSingle && probe.supportsRange && total > DownloadPlanning.MIN_CHUNKED_BYTES
                runCatching { if (part.exists()) part.delete() }
                if (chunked) {
                    try {
                        downloadChunked(url, part, total, onProgress)
                        return@withContext finalizePart(part, finalFile, expectedSha256, expectedSize)
                    } catch (e: RangeIgnoredException) {
                        // 分段请求收到 200（服务端忽略 Range）：清理后降级单连接整段重下
                        Breadcrumbs.add("update.range.ignored fallback=single")
                        forceSingle = true
                        runCatching { if (part.exists()) part.delete() }
                        nodeAttempt-- // 降级不计入 DNS 重试次数
                        continue
                    }
                } else {
                    downloadSingle(url, part, expectedSize, onProgress, probe.total)
                    return@withContext finalizePart(part, finalFile, expectedSha256, expectedSize)
                }
            } catch (e: CancellationException) {
                runCatching { if (part.exists()) part.delete() }
                throw e
            } catch (e: UpdateNodeException) {
                lastReason = e.message
                if (!e.retryable || nodeAttempt >= maxNodeAttempts) break
                runCatching { if (part.exists()) part.delete() }
                delay(300L * nodeAttempt)
            } catch (e: IOException) {
                lastReason = friendlyNetworkError(e)
                if (nodeAttempt >= maxNodeAttempts) break
                runCatching { if (part.exists()) part.delete() }
                delay(300L * nodeAttempt) // DNS 抖动/断流：同节点稍后重试
            } catch (e: Exception) {
                lastReason = e.message ?: e.javaClass.simpleName
                break
            }
        }
        runCatching { if (part.exists()) part.delete() }
        DownloadAttemptResult(false, lastReason ?: "下载失败")
    }

    // ── 源探测：是否支持 Range、总大小、是否被替换成网页 ─────────────────

    private data class SourceProbe(val supportsRange: Boolean, val total: Long)

    private suspend fun probeSource(url: String, expectedSize: Long): SourceProbe {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", MirrorDefaults.USER_AGENT)
            .get()
            .build()
        client.newCall(request).awaitResponse().use { resp ->
            val code = resp.code
            if (code !in 200..299) throw UpdateNodeException("HTTP $code")
            val contentType = resp.header("Content-Type")
            if (isHtmlContentType(contentType)) throw UpdateNodeException("返回 text/html")
            val source = resp.body?.source() ?: throw UpdateNodeException("响应为空")
            val head = ByteArray(16)
            var n = 0
            runCatching {
                while (n < head.size) {
                    val read = source.read(head, n, head.size - n)
                    if (read < 0) break
                    n += read
                    if (HttpRange.looksLikeHtml(null, head, n)) break
                }
            }
            val html = HttpRange.looksLikeHtml(contentType, head, n)
            if (html) throw UpdateNodeException("返回 HTML 页面（镜像可能不可用）")
            if (n <= 0) throw UpdateNodeException("响应为空")
            return if (code == 206) {
                val range = HttpRange.parseContentRange(resp.header("Content-Range"))
                    ?: throw UpdateNodeException("206 响应缺少匹配的 Content-Range")
                if (range.start != 0L || range.end != 0L) {
                    throw UpdateNodeException("206 响应的 Content-Range 与请求范围不匹配")
                }
                SourceProbe(supportsRange = true, total = range.total)
            } else {
                val length = resp.header("Content-Length")?.toLongOrNull() ?: 0L
                SourceProbe(supportsRange = false, total = if (length > 0) length else expectedSize)
            }
        }
    }

    // ── 单连接整段（小包、服务端不支持 Range、或分段收到 200 的降级） ─────

    private suspend fun downloadSingle(
        url: String,
        part: File,
        expectedSize: Long,
        onProgress: (Long, Long) -> Unit,
        probeTotal: Long
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .header("User-Agent", MirrorDefaults.USER_AGENT)
            .get()
            .build()
        client.newCall(request).awaitResponse().use { resp ->
            val code = resp.code
            if (code != 200 && code != 206) throw UpdateNodeException("HTTP $code")
            val contentType = resp.header("Content-Type")
            if (isHtmlContentType(contentType)) throw UpdateNodeException("返回 text/html")
            var rangeTotal = 0L
            if (code == 206) {
                val range = HttpRange.parseContentRange(resp.header("Content-Range"))
                    ?: throw UpdateNodeException("206 响应缺少匹配的 Content-Range")
                if (range.start != 0L) throw UpdateNodeException("206 响应起始偏移不匹配")
                rangeTotal = range.total
                if (expectedSize > 0 && range.total != expectedSize) {
                    throw UpdateNodeException("安装包大小不一致（期望 $expectedSize，源声明 ${range.total}）")
                }
            }
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            if (expectedSize > 0 && contentLength > 0 && contentLength != expectedSize) {
                throw UpdateNodeException("安装包大小不一致（期望 $expectedSize，Content-Length $contentLength）")
            }
            val totalKnown = when {
                expectedSize > 0 -> expectedSize
                rangeTotal > 0 -> rangeTotal
                contentLength > 0 -> contentLength
                probeTotal > 0 -> probeTotal
                else -> 0L
            }
            val source = resp.body?.source() ?: throw UpdateNodeException("响应为空")
            var written = 0L
            var sniffed = false
            val sniff = ByteArray(64)
            val buffer = ByteArray(DownloadPlanning.WRITE_BUFFER_BYTES)
            FileOutputStream(part).use { out ->
                while (true) {
                    val n = source.read(buffer, 0, buffer.size)
                    if (n < 0) break
                    if (!sniffed) {
                        sniffed = true
                        val copy = minOf(n, sniff.size)
                        System.arraycopy(buffer, 0, sniff, 0, copy)
                        if (HttpRange.looksLikeHtml(null, sniff, copy)) {
                            throw UpdateNodeException("返回 HTML 页面（镜像可能不可用）")
                        }
                    }
                    out.write(buffer, 0, n)
                    written += n
                    if (totalKnown > 0 && written > totalKnown) {
                        throw UpdateNodeException("响应超出声明大小（期望 $totalKnown）")
                    }
                    onProgress(if (totalKnown > 0) minOf(written, totalKnown) else written, if (totalKnown > 0) totalKnown else written)
                }
                out.flush()
                out.fd.sync()
            }
            if (written <= 0L) throw UpdateNodeException("响应为空")
            if (contentLength > 0 && written != contentLength) {
                throw UpdateNodeException("响应截断（Content-Length $contentLength，实际 $written）", retryable = true)
            }
            if (expectedSize > 0 && written != expectedSize) {
                throw UpdateNodeException("响应截断（期望 $expectedSize，实际 $written）", retryable = true)
            }
        }
    }

    // ── 分片并发：约 8MB/段，最多 5 段并发，内存攒 256KB 进锁落盘 ─────────

    private suspend fun downloadChunked(
        url: String,
        part: File,
        total: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        val ranges = DownloadPlanning.plan(total, supportsRange = true)
        if (ranges.isEmpty() || ranges.sumOf { it.length } != total) {
            throw UpdateNodeException("分段规划异常")
        }
        val downloaded = AtomicLong(0)
        val lastReported = AtomicLong(0)
        val reportLock = Any()
        fun report(added: Long, force: Boolean) {
            val done = downloaded.addAndGet(added)
            synchronized(reportLock) {
                if (force || done - lastReported.get() >= DownloadPlanning.WRITE_BUFFER_BYTES || done >= total) {
                    lastReported.set(done)
                    onProgress(minOf(done, total), total)
                }
            }
        }
        RandomAccessFile(part, "rw").use { raf ->
            raf.setLength(total)
            val writeLock = Any()
            val semaphore = Semaphore(DownloadPlanning.MAX_CONCURRENT_SEGMENTS)
            coroutineScope {
                ranges.map { range ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            downloadSegment(url, raf, writeLock, range, total, ::report)
                        }
                    }
                }.awaitAll()
            }
            if (raf.length() != total) throw UpdateNodeException("分段写入长度不一致")
            raf.fd.sync()
        }
    }

    private suspend fun downloadSegment(
        url: String,
        raf: RandomAccessFile,
        writeLock: Any,
        range: SegmentRange,
        total: Long,
        report: (Long, Boolean) -> Unit
    ) {
        var offset = range.start
        var flushedUpTo = range.start
        var failures = 0
        val buffer = ByteArray(DownloadPlanning.WRITE_BUFFER_BYTES)
        while (offset <= range.endInclusive) {
            val before = offset
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$offset-${range.endInclusive}")
                    .header("Accept-Encoding", "identity")
                    .header("User-Agent", MirrorDefaults.USER_AGENT)
                    .get()
                    .build()
                client.newCall(request).awaitResponse().use { resp ->
                    val code = resp.code
                    if (code == 200) throw RangeIgnoredException()
                    if (code != 206) throw UpdateNodeException("分段下载 HTTP $code")
                    val contentRange = HttpRange.parseContentRange(resp.header("Content-Range"))
                        ?: throw UpdateNodeException("206 响应缺少匹配的 Content-Range")
                    if (contentRange.start != offset || contentRange.end != range.endInclusive || contentRange.total != total) {
                        throw UpdateNodeException(
                            "Content-Range 不匹配（期望 $offset-${range.endInclusive}/$total，实际 ${resp.header("Content-Range")?.take(40)}）"
                        )
                    }
                    if (isHtmlContentType(resp.header("Content-Type"))) throw UpdateNodeException("返回 text/html")
                    val source = resp.body?.source() ?: throw IOException("响应体为空")
                    val pending = ByteArrayOutputStream(DownloadPlanning.WRITE_BUFFER_BYTES)
                    var pendingStart = offset
                    var sniffed = false
                    while (true) {
                        val n = source.read(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (!sniffed) {
                            sniffed = true
                            val probe = buffer.copyOf(minOf(n, 64))
                            if (HttpRange.looksLikeHtml(null, probe, probe.size)) {
                                throw UpdateNodeException("返回 HTML 页面（镜像可能不可用）")
                            }
                        }
                        pending.write(buffer, 0, n)
                        offset += n
                        if (offset > range.endInclusive + 1) throw UpdateNodeException("分段响应超出请求范围")
                        if (pending.size() >= DownloadPlanning.WRITE_BUFFER_BYTES || offset > range.endInclusive) {
                            val flushed = flushChunk(raf, writeLock, pending, pendingStart)
                            flushedUpTo = offset
                            pendingStart = offset
                            report(flushed, offset > range.endInclusive)
                        }
                    }
                    if (pending.size() > 0) {
                        val written = pending.size().toLong()
                        flushChunk(raf, writeLock, pending, pendingStart)
                        flushedUpTo = offset
                        pendingStart = offset
                        report(written, true)
                    }
                }
                if (offset == before) {
                    // 服务端干净地提前结束（无异常也无进展）：按缺口重试
                    failures++
                    if (failures > SEGMENT_RETRIES) {
                        throw UpdateNodeException("分段无进展/缺口：${offset - range.start}/${range.length}", retryable = true)
                    }
                    delay(200L * failures)
                } else {
                    failures = 0
                }
            } catch (e: RangeIgnoredException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // 丢弃未落盘的内存缓冲，从最后已刷盘偏移用 Range 续传（不产生缺口、不换源）
                offset = flushedUpTo
                failures++
                if (failures > SEGMENT_RETRIES) {
                    throw UpdateNodeException("分段下载失败：${friendlyNetworkError(e)}", retryable = true)
                }
                delay(250L * failures)
            }
        }
        if (offset != range.endInclusive + 1) {
            throw UpdateNodeException("分段缺口：收到 ${offset - range.start}/${range.length} 字节")
        }
    }

    /** 每段内存里攒够 256KB 后进入锁内 seek+write；flush 后返回本次写入字节数。 */
    private fun flushChunk(raf: RandomAccessFile, writeLock: Any, pending: ByteArrayOutputStream, startOffset: Long): Long {
        val data = pending.toByteArray()
        pending.reset()
        synchronized(writeLock) {
            raf.seek(startOffset)
            raf.write(data)
        }
        return data.size.toLong()
    }

    // ── 校验 + rename ─────────────────────────────────────────────────────

    private fun finalizePart(part: File, finalFile: File, expectedSha256: String?, expectedSize: Long): DownloadAttemptResult {
        val report = UpdateIntegrity.verifyDelivery(part, expectedSha256, expectedSize)
        if (!report.passed) {
            runCatching { part.delete() }
            return DownloadAttemptResult(false, report.reason ?: "安装包完整性校验失败")
        }
        runCatching { if (finalFile.exists()) finalFile.delete() }
        val moved = runCatching {
            java.nio.file.Files.move(part.toPath(), finalFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }.isSuccess || part.renameTo(finalFile)
        if (!moved) {
            runCatching { part.delete() }
            return DownloadAttemptResult(false, "无法保存安装包到 ${finalFile.name}")
        }
        return DownloadAttemptResult(true, null, finalFile, report.sha256)
    }

    private fun isHtmlContentType(contentType: String?): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        return ct.contains("text/html") || ct.contains("application/xhtml")
    }

    private fun friendlyNetworkError(e: IOException): String = when (e) {
        is UnknownHostException -> "DNS 解析失败"
        is SocketTimeoutException -> "连接超时"
        is ConnectException -> "连接被拒绝"
        is InterruptedIOException -> "请求超时"
        else -> (e.message ?: e.javaClass.simpleName).take(80)
    }

    private class UpdateNodeException(message: String, val retryable: Boolean = false) : Exception(message)

    private class RangeIgnoredException : Exception("server ignored Range")

    companion object {
        const val SEGMENT_RETRIES = 2

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
