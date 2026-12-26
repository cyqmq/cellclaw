package com.cellclaw.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDecisionPolicyTest {

    private fun stored(
        key: String,
        pkg: String = "com.example.chat",
        title: String = "标题",
        text: String = "内容",
        importance: NotificationImportance = NotificationImportance.INFORMATIONAL,
        state: InterruptionState = InterruptionState.DELIVERED,
        opened: Boolean = false,
        ts: Long = 1_000L,
        category: String = "other"
    ): StoredNotification {
        val n = CapturedNotification(
            packageName = pkg, title = title, text = text, timestamp = ts, key = key,
            importance = importance, category = category
        )
        return StoredNotification(n, state = state, opened = opened)
    }

    @Test
    fun `reason classification ranks review requested highest and detects security alerts`() {
        val security = stored("s", title = "安全警报：检测到异常登录")
        val review = stored("r", title = "请确认新设备登录")
        val high = stored("h", importance = NotificationImportance.IMPORTANT)
        val normal = stored("n")

        assertEquals(NotificationReason.SECURITY_ALERT, NotificationDecisionPolicy.reasonOf(security))
        assertEquals(NotificationReason.REVIEW_REQUESTED, NotificationDecisionPolicy.reasonOf(review))
        assertEquals(NotificationReason.ACTION_REQUIRED, NotificationDecisionPolicy.reasonOf(high))
        assertEquals(NotificationReason.NORMAL, NotificationDecisionPolicy.reasonOf(normal))
        assertTrue(NotificationReason.REVIEW_REQUESTED.rank > NotificationReason.SECURITY_ALERT.rank)

        // 安全计划类型的决策一律归为 security_alert
        val decision = InterruptDecisionRecord(
            id = "d1", notificationId = normal.notification.id, packageName = "p", title = "", text = "",
            category = "", importance = NotificationImportance.NOISE, action = InterruptAction.REPLACED,
            reasonCode = "security_hint", reason = "", confidence = 0.6, planType = EvidencePlanType.SECURITY,
            timestamp = 1L
        )
        assertEquals(NotificationReason.SECURITY_ALERT, NotificationDecisionPolicy.reasonOf(normal, decision))
    }

    @Test
    fun `grouping happens before opening and sorts by reason then time`() {
        val items = listOf(
            stored("n1", title = "普通 A", category = "status", ts = 10),
            stored("r1", title = "请确认订单", category = "email", ts = 5),
            stored("r2", title = "待确认信息", category = "email", ts = 9),
            stored("s1", title = "安全警报 账号异常", category = "sys", ts = 20),
            stored("n2", title = "普通 B", category = "status", ts = 30)
        )
        val groups = NotificationDecisionPolicy.group(items)
        assertEquals("review_requested:email", groups.first().key)
        assertEquals(2, groups.first().count)
        assertEquals("r2", groups.first().items.first().notification.key)
        assertEquals("security_alert:sys", groups[1].key)
        assertEquals("normal:status", groups[2].key)
        assertEquals("n2", groups[2].items.first().notification.key)
    }

    @Test
    fun `single dismiss refuses security alerts and unopened high priority`() {
        val security = stored("s", title = "安全提醒：账号异常")
        val blockedSecurity = NotificationClearGate.planSingle(security, NotificationReason.SECURITY_ALERT)
        assertTrue(blockedSecurity.allowedIds.isEmpty())
        assertEquals(NotificationDecisionPolicy.BLOCK_SECURITY, blockedSecurity.blocked.single().reason)

        val unopenedCritical = stored("c", importance = NotificationImportance.CRITICAL)
        val gate = NotificationClearGate.planSingle(unopenedCritical, NotificationDecisionPolicy.reasonOf(unopenedCritical))
        assertTrue(gate.allowedIds.isEmpty())
        assertEquals(NotificationDecisionPolicy.BLOCK_UNOPENED, gate.blocked.single().reason)

        val openedImportant = stored("o", importance = NotificationImportance.IMPORTANT, opened = true)
        val allowed = NotificationClearGate.planSingle(openedImportant, NotificationDecisionPolicy.reasonOf(openedImportant))
        assertEquals(listOf(openedImportant.notification.id), allowed.allowedIds)

        val low = stored("l", importance = NotificationImportance.INFORMATIONAL)
        assertEquals(1, NotificationClearGate.planSingle(low, NotificationReason.NORMAL).allowedIds.size)
    }

    @Test
    fun `batch clear requires named target count and explicit consent`() {
        val items = listOf(
            stored("a1", pkg = "com.a", importance = NotificationImportance.INFORMATIONAL),
            stored("a2", pkg = "com.a", title = "安全警报 登录异常", importance = NotificationImportance.IMPORTANT, opened = true),
            stored("a3", pkg = "com.a", importance = NotificationImportance.IMPORTANT, opened = false),
            stored("b1", pkg = "com.b", importance = NotificationImportance.INFORMATIONAL)
        )
        val lookup: (StoredNotification) -> NotificationReason = { NotificationDecisionPolicy.reasonOf(it) }

        // 未点名对象
        val noTarget = NotificationClearGate.planBatch(items, lookup, BatchClearRequest(target = "  "))
        assertTrue(noTarget.requiresConfirmation)
        assertTrue(noTarget.allowedIds.isEmpty())

        // 没有明确同意
        val noConsent = NotificationClearGate.planBatch(items, lookup, BatchClearRequest(target = "com.a"))
        assertTrue(noConsent.requiresConfirmation)
        assertEquals(3, noConsent.matchedCount)
        assertTrue(noConsent.allowedIds.isEmpty())
        assertTrue(noConsent.message.contains("3 条"))

        // 数量不一致（点名对象 + 错数量）
        val wrongCount = NotificationClearGate.planBatch(
            items, lookup,
            BatchClearRequest(target = "com.a", consent = true, confirmedTarget = "com.a", confirmedCount = 4)
        )
        assertTrue(wrongCount.requiresConfirmation)
        assertTrue(wrongCount.allowedIds.isEmpty())

        // 对象不一致
        val wrongTarget = NotificationClearGate.planBatch(
            items, lookup,
            BatchClearRequest(target = "com.a", consent = true, confirmedTarget = "all", confirmedCount = 3)
        )
        assertTrue(wrongTarget.requiresConfirmation)

        // 全部条件满足：只清可清的，安全与未打开高优被挡住，绝不虚报“已清空”
        val confirmed = NotificationClearGate.planBatch(
            items, lookup,
            BatchClearRequest(target = "com.a", consent = true, confirmedTarget = "com.a", confirmedCount = 3)
        )
        assertFalse(confirmed.requiresConfirmation)
        assertEquals(listOf(CapturedNotification.makeId("com.a", "a1", 1_000L)), confirmed.allowedIds)
        assertEquals(2, confirmed.blocked.size)
        assertTrue(confirmed.blocked.any { it.reason == NotificationDecisionPolicy.BLOCK_SECURITY })
        assertTrue(confirmed.blocked.any { it.reason == NotificationDecisionPolicy.BLOCK_UNOPENED })
        assertTrue(confirmed.message.contains("未清空"))
        assertFalse(confirmed.message.contains("已清空"))
    }

    @Test
    fun `batch clear of only dismissible items reports cleared truthfully`() {
        val items = listOf(
            stored("a1", pkg = "com.a"),
            stored("a2", pkg = "com.a", ts = 2_000L)
        )
        val gate = NotificationClearGate.planBatch(
            items, { NotificationReason.NORMAL },
            BatchClearRequest(target = "all", consent = true, confirmedTarget = "all", confirmedCount = 2)
        )
        assertEquals(2, gate.allowedIds.size)
        assertTrue(gate.blocked.isEmpty())
        assertTrue(gate.message.contains("已清除 2 条"))
        assertFalse(gate.message.contains("未清空"))
    }
}
