package com.cellclaw.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDigestTest {

    private fun n(
        pkg: String,
        title: String,
        text: String = "",
        importance: NotificationImportance = NotificationImportance.INFORMATIONAL,
        ts: Long = 1L
    ) = CapturedNotification(
        packageName = pkg, title = title, text = text, timestamp = ts, key = "$pkg-$title-$ts",
        importance = importance
    )

    @Test
    fun `digest shows top five by importance and folds the rest with and N`() {
        val items = buildList {
            add(n("com.tencent.mm", "张三", "晚上吃饭吗", NotificationImportance.IMPORTANT, ts = 9))
            add(n("com.tencent.mm", "李四", "收到", NotificationImportance.IMPORTANT, ts = 8))
            add(n("com.android.mms", "验证码", "123456", NotificationImportance.IMPORTANT, ts = 7))
            add(n("com.example.shop", "限时特惠", "全场五折", NotificationImportance.NOISE, ts = 6))
            add(n("com.example.news", "推送", "新闻", NotificationImportance.INFORMATIONAL, ts = 5))
            add(n("com.example.shop", "秒杀", "库存仅剩", NotificationImportance.NOISE, ts = 4))
            add(n("com.example.other", "其他", "内容", NotificationImportance.INFORMATIONAL, ts = 3))
        }
        val digest = NotificationDigest.digest(items)
        assertEquals(7, digest.total)
        assertEquals(5, digest.lines.size)
        assertEquals(2, digest.omitted)
        assertEquals(5, digest.uniqueApps)
        assertTrue(digest.headline.contains("7 条"))
        assertTrue(digest.headline.contains("5 个应用"))
        val rendered = digest.render()
        assertTrue(rendered.contains("…and 2 more"))
        assertTrue(rendered.startsWith("共 7 条通知，来自 5 个应用"))
        // 高优先级排在最前
        assertTrue(digest.lines.first().contains("微信"))
    }

    @Test
    fun `digest caps top at ten and handles empty input`() {
        val many = (1..15).map { n("com.example.app", "标题$it", ts = it.toLong()) }
        val digest = NotificationDigest.digest(many, top = 50)
        assertEquals(10, digest.lines.size)
        assertEquals(5, digest.omitted)
        assertFalse(digest.render().contains("…and 0"))

        val empty = NotificationDigest.digest(emptyList())
        assertEquals(0, empty.total)
        assertEquals(0, empty.lines.size)
        assertEquals("没有需要处理的通知。", empty.render())
        assertEquals("没有新通知。", NotificationDigest.oneLine(emptyList()))
    }

    @Test
    fun `one line summary keeps the most important item and folds the rest`() {
        val items = listOf(
            n("com.tencent.mm", "张三", "晚上一起吃饭吗", NotificationImportance.IMPORTANT, ts = 2),
            n("com.example.shop", "限时特惠", "全场五折", NotificationImportance.NOISE, ts = 1),
            n("com.example.news", "推送", "新闻", NotificationImportance.INFORMATIONAL, ts = 3)
        )
        val line = NotificationDigest.oneLine(items)
        assertTrue(line.contains("微信"))
        assertTrue(line.contains("张三"))
        assertTrue(line.contains("其余 2 条已折叠"))
        assertTrue(line.contains("3 条 / 3 个应用"))
    }

    @Test
    fun `app names map known packages and fall back to last segment`() {
        assertEquals("微信", NotificationDigest.appName("com.tencent.mm"))
        assertEquals("短信", NotificationDigest.appName("com.android.mms"))
        assertEquals("example", NotificationDigest.appName("com.example"))
    }
}
