package com.cellclaw.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FactExtractorTest {

    @Test
    fun `extracts chinese name and strips trailing context`() {
        val facts = FactExtractor.extract("我叫张三，今年28岁")
        assertEquals(1, facts.size)
        assertEquals("称呼", facts[0].key)
        assertEquals("张三", facts[0].value)
        assertEquals("profile", facts[0].category)
    }

    @Test
    fun `extracts like and dislike separately`() {
        val likes = FactExtractor.extract("我喜欢吃辣")
        assertTrue(likes.any { it.key == "喜欢" && it.value == "吃辣" && it.category == "preference" })

        val dislikes = FactExtractor.extract("我不喜欢吃香菜")
        assertTrue(dislikes.any { it.key == "不喜欢" && it.value == "吃香菜" })
        assertTrue(dislikes.none { it.key == "喜欢" })
    }

    @Test
    fun `explicit remember prefix stores other notes`() {
        val facts = FactExtractor.extract("请记住我对花生过敏")
        assertEquals(1, facts.size)
        assertEquals("备注", facts[0].key)
        assertEquals("我对花生过敏", facts[0].value)
        assertEquals("general", facts[0].category)
    }

    @Test
    fun `remember prefix still extracts structured preference`() {
        val facts = FactExtractor.extract("记住我喜欢喝乌龙茶")
        assertTrue(facts.any { it.key == "喜欢" && it.value == "喝乌龙茶" })
    }

    @Test
    fun `extracts english name and preference`() {
        val name = FactExtractor.extract("My name is Alex")
        assertTrue(name.any { it.key == "称呼" && it.value == "Alex" })

        val love = FactExtractor.extract("I love hiking")
        assertTrue(love.any { it.key == "喜欢" && it.value == "hiking" })

        val hate = FactExtractor.extract("I don't like cilantro")
        assertTrue(hate.any { it.key == "不喜欢" && it.value == "cilantro" })
    }

    @Test
    fun `extracts location and ignores unrelated sentences`() {
        assertTrue(FactExtractor.extract("我住在杭州").any { it.key == "居住地" && it.value == "杭州" })
        assertTrue(FactExtractor.extract("今天天气怎么样").isEmpty())
        assertTrue(FactExtractor.extract("   ").isEmpty())
    }

    @Test
    fun `call me suffix is trimmed from name`() {
        val facts = FactExtractor.extract("叫我小明就好")
        assertTrue(facts.any { it.key == "称呼" && it.value == "小明" })
    }
}
