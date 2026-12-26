package com.cellclaw.service

import android.content.Context
import android.util.Log
import com.cellclaw.config.AppConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 本地通知 MCP 服务（仅 127.0.0.1）：
 * - JSON-RPC 2.0：initialize / tools/list / tools/call / ping
 * - 工具：getCurrentNotifications / waitForNotification / stopWaitingForNotification
 * - GET /mcp 或 /sse 提供 notifications/message SSE 流；POST /messages 兼容旧版 SSE 传输
 * - 鉴权：Bearer / Basic（用户名 cellclaw，密码为令牌）/ query token；常量时间比较
 * - 加固：Host/Origin 校验防 DNS rebinding、CORS 白名单、100 请求/15 分钟/IP 限流、10MB body 上限、安全响应头
 */
@Singleton
class NotificationMcpServer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }
    private val rateLimiter = McpRateLimiter(100, 15 * 60_000L)
    private val sessions = ConcurrentHashMap.newKeySet<String>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<CapturedNotification?>>()
    private val waitJobs = ConcurrentHashMap<String, Job>()
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()

    @Volatile private var running = false
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var scope: CoroutineScope? = null

    @Synchronized
    fun syncWithConfig() {
        if (appConfig.mcpServerEnabled) start() else stop()
    }

    @Synchronized
    fun start() {
        if (running) return
        appConfig.ensureMcpAccessToken()
        try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(InetAddress.getByName(BIND_HOST), PORT))
            serverSocket = socket
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = newScope
            running = true
            newScope.launch {
                while (isActive && running) {
                    val client = try {
                        socket.accept()
                    } catch (e: SocketException) {
                        break
                    } catch (e: IOException) {
                        if (!running) break
                        continue
                    }
                    activeSockets.add(client)
                    launch { handleConnection(client) }
                }
            }
            Log.i(TAG, "Notification MCP server started at http://$BIND_HOST:$PORT/mcp")
        } catch (e: Exception) {
            running = false
            serverSocket = null
            Log.e(TAG, "Unable to start MCP server: ${e.message}")
        }
    }

    @Synchronized
    fun stop() {
        if (!running && serverSocket == null) return
        running = false
        stopWaiting()
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope?.cancel()
        scope = null
        Log.i(TAG, "Notification MCP server stopped")
    }

    fun isRunning(): Boolean = running

    fun endpoint(): String = "http://$BIND_HOST:$PORT/mcp"

    fun currentToken(): String = appConfig.ensureMcpAccessToken()

    private suspend fun handleConnection(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ", limit = 3)
            if (parts.size < 2) {
                sendJson(output, 400, errorBody(null, -32600, "Bad request"))
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }
            val path = target.substringBefore('?')
            val query = parseQuery(target.substringAfter('?', ""))
            val origin = headers["origin"]

            // DNS rebinding 防护：只接受本机 Host 与白名单 Origin
            val host = headers["host"]?.lowercase()
            if (!McpGuard.hostAllowed(host)) {
                sendJson(output, 403, errorBody(null, -32003, "Host not allowed"))
                return
            }
            if (!McpGuard.originAllowed(origin)) {
                sendJson(output, 403, errorBody(null, -32003, "Origin not allowed"))
                return
            }
            if (!rateLimiter.allow("127.0.0.1")) {
                sendJson(output, 429, errorBody(null, -32029, "Rate limit exceeded"), mapOf("Retry-After" to "900"))
                return
            }

            if (method == "OPTIONS") {
                sendEmpty(output, 204, origin)
                return
            }
            if (path == "/health" && method == "GET") {
                sendJson(
                    output, 200,
                    buildJsonObject {
                        put("status", "ok")
                        put("service", "cellclaw-notification-mcp")
                        put("running", running)
                    }.toString(),
                    origin = origin
                )
                return
            }

            if (path != "/mcp" && path != "/messages" && path != "/sse") {
                sendJson(output, 404, errorBody(null, -32601, "Not found"), origin = origin)
                return
            }
            if (!isAuthorized(headers, query)) {
                sendJson(
                    output, 401,
                    errorBody(null, -32001, "Unauthorized"),
                    mapOf("WWW-Authenticate" to "Bearer realm=\"CellClaw\""),
                    origin
                )
                return
            }

            if (method == "GET" && (path == "/sse" || path == "/mcp")) {
                val accept = headers["accept"]?.lowercase().orEmpty()
                if (path == "/sse" || accept.contains("text/event-stream")) {
                    streamSse(socket, output, legacy = path == "/sse", origin = origin)
                    return
                }
                sendJson(output, 405, errorBody(null, -32005, "Use POST for JSON-RPC"), origin = origin)
                return
            }
            if (method != "POST") {
                sendJson(output, 405, errorBody(null, -32005, "Method not allowed"), origin = origin)
                return
            }

            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
            if (contentLength > MAX_BODY_BYTES) {
                sendJson(output, 413, errorBody(null, -32013, "Request body too large"), origin = origin)
                return
            }
            val bodyBytes = if (contentLength > 0) {
                val buf = ByteArray(contentLength.toInt())
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n < 0) break
                    read += n
                }
                if (read == buf.size) buf else buf.copyOf(read)
            } else {
                readBodyUntilEof(input)
            }
            if (bodyBytes.size > MAX_BODY_BYTES) {
                sendJson(output, 413, errorBody(null, -32013, "Request body too large"), origin = origin)
                return
            }
            val body = bodyBytes.toString(Charsets.UTF_8)
            val sessionHeader = headers["mcp-session-id"]
            if (!sessionHeader.isNullOrBlank() && sessionHeader !in sessions) {
                sendJson(output, 404, errorBody(null, -32004, "Session not found"), origin = origin)
                return
            }
            val response = handleRpcBody(body, sessionHeader, origin)
            if (response == null) {
                sendEmpty(output, 202, origin)
            } else {
                val extra = if (response.sessionId != null) mapOf("Mcp-Session-Id" to response.sessionId) else emptyMap()
                sendJson(output, 200, response.body, extra, origin)
            }
        } catch (e: IOException) {
            Log.d(TAG, "MCP connection closed: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "MCP connection error: ${e.message}")
        } finally {
            activeSockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private data class RpcResponse(val body: String, val sessionId: String? = null)

    private suspend fun handleRpcBody(body: String, sessionHeader: String?, origin: String?): RpcResponse? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return RpcResponse(errorBody(null, -32700, "Parse error"))
        val id = root["id"]
        val method = root["method"]?.jsonPrimitive?.contentOrNull
        val params = root["params"]?.jsonObject ?: JsonObject(emptyMap())
        if (method == null) return RpcResponse(errorBody(id, -32600, "Invalid Request"))
        if (id == null && method.startsWith("notifications/")) return null

        return when (method) {
            "initialize" -> {
                val sessionId = UUID.randomUUID().toString()
                if (sessions.size > 128) sessions.clear()
                sessions.add(sessionId)
                val result = buildJsonObject {
                    put("protocolVersion", "2025-03-26")
                    putJsonObject("capabilities") {
                        putJsonObject("tools") { put("listChanged", false) }
                        putJsonObject("notifications") {}
                    }
                    putJsonObject("serverInfo") {
                        put("name", "cellclaw-notification-mcp")
                        put("version", "0.11.0")
                    }
                }
                RpcResponse(successBody(id, result), sessionId)
            }
            "ping" -> RpcResponse(successBody(id, buildJsonObject {}))
            "tools/list" -> RpcResponse(successBody(id, buildJsonObject { put("tools", toolDefinitions()) }))
            "tools/call" -> {
                val name = params["name"]?.jsonPrimitive?.contentOrNull
                    ?: return RpcResponse(errorBody(id, -32602, "Missing tool name"))
                val args = params["arguments"]?.jsonObject ?: JsonObject(emptyMap())
                try {
                    val result = callTool(name, args)
                    RpcResponse(successBody(id, result))
                } catch (e: IllegalArgumentException) {
                    RpcResponse(errorBody(id, -32602, e.message ?: "Invalid params"))
                } catch (e: Exception) {
                    RpcResponse(errorBody(id, -32603, e.message ?: "Internal error"))
                }
            }
            else -> RpcResponse(errorBody(id, -32601, "Method not found: $method"))
        }
    }

    private fun toolDefinitions(): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("name", "getCurrentNotifications")
            put("description", "Get recent captured notifications with optional package filter and limit (1-100).")
            put("inputSchema", buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("package") { put("type", "string"); put("description", "Android package name filter") }
                    putJsonObject("limit") {
                        put("type", "integer"); put("minimum", 1); put("maximum", 100)
                        put("description", "Max notifications to return (default 20)")
                    }
                }
                put("additionalProperties", false)
            })
        })
        add(buildJsonObject {
            put("name", "waitForNotification")
            put("description", "Wait for the next notification, optionally filtered by package, with timeout.")
            put("inputSchema", buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("package") { put("type", "string"); put("description", "Optional package filter") }
                    putJsonObject("timeout_seconds") {
                        put("type", "integer"); put("minimum", 1); put("maximum", 300)
                        put("description", "Timeout in seconds (default 30, max 300)")
                    }
                }
                put("additionalProperties", false)
            })
        })
        add(buildJsonObject {
            put("name", "stopWaitingForNotification")
            put("description", "Cancel all pending waitForNotification calls.")
            put("inputSchema", buildJsonObject { put("type", "object"); put("additionalProperties", false) })
        })
    }

    private suspend fun callTool(name: String, args: JsonObject): JsonObject = when (name) {
        "getCurrentNotifications" -> {
            val pkg = args["package"]?.jsonPrimitive?.contentOrNull
            val limitRaw = args["limit"]?.jsonPrimitive?.intOrNull ?: args["limit"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 20
            if (limitRaw !in 1..100) throw IllegalArgumentException("limit must be between 1 and 100")
            val all = synchronized(CellClawNotificationListener.recentNotifications) {
                CellClawNotificationListener.recentNotifications.toList()
            }
            val filtered = all.filter { pkg.isNullOrBlank() || it.packageName == pkg }.take(limitRaw)
            val structured = buildJsonObject {
                put("count", filtered.size)
                put("notifications", buildJsonArray { filtered.forEach { add(capturedNotificationToJson(it)) } })
            }
            toolResult(structured)
        }
        "waitForNotification" -> {
            val pkg = args["package"]?.jsonPrimitive?.contentOrNull
            val timeoutRaw = args["timeout_seconds"]?.jsonPrimitive?.intOrNull
                ?: args["timeout_seconds"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 30
            if (timeoutRaw !in 1..300) throw IllegalArgumentException("timeout_seconds must be between 1 and 300")
            val notification = waitForNotification(pkg, timeoutRaw.toLong())
            val structured = buildJsonObject {
                put("timed_out", notification == null)
                if (notification != null) put("notification", capturedNotificationToJson(notification))
                else put("notification", JsonNull)
            }
            toolResult(structured)
        }
        "stopWaitingForNotification" -> {
            val stopped = stopWaiting()
            toolResult(buildJsonObject { put("stopped", stopped) })
        }
        else -> throw IllegalArgumentException("Unknown tool: $name")
    }

    private fun toolResult(structured: JsonObject): JsonObject = buildJsonObject {
        putJsonArray("content") {
            add(buildJsonObject {
                put("type", "text")
                put("text", json.encodeToString(JsonObject.serializer(), structured))
            })
        }
        put("structuredContent", structured)
        put("isError", false)
    }

    private suspend fun waitForNotification(packageName: String?, timeoutSeconds: Long): CapturedNotification? {
        val id = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<CapturedNotification?>()
        waiters[id] = deferred
        val s = scope ?: return null
        val job = s.launch {
            val found = CellClawNotificationListener.notificationEvents
                .firstOrNull { packageName.isNullOrBlank() || it.packageName == packageName }
            deferred.complete(found)
        }
        waitJobs[id] = job
        return try {
            withTimeoutOrNull(timeoutSeconds * 1000L) { deferred.await() }
        } finally {
            job.cancel()
            waiters.remove(id)
            waitJobs.remove(id)
        }
    }

    private fun stopWaiting(): Int {
        val count = waiters.size
        waitJobs.values.forEach { it.cancel() }
        waiters.values.forEach { it.complete(null) }
        waiters.clear()
        waitJobs.clear()
        return count
    }

    private suspend fun streamSse(
        socket: Socket,
        output: BufferedOutputStream,
        legacy: Boolean,
        origin: String?
    ) {
        try {
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/event-stream; charset=utf-8\r\n")
                append("Cache-Control: no-cache, no-store\r\n")
                append("Connection: keep-alive\r\n")
                append("X-Accel-Buffering: no\r\n")
                append(SECURITY_HEADERS)
                if (origin != null) append("Access-Control-Allow-Origin: $origin\r\nVary: Origin\r\n")
                append("\r\n")
            }
            output.write(header.toByteArray(Charsets.UTF_8))
            output.flush()
            if (legacy) {
                val sessionId = UUID.randomUUID().toString()
                sessions.add(sessionId)
                writeSseEvent(output, "endpoint", "/messages?sessionId=$sessionId")
            }
            while (running && !socket.isClosed) {
                val notification = withTimeoutOrNull(SSE_KEEPALIVE_MS) {
                    CellClawNotificationListener.notificationEvents.firstOrNull()
                }
                if (notification != null) {
                    val payload = buildJsonObject {
                        put("jsonrpc", "2.0")
                        put("method", "notifications/message")
                        putJsonObject("params") {
                            put("notification", capturedNotificationToJson(notification))
                        }
                    }.toString()
                    writeSseEvent(output, "message", payload)
                } else {
                    output.write(": ping\n\n".toByteArray(Charsets.UTF_8))
                    output.flush()
                }
            }
        } catch (e: IOException) {
            // client disconnected
        } catch (e: Exception) {
            Log.d(TAG, "SSE stream ended: ${e.message}")
        } finally {
            runCatching { output.close() }
            runCatching { socket.close() }
        }
    }

    private fun writeSseEvent(output: BufferedOutputStream, event: String, data: String) {
        val payload = "event: $event\ndata: $data\n\n"
        output.write(payload.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun successBody(id: JsonElement?, result: JsonElement): String = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id) else put("id", JsonNull)
        put("result", result)
    }.toString()

    private fun errorBody(id: JsonElement?, code: Int, message: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id) else put("id", JsonNull)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }.toString()

    private fun sendJson(
        output: BufferedOutputStream,
        status: Int,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
        origin: String? = null
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $status ${reasonPhrase(status)}\r\n")
        sb.append("Content-Type: application/json; charset=utf-8\r\n")
        sb.append("Content-Length: ${bytes.size}\r\n")
        sb.append(SECURITY_HEADERS)
        if (origin != null) sb.append("Access-Control-Allow-Origin: $origin\r\nVary: Origin\r\n")
        sb.append("Access-Control-Allow-Headers: Authorization, Content-Type, Mcp-Session-Id\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
        extraHeaders.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun sendEmpty(output: BufferedOutputStream, status: Int, origin: String?) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $status ${reasonPhrase(status)}\r\n")
        sb.append("Content-Length: 0\r\n")
        sb.append(SECURITY_HEADERS)
        if (origin != null) sb.append("Access-Control-Allow-Origin: $origin\r\nVary: Origin\r\n")
        sb.append("Access-Control-Allow-Headers: Authorization, Content-Type, Mcp-Session-Id\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun isAuthorized(headers: Map<String, String>, query: Map<String, String>): Boolean {
        val expected = appConfig.ensureMcpAccessToken()
        val auth = headers["authorization"]
        val provided = when {
            auth?.startsWith("Bearer ", ignoreCase = true) == true -> auth.substring(7).trim()
            auth?.startsWith("Basic ", ignoreCase = true) == true -> {
                runCatching {
                    String(java.util.Base64.getDecoder().decode(auth.substring(6).trim()), Charsets.UTF_8)
                        .substringAfter(':', "")
                }.getOrNull()
            }
            query["token"] != null -> query["token"]
            else -> null
        }
        if (provided.isNullOrBlank()) return false
        return McpGuard.constantTimeEquals(provided, expected)
    }

    private fun readLine(input: BufferedInputStream, maxLength: Int = 16_384): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.endsWith("\r")) sb.setLength(sb.length - 1)
                return sb.toString()
            }
            if (sb.length >= maxLength) throw IOException("Header line too long")
            sb.append(b.toChar())
            prev = b
        }
    }

    private fun readBodyUntilEof(input: BufferedInputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (out.size() <= MAX_BODY_BYTES) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx < 0) return@mapNotNull null
            val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull() ?: ""
            key to value
        }.toMap()
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        204 -> "No Content"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        else -> "OK"
    }

    companion object {
        private const val TAG = "NotificationMcp"
        const val BIND_HOST = "127.0.0.1"
        const val PORT = 8765
        private const val MAX_BODY_BYTES = 10 * 1024 * 1024L
        private const val SSE_KEEPALIVE_MS = 15_000L

        private const val SECURITY_HEADERS =
            "Cache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "X-Frame-Options: DENY\r\n" +
                "Content-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\n" +
                "Strict-Transport-Security: max-age=31536000\r\n" +
                "Referrer-Policy: no-referrer\r\n"
    }
}

internal object McpGuard {
    private val allowedHosts = setOf(
        "127.0.0.1:${NotificationMcpServer.PORT}",
        "localhost:${NotificationMcpServer.PORT}",
        "127.0.0.1",
        "localhost"
    )
    private val allowedOrigins = setOf(
        "http://127.0.0.1:${NotificationMcpServer.PORT}",
        "http://localhost:${NotificationMcpServer.PORT}"
    )

    fun hostAllowed(host: String?): Boolean = host == null || host.lowercase() in allowedHosts

    fun originAllowed(origin: String?): Boolean = origin == null || origin in allowedOrigins

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

internal class McpRateLimiter(
    private val maxRequests: Int,
    private val windowMs: Long
) {
    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun allow(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val queue = hits.computeIfAbsent(key) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && now - queue.peekFirst() > windowMs) queue.removeFirst()
            if (queue.size >= maxRequests) return false
            queue.addLast(now)
            return true
        }
    }
}

internal fun capturedNotificationToJson(n: CapturedNotification): JsonObject = buildJsonObject {
    put("package", n.packageName)
    put("title", n.title)
    put("text", n.text)
    put("timestamp", n.timestamp)
    put("key", n.key)
    put("channel_id", n.channelId)
    put("is_group_summary", n.isGroupSummary)
    put("has_picture", n.hasPicture)
    n.color?.let { put("color", it) }
    n.progress?.let { put("progress", it) }
    n.progressMax?.let { put("progress_max", it) }
    n.badgeNumber?.let { put("badge_number", it) }
    if (n.history.isNotEmpty()) put("history", buildJsonArray { n.history.forEach { add(it) } })
    if (n.actions.isNotEmpty()) {
        put("actions", buildJsonArray {
            n.actions.forEach { action ->
                add(buildJsonObject {
                    put("index", action.index)
                    put("title", action.title)
                    put("accepts_text", action.acceptsText)
                })
            }
        })
    }
}
