package com.cellclaw.mcp

import com.cellclaw.crash.Breadcrumbs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.BufferedWriter
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class McpSessionExpiredException(message: String = "MCP session expired (404)") : IOException(message)

class McpRemoteException(val code: Int, message: String) : IOException(message)

/** MCP 客户端传输层：suspend 请求按 JSON-RPC 消息往返，可响应协程取消；通知（无 id）返回 null。 */
abstract class McpTransport : java.io.Closeable {
    abstract val label: String

    /** SSE 等带长连接的传输在重连成功后会回调；McpClient 用它重新握手。 */
    @Volatile var onReconnected: (() -> Unit)? = null

    open suspend fun start() {}
    abstract suspend fun request(message: JsonObject, timeoutMs: Long = DEFAULT_TIMEOUT_MS): JsonObject?

    suspend fun sendNotification(message: JsonObject) {
        request(message, 10_000L)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
    }
}

/** 可取消的 OkHttp 调用：协程取消时取消 Call 并关闭响应。 */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isCancelled) {
                runCatching { response.close() }
            } else {
                cont.resume(response) { _, _, _ -> runCatching { response.close() } }
            }
        }
    })
}

/** HTTP 传输共用的工具（同源判断、重定向逐跳守卫、敏感头跨主机剥离、默认客户端）。 */
object McpHttpSupport {
    val JSON_MEDIA: MediaType = "application/json; charset=utf-8".toMediaType()

    fun sseEndpoint(base: HttpUrl): HttpUrl {
        val path = base.encodedPath
        if (path.trimEnd('/').endsWith("/sse")) return base
        return base.newBuilder().encodedPath(path.trimEnd('/') + "/sse").build()
    }

    /** 同源判断：scheme + host + port 完全一致。 */
    fun isSameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            a.port == b.port

    /** 同主机重定向保留全部头；跨主机剥离敏感头（Authorization / Cookie / X-*-Token / Mcp-Session-Id 等）。 */
    fun nextHopHeaders(from: HttpUrl, to: HttpUrl, headers: Map<String, String>): Map<String, String> {
        if (from.host.equals(to.host, ignoreCase = true)) return headers
        return headers.filterKeys { !PublicCredentialGuard.isSensitiveHeader(it) }
    }

    fun appendQuery(url: HttpUrl, params: Map<String, String>): HttpUrl {
        if (params.isEmpty()) return url
        val builder = url.newBuilder()
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    fun resolveRedirect(current: HttpUrl, location: String?): HttpUrl? {
        val loc = location?.trim().orEmpty()
        if (loc.isEmpty()) return null
        return current.resolve(loc)
    }

    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun defaultSseClient(): OkHttpClient = defaultClient()
        .newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
}

private val MCP_JSON = Json { ignoreUnknownKeys = true; isLenient = true }

// ─────────────────────────────── stdio ───────────────────────────────

/**
 * stdio 传输：启动本地子进程，按行写 JSON-RPC 到 stdin、从 stdout 读取按 id 匹配的响应。
 * stderr 由守护线程丢弃，避免管道写满阻塞；读取线程把行放入队列，请求侧按小时间片轮询并响应协程取消。
 */
class StdioMcpTransport(
    private val command: List<String>,
    private val env: Map<String, String> = emptyMap(),
    private val defaultTimeoutMs: Long = McpTransport.DEFAULT_TIMEOUT_MS
) : McpTransport() {
    override val label: String = "stdio:${command.firstOrNull() ?: "?"}"

    private val lock = Any()
    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var process: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var closed = false
    @Volatile private var eof = false

    init {
        require(command.isNotEmpty()) { "stdio command must not be empty" }
    }

    override suspend fun start() {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (process?.isAlive == true) return@synchronized
                closed = false
                eof = false
                queue.clear()
                val pb = ProcessBuilder(command)
                pb.environment().putAll(env)
                val p = try {
                    pb.start()
                } catch (e: IOException) {
                    throw IOException("无法启动 stdio MCP 进程：${e.message}", e)
                }
                process = p
                writer = p.outputStream.bufferedWriter(Charsets.UTF_8)
                Thread({
                    runCatching {
                        p.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                            while (reader.readLine() != null) { /* discard stderr */ }
                        }
                    }
                }, "mcp-stdio-stderr").apply { isDaemon = true; start() }
                Thread({
                    runCatching {
                        p.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                            while (true) {
                                val line = reader.readLine() ?: break
                                queue.put(line)
                            }
                        }
                    }
                    eof = true
                }, "mcp-stdio-stdout").apply { isDaemon = true; start() }
            }
        }
    }

    override suspend fun request(message: JsonObject, timeoutMs: Long): JsonObject? {
        val id = message["id"]
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (closed) throw IOException("MCP stdio transport closed")
                if (process?.isAlive != true) throw IOException("MCP stdio process not running")
                val out = writer ?: throw IOException("MCP stdio writer unavailable")
                try {
                    out.write(message.toString())
                    out.newLine()
                    out.flush()
                } catch (e: IOException) {
                    throw IOException("MCP stdio write failed: ${e.message}", e)
                }
            }
        }
        if (id == null) return null
        val targetId = id.toString()
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(100L))
        while (true) {
            currentCoroutineContext().ensureActive()
            val remaining = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
            if (remaining <= 0) throw IOException("MCP stdio response timeout after ${timeoutMs}ms")
            val line = withContext(Dispatchers.IO) {
                queue.poll(remaining.coerceAtMost(200L), TimeUnit.MILLISECONDS)
            }
            if (line == null) {
                if (eof && queue.isEmpty()) throw IOException("MCP stdio process exited")
                continue
            }
            if (line.isBlank()) continue
            val obj = runCatching { MCP_JSON.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
            if (obj["id"]?.toString() == targetId) return obj
        }
    }

    override fun close() {
        closed = true
        val p = process
        process = null
        writer = null
        runCatching { p?.destroy() }
        runCatching { p?.waitFor(300, TimeUnit.MILLISECONDS) }
        runCatching { if (p?.isAlive == true) p.destroyForcibly() }
        queue.clear()
    }
}

// ────────────────────────── Streamable HTTP ──────────────────────────

/**
 * Streamable HTTP（MCP 2025-03-26）：POST JSON-RPC；响应可以是 application/json，也可以是 text/event-stream。
 * - 手动处理重定向，每一跳都调用 PublicCredentialGuard.guardExchange（实际发送的全部头，含 Mcp-Session-Id）
 * - 同主机重定向保留头，跨主机剥离敏感头并丢弃会话 ID；query 参数只回填到同源跳
 * - 记录 Mcp-Session-Id；服务器返回 404（会话失效）时抛 McpSessionExpiredException 供客户端重新握手
 * - 请求通过可取消的 Call.await() 发送，协程取消时会取消底层 Call
 */
class StreamableHttpTransport(
    private val endpoint: HttpUrl,
    private val headers: Map<String, String>,
    client: OkHttpClient = McpHttpSupport.defaultClient(),
    private val maxRedirects: Int = 5,
    private val queryParams: Map<String, String> = emptyMap()
) : McpTransport() {
    override val label: String = "http:${endpoint.host}:${endpoint.port}"

    private val client: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    @Volatile private var sessionId: String? = null
    @Volatile private var closed = false

    override suspend fun request(message: JsonObject, timeoutMs: Long): JsonObject? {
        if (closed) throw IOException("MCP HTTP transport closed")
        val bodyText = message.toString()
        var url = endpoint
        var hopHeaders = headers
        var method = "POST"
        var redirects = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            val sendUrl = if (McpHttpSupport.isSameOrigin(url, endpoint)) {
                McpHttpSupport.appendQuery(url, queryParams)
            } else {
                url
            }
            val sessionHeader = sessionId?.takeIf { it.isNotBlank() }
            val guardHeaders = hopHeaders.keys + listOfNotNull("Mcp-Session-Id".takeIf { sessionHeader != null })
            PublicCredentialGuard.guardExchange(sendUrl, guardHeaders)
            val builder = Request.Builder()
                .url(sendUrl)
                .header("Accept", "application/json, text/event-stream")
            hopHeaders.forEach { (k, v) -> builder.header(k, v) }
            sessionHeader?.let { builder.header("Mcp-Session-Id", it) }
            if (method == "POST") {
                builder.header("Content-Type", "application/json")
                builder.post(bodyText.toRequestBody(McpHttpSupport.JSON_MEDIA))
            } else {
                builder.get()
            }
            val response = client.newCall(builder.build()).await()
            if (response.isRedirect) {
                val code = response.code
                val location = response.header("Location")
                response.close()
                redirects++
                if (redirects > maxRedirects) throw IOException("Too many redirects (> $maxRedirects)")
                val next = McpHttpSupport.resolveRedirect(url, location) ?: throw IOException("Redirect without Location")
                hopHeaders = McpHttpSupport.nextHopHeaders(url, next, hopHeaders)
                if (!McpHttpSupport.isSameOrigin(next, endpoint)) sessionId = null
                if (code == 303 || ((code == 301 || code == 302) && method == "POST")) method = "GET"
                url = next
                continue
            }
            response.use { resp ->
                if (resp.code == 404 && !sessionId.isNullOrBlank()) throw McpSessionExpiredException()
                if (resp.code == 401 || resp.code == 403) throw IOException("MCP HTTP ${resp.code}: unauthorized")
                if (!resp.isSuccessful) throw IOException("MCP HTTP ${resp.code}")
                resp.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
                val id = message["id"] ?: return null
                val idText = (id as? JsonPrimitive)?.contentOrNull ?: id.toString()
                val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/event-stream")) {
                    val source = resp.body?.source() ?: throw IOException("Empty SSE response body")
                    val parser = SseParser()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = withContext(Dispatchers.IO) { source.readUtf8Line() } ?: break
                        val event = parser.feedLine(line) ?: continue
                        if (event.event != "message" && event.event != "endpoint") continue
                        val obj = runCatching { MCP_JSON.parseToJsonElement(event.data).jsonObject }.getOrNull() ?: continue
                        if (matchResponseId(obj, idText)) return obj
                    }
                    throw IOException("MCP SSE response stream ended without a matching response")
                }
                val text = withContext(Dispatchers.IO) { resp.body?.string().orEmpty() }
                if (text.isBlank()) return null
                return extractResponse(text, idText)
            }
        }
    }

    override fun close() {
        closed = true
        sessionId = null
    }

    private fun extractResponse(body: String, idText: String): JsonObject {
        val element = runCatching { MCP_JSON.parseToJsonElement(body) }.getOrNull()
            ?: throw IOException("Invalid MCP JSON response")
        val obj = element as? JsonObject
        if (obj != null) {
            if (matchResponseId(obj, idText)) return obj
            throw IOException("MCP response id mismatch")
        }
        val array = element as? kotlinx.serialization.json.JsonArray
        if (array != null) {
            array.forEach { item ->
                val candidate = item as? JsonObject ?: return@forEach
                if (matchResponseId(candidate, idText)) return candidate
            }
        }
        throw IOException("MCP response missing matching id")
    }

    private fun matchResponseId(obj: JsonObject, idText: String): Boolean =
        obj["id"]?.let { (it as? JsonPrimitive)?.contentOrNull } == idText
}

// ─────────────────────────── legacy SSE ───────────────────────────

/**
 * 旧版 SSE 传输：
 * - GET <base>/sse 长连接，`event: endpoint` 给出 POST 消息地址，`event: message` 携带 JSON-RPC 响应
 * - **endpoint 必须与 baseUrl 同源**（scheme + host + port）：跨源 endpoint 直接拒绝，绝不把 Bearer / 自定义头发给第三方
 * - POST 消息地址（POST 本身 202/200 无响应体，响应经 SSE 回传）
 * - 断线后按 ReconnectPolicy 退避重连；重连拿到新的同源 endpoint 后回调 onReconnected 重新握手
 * - 每次 GET / POST 的每一跳重定向都经过 PublicCredentialGuard；跨主机重定向剥离敏感头，query 参数只回填到同源跳
 * - request() 全程 suspend（withTimeout + deferred.await），不阻塞线程并响应协程取消
 */
class SseMcpTransport(
    private val baseUrl: HttpUrl,
    private val headers: Map<String, String>,
    client: OkHttpClient = McpHttpSupport.defaultClient(),
    private val reconnectPolicy: ReconnectPolicy = ReconnectPolicy(),
    private val maxRedirects: Int = 5,
    private val queryParams: Map<String, String> = emptyMap()
) : McpTransport() {
    override val label: String = "sse:${baseUrl.host}:${baseUrl.port}"

    private val sseClient: OkHttpClient = client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val postClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    @Volatile private var messagesUrl: HttpUrl? = null
    @Volatile private var endpointReady = CountDownLatch(1)
    @Volatile private var startError: Throwable? = null
    @Volatile private var closed = false
    @Volatile private var activeResponse: Response? = null
    @Volatile private var readerThread: Thread? = null
    @Volatile var connectionCount: Int = 0
        private set

    override suspend fun start() {
        if (closed) throw IOException("MCP SSE transport closed")
        if (readerThread?.isAlive == true) return
        endpointReady = CountDownLatch(1)
        startError = null
        messagesUrl = null
        val thread = Thread({ streamLoop() }, "mcp-sse-${baseUrl.host}")
        thread.isDaemon = true
        readerThread = thread
        thread.start()
        val ready = withContext(Dispatchers.IO) { endpointReady.await(15, TimeUnit.SECONDS) }
        if (!ready) {
            close()
            throw IOException("MCP SSE endpoint not ready within 15s")
        }
        startError?.let { throw IOException("MCP SSE connect failed: ${it.message}", it) }
        if (messagesUrl == null) throw IOException("MCP SSE endpoint missing")
    }

    private fun streamLoop() {
        var connectedOnce = false
        var attempt = 0
        while (!closed) {
            try {
                val response = openSseStream()
                activeResponse = response
                val source = response.body?.source() ?: run {
                    response.close()
                    throw IOException("Empty SSE body")
                }
                response.use {
                    val parser = SseParser()
                    while (!closed) {
                        val line = source.readUtf8Line() ?: break
                        val event = parser.feedLine(line) ?: continue
                        handleEvent(event, reconnect = connectedOnce)
                        if (event.event == "endpoint") {
                            connectedOnce = true
                            attempt = 0
                        }
                    }
                }
                activeResponse = null
                if (closed) return
                throw IOException("SSE stream closed by server")
            } catch (e: Exception) {
                activeResponse = null
                if (closed) return
                if (!connectedOnce) {
                    startError = e
                    endpointReady.countDown()
                    return
                }
                attempt++
                if (reconnectPolicy.exhausted(attempt)) {
                    messagesUrl = null
                    failPending(IOException("MCP SSE reconnect exhausted: ${e.message}"))
                    return
                }
                runCatching { Thread.sleep(reconnectPolicy.delayFor(attempt)) }
            }
        }
    }

    private fun handleEvent(event: SseEvent, reconnect: Boolean) {
        when (event.event) {
            "endpoint" -> {
                val resolved = baseUrl.resolve(event.data.trim())
                    ?: throw IOException("Invalid SSE endpoint")
                // S1：endpoint 必须同源。跨源绝对 URL 会让后续 POST 把 Authorization / 自定义凭据头发给第三方 → 直接拒绝
                if (!McpHttpSupport.isSameOrigin(resolved, baseUrl)) {
                    messagesUrl = null
                    throw IOException(
                        "Cross-origin SSE endpoint rejected: ${resolved.scheme}://${resolved.host}:${resolved.port} " +
                            "(expected ${baseUrl.scheme}://${baseUrl.host}:${baseUrl.port})"
                    )
                }
                messagesUrl = resolved
                connectionCount++
                endpointReady.countDown()
                if (reconnect) {
                    Breadcrumbs.add("mcp.sse.reconnected ${baseUrl.host}")
                    runCatching { onReconnected?.invoke() }
                }
            }
            "message" -> {
                val obj = runCatching { MCP_JSON.parseToJsonElement(event.data).jsonObject }.getOrNull() ?: return
                val id = obj["id"] ?: return
                pending.remove(id.toString())?.complete(obj)
            }
        }
    }

    private fun openSseStream(): Response {
        var url = McpHttpSupport.sseEndpoint(baseUrl)
        var hopHeaders = headers
        var redirects = 0
        while (true) {
            val sendUrl = if (McpHttpSupport.isSameOrigin(url, baseUrl)) {
                McpHttpSupport.appendQuery(url, queryParams)
            } else {
                url
            }
            PublicCredentialGuard.guardExchange(sendUrl, hopHeaders.keys)
            val builder = Request.Builder()
                .url(sendUrl)
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
            hopHeaders.forEach { (k, v) -> builder.header(k, v) }
            val response = sseClient.newCall(builder.get().build()).execute()
            if (response.isRedirect) {
                val location = response.header("Location")
                response.close()
                redirects++
                if (redirects > maxRedirects) throw IOException("Too many redirects (> $maxRedirects)")
                val next = McpHttpSupport.resolveRedirect(url, location) ?: throw IOException("Redirect without Location")
                hopHeaders = McpHttpSupport.nextHopHeaders(url, next, hopHeaders)
                url = next
                continue
            }
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                throw IOException("MCP SSE HTTP $code")
            }
            return response
        }
    }

    override suspend fun request(message: JsonObject, timeoutMs: Long): JsonObject? {
        if (closed) throw IOException("MCP SSE transport closed")
        val id = message["id"]
        if (id == null) {
            postMessage(message)
            return null
        }
        val key = id.toString()
        val deferred = CompletableDeferred<JsonObject>()
        pending[key] = deferred
        try {
            postMessage(message)
            return try {
                withTimeout(timeoutMs.coerceAtLeast(100L)) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                throw IOException("MCP SSE response timeout after ${timeoutMs}ms")
            }
        } finally {
            pending.remove(key)
        }
    }

    private suspend fun postMessage(message: JsonObject) {
        val origin = messagesUrl ?: throw IOException("MCP SSE transport not connected")
        if (!McpHttpSupport.isSameOrigin(origin, baseUrl)) {
            messagesUrl = null
            throw EndpointSecurityException("Refusing to POST MCP messages to cross-origin endpoint")
        }
        val bodyText = message.toString()
        var url = origin
        var hopHeaders = headers
        var redirects = 0
        loop@ while (true) {
            currentCoroutineContext().ensureActive()
            val sendUrl = if (McpHttpSupport.isSameOrigin(url, baseUrl)) {
                McpHttpSupport.appendQuery(url, queryParams)
            } else {
                url
            }
            PublicCredentialGuard.guardExchange(sendUrl, hopHeaders.keys)
            val builder = Request.Builder()
                .url(sendUrl)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
            hopHeaders.forEach { (k, v) -> builder.header(k, v) }
            val response = postClient.newCall(builder.post(bodyText.toRequestBody(McpHttpSupport.JSON_MEDIA)).build()).await()
            if (response.isRedirect) {
                val location = response.header("Location")
                response.close()
                redirects++
                if (redirects > maxRedirects) throw IOException("Too many redirects (> $maxRedirects)")
                val next = McpHttpSupport.resolveRedirect(url, location) ?: throw IOException("Redirect without Location")
                hopHeaders = McpHttpSupport.nextHopHeaders(url, next, hopHeaders)
                url = next
                continue@loop
            }
            response.use { resp ->
                if (resp.code == 404) throw McpSessionExpiredException()
                if (!resp.isSuccessful) throw IOException("MCP SSE POST HTTP ${resp.code}")
                withContext(Dispatchers.IO) { resp.body?.string() }
            }
            return
        }
    }

    private fun failPending(error: Throwable) {
        pending.values.forEach { runCatching { it.completeExceptionally(error) } }
        pending.clear()
    }

    override fun close() {
        closed = true
        messagesUrl = null
        runCatching { activeResponse?.close() }
        runCatching { readerThread?.interrupt() }
        failPending(IOException("MCP SSE transport closed"))
    }
}
