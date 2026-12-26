package com.cellclaw.notifications

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 通知内存环：最多 [maxSize]=500 条、最长保留 [ttlMs]=1 小时、按 [CapturedNotification.id] 去重。
 * 纯内存结构，绝不写入 SharedPreferences / Room / 文件。
 *
 * - [arrivals]：采集到即触发（供内部/调试观察）
 * - [delivered]：最终决定「送达或替换」后触发（供 MCP wait / SSE 使用，被静默的通知不会出现）
 */
class NotificationStore(
    private val maxSize: Int = MAX_SIZE,
    private val ttlMs: Long = TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val entries = ArrayDeque<StoredNotification>()

    private val _arrivals = MutableSharedFlow<CapturedNotification>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val arrivals: SharedFlow<CapturedNotification> = _arrivals.asSharedFlow()

    private val _delivered = MutableSharedFlow<CapturedNotification>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val delivered: SharedFlow<CapturedNotification> = _delivered.asSharedFlow()

    /** 写入一条通知；同 id 的更新会覆盖旧记录并移到最前。返回是否为新 id。 */
    fun add(notification: CapturedNotification, now: Long = clock()): Boolean {
        val isNew: Boolean
        synchronized(lock) {
            pruneLocked(now)
            val existing = entries.indexOfFirst { it.notification.id == notification.id }
            isNew = existing < 0
            if (existing >= 0) entries.removeAt(existing)
            entries.addFirst(StoredNotification(notification))
            while (entries.size > maxSize) entries.removeLast()
        }
        _arrivals.tryEmit(notification)
        return isNew
    }

    fun emitDelivered(notification: CapturedNotification) {
        _delivered.tryEmit(notification)
    }

    fun all(now: Long = clock()): List<StoredNotification> = synchronized(lock) {
        pruneLocked(now)
        entries.toList()
    }

    fun list(
        now: Long = clock(),
        includeQuiet: Boolean = false,
        minImportance: NotificationImportance? = null,
        packageName: String? = null,
        limit: Int = 20
    ): List<StoredNotification> = all(now).asSequence()
        .filter { includeQuiet || it.state != InterruptionState.QUIETED }
        .filter { minImportance == null || it.notification.importance.rank >= minImportance.rank }
        .filter { packageName.isNullOrBlank() || it.notification.packageName == packageName }
        .take(limit.coerceIn(1, maxSize))
        .toList()

    fun find(id: String, now: Long = clock()): StoredNotification? = synchronized(lock) {
        pruneLocked(now)
        entries.firstOrNull { it.notification.id == id }
    }

    fun markState(
        id: String,
        state: InterruptionState,
        decisionId: String? = null,
        summary: String? = null
    ): Boolean = synchronized(lock) {
        val idx = entries.indexOfFirst { it.notification.id == id }
        if (idx < 0) return false
        val current = entries[idx]
        entries[idx] = current.copy(
            state = state,
            decisionId = decisionId ?: current.decisionId,
            summary = summary ?: current.summary
        )
        true
    }

    /** 用户已看到该通知：点按了 CellClaw 替换通知、或原通知已从通知栏移除。 */
    fun markOpened(id: String): Boolean = synchronized(lock) {
        val idx = entries.indexOfFirst { it.notification.id == id }
        if (idx < 0) return false
        entries[idx] = entries[idx].copy(opened = true)
        true
    }

    fun remove(ids: Collection<String>): Int = synchronized(lock) {
        val idSet = ids.toSet()
        if (idSet.isEmpty()) return 0
        val before = entries.size
        entries.removeAll { it.notification.id in idSet }
        before - entries.size
    }

    fun clear() = synchronized(lock) { entries.clear() }

    fun quieted(now: Long = clock()): List<StoredNotification> =
        all(now).filter { it.state == InterruptionState.QUIETED }

    private fun pruneLocked(now: Long) {
        entries.removeAll { now - it.notification.timestamp > ttlMs }
        while (entries.size > maxSize) entries.removeLast()
    }

    companion object {
        const val MAX_SIZE = 500
        const val TTL_MS = 60 * 60_000L
    }
}
