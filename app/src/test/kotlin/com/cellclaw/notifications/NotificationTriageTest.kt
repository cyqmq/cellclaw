package com.cellclaw.notifications

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTriageTest {

    @Test
    fun `priority one or higher is critical`() {
        val result = NotificationTriage.triage(priority = 1, category = "promo", title = "x", text = "y", isOngoing = false)
        assertEquals(NotificationImportance.CRITICAL, result.importance)
        assertEquals("priority>=1", result.reason)
        assertEquals(NotificationImportance.CRITICAL, NotificationTriage.triage(2, null, "", "", false).importance)
    }

    @Test
    fun `categories map to important noise informational per openclaw triage`() {
        for (cat in listOf("call", "alarm", "msg", "email", "social")) {
            val r = NotificationTriage.triage(0, cat, "标题", "内容", isOngoing = false)
            assertEquals("category $cat", NotificationImportance.IMPORTANT, r.importance)
            assertTrue(NotificationTriage.isFailOpen(r))
        }
        for (cat in listOf("promo", "recommendation")) {
            val r = NotificationTriage.triage(0, cat, "标题", "内容", isOngoing = false)
            assertEquals("category $cat", NotificationImportance.NOISE, r.importance)
            assertFalse(NotificationTriage.isFailOpen(r))
        }
        for (cat in listOf("status", "transport", "service", "progress", "sys", "navigation")) {
            val r = NotificationTriage.triage(0, cat, "标题", "内容", isOngoing = false)
            assertEquals("category $cat", NotificationImportance.INFORMATIONAL, r.importance)
            assertTrue("category $cat should fail open", NotificationTriage.isFailOpen(r))
        }
    }

    @Test
    fun `ongoing notifications default to informational`() {
        val r = NotificationTriage.triage(0, "other", "下载中", "50%", isOngoing = true)
        assertEquals(NotificationImportance.INFORMATIONAL, r.importance)
        assertEquals("ongoing", r.reason)
    }

    @Test
    fun `infer category prefers promo over message keywords`() {
        assertEquals("promo", NotificationTriage.inferCategory("限时优惠 消息提醒 点击查看"))
        assertEquals("recommendation", NotificationTriage.inferCategory("猜你喜欢 为你推荐"))
        assertEquals("msg", NotificationTriage.inferCategory("张三发来一条消息"))
        assertEquals("call", NotificationTriage.inferCategory("未接来电 138****0000"))
        assertEquals("navigation", NotificationTriage.inferCategory("导航 前方路口右转"))
        assertEquals("transport", NotificationTriage.inferCategory("航班 CA1234 起飞"))
        assertEquals("other", NotificationTriage.inferCategory("无关内容"))
    }

    @Test
    fun `ingress filter rejects protected banking otp 2fa health packages`() {
        val protected = listOf(
            "com.example.banking", "com.icbc.bank", "com.google.android.apps.authenticator2",
            "com.example.otp", "com.example.health", "com.example.medical",
            "com.example.app2fa", "com.example.totp"
        )
        for (pkg in protected) {
            assertEquals("protected $pkg", "protected_package", NotificationIngressFilter.rejectReason(pkg, "com.cyqmq.cellclaw", emptySet(), emptySet()))
        }
        assertEquals("own_package", NotificationIngressFilter.rejectReason("com.cyqmq.cellclaw", "com.cyqmq.cellclaw", emptySet(), emptySet()))
        assertEquals("blocklist", NotificationIngressFilter.rejectReason("com.example.chat", "com.cyqmq.cellclaw", setOf("com.example.chat"), emptySet()))
        assertEquals("not_allowlisted", NotificationIngressFilter.rejectReason("com.example.other", "com.cyqmq.cellclaw", emptySet(), setOf("com.example.chat")))
        assertNull(NotificationIngressFilter.rejectReason("com.example.chat", "com.cyqmq.cellclaw", emptySet(), setOf("com.example.chat")))
        assertNull(NotificationIngressFilter.rejectReason("com.example.chat", "com.cyqmq.cellclaw", emptySet(), emptySet()))
        assertEquals(500, NotificationIngressFilter.truncate("a".repeat(800), 500).length)
        assertEquals("short", NotificationIngressFilter.truncate("short", 500))
        assertEquals(setOf("com.a", "com.b", "com.c"), NotificationIngressFilter.parseList("com.a, com.b；com.c\n"))
    }

    @Test
    fun `evidence planner skips fail open categories and types claims`() {
        val critical = TriageResult(NotificationImportance.CRITICAL, "promo", "priority>=1")
        assertNull(EvidencePlanner.plan(critical, "限时特惠", "全场五折"))
        val msg = TriageResult(NotificationImportance.IMPORTANT, "msg", "category:msg")
        assertNull(EvidencePlanner.plan(msg, "限时特惠", "全场五折"))
        val noise = TriageResult(NotificationImportance.NOISE, "promo", "category:promo")
        val commerce = EvidencePlanner.plan(noise, "限时特惠", "全场五折 库存仅剩3件")
        assertNotNull(commerce)
        assertEquals(EvidencePlanType.COMMERCE, commerce!!.type)
        assertEquals(2, commerce.queries.size)
        assertTrue(commerce.queries.all { it.length <= 200 })
        val travel = EvidencePlanner.plan(noise, "航班 CA1234", "机票降价 仅剩3张")
        assertEquals(EvidencePlanType.TRAVEL, travel?.type)
        val security = EvidencePlanner.plan(noise, "安全警报", "检测到账号异常登录漏洞攻击")
        assertEquals(EvidencePlanType.SECURITY, security?.type)
        val unknown = EvidencePlanner.plan(noise, "周末愉快", "今天天气不错")
        assertNull(unknown)
    }

    private fun commercialPlan() = EvidencePlan(
        type = EvidencePlanType.COMMERCE,
        queries = listOf("q1", "q2"),
        claimSummary = "限时特惠 全场五折 限时抢购 库存仅剩3件"
    )

    @Test
    fun `evaluator keeps original when no results and replaces when supported`() {
        val plan = commercialPlan()
        val empty = NotificationEvidenceEvaluator.evaluate(plan, emptyList())
        assertEquals(InterruptAction.DELIVER_ORIGINAL, empty.action)
        assertEquals("no_search_results", empty.reasonCode)

        val supported = NotificationEvidenceEvaluator.evaluate(
            plan,
            listOf(EvidenceSource("官方活动", "https://www.example.com/promo", "限时特惠 全场五折 库存仅剩 官方"))
        )
        assertEquals(InterruptAction.REPLACED, supported.action)
        assertTrue(supported.summary!!.contains("已核验"))
        assertTrue(supported.summary!!.contains("example.com"))
        assertTrue(supported.confidence >= 0.4)
    }

    @Test
    fun `evaluator never quiets security plans`() {
        val plan = EvidencePlan(EvidencePlanType.SECURITY, listOf("q"), "安全警报 账号异常 登录")
        val result = NotificationEvidenceEvaluator.evaluate(
            plan,
            listOf(EvidenceSource("辟谣", "https://official.example/notice", "该消息为谣言 虚假 不实"))
        )
        assertEquals(InterruptAction.REPLACED, result.action)
        assertEquals("security_hint", result.reasonCode)
        assertTrue(result.summary!!.contains("安全提醒"))
    }

    @Test
    fun `feedback tendency only shifts quiet threshold probabilistically`() {
        val plan = commercialPlan()
        val contradictory = listOf(EvidenceSource("rumor", "https://example.org/a", "限时 特惠 虚假宣传 谣言"))
        // 默认倾向：矛盾证据 + 低重合度（2/12≈0.17）→ 静默
        assertEquals(InterruptAction.QUIET, NotificationEvidenceEvaluator.evaluate(plan, contradictory, 0.0).action)
        // 用户多次“应该提醒”后（负向 quietTendency）：阈值降低 → 不再静默，保留原通知
        assertEquals(
            InterruptAction.DELIVER_ORIGINAL,
            NotificationEvidenceEvaluator.evaluate(plan, contradictory, -0.25).action
        )
        // 用户多次“下次安静”后（正向 quietTendency）：更多矛盾情形可被静默，但支持证据仍替换为已核验
        val supported = listOf(EvidenceSource("官方", "https://example.com/x", "限时特惠 全场五折 库存仅剩"))
        assertEquals(InterruptAction.REPLACED, NotificationEvidenceEvaluator.evaluate(plan, supported, 0.25).action)
    }

    @Test
    fun `engine fail opens without search and keeps original on search failure`() = runTest {
        var calls = 0
        val failing = EvidenceSearcher { calls++; throw RuntimeException("network") }
        val feedback = FeedbackLearning()
        val log = InterruptDecisionLog()
        val engine = InterruptEngine(failing, feedback, log, clock = { 1234L })

        val critical = sample("限时特惠", "全场五折", NotificationImportance.CRITICAL, "promo")
        val failOpen = engine.decide(critical)
        assertEquals(InterruptAction.DELIVER_ORIGINAL, failOpen.action)
        assertEquals("fail_open", failOpen.reasonCode)
        assertEquals(0, calls)

        val msg = sample("限时特惠", "全场五折", NotificationImportance.IMPORTANT, "msg")
        assertEquals("fail_open", engine.decide(msg).reasonCode)
        assertEquals(0, calls)

        val claim = sample("限时特惠", "全场五折 库存仅剩3件", NotificationImportance.NOISE, "promo")
        val failed = engine.decide(claim)
        assertEquals(InterruptAction.DELIVER_ORIGINAL, failed.action)
        assertEquals("search_failed", failed.reasonCode)
        assertEquals(2, calls) // 两条查询都尝试过
        assertEquals(3, log.recent(10).size)
    }

    @Test
    fun `engine replaces with sources and records auditable decision`() = runTest {
        val searcher = EvidenceSearcher { q ->
            if (q.contains("价格")) listOf(EvidenceSource("官方活动", "https://shop.example.com/p", "限时特惠 全场五折 库存仅剩 官方"))
            else emptyList()
        }
        val log = InterruptDecisionLog()
        val engine = InterruptEngine(searcher, FeedbackLearning(), log, clock = { 777L })
        val claim = sample("限时特惠", "全场五折 库存仅剩3件", NotificationImportance.NOISE, "promo")
        val record = engine.decide(claim)
        assertEquals(InterruptAction.REPLACED, record.action)
        assertEquals("supported", record.reasonCode)
        assertEquals(EvidencePlanType.COMMERCE, record.planType)
        assertTrue(record.evidence.isNotEmpty())
        assertEquals("https://shop.example.com/p", record.evidence.first().url)
        assertEquals(777L, record.timestamp)
        assertEquals(1, log.recent(10).size)
        assertEquals(record.id, log.findByNotification(claim.id)?.id)
    }

    @Test
    fun `engine quiets contradicted claim and flags it for review`() = runTest {
        val searcher = EvidenceSearcher { listOf(EvidenceSource("辟谣", "https://fact.example.org/a", "该限时活动为谣言 虚假宣传")) }
        val log = InterruptDecisionLog()
        val engine = InterruptEngine(searcher, FeedbackLearning(), log, clock = { 900L })
        val claim = sample("限时特惠", "全场五折 库存仅剩3件", NotificationImportance.NOISE, "promo")
        val record = engine.decide(claim)
        assertEquals(InterruptAction.QUIET, record.action)
        assertEquals("contradicted", record.reasonCode)
        assertTrue(record.reviewRecommended)
        assertEquals(1, log.reviewRecommended(5).size)
        log.setFeedback(record.id, FeedbackVote.QUIET)
        assertTrue("quiet feedback should clear review recommendation", log.reviewRecommended(5).isEmpty())
    }

    @Test
    fun `engine keeps original when evidence disabled or searcher missing`() = runTest {
        val log = InterruptDecisionLog()
        val noSearcher = InterruptEngine(null, FeedbackLearning(), log)
        val claim = sample("限时特惠", "全场五折 库存仅剩3件", NotificationImportance.NOISE, "promo")
        val unavailable = noSearcher.decide(claim, evidenceEnabled = true)
        assertEquals(InterruptAction.DELIVER_ORIGINAL, unavailable.action)
        assertEquals("evidence_unavailable", unavailable.reasonCode)

        var calls = 0
        val searcher = EvidenceSearcher { calls++; listOf(EvidenceSource("t", "https://e.com", "限时特惠 全场五折 库存仅剩")) }
        val disabled = InterruptEngine(searcher, FeedbackLearning(), log).decide(claim, evidenceEnabled = false)
        assertEquals("evidence_unavailable", disabled.reasonCode)
        assertEquals(0, calls)
    }

    private fun sample(
        title: String,
        text: String,
        importance: NotificationImportance,
        category: String
    ) = CapturedNotification(
        packageName = "com.example.shop",
        title = title,
        text = text,
        timestamp = 1000L,
        key = "k-$title",
        category = category,
        importance = importance,
        triageReason = "test"
    )
}
