package com.cellclaw.agent

import android.content.Context
import com.cellclaw.provider.ProviderException
import com.cellclaw.provider.RateLimitInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Calendar
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

@Serializable
data class RateLimitSnapshot(
    val rpm: Double = 60.0,
    val consecutiveSuccess: Int = 0,
    val nextAllowedAt: Long = 0L,
    val pausedUntil: Long = 0L,
    val learnedFromHeaders: Boolean = false,
    val dailyRemaining: Int? = null,
    val dailyLimit: Int? = null,
    val quotaResetAt: Long? = null,
    val updatedAt: Long = 0L
)

interface RateLimitStore {
    fun load(bucket: String): RateLimitSnapshot?
    fun save(bucket: String, snapshot: RateLimitSnapshot)
}

@Singleton
class SharedPrefsRateLimitStore @Inject constructor(
    @ApplicationContext context: Context
) : RateLimitStore {
    private val prefs = context.getSharedPreferences("cellclaw_rate_limits", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun load(bucket: String): RateLimitSnapshot? {
        val raw = prefs.getString(bucket, null) ?: return null
        return runCatching { json.decodeFromString<RateLimitSnapshot>(raw) }.getOrNull()
    }

    override fun save(bucket: String, snapshot: RateLimitSnapshot) {
        runCatching { prefs.edit().putString(bucket, json.encodeToString(snapshot)).apply() }
    }
}

object BackoffPolicy {
    fun resumeAt(
        now: Long,
        attempt: Int,
        retryAfterSeconds: Long? = null,
        resetAtMs: Long? = null,
        baseMs: Long = 1200L,
        maxMs: Long = 60_000L,
        jitterMs: Long = 400L
    ): Long {
        resetAtMs?.let { return max(now, it) }
        retryAfterSeconds?.let { return now + max(0L, it) * 1000L }
        val exponent = (attempt - 1).coerceAtLeast(0)
        val delay = (baseMs * (1L shl exponent.coerceAtMost(10))).coerceAtMost(maxMs)
        return now + delay + kotlin.random.Random.nextLong(0L, jitterMs.coerceAtLeast(1L))
    }
}

/**
 * 每 provider+model 的 AIMD 限速器：
 * - 响应头优先：X-RateLimit-Limit 取 90% 步速，remaining=0 暂停到 reset / Retry-After
 * - 无头则 AIMD：保守起步，每 5 次成功后 rpm +1，429 时 rpm 减半
 * - 学习结果持久化；长等待不阻塞线程，而是返回可读的限流错误
 */
@Singleton
class AdaptiveRateController @Inject constructor(
    private val store: RateLimitStore
) {
    private val mutex = Mutex()
    private val memory = mutableMapOf<String, RateLimitSnapshot>()

    private fun current(bucket: String): RateLimitSnapshot {
        memory[bucket]?.let { return it }
        val loaded = store.load(bucket) ?: RateLimitSnapshot()
        memory[bucket] = loaded
        return loaded
    }

    private fun persist(bucket: String, snapshot: RateLimitSnapshot) {
        memory[bucket] = snapshot
        store.save(bucket, snapshot)
    }

    /** 请求前调用：返回需要等待的毫秒数；超过可接受等待则抛可读错误（不阻塞）。 */
    suspend fun acquire(bucket: String, now: Long = System.currentTimeMillis()): Long = mutex.withLock {
        val s = current(bucket)
        val quotaReset = s.quotaResetAt
        if (s.dailyRemaining != null && s.dailyRemaining <= 0) {
            if (quotaReset != null && quotaReset > now) {
                val wait = quotaReset - now
                if (wait > MAX_INLINE_WAIT_MS) {
                    throw ProviderException("今日额度已用尽，将在 ${formatWait(wait)} 后恢复（UTC 00:00 重置）")
                }
                return wait
            } else {
                // 已过 UTC 00:00，重置每日配额
                persist(bucket, s.copy(dailyRemaining = s.dailyLimit, quotaResetAt = nextUtcMidnight(now), updatedAt = now))
            }
        }
        if (s.pausedUntil > now) {
            val wait = s.pausedUntil - now
            if (wait > MAX_INLINE_WAIT_MS) {
                throw ProviderException("请求已被限流，请在 ${formatWait(wait)} 后重试")
            }
            return wait
        }
        val interval = intervalMs(s.rpm)
        val s2 = current(bucket)
        val wait = (s2.nextAllowedAt - now).coerceAtLeast(0L)
        if (wait > MAX_INLINE_WAIT_MS) {
            throw ProviderException("请求过于频繁，请在 ${formatWait(wait)} 后重试")
        }
        val updated = s2.copy(
            nextAllowedAt = maxOf(now + wait, s2.nextAllowedAt) + interval,
            updatedAt = now
        )
        persist(bucket, updated)
        return wait
    }

    suspend fun onHeaders(bucket: String, info: RateLimitInfo, now: Long = System.currentTimeMillis()): Long =
        mutex.withLock {
            var s = current(bucket)
            info.limit?.let { limit ->
                if (limit > 0) {
                    s = s.copy(
                        rpm = (limit * 0.9).coerceAtLeast(1.0),
                        learnedFromHeaders = true
                    )
                }
            }
            if (info.remaining != null && info.remaining <= 0) {
                val resumeAt = info.resetAtMs
                    ?: info.retryAfterSeconds?.let { now + it * 1000L }
                    ?: (now + 60_000L)
                s = s.copy(
                    pausedUntil = maxOf(s.pausedUntil, resumeAt),
                    nextAllowedAt = maxOf(s.nextAllowedAt, resumeAt)
                )
            } else if (info.retryAfterSeconds != null && info.retryAfterSeconds > 0) {
                val resumeAt = now + info.retryAfterSeconds * 1000L
                s = s.copy(pausedUntil = maxOf(s.pausedUntil, resumeAt))
            }
            persist(bucket, s.copy(updatedAt = now))
            return@withLock (s.pausedUntil - now).coerceAtLeast(0L)
        }

    suspend fun onSuccess(bucket: String, now: Long = System.currentTimeMillis()) = mutex.withLock {
        val s = current(bucket)
        var updated = s.copy(
            consecutiveSuccess = s.consecutiveSuccess + 1,
            updatedAt = now
        )
        if (!s.learnedFromHeaders && updated.consecutiveSuccess % 5 == 0) {
            updated = updated.copy(rpm = (updated.rpm + 1.0).coerceAtMost(MAX_RPM))
        }
        val remaining = updated.dailyRemaining
        if (remaining != null) {
            updated = updated.copy(dailyRemaining = (remaining - 1).coerceAtLeast(0))
        }
        persist(bucket, updated)
    }

    suspend fun onRateLimited(
        bucket: String,
        retryAfterSeconds: Long? = null,
        resetAtMs: Long? = null,
        now: Long = System.currentTimeMillis()
    ): Long = mutex.withLock {
        val s = current(bucket)
        val resumeAt = BackoffPolicy.resumeAt(
            now = now,
            attempt = 1,
            retryAfterSeconds = retryAfterSeconds,
            resetAtMs = resetAtMs
        )
        val halved = (s.rpm / 2.0).coerceAtLeast(1.0)
        val updated = s.copy(
            rpm = halved,
            consecutiveSuccess = 0,
            learnedFromHeaders = false,
            pausedUntil = maxOf(s.pausedUntil, resumeAt),
            nextAllowedAt = maxOf(s.nextAllowedAt, resumeAt, now + intervalMs(halved)),
            updatedAt = now
        )
        persist(bucket, updated)
        return@withLock (updated.pausedUntil - now).coerceAtLeast(0L)
    }

    suspend fun applyDailyQuota(
        bucket: String,
        remaining: Int?,
        limit: Int?,
        resetAtMs: Long?,
        now: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        if (remaining == null && limit == null) return@withLock
        val s = current(bucket)
        val updated = s.copy(
            dailyRemaining = remaining ?: s.dailyRemaining,
            dailyLimit = limit ?: s.dailyLimit,
            quotaResetAt = resetAtMs ?: s.quotaResetAt ?: nextUtcMidnight(now),
            updatedAt = now
        )
        persist(bucket, updated)
    }

    suspend fun snapshot(bucket: String): RateLimitSnapshot = mutex.withLock { current(bucket) }

    fun clearBucket(bucket: String) {
        memory.remove(bucket)
        store.save(bucket, RateLimitSnapshot())
    }

    private fun intervalMs(rpm: Double): Long =
        (60_000.0 / rpm.coerceIn(1.0, MAX_RPM)).toLong().coerceAtLeast(250L)

    private fun formatWait(waitMs: Long): String {
        val seconds = (waitMs + 999) / 1000
        return when {
            seconds >= 3600 -> "${seconds / 3600} 小时 ${(seconds % 3600) / 60} 分钟"
            seconds >= 60 -> "${seconds / 60} 分钟"
            else -> "${seconds} 秒"
        }
    }

    companion object {
        const val MAX_INLINE_WAIT_MS = 15_000L
        const val DEFAULT_RPM = 60.0
        const val MAX_RPM = 600.0

        fun nextUtcMidnight(now: Long = System.currentTimeMillis()): Long {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_MONTH, 1)
            }
            return cal.timeInMillis
        }
    }
}
