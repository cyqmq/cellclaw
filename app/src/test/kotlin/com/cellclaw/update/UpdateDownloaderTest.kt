package com.cellclaw.update

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.Executors
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private class LocalUpdateServer(private val payload: ByteArray) : Closeable {
    private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var closed = false
    @Volatile var truncateOnce = false
    val requests: MutableList<Req> = Collections.synchronizedList(mutableListOf())
    data class Req(val method: String, val path: String, val range: String?)

    val base: String get() = "http://127.0.0.1:${serverSocket.localPort}"

    init {
        pool.execute {
            while (!closed) {
                val socket = try {
                    serverSocket.accept()
                } catch (e: IOException) {
                    break
                }
                pool.execute { handle(socket) }
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val range = headers["range"]
            requests += Req(method, path, range)
            val out = socket.getOutputStream()
            fun respond(status: Int, reason: String, contentType: String?, body: ByteArray, extra: Map<String, String> = emptyMap(), lengthOverride: Long? = null) {
                val sb = StringBuilder("HTTP/1.1 $status $reason\r\n")
                if (contentType != null) sb.append("Content-Type: $contentType\r\n")
                extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
                sb.append("Content-Length: ${lengthOverride ?: body.size}\r\nConnection: close\r\n\r\n")
                out.write(sb.toString().toByteArray(Charsets.US_ASCII))
                out.write(body)
                out.flush()
            }
            when (path) {
                "/notfound" -> respond(404, "Not Found", "text/plain", "missing".toByteArray())
                "/html" -> respond(200, "OK", "text/html; charset=utf-8", "<html><body>blocked by mirror</body></html>".toByteArray())
                "/htmlsneaky" -> respond(200, "OK", "application/octet-stream", "<!DOCTYPE html><html><body>blocked</body></html>".toByteArray())
                "/apk", "/truncate", "/norange", "/range200", "/badrange" -> {
                    // 只对整段下载请求（无 Range）截断一次：探测用的 Range 请求正常响应
                    if (path == "/truncate" && truncateOnce && range == null) {
                        truncateOnce = false
                        val half = payload.copyOf(payload.size / 2)
                        respond(200, "OK", "application/vnd.android.package-archive", half, lengthOverride = payload.size.toLong())
                        return
                    }
                    if (path == "/badrange") {
                        respond(
                            206, "Partial Content", "application/vnd.android.package-archive",
                            payload.copyOf(minOf(32, payload.size)),
                            mapOf("Content-Range" to "bytes 0-${minOf(31, payload.size - 1)}/${payload.size + 5}")
                        )
                        return
                    }
                    if (range != null) {
                        val m = Regex("""bytes=(\d+)-(\d+)""").matchEntire(range)
                        if (m != null) {
                            val start = m.groupValues[1].toLong()
                            val end = minOf(m.groupValues[2].toLong(), payload.size - 1L)
                            val honoursRange = path != "/norange" && !(path == "/range200" && range != "bytes=0-0")
                            if (honoursRange && start <= end) {
                                val slice = payload.copyOfRange(start.toInt(), (end + 1).toInt())
                                respond(
                                    206, "Partial Content", "application/vnd.android.package-archive", slice,
                                    mapOf("Content-Range" to "bytes $start-$end/${payload.size}")
                                )
                            } else {
                                respond(200, "OK", "application/vnd.android.package-archive", payload)
                            }
                            return
                        }
                    }
                    respond(200, "OK", "application/vnd.android.package-archive", payload)
                }
                else -> respond(404, "Not Found", "text/plain", ByteArray(0))
            }
        } catch (_: IOException) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.endsWith("\r")) sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
        }
    }

    override fun close() {
        closed = true
        runCatching { serverSocket.close() }
        pool.shutdownNow()
    }
}

class UpdateDownloaderTest {

    private val tempDirs = mutableListOf<File>()

    private fun tempDir(): File = Files.createTempDirectory("cellclaw-dl-test").toFile().also { tempDirs += it }

    private fun buildStoredZip(dir: File, dataSize: Int): File {
        val file = File(dir, "payload.apk")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            val data = ByteArray(dataSize)
            java.util.Random(7).nextBytes(data)
            val entry = ZipEntry("payload.bin").apply {
                method = ZipEntry.STORED
                size = data.size.toLong()
                compressedSize = data.size.toLong()
                crc = CRC32().apply { update(data) }.value
            }
            zip.putNextEntry(entry)
            zip.write(data)
            zip.closeEntry()
        }
        return file
    }

    private fun assertNoPartFiles(dir: File) {
        val parts = dir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
        assertTrue("leftover .part files: $parts", parts.isEmpty())
    }

    @After
    fun tearDown() {
        tempDirs.forEach { runCatching { it.deleteRecursively() } }
    }

    @Test
    fun `small apk downloads via single connection and renames only after verification`() = runBlocking {
        val dir = tempDir()
        val zip = buildStoredZip(dir, 200_000)
        val payload = zip.readBytes()
        val sha = UpdateIntegrity.sha256(zip)
        val server = LocalUpdateServer(payload)
        try {
            val finalFile = File(tempDir(), "CellClaw-v1.apk")
            var lastDownloaded = 0L
            var lastTotal = 0L
            val result = UpdateDownloader().attempt("${server.base}/apk", finalFile, payload.size.toLong(), "sha256:$sha") { done, total ->
                lastDownloaded = done
                lastTotal = total
            }
            assertTrue(result.reason, result.success)
            assertEquals(finalFile.absolutePath, result.file?.absolutePath)
            assertEquals(sha, result.sha256)
            assertTrue(finalFile.exists())
            assertTrue(finalFile.readBytes().contentEquals(payload))
            assertEquals(payload.size.toLong(), lastDownloaded)
            assertEquals(payload.size.toLong(), lastTotal)
            assertNoPartFiles(finalFile.parentFile!!)
            // 小包：探测（Range 0-0）+ 一次无 Range 的整段 GET
            assertEquals(1, server.requests.count { it.range == null })
            assertTrue(server.requests.any { it.range == "bytes=0-0" })
        } finally {
            server.close()
        }
    }

    @Test
    fun `large apk uses 8mb range segments and produces identical bytes`() = runBlocking {
        val zipDir = tempDir()
        val zip = buildStoredZip(zipDir, 9 * 1024 * 1024)
        val payload = zip.readBytes()
        val sha = UpdateIntegrity.sha256(zip)
        val server = LocalUpdateServer(payload)
        try {
            val outDir = tempDir()
            val finalFile = File(outDir, "CellClaw-v2.apk")
            val result = UpdateDownloader().attempt("${server.base}/apk", finalFile, payload.size.toLong(), sha)
            assertTrue(result.reason, result.success)
            assertTrue(finalFile.readBytes().contentEquals(payload))
            assertNoPartFiles(outDir)
            // 9MB → 2 个分段请求（Range 非 0-0）
            val segmentRequests = server.requests.filter { it.range != null && it.range != "bytes=0-0" }
            assertEquals(2, segmentRequests.size)
            val ranges = segmentRequests.map { it.range!! }.sorted()
            assertTrue(ranges[0].startsWith("bytes=0-"))
            assertTrue(ranges[1].startsWith("bytes=${8 * 1024 * 1024}-"))
            val expected = DownloadPlanning.plan(payload.size.toLong(), supportsRange = true)
            assertEquals(2, expected.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun `html responses and http errors fail with readable reasons and leave no file`() = runBlocking {
        val dir = tempDir()
        val payload = buildStoredZip(dir, 100_000).readBytes()
        val server = LocalUpdateServer(payload)
        try {
            val outDir = tempDir()
            val html = UpdateDownloader().attempt("${server.base}/html", File(outDir, "a.apk"), payload.size.toLong())
            assertFalse(html.success)
            assertTrue(html.reason!!, html.reason!!.contains("text/html") || html.reason!!.contains("HTML"))

            val sneaky = UpdateDownloader().attempt("${server.base}/htmlsneaky", File(outDir, "b.apk"), 0L)
            assertFalse(sneaky.success)
            assertTrue(sneaky.reason!!, sneaky.reason!!.contains("HTML") || sneaky.reason!!.contains("不是 APK"))

            val notFound = UpdateDownloader().attempt("${server.base}/notfound", File(outDir, "c.apk"), 0L)
            assertFalse(notFound.success)
            assertTrue(notFound.reason!!, notFound.reason!!.contains("HTTP 404"))

            val badRange = UpdateDownloader().attempt("${server.base}/badrange", File(outDir, "d.apk"), 0L)
            assertFalse(badRange.success)
            assertTrue(badRange.reason!!, badRange.reason!!.contains("Content-Range") || badRange.reason!!.contains("大小不一致"))

            assertFalse(File(outDir, "a.apk").exists())
            assertFalse(File(outDir, "b.apk").exists())
            assertFalse(File(outDir, "c.apk").exists())
            assertFalse(File(outDir, "d.apk").exists())
            assertNoPartFiles(outDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `sha256 mismatch from github digest fails and deletes temporary part file`() = runBlocking {
        val dir = tempDir()
        val zip = buildStoredZip(dir, 100_000)
        val payload = zip.readBytes()
        val server = LocalUpdateServer(payload)
        try {
            val outDir = tempDir()
            val finalFile = File(outDir, "CellClaw-v3.apk")
            val result = UpdateDownloader().attempt("${server.base}/apk", finalFile, payload.size.toLong(), "0".repeat(64))
            assertFalse(result.success)
            assertTrue(result.reason!!, result.reason!!.contains("sha256"))
            assertFalse(finalFile.exists())
            assertNoPartFiles(outDir)
        } finally {
            server.close()
        }
    }

    @Test
    fun `server ignoring Range on data requests falls back to single full download`() = runBlocking {
        val zipDir = tempDir()
        val payload = buildStoredZip(zipDir, 9 * 1024 * 1024).readBytes()
        val sha = UpdateIntegrity.sha256(File(zipDir, "payload.apk"))
        val server = LocalUpdateServer(payload)
        try {
            val outDir = tempDir()
            val finalFile = File(outDir, "CellClaw-v4.apk")
            val result = UpdateDownloader().attempt("${server.base}/range200", finalFile, payload.size.toLong(), sha)
            assertTrue(result.reason, result.success)
            assertTrue(finalFile.readBytes().contentEquals(payload))
            assertNoPartFiles(outDir)
            // 分段请求收到 200 后降级为无 Range 的整段 GET
            assertTrue(server.requests.any { it.range != null && it.range != "bytes=0-0" })
            assertTrue(server.requests.any { it.range == null })
        } finally {
            server.close()
        }
    }

    @Test
    fun `server ignoring Range on probe downloads whole body in one stream`() = runBlocking {
        val zipDir = tempDir()
        val payload = buildStoredZip(zipDir, 9 * 1024 * 1024).readBytes()
        val server = LocalUpdateServer(payload)
        try {
            val outDir = tempDir()
            val finalFile = File(outDir, "CellClaw-v5.apk")
            val result = UpdateDownloader().attempt("${server.base}/norange", finalFile, payload.size.toLong(), UpdateIntegrity.sha256(File(zipDir, "payload.apk")))
            assertTrue(result.reason, result.success)
            assertTrue(finalFile.readBytes().contentEquals(payload))
            assertTrue(server.requests.none { it.range != null && it.range != "bytes=0-0" })
        } finally {
            server.close()
        }
    }

    @Test
    fun `truncated 200 response is retried on the same node and then succeeds`() = runBlocking {
        val dir = tempDir()
        val payload = buildStoredZip(dir, 200_000).readBytes()
        val sha = UpdateIntegrity.sha256(File(dir, "payload.apk"))
        val server = LocalUpdateServer(payload)
        server.truncateOnce = true
        try {
            val outDir = tempDir()
            val finalFile = File(outDir, "CellClaw-v6.apk")
            val result = UpdateDownloader().attempt("${server.base}/truncate", finalFile, payload.size.toLong(), sha)
            assertTrue(result.reason, result.success)
            assertTrue(finalFile.readBytes().contentEquals(payload))
            // 首次被截断后同节点重试成功（无 Range 的 GET 至少 2 次）
            assertTrue(server.requests.count { it.range == null } >= 2)
            assertNoPartFiles(outDir)
            assertNotNull(result.file)
        } finally {
            server.close()
        }
    }
}
