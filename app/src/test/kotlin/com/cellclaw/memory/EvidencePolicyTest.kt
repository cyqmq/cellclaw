package com.cellclaw.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class EvidencePolicyTest {

    @Test
    fun `non search turn is untouched`() {
        val answer = "随便聊聊，不需要引用 [1]"
        assertEquals(answer, EvidencePolicy.verify(answer, searchPerformed = false, evidenceIds = emptySet()))
    }

    @Test
    fun `valid numbered citation passes`() {
        val answer = "备份位置在设置页 [1]，支持导出 JSON [2]。"
        assertEquals(answer, EvidencePolicy.verify(answer, true, setOf(1, 2)))
        assertEquals(EvidencePolicy.REFUSAL, EvidencePolicy.verify(EvidencePolicy.REFUSAL, true, setOf(1)))
    }

    @Test
    fun `missing or fabricated citation becomes fixed refusal`() {
        assertEquals(EvidencePolicy.REFUSAL, EvidencePolicy.verify("这是没有引用的回答", true, setOf(1)))
        assertEquals(EvidencePolicy.REFUSAL, EvidencePolicy.verify("编造引用 [3]", true, setOf(1, 2)))
        assertEquals(EvidencePolicy.REFUSAL, EvidencePolicy.verify("没有资料", true, emptySet()))
    }
}
