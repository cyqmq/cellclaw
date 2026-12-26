package com.cellclaw.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentChunkerTest {

    @Test
    fun `markdown headings are inherited into chunk heading path`() {
        val text = """
            # 使用手册

            这是总览。

            ## 备份

            备份会把配置导出为 JSON 文件。

            ### 恢复

            恢复时选择之前导出的文件。
        """.trimIndent()
        val chunks = DocumentChunker.chunk(text)
        assertTrue(chunks.any { it.headingPath.contains("使用手册 > 备份") && it.content.contains("JSON") })
        assertTrue(chunks.any { it.headingPath.contains("使用手册 > 备份 > 恢复") && it.content.contains("恢复时") })
    }

    @Test
    fun `code block and table are protected as chunks`() {
        val longCode = (1..80).joinToString("\n") { "val line$it = $it" }
        val text = """
            # 示例

            普通说明文字。

            ```kotlin
            $longCode
            ```

            | 名称 | 值 |
            |---|---|
            | a | 1 |

            结束段落。
        """.trimIndent()
        val chunks = DocumentChunker.chunk(text, maxChars = 200)
        val codeChunk = chunks.firstOrNull { it.chunkType == ChunkType.CODE }
        assertTrue(codeChunk != null && codeChunk.content.contains("val line80"))
        val tableChunk = chunks.firstOrNull { it.chunkType == ChunkType.TABLE }
        assertTrue(tableChunk != null && tableChunk.content.contains("| a | 1 |"))
    }

    @Test
    fun `classifies definition example list and procedure`() {
        val text = """
            # 概念

            定义：缓存是指把结果暂存起来。

            例如：把常用配置保存在本地。

            - 第一项
            - 第二项

            步骤：首先打开设置，然后点击保存。
        """.trimIndent()
        val chunks = DocumentChunker.chunk(text)
        val types = chunks.map { it.chunkType }
        assertTrue(types.contains(ChunkType.DEFINITION))
        assertTrue(types.contains(ChunkType.EXAMPLE))
        assertTrue(types.contains(ChunkType.LIST))
        assertTrue(types.contains(ChunkType.PROCEDURE))
    }

    @Test
    fun `content hash is stable and content addressed`() {
        val a = ContentHash.sha256("同样的内容")
        val b = ContentHash.sha256("同样的内容")
        val c = ContentHash.sha256("不同的内容")
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(64, a.length)
    }
}
