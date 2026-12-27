package com.cellclaw.update

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** 解析后的 `Content-Range: bytes start-end/total`（total 必须为具体数字）。 */
data class ContentRange(val start: Long, val end: Long, val total: Long)

/** 分段规划：约 8MB 一段；小包或服务端不支持 Range 时单连接整段。 */
data class SegmentRange(val index: Int, val start: Long, val endInclusive: Long) {
    val length: Long get() = endInclusive - start + 1
}

object HttpRange {
    private val CONTENT_RANGE = Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+)\s*$""", RegexOption.IGNORE_CASE)

    /** 解析 Content-Range；缺失、`*` 总长、起止非法、end≥total 一律返回 null（调用方按“206 必须带匹配 Content-Range”判失败）。 */
    fun parseContentRange(header: String?): ContentRange? {
        val m = CONTENT_RANGE.matchEntire(header.orEmpty().trim()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        val total = m.groupValues[3].toLongOrNull() ?: return null
        if (total <= 0 || start > end || end >= total) return null
        return ContentRange(start, end, total)
    }

    /** 响应是否明显是网页/错误页（镜像被拦、限流页等）：content-type 为 HTML，或正文以 HTML 文档标记开头。 */
    fun looksLikeHtml(contentType: String?, firstBytes: ByteArray, size: Int): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        if (ct.contains("text/html") || ct.contains("application/xhtml")) return true
        var i = 0
        while (i < size) {
            val b = firstBytes[i].toInt() and 0xFF
            if (b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D) i++ else break
        }
        if (i < size && (firstBytes[i].toInt() and 0xFF) == '<'.code) {
            val prefix = String(firstBytes, i, minOf(size - i, 24), Charsets.UTF_8).trimStart().lowercase()
            return prefix.startsWith("<!doctype") || prefix.startsWith("<html") || prefix.startsWith("<head") ||
                prefix.startsWith("<body") || prefix.startsWith("<script") || prefix.startsWith("<?xml") ||
                prefix.startsWith("<title") || prefix.startsWith("<meta")
        }
        return false
    }

    /** 取响应体开头若干字节做形态嗅探（不消费整个响应）。 */
    fun peekHead(source: okio.BufferedSource, maxBytes: Int = 128): ByteArray {
        val out = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val n = source.read(out, total, maxBytes - total)
            if (n < 0) break
            total += n
            // 读到少量字节后再尝试补一点，但遇到非 HTML 前缀立即返回，避免阻塞等待
            val head = out.copyOf(total)
            val trimmed = String(head, Charsets.UTF_8).trimStart()
            if (trimmed.isNotEmpty() && trimmed.first() != '<') break
            if (trimmed.length >= 8) break
        }
        return out.copyOf(total)
    }
}

object DownloadPlanning {
    /** 约 8MB/段：40MB → 5 段并发，比 16 连接更快且更稳。 */
    const val SEGMENT_SIZE = 8L * 1024 * 1024
    /** 同 host 的并发分段上限（小包单连接时自然为 1）。 */
    const val MAX_CONCURRENT_SEGMENTS = 5
    /** 每个分段在内存攒 256KB 再进锁落盘。 */
    const val WRITE_BUFFER_BYTES = 256 * 1024
    /** 小于等于该大小（或服务端不支持 Range）走单连接整段下载。 */
    const val MIN_CHUNKED_BYTES = SEGMENT_SIZE

    fun plan(totalBytes: Long, supportsRange: Boolean, segmentSize: Long = SEGMENT_SIZE): List<SegmentRange> {
        if (totalBytes <= 0) return emptyList()
        if (!supportsRange || totalBytes <= MIN_CHUNKED_BYTES) {
            return listOf(SegmentRange(0, 0L, totalBytes - 1))
        }
        val ranges = mutableListOf<SegmentRange>()
        var start = 0L
        var index = 0
        while (start < totalBytes) {
            val end = minOf(totalBytes - 1, start + segmentSize - 1)
            ranges += SegmentRange(index++, start, end)
            start = end + 1
        }
        return ranges
    }
}

/**
 * 交付层完整性门禁（在最终 APK 签名校验之前）：
 * 形态嗅探（PK 魔数，拒绝网页/文本）→ zip EOCD 自洽 → 逐条解压核对 CRC32 与大小（带 zip 炸弹上限）
 * → sha256 对照 GitHub Release digest（若提供）。任何一步失败都不允许进入安装入口。
 */
object UpdateIntegrity {
    private const val EOCD_MIN_SIZE = 22
    private const val EOCD_MAX_COMMENT = 65535
    private const val MAX_UNCOMPRESSED_TOTAL = 300L * 1024 * 1024
    private const val MAX_ENTRIES = 5000

    /** GitHub digest 字段（如 "sha256:abcd…"）→ 小写 64 位 hex；格式不符返回 null。 */
    fun parseSha256Digest(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val hex = if (text.startsWith("sha256:", ignoreCase = true)) text.substringAfter(':').trim() else text
        val lower = hex.lowercase()
        return lower.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** APK/zip 魔数：PK\x03\x04（普通）、PK\x05\x06（空包）、PK\x07\x08（分卷）之一。 */
    fun hasZipMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 22) return false
        val header = ByteArray(4)
        file.inputStream().use { if (it.read(header) < 4) return false }
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        return b0 == 0x50 && b1 == 0x4B &&
            ((b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06) || (b2 == 0x07 && b3 == 0x08))
    }

    /** 在文件末尾 65557 字节内查找 EOCD（PK\x05\x06），且注释长度与文件尾精确自洽。 */
    fun hasEocd(file: File): Boolean {
        val length = file.length()
        if (length < EOCD_MIN_SIZE) return false
        val readSize = minOf(length, (EOCD_MIN_SIZE + EOCD_MAX_COMMENT).toLong()).toInt()
        val tail = ByteArray(readSize)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(length - readSize)
            raf.readFully(tail)
        }
        for (i in readSize - EOCD_MIN_SIZE downTo 0) {
            // EOCD 签名按字节比较：PK\x05\x06
            val isEocd = (tail[i].toInt() and 0xFF) == 0x50 &&
                (tail[i + 1].toInt() and 0xFF) == 0x4B &&
                (tail[i + 2].toInt() and 0xFF) == 0x05 &&
                (tail[i + 3].toInt() and 0xFF) == 0x06
            if (isEocd) {
                val commentLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                if (i + EOCD_MIN_SIZE + commentLen == readSize) return true
            }
        }
        return false
    }

    /** 逐条解压读取并核对 CRC32 与声明大小；限制条目数与总解压体积，防 zip 炸弹拖垮校验。 */
    fun verifyZipEntries(file: File): IntegrityCheck {
        if (!hasEocd(file)) return IntegrityCheck(false, "安装包结构不完整（缺少 zip 目录结尾）")
        return try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var count = 0
                var total = 0L
                val buffer = ByteArray(64 * 1024)
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    count++
                    if (count > MAX_ENTRIES) return IntegrityCheck(false, "安装包条目过多，已拒绝继续校验")
                    val crc = CRC32()
                    var entryBytes = 0L
                    zip.getInputStream(entry).use { stream ->
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            crc.update(buffer, 0, n)
                            entryBytes += n
                            total += n
                            if (total > MAX_UNCOMPRESSED_TOTAL) {
                                return IntegrityCheck(false, "安装包解压体积异常，已拒绝")
                            }
                        }
                    }
                    if (entry.crc >= 0 && entry.crc != crc.value) {
                        return IntegrityCheck(false, "安装包条目校验失败（CRC 不匹配）：${entry.name.take(60)}")
                    }
                    if (entry.size >= 0 && entryBytes != entry.size) {
                        return IntegrityCheck(false, "安装包条目大小不一致：${entry.name.take(60)}")
                    }
                }
            }
            IntegrityCheck(true)
        } catch (e: Exception) {
            IntegrityCheck(false, "安装包已损坏：${e.message?.take(80) ?: e.javaClass.simpleName}")
        }
    }

    data class DeliveryReport(val passed: Boolean, val reason: String? = null, val sha256: String? = null)

    /** 交付层门禁：大小 → 魔数 → EOCD → 逐条 CRC → sha256；全部通过才允许 rename 为正式文件名。 */
    fun verifyDelivery(file: File, expectedSha256: String? = null, expectedSize: Long = 0L): DeliveryReport {
        if (!file.isFile || file.length() == 0L) return DeliveryReport(false, "安装包为空")
        if (expectedSize > 0 && file.length() != expectedSize) {
            return DeliveryReport(false, "安装包大小不一致（期望 $expectedSize，实际 ${file.length()}）")
        }
        if (!hasZipMagic(file)) {
            return DeliveryReport(false, "返回内容不是 APK（可能被镜像替换成网页或其他文件）")
        }
        if (!hasEocd(file)) return DeliveryReport(false, "安装包结构不完整（缺少 zip 目录结尾）")
        val zipCheck = verifyZipEntries(file)
        if (!zipCheck.passed) return DeliveryReport(false, zipCheck.reason)
        val digest = sha256(file)
        val expected = parseSha256Digest(expectedSha256)
        if (expected != null && !digest.equals(expected, ignoreCase = true)) {
            return DeliveryReport(false, "sha256 校验失败（与 GitHub Release 摘要不一致）", digest)
        }
        return DeliveryReport(true, null, digest)
    }
}

data class IntegrityCheck(val passed: Boolean, val reason: String? = null)
