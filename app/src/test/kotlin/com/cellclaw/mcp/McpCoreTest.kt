package com.cellclaw.mcp

import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpCoreTest {

    @Test
    fun `ipv4 literal parsing handles inet_aton forms`() {
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("127.0.0.1"))
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("127.1"))
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("2130706433"))
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("0x7f000001"))
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("0177.0.0.1"))
        assertEquals(0x7f000001, PublicCredentialGuard.parseIpv4Literal("0x7f.0.0.1"))
        assertEquals(0x08080808, PublicCredentialGuard.parseIpv4Literal("8.8.8.8"))
        assertNull(PublicCredentialGuard.parseIpv4Literal("example.com"))
        assertNull(PublicCredentialGuard.parseIpv4Literal("1.2.3.4.5"))
        assertNull(PublicCredentialGuard.parseIpv4Literal("300.1.1.1"))
        assertNull(PublicCredentialGuard.parseIpv4Literal("08"))
        assertNull(PublicCredentialGuard.parseIpv4Literal(""))
    }

    @Test
    fun `private and lookalike ipv4 hosts are detected without dns`() {
        listOf(
            "127.0.0.1", "127.1", "2130706433", "0x7f000001", "0177.0.0.1",
            "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254",
            "100.64.0.1", "198.18.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255",
            "localhost", "mcp.localhost", "::1", "fe80::1", "fd12::1"
        ).forEach { host ->
            assertTrue("expected private: $host", PublicCredentialGuard.isPrivateOrLocalHost(host))
        }
        listOf(
            "8.8.8.8", "1.1.1.1", "172.32.0.1", "100.128.0.1", "192.169.0.1",
            "example.com", "api.example.com", "localhost.example.com", "2001:4860:4860::8888"
        ).forEach { host ->
            assertFalse("expected public: $host", PublicCredentialGuard.isPrivateOrLocalHost(host))
        }
        assertTrue(PublicCredentialGuard.looksLikePrivateIpv4Literal("127.1"))
        assertTrue(PublicCredentialGuard.looksLikePrivateIpv4Literal("2130706433"))
        assertFalse(PublicCredentialGuard.looksLikePrivateIpv4Literal("mcp.example.com"))
        assertFalse(PublicCredentialGuard.looksLikePrivateIpv4Literal("8.8.8.8"))
    }

    @Test
    fun `private looking ipv4 literals never get a tls exception`() {
        val exceptions = setOf("127.0.0.1", "127.1", "2130706433", "0x7f000001", "0177.0.0.1", "localhost", "mcp.internal")
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("127.0.0.1", exceptions))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("127.1", exceptions))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("2130706433", exceptions))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("0x7f000001", exceptions))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("0177.0.0.1", exceptions))
        assertTrue(PublicCredentialGuard.tlsExceptionAllowed("localhost", exceptions))
        assertTrue(PublicCredentialGuard.tlsExceptionAllowed("mcp.internal", setOf("MCP.Internal")))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("other.example", exceptions))
        assertFalse(PublicCredentialGuard.tlsExceptionAllowed("", exceptions))
        // 公网 IPv4 字面量可以显式获得例外（不是“形似私网”）
        assertTrue(PublicCredentialGuard.tlsExceptionAllowed("8.8.8.8", setOf("8.8.8.8")))
    }

    @Test
    fun `public http is always refused while private http and https pass`() {
        val auth = listOf("Authorization", "Content-Type")
        listOf("http://api.example.com/mcp", "http://8.8.8.8/mcp").forEach { url ->
            val e = runCatching { PublicCredentialGuard.guardExchange(url.toHttpUrl(), auth) }.exceptionOrNull()
            assertTrue("expected refusal for $url", e is EndpointSecurityException)
            assertTrue(e!!.message!!.contains("cleartext HTTP"))
        }
        listOf("X-Api-Key", "Cookie", "x-custom-token", "Private-Token", "Mcp-Session-Id").forEach { header ->
            val e = runCatching { PublicCredentialGuard.guardExchange("http://api.example.com/mcp".toHttpUrl(), listOf(header)) }.exceptionOrNull()
            assertTrue("expected refusal for $header", e is EndpointSecurityException)
        }
        // S3：公网 http 即使不带任何敏感头也必须拒绝（明文传输工具参数/结果同样不可接受）
        val plain = runCatching { PublicCredentialGuard.guardExchange("http://api.example.com/mcp".toHttpUrl(), listOf("Accept", "Content-Type")) }.exceptionOrNull()
        assertTrue("expected refusal for credential-less public http", plain is EndpointSecurityException)
        assertTrue(plain!!.message!!.contains("Refusing cleartext HTTP to public host"))
        // https 公网允许任何头
        PublicCredentialGuard.guardExchange("https://api.example.com/mcp".toHttpUrl(), auth)
        // 本机 / 私网 http 允许（本机 MCP 服务使用 Bearer 令牌）
        PublicCredentialGuard.guardExchange("http://127.0.0.1:8765/mcp".toHttpUrl(), auth)
        PublicCredentialGuard.guardExchange("http://2130706433:8765/mcp".toHttpUrl(), auth)
        PublicCredentialGuard.guardExchange("http://10.0.0.8/mcp".toHttpUrl(), auth)
    }

    @Test
    fun `session id is treated as a sensitive header and same origin helper compares scheme host port`() {
        assertTrue(PublicCredentialGuard.isSensitiveHeader("Mcp-Session-Id"))
        assertTrue(PublicCredentialGuard.isSensitiveHeader("mcp-session-id"))
        val from = "https://api.example.com/a".toHttpUrl()
        val otherHost = "https://other.example.com/a".toHttpUrl()
        val stripped = McpHttpSupport.nextHopHeaders(from, otherHost, mapOf("Mcp-Session-Id" to "sess-1", "X-Trace" to "t"))
        assertFalse(stripped.containsKey("Mcp-Session-Id"))
        assertEquals("t", stripped["X-Trace"])

        assertTrue(McpHttpSupport.isSameOrigin("https://api.example.com/a".toHttpUrl(), "https://api.example.com:443/b".toHttpUrl()))
        assertFalse(McpHttpSupport.isSameOrigin("https://api.example.com/a".toHttpUrl(), "http://api.example.com/a".toHttpUrl()))
        assertFalse(McpHttpSupport.isSameOrigin("https://api.example.com/a".toHttpUrl(), "https://api.example.com:8443/a".toHttpUrl()))
        assertFalse(McpHttpSupport.isSameOrigin("https://api.example.com/a".toHttpUrl(), "https://other.example.com/a".toHttpUrl()))
        assertFalse(McpHttpSupport.isSameOrigin("http://127.0.0.1:1/a".toHttpUrl(), "http://localhost:1/a".toHttpUrl()))
    }

    @Test
    fun `sensitive headers are kept on same host redirects and stripped across hosts`() {
        val from = "https://api.example.com/a".toHttpUrl()
        val sameHostDowngrade = "http://api.example.com/b".toHttpUrl()
        val headers = mapOf("Authorization" to "Bearer secret", "Content-Type" to "application/json")
        val same = McpHttpSupport.nextHopHeaders(from, sameHostDowngrade, headers)
        assertTrue(same.containsKey("Authorization"))
        // 同主机 https→http 降级：因为敏感头仍在，守卫在下一跳直接拒绝
        val downgrade = runCatching { PublicCredentialGuard.guardExchange(sameHostDowngrade, same.keys) }.exceptionOrNull()
        assertTrue(downgrade is EndpointSecurityException)

        val crossHost = "https://other.example.com/b".toHttpUrl()
        val stripped = McpHttpSupport.nextHopHeaders(from, crossHost, headers)
        assertFalse(stripped.containsKey("Authorization"))
        assertEquals("application/json", stripped["Content-Type"])
        // 跨主机 + 公网 http：即使没有敏感头，公网明文也一律拒绝
        val crossCleartext = runCatching { PublicCredentialGuard.guardExchange("http://other.example.com/b".toHttpUrl(), stripped.keys) }.exceptionOrNull()
        assertTrue(crossCleartext is EndpointSecurityException)
        // 跨主机 + https：非敏感头保留，敏感头已剥离
        PublicCredentialGuard.guardExchange(crossHost, stripped.keys)
    }

    @Test
    fun `sse parser dispatches events and joins multiline data`() {
        val parser = SseParser()
        assertNull(parser.feedLine(": comment"))
        assertNull(parser.feedLine("event: endpoint"))
        assertNull(parser.feedLine("data: /messages?sid=1"))
        val event = parser.feedLine("")
        assertEquals(SseEvent("endpoint", "/messages?sid=1"), event)

        assertNull(parser.feedLine("data: line1"))
        assertNull(parser.feedLine("data: line2"))
        assertEquals(SseEvent("message", "line1\nline2"), parser.feedLine(""))
        assertNull(parser.feedLine(""))
        assertNull(parser.feedLine("data:no-space"))
        assertEquals(SseEvent("message", "no-space"), parser.feedLine(""))
    }

    @Test
    fun `tool naming follows mcp server tool and caps length`() {
        assertEquals("mcp__demo__echo", McpNaming.exposedName("demo", "echo"))
        assertEquals("mcp__my_service__fs_read", McpNaming.exposedName("my service", "fs/read"))
        assertEquals("mcp__my_service__", McpNaming.prefix("my service"))
        val longName = McpNaming.exposedName("very-long-server-name-that-keeps-going", "a_very_long_tool_name_that_exceeds_the_normal_limit_by_a_lot")
        assertTrue(longName.length <= 64)
        assertTrue(longName.startsWith("mcp__very-long-server-name-that"))
        val other = McpNaming.exposedName("very-long-server-name-that-keeps-going", "a_very_long_tool_name_that_exceeds_the_normal_limit_by_a_lots")
        assertNotEquals(longName, other)
        assertEquals("mcp__s____x", McpNaming.exposedName("s??", ""))
    }

    @Test
    fun `schema mapper converts top level properties required and enums`() {
        val schema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("text") {
                    put("type", "string")
                    put("description", "text to echo")
                }
                putJsonObject("mode") {
                    put("type", "string")
                    put("enum", kotlinx.serialization.json.buildJsonArray {
                        add(JsonPrimitive("fast"))
                        add(JsonPrimitive("slow"))
                    })
                }
                putJsonObject("tags") {
                    put("type", kotlinx.serialization.json.buildJsonArray {
                        add(JsonPrimitive("string"))
                        add(JsonPrimitive("null"))
                    })
                }
            }
            put("required", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive("text")) })
        }
        val params = McpSchemaMapper.toToolParameters(schema)
        assertEquals(listOf("text"), params.required)
        assertEquals("string", params.properties["text"]!!.type)
        assertEquals("text to echo", params.properties["text"]!!.description)
        assertEquals(listOf("fast", "slow"), params.properties["mode"]!!.enum)
        assertEquals("string", params.properties["tags"]!!.type)
        assertTrue(McpSchemaMapper.toToolParameters(JsonObject(emptyMap())).properties.isEmpty())
    }

    @Test
    fun `stdio command parser respects quotes`() {
        assertEquals(listOf("npx", "-y", "@modelcontextprotocol/server-filesystem", "C:\\My Docs"), McpCommandParser.parse("npx -y \"@modelcontextprotocol/server-filesystem\" 'C:\\My Docs'"))
        assertEquals(listOf("python", "server.py"), McpCommandParser.parse("  python   server.py  "))
        assertTrue(McpCommandParser.parse("   ").isEmpty())
        assertTrue(runCatching { McpCommandParser.parse("python \"unterminated") }.isFailure)
    }

    @Test
    fun `reconnect policy backs off exponentially with cap`() {
        val policy = ReconnectPolicy()
        assertEquals(500L, policy.delayFor(1))
        assertEquals(1000L, policy.delayFor(2))
        assertEquals(2000L, policy.delayFor(3))
        assertEquals(30_000L, policy.delayFor(20))
        assertFalse(policy.exhausted(7))
        assertTrue(policy.exhausted(8))
        assertEquals(50L, ReconnectPolicy(initialDelayMs = 50L, maxDelayMs = 300L, maxAttempts = 10).delayFor(1))
        assertEquals(100L, ReconnectPolicy(initialDelayMs = 50L, maxDelayMs = 300L, maxAttempts = 10).delayFor(2))
        assertEquals(300L, ReconnectPolicy(initialDelayMs = 50L, maxDelayMs = 300L, maxAttempts = 10).delayFor(10))
    }
}
