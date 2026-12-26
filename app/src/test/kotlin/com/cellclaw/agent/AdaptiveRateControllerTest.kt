package com.cellclaw.agent

import com.cellclaw.provider.ProviderException
import com.cellclaw.provider.RateLimitInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveRateControllerTest {

    private class MemStore : RateLimitStore {
        val map = mutableMapOf<String, RateLimitSnapshot>()
        var saves = 0
        override fun load(bucket: String): RateLimitSnapshot? = map[bucket]
        override fun save(bucket: String, snapshot: RateLimitSnapshot) {
            saves++
            map[bucket] = snapshot
        }
    }

    @Test
    fun `acquire paces requests and persists`() = runTest {
        val store = MemStore()
        val controller = AdaptiveRateController(store)
        val now = 1_000_000L
        assertEquals(0L, controller.acquire("openai:gpt", now))
        // 60 rpm => 1s 间隔
        assertEquals(1000L, controller.acquire("openai:gpt", now))
        assertTrue(store.saves >= 1)
        val reloaded = AdaptiveRateController(store)
        val snap = reloaded.snapshot("openai:gpt")
        assertEquals(60.0, snap.rpm, 0.001)
    }

    @Test
    fun `headers limit applies ninety percent and remaining zero pauses until reset`() = runTest {
        val store = MemStore()
        val controller = AdaptiveRateController(store)
        val now = 2_000_000L
        controller.onHeaders("p:m", RateLimitInfo(limit = 100), now)
        assertEquals(90.0, controller.snapshot("p:m").rpm, 0.001)

        val resetAt = now + 5000
        controller.onHeaders("p:m", RateLimitInfo(limit = 100, remaining = 0, resetAtMs = resetAt), now)
        assertEquals(5000L, controller.acquire("p:m", now))
        // 超过 15s 的等待直接抛出可读限流错误，不阻塞线程
        controller.onHeaders("p:m", RateLimitInfo(remaining = 0, resetAtMs = now + 60_000), now)
        var threw = false
        try {
            controller.acquire("p:m", now)
        } catch (e: ProviderException) {
            threw = true
            assertTrue(e.message?.contains("限流") == true)
        }
        assertTrue(threw)
    }

    @Test
    fun `aimd increases after five successes and halves on 429`() = runTest {
        val store = MemStore()
        val controller = AdaptiveRateController(store)
        val now = 3_000_000L
        repeat(5) { controller.onSuccess("p:m", now + it) }
        assertEquals(61.0, controller.snapshot("p:m").rpm, 0.001)
        assertTrue(store.map.containsKey("p:m"))

        controller.onHeaders("p:m", RateLimitInfo(limit = 100), now)
        assertEquals(90.0, controller.snapshot("p:m").rpm, 0.001)
        // 头优先模式不再 AIMD 递增
        repeat(5) { controller.onSuccess("p:m", now + 100 + it) }
        assertEquals(90.0, controller.snapshot("p:m").rpm, 0.001)

        controller.onRateLimited("p:m", retryAfterSeconds = 2, now = now)
        assertEquals(45.0, controller.snapshot("p:m").rpm, 0.001)
        assertEquals(now + 2000, controller.snapshot("p:m").pausedUntil)
    }

    @Test
    fun `daily quota exhausted fails fast and resets at utc midnight`() = runTest {
        val store = MemStore()
        val controller = AdaptiveRateController(store)
        val now = 4_000_000L
        val reset = now + 60_000
        controller.applyDailyQuota("openrouter:free", remaining = 0, limit = 50, resetAtMs = reset, now = now)
        var message: String? = null
        try {
            controller.acquire("openrouter:free", now)
        } catch (e: ProviderException) {
            message = e.message
        }
        assertTrue(message?.contains("今日额度已用尽") == true)

        // 恢复点之后重置为 dailyLimit
        val afterReset = reset + 10
        controller.acquire("openrouter:free", afterReset)
        assertEquals(50, controller.snapshot("openrouter:free").dailyRemaining)
    }

    @Test
    fun `utc midnight reset and backoff policy`() {
        val reset = AdaptiveRateController.nextUtcMidnight(1_700_000_000_000L)
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = reset }
        assertEquals(0, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(java.util.Calendar.MINUTE))
        val now = 5_000_000L
        assertEquals(now + 7000, BackoffPolicy.resumeAt(now, 1, retryAfterSeconds = 7))
        assertEquals(now + 9000, BackoffPolicy.resumeAt(now, 1, resetAtMs = now + 9000))
        val normal = BackoffPolicy.resumeAt(now, 2)
        assertTrue(normal >= now + 2400)
    }
}
