package com.cellclaw.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationMcpCoreTest {

    @Test
    fun `host and origin guards block dns rebinding`() {
        assertTrue(McpGuard.hostAllowed("127.0.0.1:8765"))
        assertTrue(McpGuard.hostAllowed("localhost:8765"))
        assertTrue(McpGuard.hostAllowed(null))
        assertFalse(McpGuard.hostAllowed("evil.example:8765"))
        assertFalse(McpGuard.hostAllowed("192.168.1.2:8765"))

        assertTrue(McpGuard.originAllowed(null))
        assertTrue(McpGuard.originAllowed("http://127.0.0.1:8765"))
        assertTrue(McpGuard.originAllowed("http://localhost:8765"))
        assertFalse(McpGuard.originAllowed("https://evil.example"))
    }

    @Test
    fun `constant time token compare works`() {
        assertTrue(McpGuard.constantTimeEquals("secret-token", "secret-token"))
        assertFalse(McpGuard.constantTimeEquals("secret-token", "secret-tokeN"))
        assertFalse(McpGuard.constantTimeEquals("short", "longer-token"))
    }

    @Test
    fun `rate limiter allows 100 requests per 15 minutes per ip`() {
        val limiter = McpRateLimiter(100, 15 * 60_000L)
        val now = 1_000_000L
        repeat(100) { assertTrue(limiter.allow("127.0.0.1", now + it)) }
        assertFalse(limiter.allow("127.0.0.1", now + 100))
        // 窗口过期后恢复
        assertTrue(limiter.allow("127.0.0.1", now + 15 * 60_000L + 500))
    }

    @Test
    fun `notification json exposes actions history and rich metadata`() {
        val n = CapturedNotification(
            packageName = "com.example.chat",
            title = "消息",
            text = "你好",
            timestamp = 123L,
            key = "k1",
            history = listOf("早", "你好"),
            actions = listOf(
                NotificationActionInfo(0, "回复", true),
                NotificationActionInfo(1, "标记已读", false)
            ),
            progress = 40,
            progressMax = 100,
            badgeNumber = 2,
            color = "#FF00AA",
            channelId = "chat",
            hasPicture = true
        )
        val json = capturedNotificationToJson(n)
        assertEquals("com.example.chat", json["package"]?.toString()?.trim('"'))
        assertEquals(2, json["actions"]!!.let { (it as kotlinx.serialization.json.JsonArray).size })
        assertEquals(100, json["progress_max"]?.toString()?.toInt())
        assertEquals(2, json["badge_number"]?.toString()?.toInt())
        assertEquals("#FF00AA", json["color"]?.toString()?.trim('"'))
        assertEquals(2, (json["history"] as kotlinx.serialization.json.JsonArray).size)
    }
}
