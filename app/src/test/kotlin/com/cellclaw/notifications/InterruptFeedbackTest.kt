package com.cellclaw.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterruptFeedbackTest {

    @Test
    fun `feedback only shifts probability within bounds and never becomes a hard rule`() {
        val feedback = FeedbackLearning(clock = { 1_000L })
        assertEquals(0.5, feedback.quietProbability(EvidencePlanType.COMMERCE), 1e-9)
        assertEquals(0.0, feedback.quietTendency(EvidencePlanType.COMMERCE), 1e-9)

        repeat(50) { feedback.record(EvidencePlanType.COMMERCE, FeedbackVote.QUIET, now = 1_000L) }
        val quiet = feedback.quietProbability(EvidencePlanType.COMMERCE, 1_000L)
        assertTrue(quiet > 0.9)
        assertTrue(quiet < 1.0) // 永远不会变成 1.0 的硬规则
        assertTrue(feedback.quietTendency(EvidencePlanType.COMMERCE, 1_000L) > 0.4)

        repeat(60) { feedback.record(EvidencePlanType.COMMERCE, FeedbackVote.REMIND, now = 1_000L) }
        val remind = feedback.quietProbability(EvidencePlanType.COMMERCE, 1_000L)
        assertTrue(remind < 0.5)
        assertTrue(remind > 0.0)
        assertTrue(feedback.remindTendency(EvidencePlanType.COMMERCE, 1_000L) > 0.0)

        // 类型之间互不污染
        assertEquals(0.5, feedback.quietProbability(EvidencePlanType.TRAVEL, 1_000L), 1e-9)
    }

    @Test
    fun `feedback decays over time and persists only aggregates`() {
        val persistence = InMemoryFeedbackPersistence()
        val day = 24 * 3600_000L
        val base = 1_000L
        val feedback = FeedbackLearning(persistence, clock = { base }, halfLifeMs = 30 * day)
        feedback.record(EvidencePlanType.TRAVEL, FeedbackVote.QUIET, now = base)
        val before = feedback.quietProbability(EvidencePlanType.TRAVEL, base)
        val later = feedback.quietProbability(EvidencePlanType.TRAVEL, base + 300 * day)
        assertEquals(0.5, later, 0.02)
        assertTrue(later < before)

        val raw = persistence.load("travel")!!
        assertTrue(raw.contains("alpha"))
        assertFalse(raw.contains("通知"))
        assertFalse(raw.contains("package"))

        // 重新加载后仍保留倾向（持久化生效）
        val reloaded = FeedbackLearning(persistence, clock = { base }, halfLifeMs = 30 * day)
        assertEquals(before, reloaded.quietProbability(EvidencePlanType.TRAVEL, base), 1e-9)
    }

    @Test
    fun `decision log keeps audit records in a bounded ring and tracks feedback`() {
        val log = InterruptDecisionLog(maxRecords = 3)
        fun record(i: Int, action: InterruptAction = InterruptAction.REPLACED, review: Boolean = false) = InterruptDecisionRecord(
            id = "d$i", notificationId = "n$i", packageName = "com.example", title = "t", text = "x",
            category = "promo", importance = NotificationImportance.NOISE, action = action,
            reasonCode = "supported", reason = "ok", confidence = 0.8, reviewRecommended = review, timestamp = i.toLong()
        )
        log.add(record(1))
        log.add(record(2))
        log.add(record(3))
        log.add(record(4, InterruptAction.QUIET, review = true))
        assertEquals(3, log.recent(10).size)
        assertEquals("d4", log.recent(10).first().id)

        assertEquals(1, log.reviewRecommended(5).size)
        val updated = log.setFeedback("d4", FeedbackVote.REMIND)!!
        assertEquals(FeedbackVote.REMIND, updated.feedback)
        assertTrue(log.reviewRecommended(5).isNotEmpty())
        log.setFeedback("d4", FeedbackVote.QUIET)
        assertTrue(log.reviewRecommended(5).isEmpty())
        assertTrue(log.find("d1") == null)
        assertEquals("d4", log.findByNotification("n4")?.id)
    }
}
