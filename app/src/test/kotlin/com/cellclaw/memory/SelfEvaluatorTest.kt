package com.cellclaw.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfEvaluatorTest {

    private val docs = mapOf(
        1 to "在数据设置里导出 JSON 备份，恢复时选择之前导出的文件。",
        2 to "主题设置可以切换雾青、樱粉、薄荷和鸢尾。"
    )

    @Test
    fun `valid cited grounded answer passes`() {
        val answer = "可以在数据设置里导出备份 [1]，恢复时选择之前导出的文件。"
        val verdict = SelfEvaluator.evaluate(answer, docs, true)
        assertTrue(verdict.pass)
        assertEquals(answer, verdict.answer)
    }

    @Test
    fun `missing or unknown citation becomes refusal`() {
        assertFalse(SelfEvaluator.evaluate("直接就可以备份", docs, true).pass)
        assertFalse(SelfEvaluator.evaluate("备份在设置里 [3]", docs, true).pass)
        assertEquals(EvidencePolicy.REFUSAL, SelfEvaluator.evaluate("备份在设置里 [3]", docs, true).answer)
    }

    @Test
    fun `fabricated quote is rejected`() {
        val answer = "资料说“导出会自动上传到云端备份服务器” [1]"
        val verdict = SelfEvaluator.evaluate(answer, docs, true)
        assertFalse(verdict.pass)
        assertEquals("fabricated_quote", verdict.reason)
        assertEquals(EvidencePolicy.REFUSAL, verdict.answer)
    }

    @Test
    fun `clean but irrelevant cited answer is rejected`() {
        val answer = "今天适合出门散步和看电影 [1]"
        val verdict = SelfEvaluator.evaluate(answer, docs, true)
        assertFalse(verdict.pass)
        assertEquals("ungrounded_or_irrelevant", verdict.reason)
    }

    @Test
    fun `exact refusal and no-search turn pass through`() {
        val refusal = SelfEvaluator.evaluate(EvidencePolicy.REFUSAL, docs, true)
        assertTrue(refusal.pass)
        val normal = SelfEvaluator.evaluate("随便聊聊", docs, false)
        assertTrue(normal.pass)
        assertEquals("随便聊聊", normal.answer)
    }

    @Test
    fun `empty evidence forces refusal`() {
        val verdict = SelfEvaluator.evaluate("有依据的回答 [1]", emptyMap(), true)
        assertFalse(verdict.pass)
        assertEquals("no_documents", verdict.reason)
    }
}
