package com.cellclaw.crash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CrashGuardCoreTest {

    private val tempDirs = mutableListOf<File>()

    private fun tempDir(): File =
        Files.createTempDirectory("cellclaw-crash-test").toFile().also { tempDirs += it }

    @After
    fun tearDown() {
        tempDirs.forEach { runCatching { it.deleteRecursively() } }
        Breadcrumbs.clear()
    }

    @Test
    fun `breadcrumbs keep last 100 entries each truncated to 200 chars`() {
        Breadcrumbs.clear()
        for (i in 0 until 120) Breadcrumbs.add("step $i " + "x".repeat(300))
        val snapshot = Breadcrumbs.snapshot()
        assertEquals(100, snapshot.size)
        assertEquals(100, Breadcrumbs.size())
        assertTrue(snapshot.first().message.startsWith("step 20 "))
        assertTrue(snapshot.last().message.startsWith("step 119 "))
        assertTrue(snapshot.all { it.message.length <= 200 })

        Breadcrumbs.add("multi\nline\tmessage   with   spaces")
        val last = Breadcrumbs.snapshot().last().message
        assertEquals("multi line message with spaces", last)
        Breadcrumbs.add("   ")
        assertEquals(100, Breadcrumbs.size())
        assertTrue(Breadcrumbs.format().contains("step 119"))
        Breadcrumbs.clear()
        assertEquals(0, Breadcrumbs.size())
    }

    @Test
    fun `sanitizeSensitiveInfo redacts api keys phones and credentials`() {
        val raw = """
            authorization: Bearer eySecretToken_123456
            X-Api-Key: sk-proj-abcdefghijklmnopqrstuvwxyz
            request https://api.example.com/v1?api_key=AIzaSyA1234567890abcdefghij&token=tok_ABC123
            url https://alice:hunter2@example.com/path
            password="hunter2" password: hunter2
            key sk-1234567890abcdef ghp_abcdefghijklmnopqrstuvwxyz0123
            phone 13812345678 / +8613912345678 / +1 415 555 0100? no, +14155550100
            at com.example.Foo.bar(Foo.kt:142) step 12
            eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijklmnop
        """.trimIndent()
        val clean = sanitizeSensitiveInfo(raw)
        listOf(
            "eySecretToken_123456", "sk-proj-abcdefghijklmnopqrstuvwxyz", "AIzaSyA1234567890abcdefghij",
            "tok_ABC123", "hunter2", "sk-1234567890abcdef", "ghp_abcdefghijklmnopqrstuvwxyz0123",
            "13812345678", "13912345678", "+14155550100", "eyJhbGciOiJIUzI1NiJ9"
        ).forEach { secret ->
            assertFalse("leaked: $secret", clean.contains(secret))
        }
        assertTrue(clean.contains("Bearer [REDACTED]"))
        assertTrue(clean.contains("api_key=[REDACTED]"))
        assertTrue(clean.contains("[PHONE]"))
        assertTrue(clean.contains("at com.example.Foo.bar(Foo.kt:142) step 12"))
        assertTrue(clean.contains("https://alice:[REDACTED]@example.com/path"))
    }

    @Test
    fun `sanitizeSensitiveInfo keeps harmless text intact`() {
        val text = "llm.request step=3 msgs=12\ntool.exec browser.search\nexception: java.io.IOException: timeout after 30000ms"
        assertEquals(text, sanitizeSensitiveInfo(text))
    }

    @Test
    fun `crash report contains thread stack breadcrumbs custom data and is sanitized`() {
        val dir = tempDir()
        val store = CrashReportStore(dir, clock = { 1_700_000_000_000L })
        val error = IllegalStateException("boom api_key=sk-secret123456789 for 13812345678")
        error.stackTrace = arrayOf(StackTraceElement("com.cellclaw.Foo", "bar", "Foo.kt", 42))
        val report = store.writeCrash(
            threadName = "main",
            throwable = error,
            breadcrumbs = listOf(
                Breadcrumb(1_000L, "app.onCreate"),
                Breadcrumb(2_000L, "llm.request step=2 Authorization: Bearer topsecret")
            ),
            customData = mapOf("app_version" to "0.13.0", "password" to "hunter2")
        )
        assertTrue(File(dir, report.fileName).isFile)
        assertTrue(report.content.contains("thread: main"))
        assertTrue(report.content.contains("java.lang.IllegalStateException"))
        assertTrue(report.content.contains("at com.cellclaw.Foo.bar(Foo.kt:42)"))
        assertTrue(report.content.contains("llm.request step=2"))
        assertTrue(report.content.contains("app_version: 0.13.0"))
        assertTrue(report.content.contains("--- custom data ---"))
        assertFalse(report.content.contains("sk-secret123456789"))
        assertFalse(report.content.contains("13812345678"))
        assertFalse(report.content.contains("topsecret"))
        assertFalse(report.content.contains("hunter2"))
        assertEquals("main", report.threadName)
        assertEquals("java.lang.IllegalStateException", report.exceptionType)

        val pending = store.pendingReport()
        assertNotNull(pending)
        assertEquals(report.fileName, pending!!.fileName)
        assertEquals("main", pending.threadName)
        assertTrue(pending.content.contains("llm.request step=2"))

        store.clearPending()
        assertNull(store.pendingReport())
        assertEquals(1, store.archivedReports().size)
    }

    @Test
    fun `report storage is capped at 20 and oldest are pruned`() {
        val dir = tempDir()
        var now = 1_700_000_000_000L
        val store = CrashReportStore(dir, clock = { now })
        for (i in 0 until 25) {
            store.writeCrash("worker-$i", RuntimeException("crash $i"), now = now)
            now += 1_000L
        }
        val archived = store.archivedReports()
        assertEquals(20, archived.size)
        assertEquals("worker-24", archived.first().threadName)
        assertEquals(20, dir.listFiles()!!.count { it.name.startsWith("crash-") && it.name.endsWith(".txt") })
        // pending 指向最后一次崩溃
        assertEquals("worker-24", store.pendingReport()?.threadName)
    }

    @Test
    fun `missing pending file clears marker and returns null`() {
        val dir = tempDir()
        val store = CrashReportStore(dir)
        File(dir, "pending.txt").writeText("crash-123-456.txt")
        assertNull(store.pendingReport())
        assertFalse(File(dir, "pending.txt").exists())
        // 路径穿越文件名被拒绝
        File(dir, "pending.txt").writeText("../secret.txt")
        assertNull(store.pendingReport())
    }

    @Test
    fun `crash handler writes report then chains to previous handler`() {
        val dir = tempDir()
        val store = CrashReportStore(dir, clock = { 5_000L })
        var restarts = 0
        val reported = mutableListOf<CrashReport>()
        val capture = CrashCapture(
            store = store,
            breadcrumbProvider = { listOf(Breadcrumb(1_000L, "tool.exec sms.read")) },
            customDataProvider = { mapOf("screen" to "main") },
            autoRestartEnabled = { true },
            restartPolicy = CrashRestartPolicy(windowMs = 120_000L, maxRestarts = 3),
            onAutoRestart = { restarts++ },
            onReported = { reported += it }
        )
        var chainedThread: String? = null
        var chainedError: Throwable? = null
        val previous = Thread.UncaughtExceptionHandler { t, e ->
            chainedThread = t.name
            chainedError = e
        }
        val handler = CrashUncaughtExceptionHandler(capture, previous)
        val error = IllegalStateException("boom")
        val thread = Thread({}, "worker-thread")
        handler.uncaughtException(thread, error)

        assertEquals(1, reported.size)
        assertEquals(1, restarts)
        assertEquals("worker-thread", chainedThread)
        assertTrue(chainedError === error)
        val pending = store.pendingReport()
        assertNotNull(pending)
        assertEquals("worker-thread", pending!!.threadName)
        assertTrue(pending.content.contains("tool.exec sms.read"))
        assertTrue(pending.content.contains("screen: main"))
    }

    @Test
    fun `restart loop guard survives process death via persistent stamp store`() {
        val store = InMemoryRestartStampStore()
        var now = 50_000_000L
        // 每次崩溃后进程死亡：新进程 install() 都会新建 policy，但共享同一个持久化 store
        val allowed = (1..5).map {
            now += 2_000L
            CrashRestartPolicy(windowMs = 120_000L, maxRestarts = 3, store = store).allowRestart(now)
        }
        assertEquals(listOf(true, true, true, false, false), allowed)
        assertEquals(3, store.load().size)

        // 窗口过期后恢复允许
        now += 200_000L
        assertTrue(CrashRestartPolicy(windowMs = 120_000L, maxRestarts = 3, store = store).allowRestart(now))
    }

    @Test
    fun `auto restart respects switch and crash loop guard`() {
        val dir = tempDir()
        var now = 10_000L
        var restarts = 0
        var enabled = true
        val capture = CrashCapture(
            store = CrashReportStore(dir, clock = { now }),
            clock = { now },
            autoRestartEnabled = { enabled },
            restartPolicy = CrashRestartPolicy(windowMs = 120_000L, maxRestarts = 3),
            onAutoRestart = { restarts++ }
        )
        // 同一毫秒内连续崩溃：文件名相同会覆盖，但重启策略照常计数
        repeat(4) {
            now += 1_000L
            capture.onCrash("main", RuntimeException("loop"))
        }
        assertEquals(3, restarts) // 2 分钟窗口内最多自动重启 3 次

        enabled = false
        now += 200_000L
        capture.onCrash("main", RuntimeException("disabled"))
        assertEquals(3, restarts)
    }
}
