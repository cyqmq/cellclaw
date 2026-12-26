package com.cellclaw.provider

import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RateLimitHeadersTest {

    @Test
    fun `parses standard numeric headers`() {
        val now = 1_700_000_000_000L
        val headers = Headers.Builder()
            .add("X-RateLimit-Limit", "100")
            .add("X-RateLimit-Remaining", "0")
            .add("X-RateLimit-Reset", "30")
            .add("Retry-After", "12")
            .build()
        val info = parseRateLimitInfo(headers, now)!!
        assertEquals(100, info.limit)
        assertEquals(0, info.remaining)
        assertEquals(now + 30_000, info.resetAtMs)
        assertEquals(12L, info.retryAfterSeconds)
    }

    @Test
    fun `parses openai duration and epoch reset formats`() {
        val now = 1_700_000_000_000L
        val duration = Headers.Builder().add("x-ratelimit-reset", "6m0s").build()
        assertEquals(now + 360_000, parseRateLimitInfo(duration, now)?.resetAtMs)

        val epoch = Headers.Builder().add("x-ratelimit-reset", "1700000600").build()
        assertEquals(1_700_000_600_000L, parseRateLimitInfo(epoch, now)?.resetAtMs)
    }

    @Test
    fun `returns null when no rate limit headers`() {
        assertNull(parseRateLimitInfo(Headers.Builder().add("content-type", "application/json").build(), 0L))
    }
}
