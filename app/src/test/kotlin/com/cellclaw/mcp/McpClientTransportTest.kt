package com.cellclaw.mcp

import com.cellclaw.tools.ToolRegistry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val testJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun rpcResult(id: JsonElement?, resultJson: String): String =
    """{"jsonrpc":"2.0","id":${id?.toString() ?: "null"},"result":$resultJson}"""

private fun rpcObj(id: JsonElement?, resultJson: String): JsonObject =
    testJson.parseToJsonElement(rpcResult(id, resultJson)).jsonObject

/** 测试用极简 HTTP/1.1 服务端（原始 ServerSocket 实现，避免依赖 JDK 自带 httpserver 模块）。 */
private class RawHttpServer(private val handler: (RawExchange) -> Unit) : Closeable {
    private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var closed = false
    val port: Int get() = serverSocket.localPort

    init {
        pool.execute {
            while (!closed) {
                val socket = try {
                    serverSocket.accept()
                } catch (e: IOException) {
                    break
                }
                pool.execute { handle(socket) }
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) break
                read += n
            }
            handler(RawExchange(socket, method, target, headers, if (read == length) body else body.copyOf(read)))
        } catch (_: IOException) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.endsWith("\r")) sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
        }
    }

    override fun close() {
        closed = true
        runCatching { serverSocket.close() }
        pool.shutdownNow()
    }
}

private class RawExchange(
    socket: Socket,
    val method: String,
    val target: String,
    val headers: Map<String, String>,
    val body: ByteArray
) {
    private val output = socket.getOutputStream()

    fun respond(status: Int, contentType: String?, bodyText: String, extraHeaders: Map<String, String> = emptyMap()) {
        val bytes = bodyText.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder("HTTP/1.1 $status X\r\n")
        if (contentType != null) sb.append("Content-Type: $contentType\r\n")
        extraHeaders.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    fun startStream(contentType: String) {
        val sb = StringBuilder("HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nTransfer-Encoding: chunked\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    fun writeChunk(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return
        output.write("${Integer.toHexString(bytes.size)}\r\n".toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.write("\r\n".toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    fun endStream() {
        runCatching {
            output.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
        }
    }
}

/** 极简 Streamable HTTP MCP 服务端（initialize / tools/list 以 SSE 返回 / tools/call / 会话 404）。 */
private class MiniHttpMcpServer {
    private val server = RawHttpServer { exchange -> handle(exchange) }
    val url: String get() = "http://127.0.0.1:${server.port}/mcp"
    val initializeCount = AtomicInteger(0)
    data class Recorded(val method: String, val path: String, val authorization: String?, val sessionId: String?, val trace: String?, val body: String)
    val requests: MutableList<Recorded> = Collections.synchronizedList(mutableListOf())
    @Volatile var expireNextCall = false
    @Volatile var redirectTo: String? = null

    private fun handle(exchange: RawExchange) {
        if (exchange.method != "POST" || exchange.target.substringBefore('?') != "/mcp") {
            exchange.respond(404, null, "")
            return
        }
        val body = exchange.body.toString(Charsets.UTF_8)
        requests += Recorded(
            exchange.method, exchange.target,
            exchange.headers["authorization"], exchange.headers["mcp-session-id"], exchange.headers["x-trace"], body
        )
        redirectTo?.let { target ->
            exchange.respond(307, null, "", mapOf("Location" to target))
            return
        }
        val obj = testJson.parseToJsonElement(body).jsonObject
        val method = obj["method"]?.jsonPrimitive?.contentOrNull
        val id = obj["id"]
        when (method) {
            "initialize" -> {
                initializeCount.incrementAndGet()
                exchange.respond(
                    200, "application/json",
                    rpcResult(id, """{"protocolVersion":"2025-05-26","capabilities":{"tools":{}},"serverInfo":{"name":"mini"}}"""),
                    mapOf("Mcp-Session-Id" to "sess-1")
                )
            }
            "notifications/initialized" -> exchange.respond(202, null, "")
            "tools/list" -> {
                if (exchange.headers["mcp-session-id"] != "sess-1") {
                    exchange.respond(404, null, "")
                    return
                }
                val tools = """{"tools":[{"name":"echo","description":"Echo text","inputSchema":{"type":"object","properties":{"text":{"type":"string","description":"text to echo"}},"required":["text"]}}]}"""
                exchange.startStream("text/event-stream; charset=utf-8")
                exchange.writeChunk("event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{}}\n\n")
                exchange.writeChunk("event: message\ndata: ${rpcResult(id, tools)}\n\n")
                exchange.endStream()
            }
            "tools/call" -> {
                if (expireNextCall) {
                    expireNextCall = false
                    exchange.respond(404, null, "")
                    return
                }
                if (exchange.headers["mcp-session-id"] != "sess-1") {
                    exchange.respond(404, null, "")
                    return
                }
                val params = obj["params"]?.jsonObject
                val name = params?.get("name")?.jsonPrimitive?.contentOrNull
                val text = params?.get("arguments")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                val result = if (name == "echo") {
                    """{"content":[{"type":"text","text":"pong:$text"}],"structuredContent":{"echo":"$text"},"isError":false}"""
                } else {
                    """{"content":[{"type":"text","text":"unknown tool"}],"isError":true}"""
                }
                exchange.respond(200, "application/json", rpcResult(id, result))
            }
            else -> exchange.respond(400, null, "")
        }
    }

    fun close() = server.close()
}

/** 极简旧版 SSE MCP 服务端：/sse 推 endpoint 与 message，/messages 接收 JSON-RPC 并回推响应。 */
private class MiniSseMcpServer {
    private val server = RawHttpServer { exchange -> route(exchange) }
    val sseUrl: String get() = "http://127.0.0.1:${server.port}/sse"
    val initializeCount = AtomicInteger(0)
    val sseConnectCount = AtomicInteger(0)

    private class StreamHandle {
        val queue = LinkedBlockingQueue<String>()
    }

    private val streams: MutableList<StreamHandle> = Collections.synchronizedList(mutableListOf())

    private fun route(exchange: RawExchange) {
        when (exchange.target.substringBefore('?')) {
            "/sse" -> handleSse(exchange)
            "/messages" -> handleMessages(exchange)
            else -> exchange.respond(404, null, "")
        }
    }

    private fun handleSse(exchange: RawExchange) {
        sseConnectCount.incrementAndGet()
        val handle = StreamHandle()
        streams += handle
        try {
            exchange.startStream("text/event-stream; charset=utf-8")
            exchange.writeChunk("event: endpoint\ndata: /messages?sid=1\n\n")
            while (true) {
                val frame = handle.queue.poll(2, TimeUnit.SECONDS) ?: continue
                if (frame == "CLOSE") break
                exchange.writeChunk(frame)
            }
            exchange.endStream()
        } catch (_: IOException) {
        } finally {
            streams.remove(handle)
        }
    }

    private fun handleMessages(exchange: RawExchange) {
        val body = exchange.body.toString(Charsets.UTF_8)
        val obj = testJson.parseToJsonElement(body).jsonObject
        val method = obj["method"]?.jsonPrimitive?.contentOrNull
        val id = obj["id"]
        exchange.respond(202, null, "")
        when (method) {
            "initialize" -> {
                initializeCount.incrementAndGet()
                push(rpcResult(id, """{"protocolVersion":"2025-03-26","capabilities":{"tools":{}},"serverInfo":{"name":"mini-sse"}}"""))
            }
            "notifications/initialized" -> Unit
            "tools/list" -> push(rpcResult(id, """{"tools":[{"name":"echo","description":"Echo","inputSchema":{"type":"object","properties":{"text":{"type":"string"}}}}]}"""))
            "tools/call" -> {
                val text = obj["params"]?.jsonObject?.get("arguments")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                push(rpcResult(id, """{"content":[{"type":"text","text":"sse-pong:$text"}],"isError":false}"""))
            }
            else -> Unit
        }
    }

    private fun push(data: String) {
        val frame = "event: message\ndata: $data\n\n"
        streams.toList().lastOrNull()?.queue?.offer(frame)
    }

    fun closeCurrentStreams() {
        streams.toList().forEach { it.queue.offer("CLOSE") }
    }

    fun close() {
        closeCurrentStreams()
        server.close()
    }
}

private class FakeStore(
    @Volatile var configs: List<McpServerConfig>,
    private val tokens: MutableMap<String, String> = mutableMapOf()
) : McpServerStore {
    override fun load(): List<McpServerConfig> = configs
    override fun save(configs: List<McpServerConfig>) {
        this.configs = configs
    }
    override fun token(name: String): String? = tokens[name]
    override fun saveToken(name: String, token: String?) {
        if (token.isNullOrBlank()) tokens.remove(name) else tokens[name] = token
    }
}

private class FakeMcpTransport(
    private val handler: (JsonObject) -> JsonObject?
) : McpTransport() {
    override val label: String = "fake"
    @Volatile var closed: Boolean = false
        private set
    override fun request(message: JsonObject, timeoutMs: Long): JsonObject? = handler(message)
    override fun close() {
        closed = true
    }
}

private fun fakeResponder(onCall: (JsonObject) -> Unit = {}): (JsonObject) -> JsonObject? = { message ->
    val id = message["id"]
    when (message["method"]?.jsonPrimitive?.contentOrNull) {
        "initialize" -> rpcObj(id, """{"protocolVersion":"2025-03-26","capabilities":{"tools":{}},"serverInfo":{"name":"fake"}}""")
        "tools/list" -> rpcObj(id, """{"tools":[{"name":"echo","description":"Echo tool","inputSchema":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}}]}""")
        "tools/call" -> {
            onCall(message)
            rpcObj(id, """{"content":[{"type":"text","text":"pong"}],"structuredContent":{"ok":true},"isError":false}""")
        }
        else -> null
    }
}

class McpClientTransportTest {

    @Test
    fun `streamable http client handshakes lists tools calls them and reinitializes expired session`() {
        val server = MiniHttpMcpServer()
        val client = McpClient("mini", StreamableHttpTransport(server.url.toHttpUrl(), emptyMap()), connectAttempts = 1)
        try {
            client.connect()
            assertEquals(McpClientState.READY, client.state)
            assertEquals("2025-05-26", client.protocolVersion)
            assertEquals(1, server.initializeCount.get())

            val tools = client.listTools()
            assertEquals(1, tools.size)
            assertEquals("echo", tools.single().name)
            assertEquals("Echo text", tools.single().description)
            assertEquals("string", tools.single().inputSchema["properties"]!!.jsonObject["text"]!!.jsonObject["type"]!!.jsonPrimitive.content)

            val result = client.callTool("echo", buildJsonObject { put("text", "hi") })
            assertFalse(result.isError)
            assertEquals("pong:hi", result.text())
            assertEquals("hi", result.structuredContent!!.jsonObject["echo"]!!.jsonPrimitive.content)
            assertTrue(server.requests.any { it.body.contains("notifications/initialized") })
            assertEquals("sess-1", server.requests.last { it.body.contains("\"tools/call\"") }.sessionId)

            // 服务器返回 404（会话失效）→ 自动重新握手并重试一次
            server.expireNextCall = true
            val again = client.callTool("echo", buildJsonObject { put("text", "again") })
            assertEquals("pong:again", again.text())
            assertEquals(2, server.initializeCount.get())
            assertEquals(McpClientState.READY, client.state)
        } finally {
            client.close()
            server.close()
        }
    }

    @Test
    fun `public http with bearer token is refused before any network exchange`() {
        val transport = StreamableHttpTransport(
            "http://example.com/mcp".toHttpUrl(),
            mapOf("Authorization" to "Bearer secret-token")
        )
        val message = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "ping")
        }
        val error = runCatching { transport.request(message, 2_000) }.exceptionOrNull()
        assertTrue("expected EndpointSecurityException, got $error", error is EndpointSecurityException)
        assertTrue(error!!.message!!.contains("cleartext HTTP"))
        assertFalse(error.message!!.contains("secret-token"))
    }

    @Test
    fun `cross host redirect strips authorization but keeps non sensitive headers`() {
        val seenAuth = AtomicReference<String?>("unset")
        val seenTrace = AtomicReference<String?>("unset")
        val target = RawHttpServer { exchange ->
            seenAuth.set(exchange.headers["authorization"] ?: "none")
            seenTrace.set(exchange.headers["x-trace"] ?: "none")
            val body = exchange.body.toString(Charsets.UTF_8)
            val obj = testJson.parseToJsonElement(body).jsonObject
            exchange.respond(200, "application/json", rpcResult(obj["id"], """{"ok":true}"""))
        }
        val origin = MiniHttpMcpServer()
        try {
            origin.redirectTo = "http://localhost:${target.port}/target"
            val transport = StreamableHttpTransport(
                origin.url.toHttpUrl(),
                mapOf("Authorization" to "Bearer secret-token", "X-Trace" to "trace-1")
            )
            val message = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 7)
                put("method", "ping")
            }
            val response = transport.request(message, 5_000)
            assertNotNull(response)
            assertEquals(7, response!!["id"]!!.jsonPrimitive.content.toInt())
            // 第一跳（本机）收到敏感头；第二跳跨主机（localhost）被剥离
            assertEquals("Bearer secret-token", origin.requests.single().authorization)
            assertEquals("none", seenAuth.get())
            assertEquals("trace-1", seenTrace.get())
        } finally {
            origin.close()
            target.close()
        }
    }

    @Test
    fun `legacy sse transport connects calls tools and reconnects with re-handshake`() {
        val server = MiniSseMcpServer()
        val transport = SseMcpTransport(
            server.sseUrl.toHttpUrl(),
            emptyMap(),
            reconnectPolicy = ReconnectPolicy(initialDelayMs = 50L, maxDelayMs = 200L, maxAttempts = 6)
        )
        val client = McpClient("mini-sse", transport, connectAttempts = 1)
        try {
            client.connect()
            assertEquals(McpClientState.READY, client.state)
            assertEquals(1, server.initializeCount.get())
            assertEquals(1, server.sseConnectCount.get())

            val tools = client.listTools()
            assertEquals("echo", tools.single().name)
            val result = client.callTool("echo", buildJsonObject { put("text", "hi") })
            assertEquals("sse-pong:hi", result.text())

            // 服务端断开 SSE 流 → 客户端退避重连 → 拿到新 endpoint 后自动重新握手
            server.closeCurrentStreams()
            val deadline = System.currentTimeMillis() + 8_000L
            while (System.currentTimeMillis() < deadline && (server.initializeCount.get() < 2 || client.reconnectCount < 1)) {
                Thread.sleep(50)
            }
            assertTrue(
                "expected reconnect + reinitialize, inits=${server.initializeCount.get()} reconnects=${client.reconnectCount} conns=${server.sseConnectCount.get()}",
                server.initializeCount.get() >= 2
            )
            assertTrue(client.reconnectCount >= 1)
            assertTrue(server.sseConnectCount.get() >= 2)
            assertEquals(McpClientState.READY, client.state)

            // 重连后的新流仍可正常调用
            val again = client.callTool("echo", buildJsonObject { put("text", "after") })
            assertEquals("sse-pong:after", again.text())
        } finally {
            client.close()
            server.close()
        }
    }

    @Test
    fun `stdio transport speaks json rpc with a child process`() {
        val dir = Files.createTempDirectory("cellclaw-mcp-stdio").toFile()
        val source = File(dir, "FakeMcpStdioServer.java")
        source.writeText(FAKE_STDIO_SERVER_JAVA)
        val javac = findJdkTool("javac")
        val java = findJdkTool("java")
        assumeTrue("JDK javac/java required for stdio process test", javac != null && java != null)
        val compile = ProcessBuilder(javac!!, "-d", dir.absolutePath, source.absolutePath)
            .redirectErrorStream(true)
            .start()
        val compileOutput = compile.inputStream.bufferedReader().readText()
        assertTrue("javac failed: $compileOutput", compile.waitFor() == 0)
        val transport = StdioMcpTransport(listOf(java!!, "-cp", dir.absolutePath, "FakeMcpStdioServer"), defaultTimeoutMs = 10_000)
        val client = McpClient("stdio-demo", transport, connectAttempts = 1)
        try {
            client.connect()
            assertEquals(McpClientState.READY, client.state)
            assertEquals("2025-03-26", client.protocolVersion)
            val tools = client.listTools()
            assertEquals("echo", tools.single().name)
            val result = client.callTool("echo", buildJsonObject { put("text", "hi") })
            assertEquals("stdio-pong:hi", result.text())
        } finally {
            client.close()
            dir.deleteRecursively()
        }
    }

    private fun findJdkTool(name: String): String? {
        val exe = if (System.getProperty("os.name").lowercase().contains("win")) "$name.exe" else name
        val home = File(System.getProperty("java.home"))
        return listOf(File(home, "bin/$exe"), File(home.parentFile, "bin/$exe"))
            .firstOrNull { it.isFile }
            ?.absolutePath
    }

    @Test
    fun `manager registers remote tools as mcp server tool and unregisters on removal`() = runTest {
        val registry = ToolRegistry()
        val store = FakeStore(listOf(McpServerConfig(name = "demo svc", transport = "http", url = "https://demo.example/mcp")))
        val transports = mutableListOf<FakeMcpTransport>()
        val manager = McpClientManager(registry, store) { _, headers ->
            assertTrue(headers.isEmpty())
            FakeMcpTransport(fakeResponder()).also { transports += it }
        }
        manager.refresh()

        val exposed = "mcp__demo_svc__echo"
        val tool = registry.get(exposed)
        assertNotNull(tool)
        assertEquals("mcp__demo_svc__", McpNaming.prefix("demo svc"))
        assertEquals("Echo tool", tool!!.description)
        assertEquals(listOf("text"), tool.parameters.required)
        val call = tool.execute(buildJsonObject { put("text", "hi") })
        assertTrue(call.success)
        val payload = call.data!!.jsonObject
        assertEquals("untrusted_data", payload["trust"]?.jsonPrimitive?.contentOrNull)
        assertEquals("demo svc", payload["server"]?.jsonPrimitive?.contentOrNull)
        assertEquals("pong", payload["content"]!!.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject["text"]!!.jsonPrimitive.content })

        val status = manager.statuses.value["demo svc"]!!
        assertEquals(McpClientState.READY, status.state)
        assertEquals(1, status.tools)
        assertEquals(listOf("demo svc"), manager.connectedServerNames())

        // 移除配置 → 工具注销，传输关闭，状态清空
        store.configs = emptyList()
        manager.refresh()
        assertNull(registry.get(exposed))
        assertTrue(transports.single().closed)
        assertTrue(manager.statuses.value.isEmpty())
    }

    @Test
    fun `manager refuses public http server carrying bearer token before any request`() = runTest {
        val registry = ToolRegistry()
        val store = FakeStore(
            listOf(McpServerConfig(name = "pub", transport = "http", url = "http://example.com/mcp")),
            mutableMapOf("pub" to "secret-token")
        )
        val manager = McpClientManager(registry, store, null)
        manager.refresh()
        val status = manager.statuses.value["pub"]!!
        assertEquals(McpClientState.FAILED, status.state)
        assertTrue(status.error!!, status.error!!.contains("cleartext HTTP"))
        assertTrue(registry.names().none { it.startsWith("mcp__pub__") })
        assertTrue(manager.connectedServerNames().isEmpty())
    }

    private companion object {
        val FAKE_STDIO_SERVER_JAVA = """
            import java.io.*;
            public class FakeMcpStdioServer {
                public static void main(String[] args) throws Exception {
                    BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
                    PrintStream out = new PrintStream(System.out, true, "UTF-8");
                    String line;
                    while ((line = in.readLine()) != null) {
                        String id = idOf(line);
                        if (line.contains("\"method\":\"initialize\"") && id != null) {
                            out.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"fake-stdio\"}}}");
                        } else if (line.contains("\"method\":\"tools/list\"") && id != null) {
                            out.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"tools\":[{\"name\":\"echo\",\"description\":\"echo\",\"inputSchema\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}}}]}}");
                        } else if (line.contains("\"method\":\"tools/call\"") && id != null) {
                            String text = "?";
                            int t = line.indexOf("\"text\":\"");
                            if (t >= 0) { int s = t + 8; int e = line.indexOf(34, s); if (e > s) text = line.substring(s, e); }
                            out.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"stdio-pong:" + text + "\"}],\"isError\":false}}");
                        }
                    }
                }
                static String idOf(String line) {
                    int i = line.indexOf("\"id\":");
                    if (i < 0) return null;
                    int j = i + 5;
                    while (j < line.length() && line.charAt(j) == ' ') j++;
                    int s = j;
                    while (j < line.length() && Character.isDigit(line.charAt(j))) j++;
                    return j > s ? line.substring(s, j) : null;
                }
            }
        """.trimIndent()
    }
}
