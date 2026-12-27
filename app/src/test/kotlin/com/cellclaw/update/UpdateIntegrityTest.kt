package com.cellclaw.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UpdateIntegrityTest {

    private fun tempDir(): File = Files.createTempDirectory("cellclaw-update-test").toFile()

    private fun buildZip(dir: File, dataSize: Int = 4096, entries: Int = 2, stored: Boolean = false, name: String = "app.apk"): File {
        val file = File(dir, name)
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            val random = java.util.Random(42)
            val per = dataSize / entries
            for (i in 0 until entries) {
                val data = ByteArray(per)
                random.nextBytes(data)
                val entry = ZipEntry("entry-$i.bin")
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = data.size.toLong()
                    entry.compressedSize = data.size.toLong()
                    entry.crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `content range parser requires exact byte ranges and numeric total`() {
        assertEquals(ContentRange(0, 99, 1234), HttpRange.parseContentRange("bytes 0-99/1234"))
        assertEquals(ContentRange(8, 15, 16), HttpRange.parseContentRange("  BYTES 8-15/16 "))
        assertNull(HttpRange.parseContentRange("bytes 0-0/*"))
        assertNull(HttpRange.parseContentRange("bytes 5-4/10"))
        assertNull(HttpRange.parseContentRange("bytes 0-10/10"))
        assertNull(HttpRange.parseContentRange("bytes 0-10/0"))
        assertNull(HttpRange.parseContentRange("items 0-1/2"))
        assertNull(HttpRange.parseContentRange(null))
        assertNull(HttpRange.parseContentRange(""))
    }

    @Test
    fun `html sniffing detects content type and html document prefixes but not binary`() {
        assertTrue(HttpRange.looksLikeHtml("text/html; charset=utf-8", ByteArray(0), 0))
        assertTrue(HttpRange.looksLikeHtml("application/xhtml+xml", ByteArray(0), 0))
        assertTrue(HttpRange.looksLikeHtml(null, "<!DOCTYPE html><html>".toByteArray(), 21))
        assertTrue(HttpRange.looksLikeHtml(null, "  <html><body>blocked".toByteArray(), 21))
        assertTrue(HttpRange.looksLikeHtml(null, "<script>alert(1)</script>".toByteArray(), 25))
        assertFalse(HttpRange.looksLikeHtml("application/vnd.android.package-archive", byteArrayOf(0x50, 0x4B, 0x03, 0x04), 4))
        assertFalse(HttpRange.looksLikeHtml(null, byteArrayOf(0x50, 0x4B, 0x03, 0x04), 4))
        assertFalse(HttpRange.looksLikeHtml(null, "plain text".toByteArray(), 10))
    }

    @Test
    fun `sha256 digest parsing normalizes github digest format`() {
        val hex = "ab".repeat(32)
        assertEquals(hex, UpdateIntegrity.parseSha256Digest("sha256:$hex"))
        assertEquals(hex, UpdateIntegrity.parseSha256Digest("SHA256:" + hex.uppercase()))
        assertEquals(hex, UpdateIntegrity.parseSha256Digest("  $hex  "))
        assertNull(UpdateIntegrity.parseSha256Digest(null))
        assertNull(UpdateIntegrity.parseSha256Digest(""))
        assertNull(UpdateIntegrity.parseSha256Digest("sha256:1234"))
        assertNull(UpdateIntegrity.parseSha256Digest("md5:" + "a".repeat(32)))
        assertNull(UpdateIntegrity.parseSha256Digest("zz".repeat(32)))
    }

    @Test
    fun `download plan uses single connection for small or non range responses and 8mb segments otherwise`() {
        val small = DownloadPlanning.plan(5L * 1024 * 1024, supportsRange = true)
        assertEquals(1, small.size)
        assertEquals(0, small.single().start)
        assertEquals(5L * 1024 * 1024 - 1, small.single().endInclusive)

        val noRange = DownloadPlanning.plan(40L * 1024 * 1024, supportsRange = false)
        assertEquals(1, noRange.size)

        val large = DownloadPlanning.plan(40L * 1024 * 1024, supportsRange = true)
        assertEquals(5, large.size)
        assertEquals(DownloadPlanning.SEGMENT_SIZE, large.first().length)
        assertEquals(40L * 1024 * 1024, large.sumOf { it.length })
        // 分段连续无缺口、无重叠
        for (i in 1 until large.size) assertEquals(large[i - 1].endInclusive + 1, large[i].start)

        val odd = DownloadPlanning.plan(31_422_614L, supportsRange = true)
        assertEquals(4, odd.size)
        assertEquals(31_422_614L, odd.sumOf { it.length })
        assertEquals(31_422_614L - 1, odd.last().endInclusive)

        assertTrue(DownloadPlanning.plan(0, true).isEmpty())
        assertTrue(DownloadPlanning.MAX_CONCURRENT_SEGMENTS == 5)
        assertEquals(256 * 1024, DownloadPlanning.WRITE_BUFFER_BYTES)
    }

    @Test
    fun `valid zip passes magic eocd crc and sha256 delivery checks`() {
        val dir = tempDir()
        try {
            val file = buildZip(dir, stored = true)
            assertTrue(UpdateIntegrity.hasZipMagic(file))
            assertTrue(UpdateIntegrity.hasEocd(file))
            assertTrue(UpdateIntegrity.verifyZipEntries(file).passed)
            val sha = UpdateIntegrity.sha256(file)
            assertEquals(64, sha.length)
            val ok = UpdateIntegrity.verifyDelivery(file, "sha256:$sha", file.length())
            assertTrue(ok.passed)
            assertEquals(sha, ok.sha256)
            // 不带 digest 时仍通过 zip/CRC 校验
            assertTrue(UpdateIntegrity.verifyDelivery(file, null, file.length()).passed)
            // 大小不一致
            val badSize = UpdateIntegrity.verifyDelivery(file, sha, file.length() + 1)
            assertFalse(badSize.passed)
            assertTrue(badSize.reason!!.contains("大小不一致"))
            // sha256 不一致
            val badSha = UpdateIntegrity.verifyDelivery(file, "0".repeat(64), file.length())
            assertFalse(badSha.passed)
            assertTrue(badSha.reason!!.contains("sha256"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `html truncated and corrupted payloads are rejected before install`() {
        val dir = tempDir()
        try {
            val html = File(dir, "html.apk").apply { writeText("<!DOCTYPE html><html><body>blocked</body></html>") }
            assertFalse(UpdateIntegrity.hasZipMagic(html))
            val htmlResult = UpdateIntegrity.verifyDelivery(html)
            assertFalse(htmlResult.passed)
            assertTrue(htmlResult.reason!!.contains("不是 APK"))

            val valid = buildZip(dir, stored = true, name = "valid.apk")
            val bytes = valid.readBytes()

            val truncated = File(dir, "truncated.apk").apply { writeBytes(bytes.copyOf(bytes.size / 2)) }
            assertTrue(UpdateIntegrity.hasZipMagic(truncated))
            val truncResult = UpdateIntegrity.verifyDelivery(truncated)
            assertFalse(truncResult.passed)

            val corrupt = File(dir, "corrupt.apk").apply {
                val copy = bytes.copyOf()
                copy[bytes.size / 2] = (copy[bytes.size / 2].toInt() xor 0xFF).toByte()
                writeBytes(copy)
            }
            val corruptResult = UpdateIntegrity.verifyDelivery(corrupt)
            assertFalse(corruptResult.passed)
            assertNotNull(corruptResult.reason)

            val empty = File(dir, "empty.apk")
            empty.writeBytes(ByteArray(0))
            assertFalse(UpdateIntegrity.verifyDelivery(empty).passed)
        } finally {
            dir.deleteRecursively()
        }
    }
}
