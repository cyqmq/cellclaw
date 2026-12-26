package com.cellclaw.skills

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillHashTest {

    private val markdown = """
        # 技能
        category: 效率
        source: local
        source_hash: placeholder

        ## Triggers
        测试
    """.trimIndent()

    @Test
    fun `hash ignores source_hash line and is stable across line endings`() {
        val a = SkillHash.compute(markdown)
        val b = SkillHash.compute(markdown.replace("\n", "\r\n"))
        val c = SkillHash.compute(markdown.replace("placeholder", "different"))
        assertTrue(a == b)
        assertTrue(a == c)
        assertTrue(SkillHash.matches(markdown, a))
    }

    @Test
    fun `tampered content fails verification`() {
        val hash = SkillHash.compute(markdown)
        val tampered = markdown.replace("测试", "被篡改")
        assertFalse(SkillHash.matches(tampered, hash))
        assertNotEquals(hash, SkillHash.compute(tampered))
        assertFalse(SkillHash.matches(markdown, ""))
        assertFalse(SkillHash.matches(markdown, null))
    }
}
