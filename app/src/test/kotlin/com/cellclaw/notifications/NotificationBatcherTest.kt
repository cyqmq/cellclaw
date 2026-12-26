package com.cellclaw.notifications

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationBatcherTest {

    private fun n(
        key: String,
        importance: NotificationImportance = NotificationImportance.INFORMATIONAL,
        isGroupSummary: Boolean = false,
        title: String = key
    ) = CapturedNotification(
        packageName = "com.example.chat",
        title = title,
        text = "内容",
        timestamp = 1_000L,
        key = key,
        importance = importance,
        isGroupSummary = isGroupSummary
    )

    @Test
    fun `collects notifications for 30 seconds then delivers one batch`() = runTest {
        val batches = mutableListOf<List<CapturedNotification>>()
        val batcher = NotificationBatcher(scope = this, handler = { batches += it })

        batcher.submit(n("a"))
        batcher.submit(n("b"))
        // 同 id 更新覆盖旧值，不重复计数
        batcher.submit(n("a", title = "a-更新"))
        assertEquals(2, batcher.pendingCount())

        advanceTimeBy(29_999)
        runCurrent()
        assertTrue(batches.isEmpty())

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, batches.size)
        val delivered = batches.single()
        assertEquals(setOf("a", "b"), delivered.map { it.key }.toSet())
        assertEquals("a-更新", delivered.first { it.key == "a" }.title)
        assertEquals(0, batcher.pendingCount())
    }

    @Test
    fun `skips group summary notifications`() = runTest {
        val batches = mutableListOf<List<CapturedNotification>>()
        val batcher = NotificationBatcher(scope = this, handler = { batches += it })
        batcher.submit(n("summary", isGroupSummary = true))
        assertEquals(0, batcher.pendingCount())
        advanceTimeBy(31_000)
        runCurrent()
        assertTrue(batches.isEmpty())
    }

    @Test
    fun `caps pending at 200 and evicts lowest importance oldest first`() = runTest {
        val batches = mutableListOf<List<CapturedNotification>>()
        val batcher = NotificationBatcher(scope = this, handler = { batches += it })
        batcher.submit(n("crit", importance = NotificationImportance.CRITICAL))
        batcher.submit(n("imp", importance = NotificationImportance.IMPORTANT))
        for (i in 0 until 198) batcher.submit(n("noise$i", importance = NotificationImportance.NOISE))
        assertEquals(200, batcher.pendingCount())

        // 超限：先淘汰最旧的低优先级项（noise0），高优先级保留
        batcher.submit(n("noise-new", importance = NotificationImportance.NOISE))
        assertEquals(200, batcher.pendingCount())
        val ids = batcher.pendingIds()
        val id = { key: String -> CapturedNotification.makeId("com.example.chat", key, 1_000L) }
        assertTrue(id("crit") in ids)
        assertTrue(id("imp") in ids)
        assertTrue(id("noise-new") in ids)
        assertTrue(id("noise0") !in ids)

        // 再写入 200 条重要项：把所有低优先级旧项都挤掉，但唯一的 critical 仍保留
        for (i in 0 until 200) batcher.submit(n("imp$i", importance = NotificationImportance.IMPORTANT))
        assertEquals(200, batcher.pendingCount())
        assertTrue(id("crit") in batcher.pendingIds())
    }

    @Test
    fun `retries with 5s times n backoff then succeeds`() = runTest {
        val times = mutableListOf<Long>()
        var attempts = 0
        val batcher = NotificationBatcher(
            scope = this,
            handler = {
                attempts++
                times += testScheduler.currentTime
                if (attempts < 3) throw IllegalStateException("agent_busy")
            }
        )
        batcher.submit(n("a"))

        // 30s 窗口到点 → 第 1 次失败；等待 5s → 第 2 次失败；等待 10s → 第 3 次成功
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(1, attempts)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, attempts)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(3, attempts)
        assertEquals(listOf(30_000L, 35_000L, 45_000L), times)
        assertEquals(0, batcher.pendingCount())
    }

    @Test
    fun `drops batch after max attempts and reports it`() = runTest {
        val dropped = mutableListOf<List<CapturedNotification>>()
        var attempts = 0
        val batcher = NotificationBatcher(
            scope = this,
            maxAttempts = 3,
            handler = { attempts++; throw IllegalStateException("always") },
            onDropped = { batch, _ -> dropped += batch }
        )
        batcher.submit(n("a"))
        advanceTimeBy(30_000)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(3, attempts)
        assertEquals(1, dropped.size)
        assertEquals("a", dropped.single().single().key)
    }
}
