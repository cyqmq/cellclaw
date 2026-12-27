package com.cellclaw.mcp

import com.cellclaw.crash.Breadcrumbs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * MCP 客户端（JSON-RPC 2.0，全 suspend）：
 * - connect：initialize 握手 + notifications/initialized；可重试 IO 失败按次数退避，安全策略拒绝不重试
 * - tools/list、tools/call；服务器返回 404（会话失效）时自动重新握手并重试一次
 * - SSE 传输重连后由 onReconnected 在后台线程重新握手
 */
class McpClient(
    val serverName: String,
    private val transport: McpTransport,
    private val connectAttempts: Int = 3,
    private val retryBaseMs: Long = 400L,
    private val requestTimeoutMs: Long = McpTransport.DEFAULT_TIMEOUT_MS,
    private val onStateChanged: ((McpClientState, String?) -> Unit)? = null
) : Closeable {
    private val handshakeMutex = Mutex()
    private val idGen = AtomicLong(1)

    @Volatile var state: McpClientState = McpClientState.DISCONNECTED
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var protocolVersion: String = PROTOCOL_VERSION
        private set
    @Volatile var reconnectCount: Int = 0
        private set

    init {
        transport.onReconnected = {
            // 传输层读线程不能阻塞：后台线程重新握手（runBlocking 仅运行在这个专用线程上）
            Thread({
                runBlocking {
                    handshakeMutex.withLock {
                        runCatching {
                            handshake()
                            setState(McpClientState.READY, null)
                            reconnectCount++
                        }.onFailure {
                            setState(McpClientState.RECONNECTING, it.message)
                        }
                    }
                }
            }, "mcp-reinit-${serverName.take(16)}").apply { isDaemon = true }.start()
        }
    }

    suspend fun connect() {
        setState(McpClientState.CONNECTING, null)
        var last: Throwable? = null
        val attempts = connectAttempts.coerceAtLeast(1)
        for (attempt in 1..attempts) {
            try {
                transport.start()
                handshakeMutex.withLock { handshake() }
                setState(McpClientState.READY, null)
                return
            } catch (e: EndpointSecurityException) {
                last = e
                break // 安全策略拒绝不重试
            } catch (e: kotlinx.coroutines.CancellationException) {
                setState(McpClientState.DISCONNECTED, null)
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt < attempts && retryBaseMs > 0) {
                    delay(retryBaseMs * attempt)
                }
            }
        }
        setState(McpClientState.FAILED, last?.message)
        throw last ?: IOException("MCP connect failed")
    }

    /** 状态变化统一入口：同步 state / lastError 并通知管理端更新 UI 状态流（UX-3）。 */
    private fun setState(next: McpClientState, error: String?) {
        state = next
        val visibleError = if (next == McpClientState.FAILED || next == McpClientState.RECONNECTING) error else null
        lastError = visibleError
        runCatching { onStateChanged?.invoke(next, visibleError) }
    }

    suspend fun listTools(): List<McpToolDef> = withSessionRetry {
        val result = request("tools/list", buildJsonObject {})
        (result["tools"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            McpToolDef(
                name = name,
                description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                inputSchema = (obj["inputSchema"] as? JsonObject) ?: JsonObject(emptyMap())
            )
        }.orEmpty()
    }

    suspend fun callTool(name: String, arguments: JsonObject): McpToolCallResult = withSessionRetry {
        val result = request(
            "tools/call",
            buildJsonObject {
                put("name", name)
                put("arguments", arguments)
            }
        )
        McpToolCallResult(
            content = (result["content"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty(),
            structuredContent = result["structuredContent"],
            isError = result["isError"]?.jsonPrimitive?.booleanOrNull ?: false
        )
    }

    override fun close() {
        setState(McpClientState.DISCONNECTED, null)
        runCatching { transport.close() }
    }

    private suspend fun handshake() {
        val result = request(
            "initialize",
            buildJsonObject {
                put("protocolVersion", PROTOCOL_VERSION)
                putJsonObject("capabilities") {}
                putJsonObject("clientInfo") {
                    put("name", "cellclaw")
                    put("version", "0.16.0")
                }
            }
        )
        result["protocolVersion"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { protocolVersion = it }
        val initialized = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", "notifications/initialized")
        }
        transport.sendNotification(initialized)
    }

    private suspend fun request(method: String, params: JsonObject?): JsonObject {
        val id = idGen.getAndIncrement()
        val message = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }
        val response = transport.request(message, requestTimeoutMs)
            ?: throw IOException("No MCP response for $method")
        (response["error"] as? JsonObject)?.let { error ->
            val msg = error["message"]?.jsonPrimitive?.contentOrNull ?: "MCP error"
            throw McpRemoteException(error["code"]?.jsonPrimitive?.intOrNull ?: -1, msg)
        }
        return response["result"] as? JsonObject ?: JsonObject(emptyMap())
    }

    private suspend fun <T> withSessionRetry(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: McpSessionExpiredException) {
            handshakeMutex.withLock {
                handshake()
                setState(McpClientState.READY, null)
            }
            Breadcrumbs.add("mcp.session.reinit $serverName")
            block()
        }
    }

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
    }
}
