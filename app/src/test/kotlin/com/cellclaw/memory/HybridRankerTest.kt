package com.cellclaw.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridRankerTest {

    private fun candidate(id: Long, doc: String, title: String, content: String) =
        RankCandidate(id, doc, title, "章节", content, "测试", false)

    @Test
    fun `chinese query ranks relevant chunk first`() {
        val docs = listOf(
            candidate(1, "d1", "备份说明", "在数据设置里导出 JSON 备份，恢复时选择备份文件。"),
            candidate(2, "d2", "主题设置", "设置页可以切换雾青、樱粉、薄荷和鸢尾主题。"),
            candidate(3, "d3", "通知设置", "通知栏提问可以在通知里直接输入问题。")
        )
        val hits = HybridRanker.rank("怎么备份数据", docs, limit = 3)
        assertTrue(hits.isNotEmpty())
        assertEquals("d1", hits.first().candidate.docId)
    }

    @Test
    fun `unrelated query returns empty`() {
        val docs = listOf(candidate(1, "d1", "备份说明", "导出 JSON 备份文件。"))
        assertTrue(HybridRanker.rank("火星天气", docs).isEmpty())
    }

    @Test
    fun `per document limit caps chunks from one document`() {
        val docs = (1..5).map { i ->
            candidate(i.toLong(), "same-doc", "备份 $i", "备份与恢复说明 $i，导出 JSON 备份文件。")
        }
        val hits = HybridRanker.rank("备份恢复", docs, limit = 5, perDocumentLimit = 2)
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.count { it.candidate.docId == "same-doc" } <= 2)
    }
}
