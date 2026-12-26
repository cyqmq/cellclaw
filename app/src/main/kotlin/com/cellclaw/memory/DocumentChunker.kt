package com.cellclaw.memory

import java.security.MessageDigest

enum class ChunkType { DEFINITION, EXAMPLE, LIST, PROCEDURE, TABLE, CODE, PARAGRAPH }

data class ChunkDraft(
    val content: String,
    val chunkType: ChunkType,
    val headingPath: String,
    val chunkIndex: Int
)

/**
 * 语义分块：段落优先、Markdown 标题路径继承、代码块/表格保护、轻量 ChunkType 分类。
 */
object DocumentChunker {

    private const val PROTECTED_BLOCK_MAX = 4000

    fun chunk(text: String, maxChars: Int = 600, overlap: Int = 60): List<ChunkDraft> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return emptyList()

        val blocks = parseBlocks(normalized)
        val drafts = mutableListOf<ChunkDraft>()
        val current = StringBuilder()
        var currentHeading = ""
        var currentType = ChunkType.PARAGRAPH

        fun flush() {
            val content = current.toString().trim()
            current.clear()
            if (content.isEmpty()) return
            for (part in splitLong(content, maxChars, overlap)) {
                drafts.add(ChunkDraft(part, classify(part, currentType), currentHeading, drafts.size))
            }
        }

        for (block in blocks) {
            when (block) {
                is Block.Heading -> {
                    flush()
                    currentHeading = block.path
                }
                is Block.Special -> {
                    flush()
                    val parts = splitLong(block.text, maxOf(maxChars.coerceAtLeast(600), PROTECTED_BLOCK_MAX), overlap = 0)
                    for (part in parts) {
                        drafts.add(ChunkDraft(part, block.type, block.headingPath.ifBlank { currentHeading }, drafts.size))
                    }
                }
                is Block.Paragraph -> {
                    if (current.isNotEmpty() && (currentType != block.type || current.length + block.text.length + 1 > maxChars)) {
                        flush()
                    }
                    if (current.isEmpty()) currentType = block.type
                    if (current.isNotEmpty()) current.append('\n')
                    current.append(block.text)
                }
            }
        }
        flush()
        return drafts
    }

    private sealed class Block {
        data class Heading(val path: String) : Block()
        data class Paragraph(val text: String, val type: ChunkType) : Block()
        data class Special(val text: String, val type: ChunkType, val headingPath: String) : Block()
    }

    private fun parseBlocks(text: String): List<Block> {
        val lines = text.lines()
        val blocks = mutableListOf<Block>()
        val headingStack = mutableListOf<Pair<Int, String>>()
        var paragraph = StringBuilder()
        var paragraphIsList = false
        var i = 0

        fun currentPath(): String = headingStack.joinToString(" > ") { it.second }
        fun flushParagraph() {
            val content = paragraph.toString().trim()
            paragraph = StringBuilder()
            if (content.isNotEmpty()) {
                val type = if (paragraphIsList) ChunkType.LIST else classifyText(content)
                blocks.add(Block.Paragraph(content, type))
            }
            paragraphIsList = false
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // 代码块保护：整块保留，即使超过普通段落长度
            if (trimmed.startsWith("```")) {
                flushParagraph()
                val fence = StringBuilder()
                fence.appendLine(line)
                i++
                while (i < lines.size) {
                    fence.appendLine(lines[i])
                    if (lines[i].trim().startsWith("```")) {
                        i++
                        break
                    }
                    i++
                }
                blocks.add(Block.Special(fence.toString().trimEnd(), ChunkType.CODE, currentPath()))
                continue
            }

            // Markdown 标题路径继承
            if (trimmed.matches(Regex("""^#{1,6}\s+.+"""))) {
                flushParagraph()
                val level = trimmed.takeWhile { it == '#' }.length
                val title = trimmed.removePrefix("#".repeat(level)).trim()
                while (headingStack.isNotEmpty() && headingStack.last().first >= level) {
                    headingStack.removeAt(headingStack.lastIndex)
                }
                headingStack.add(level to title)
                blocks.add(Block.Heading(currentPath()))
                i++
                continue
            }

            // 表格保护：连续以 | 开头的行作为一块
            if (trimmed.startsWith("|") && trimmed.endsWith("|")) {
                flushParagraph()
                val table = StringBuilder()
                while (i < lines.size) {
                    val t = lines[i].trim()
                    if (!(t.startsWith("|") && t.endsWith("|"))) break
                    if (table.isNotEmpty()) table.append('\n')
                    table.append(lines[i])
                    i++
                }
                blocks.add(Block.Special(table.toString(), ChunkType.TABLE, currentPath()))
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            if (trimmed.matches(Regex("""^(?:[-*•+]|\d+[.)、])\s+.*"""))) {
                paragraphIsList = true
            }
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(line.trimEnd())
            i++
        }
        flushParagraph()
        return blocks
    }

    private fun splitLong(text: String, maxChars: Int, overlap: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val parts = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = (start + maxChars).coerceAtMost(text.length)
            if (end < text.length) {
                val boundary = maxOf(
                    text.lastIndexOf('\n', end),
                    text.lastIndexOf('。', end),
                    text.lastIndexOf('.', end),
                    text.lastIndexOf('；', end),
                    text.lastIndexOf(';', end)
                )
                if (boundary > start + maxChars / 2) end = boundary + 1
            }
            val piece = text.substring(start, end).trim()
            if (piece.isNotEmpty()) parts.add(piece)
            if (end >= text.length) break
            start = (end - overlap).coerceAtLeast(start + 1)
        }
        return parts
    }

    private fun classifyText(text: String): ChunkType {
        val lower = text.lowercase()
        return when {
            lower.contains("定义") || lower.contains("是指") || lower.contains("指的是") ||
                lower.startsWith("definition") || lower.contains(" is defined as") -> ChunkType.DEFINITION
            lower.contains("例如") || lower.contains("比如") || lower.contains("举例") ||
                lower.contains("example") || lower.contains("for example") -> ChunkType.EXAMPLE
            lower.contains("步骤") || lower.contains("首先") || lower.contains("然后") ||
                lower.contains("step 1") || lower.contains("procedure") -> ChunkType.PROCEDURE
            text.lines().any { it.trim().matches(Regex("""^(?:[-*•+]|\d+[.)、])\s+.*""")) } -> ChunkType.LIST
            else -> ChunkType.PARAGRAPH
        }
    }

    private fun classify(text: String, fallback: ChunkType): ChunkType {
        if (fallback == ChunkType.CODE || fallback == ChunkType.TABLE) return fallback
        if (fallback == ChunkType.LIST) return ChunkType.LIST
        return classifyText(text)
    }
}

object ContentHash {
    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
