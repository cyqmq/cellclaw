package com.cellclaw.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 通知批处理器（openclaw Batcher 语义）：
 * - 按通知 id 去重（同 id 更新覆盖旧值）
 * - 30 秒窗口批量交付；pending 上限 200，超出时优先淘汰最旧的低优先级项
 * - 跳过 group summary
 * - 交付失败按 5s * n 退避重试（n 为第几次重试），超过最大次数后丢弃并回调
 */
class NotificationBatcher(
    private val scope: CoroutineScope,
    private val windowMs: Long = 30_000L,
    private val maxPending: Int = 200,
    private val maxAttempts: Int = 10,
    private val retryBaseMs: Long = 5_000L,
    private val onDropped: (List<CapturedNotification>, Throwable) -> Unit = { _, _ -> },
    private val handler: suspend (List<CapturedNotification>) -> Unit
) {
    private val lock = Any()
    private val pending = LinkedHashMap<String, CapturedNotification>()
    private var flushJob: Job? = null

    fun submit(notification: CapturedNotification) {
        if (notification.isGroupSummary) return
        synchronized(lock) {
            if (!pending.containsKey(notification.id) && pending.size >= maxPending) {
                evictOneLocked()
            }
            // 同 id 更新：移除后重新插入，保持最新顺序
            pending.remove(notification.id)
            pending[notification.id] = notification
            scheduleLocked()
        }
    }

    suspend fun flushNow() {
        synchronized(lock) {
            flushJob?.cancel()
            flushJob = null
        }
        flush()
    }

    fun pendingCount(): Int = synchronized(lock) { pending.size }

    fun pendingIds(): List<String> = synchronized(lock) { pending.keys.toList() }

    private fun scheduleLocked() {
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            delay(windowMs)
            flush()
        }
    }

    private suspend fun flush() {
        val batch: List<CapturedNotification>
        synchronized(lock) {
            if (pending.isEmpty()) {
                flushJob = null
                return
            }
            batch = pending.values.toList()
            pending.clear()
        }
        var attempt = 1
        while (true) {
            try {
                handler(batch)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= maxAttempts) {
                    onDropped(batch, e)
                    break
                }
                delay(retryBaseMs * attempt)
                attempt++
            }
        }
        synchronized(lock) {
            flushJob = null
            if (pending.isNotEmpty()) scheduleLocked()
        }
    }

    private fun evictOneLocked() {
        val levels = listOf(
            NotificationImportance.NOISE,
            NotificationImportance.INFORMATIONAL,
            NotificationImportance.IMPORTANT,
            NotificationImportance.CRITICAL
        )
        for (level in levels) {
            val key = pending.entries.firstOrNull { it.value.importance == level }?.key
            if (key != null) {
                pending.remove(key)
                return
            }
        }
        pending.keys.firstOrNull()?.let { pending.remove(it) }
    }
}
