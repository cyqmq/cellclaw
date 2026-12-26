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
        assertEquals("informational", json["importance"]?.toString()?.trim('"'))
        assertEquals("untrusted_data", json["trust"]?.toString()?.trim('"'))
    }

    @Test
    fun `level filter parses all grades and rejects unknown values`() {
        assertEquals(null, parseNotificationLevel(null))
        assertEquals(null, parseNotificationLevel(""))
        assertEquals(null, parseNotificationLevel("all"))
        assertEquals(com.cellclaw.notifications.NotificationImportance.NOISE, parseNotificationLevel("noise"))
        assertEquals(com.cellclaw.notifications.NotificationImportance.INFORMATIONAL, parseNotificationLevel("info"))
        assertEquals(com.cellclaw.notifications.NotificationImportance.IMPORTANT, parseNotificationLevel("IMPORTANT"))
        assertEquals(com.cellclaw.notifications.NotificationImportance.CRITICAL, parseNotificationLevel("critical"))
        val bad = runCatching { parseNotificationLevel("urgent") }
        assertTrue(bad.isFailure)
        assertTrue(bad.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `stored notification json exposes state level and decision audit fields`() {
        val n = CapturedNotification(
            packageName = "com.example.shop",
            title = "限时特惠",
            text = "全场五折",
            timestamp = 5L,
            key = "k1",
            importance = com.cellclaw.notifications.NotificationImportance.NOISE,
            category = "promo",
            triageReason = "category:promo"
        )
        val decision = com.cellclaw.notifications.InterruptDecisionRecord(
            id = "dec_1",
            notificationId = n.id,
            packageName = n.packageName,
            title = n.title,
            text = n.text,
            category = n.category,
            importance = n.importance,
            action = com.cellclaw.notifications.InterruptAction.QUIET,
            reasonCode = "contradicted",
            reason = "搜索结果显示该声明可能不实",
            confidence = 0.7,
            planType = com.cellclaw.notifications.EvidencePlanType.COMMERCE,
            evidence = listOf(com.cellclaw.notifications.EvidenceSource("辟谣", "https://www.fact.example/a", "谣言")),
            reviewRecommended = true,
            timestamp = 9L
        )
        val stored = com.cellclaw.notifications.StoredNotification(
            notification = n,
            state = com.cellclaw.notifications.InterruptionState.QUIETED,
            decisionId = decision.id,
            summary = "搜索结果显示该声明可能不实",
            opened = false
        )
        val json = storedNotificationToJson(stored, decision)
        assertEquals("quieted", json["state"]?.toString()?.trim('"'))
        assertEquals("true", json["quieted"]?.toString())
        assertEquals("false", json["opened"]?.toString())
        assertEquals("promo", json["category"]?.toString()?.trim('"'))
        assertEquals("noise", json["importance"]?.toString()?.trim('"'))
        assertEquals("quiet", json["action"]?.toString()?.trim('"'))
        assertEquals("contradicted", json["reason_code"]?.toString()?.trim('"'))
        assertEquals("true", json["review_recommended"]?.toString())
        assertEquals("untrusted_data", json["trust"]?.toString()?.trim('"'))

        val audit = decisionToJson(decision.copy(feedback = com.cellclaw.notifications.FeedbackVote.REMIND))
        assertEquals("fact.example", (audit["evidence"] as kotlinx.serialization.json.JsonArray)[0].let {
            (it as kotlinx.serialization.json.JsonObject)["domain"]?.toString()?.trim('"')
        })
        assertEquals("remind", audit["feedback"]?.toString()?.trim('"'))
        assertEquals("commerce", audit["plan_type"]?.toString()?.trim('"'))
        assertEquals("0.7", audit["confidence"]?.toString())
    }
}
