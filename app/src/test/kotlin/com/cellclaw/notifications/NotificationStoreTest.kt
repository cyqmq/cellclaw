package com.cellclaw.notifications

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationStoreTest {

    private var now = 10_000_000L

    private fun store() = NotificationStore(maxSize = 500, ttlMs = 3_600_000L, clock = { now })

    private fun n(
        pkg: String = "com.example.chat",
        key: String = "k1",
        ts: Long = now,
        importance: NotificationImportance = NotificationImportance.INFORMATIONAL,
        title: String = "标题",
        text: String = "内容"
    ) = CapturedNotification(
        packageName = pkg,
        title = title,
        text = text,
        timestamp = ts,
        key = key,
        importance = importance
    )

    @Test
    fun `ring keeps at most 500 entries and dedupes by id`() {
        val store = store()
        val base = now
        for (i in 0 until 520) {
            store.add(n(key = "k$i", ts = base - 1000 + i), now = base)
        }
        assertEquals(500, store.all(base).size)
        assertEquals("k519", store.all(base).first().notification.key)

        // 同 id 更新覆盖而不是新增，并且移到最前
        assertFalse(store.add(n(key = "k519", ts = base, title = "更新后"), now = base))
        assertEquals(500, store.all(base).size)
        assertEquals("更新后", store.all(base).first().notification.title)
    }

    @Test
    fun `entries older than one hour expire`() {
        val store = store()
        store.add(n(key = "old", ts = now - 3_700_000L), now = now)
        store.add(n(key = "fresh", ts = now), now = now)
        val all = store.all(now)
        assertEquals(1, all.size)
        assertEquals("fresh", all.first().notification.key)
    }

    @Test
    fun `list filters quiet level package and limit`() {
        val store = store()
        store.add(n(key = "a", importance = NotificationImportance.CRITICAL, pkg = "com.a"), now = now)
        store.add(n(key = "b", importance = NotificationImportance.IMPORTANT, pkg = "com.b"), now = now)
        store.add(n(key = "c", importance = NotificationImportance.NOISE, pkg = "com.a"), now = now)
        store.markState(CapturedNotification.makeId("com.a", "c", now), InterruptionState.QUIETED, "d1", "不实")

        assertEquals(2, store.list(now = now).size)
        assertEquals(3, store.list(now = now, includeQuiet = true).size)
        assertEquals(listOf("a"), store.list(now = now, minImportance = NotificationImportance.CRITICAL).map { it.notification.key })
        assertEquals(2, store.list(now = now, minImportance = NotificationImportance.IMPORTANT).size)
        assertEquals(1, store.list(now = now, packageName = "com.b").size)
        assertEquals(1, store.list(now = now, limit = 1).size)
        assertEquals(1, store.quieted(now).size)
    }

    @Test
    fun `state opened and removal are tracked`() {
        val store = store()
        store.add(n(key = "a"), now = now)
        val id = CapturedNotification.makeId("com.example.chat", "a", now)
        assertFalse(store.find(id, now)!!.opened)
        assertTrue(store.markState(id, InterruptionState.REPLACED, "dec_1", "已核验"))
        assertEquals(InterruptionState.REPLACED, store.find(id, now)!!.state)
        assertEquals("dec_1", store.find(id, now)!!.decisionId)
        assertTrue(store.markOpened(id))
        assertTrue(store.find(id, now)!!.opened)
        assertEquals(1, store.remove(listOf(id)))
        assertNull(store.find(id, now))
        assertEquals(0, store.remove(listOf(id)))
    }

    @Test
    fun `arrivals emit immediately while delivered only when explicitly emitted`() = runTest {
        val store = store()
        val arrived = n(key = "a", title = "到达", ts = now - 1_000L)
        val arrival = async { store.arrivals.first() }
        runCurrent()
        store.add(arrived, now = now)
        assertEquals("到达", arrival.await().title)

        val delivered = async { store.delivered.first() }
        runCurrent()
        store.emitDelivered(arrived)
        assertEquals("到达", delivered.await().title)
    }

    @Test
    fun `opening key removal marks notification opened`() {
        val store = store()
        val ts = now - 5_000L
        val key = "0|com.example.chat|1|null|10001"
        val id = CapturedNotification.makeId("com.example.chat", key, ts)
        store.add(n(key = key, ts = ts), now = now)
        store.markOpened(id)
        assertNotNull(store.find(id, now))
        assertTrue(store.find(id, now)!!.opened)
    }
}
