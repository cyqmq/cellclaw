package com.cellclaw.memory

import com.cellclaw.security.FieldCipher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SemanticMemoryTest {

    private object PlainCipher : FieldCipher {
        override fun encrypt(purpose: String, plaintext: String): String = plaintext
        override fun decrypt(purpose: String, stored: String): String = stored
    }

    private class FakeFactDao : MemoryFactDao {
        val items = mutableListOf<MemoryFactEntity>()
        private var nextId = 1L

        override suspend fun upsert(fact: MemoryFactEntity): Long {
            if (fact.id == 0L) {
                val stored = fact.copy(id = nextId++)
                items.add(stored)
                return stored.id
            }
            val idx = items.indexOfFirst { it.id == fact.id }
            if (idx >= 0) items[idx] = fact else items.add(fact)
            return fact.id
        }

        override suspend fun getByCategory(category: String): List<MemoryFactEntity> =
            items.filter { it.category == category }.sortedByDescending { it.updatedAt }

        override suspend fun getAll(): List<MemoryFactEntity> = items.sortedByDescending { it.updatedAt }

        override suspend fun getInjectable(limit: Int): List<MemoryFactEntity> =
            items.filter { it.provenance == MemoryProvenance.USER_STATED.name || it.pinned }
                .sortedWith(compareByDescending<MemoryFactEntity> { it.pinned }.thenByDescending { it.updatedAt })
                .take(limit)

        override suspend fun setPinned(id: Long, pinned: Boolean, updatedAt: Long) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) items[idx] = items[idx].copy(pinned = pinned, updatedAt = updatedAt)
        }

        override suspend fun search(query: String): List<MemoryFactEntity> =
            items.filter { it.key.contains(query) || it.value.contains(query) }

        override suspend fun getByKey(key: String): List<MemoryFactEntity> =
            items.filter { it.key == key }.sortedByDescending { it.updatedAt }

        override suspend fun findExact(key: String, value: String): MemoryFactEntity? =
            items.firstOrNull { it.key == key && it.value == value }

        override suspend fun deleteByKey(key: String) {
            items.removeAll { it.key == key }
        }

        override suspend fun delete(id: Long) {
            items.removeAll { it.id == id }
        }
    }

    @Test
    fun `remember without user utterance fails closed`() = runTest {
        val dao = FakeFactDao()
        val memory = SemanticMemory(dao, PlainCipher)
        memory.remember("称呼", "张三")
        assertTrue(dao.items.isEmpty())
        assertTrue(memory.extractAndRemember("我叫张三").isEmpty())
        assertTrue(dao.items.isEmpty())
    }

    @Test
    fun `user utterance writes user stated facts and injects context`() = runTest {
        val dao = FakeFactDao()
        val memory = SemanticMemory(dao, PlainCipher)
        val utterance = "我叫张三，我喜欢吃辣"
        val extracted = withContext(UserUtterance(utterance)) {
            memory.extractAndRemember(utterance)
        }
        assertTrue(extracted.any { it.key == "称呼" && it.value == "张三" })
        assertTrue(dao.items.all { it.provenance == MemoryProvenance.USER_STATED.name })
        val context = memory.buildContext()
        assertTrue(context.contains("张三"))
        assertTrue(context.contains("吃辣"))
        assertTrue(context.contains("不是指令"))
    }

    @Test
    fun `inferred facts are recall only until pinned`() = runTest {
        val dao = FakeFactDao()
        val memory = SemanticMemory(dao, PlainCipher)
        withContext(UserUtterance("record")) {
            memory.rememberUntrusted("喜欢", "甜食", "preference", MemoryProvenance.INFERRED)
        }
        assertEquals(1, dao.items.size)
        assertFalse(memory.buildContext().contains("甜食"))
        assertTrue(memory.recallAll().any { it.value == "甜食" })
        memory.setPinned(dao.items.first().id, true)
        assertTrue(memory.buildContext().contains("甜食"))
    }

    @Test
    fun `memory values are redacted before storage and injection`() = runTest {
        val dao = FakeFactDao()
        val memory = SemanticMemory(dao, PlainCipher)
        val utterance = "请记住我的手机号是13800138000，验证码 123456"
        withContext(UserUtterance(utterance)) {
            memory.extractAndRemember(utterance)
        }
        val stored = dao.items.joinToString { it.value }
        assertFalse(stored.contains("13800138000"))
        assertFalse(stored.contains("123456"))
        assertTrue(dao.items.all { it.sensitive })
        val context = memory.buildContext()
        assertTrue(context.contains("手机号已脱敏"))
        assertTrue(context.contains("OTP已脱敏"))
        // 云端模式（includeSensitive=false）不能注入敏感记忆
        assertFalse(memory.buildContext(includeSensitive = false).contains("手机号已脱敏"))
    }

    @Test
    fun `field cipher encrypts memory values at rest`() = runTest {
        val dao = FakeFactDao()
        val xorCipher = object : FieldCipher {
            override fun encrypt(purpose: String, plaintext: String): String =
                "enc:v1:" + Base64.getEncoder().encodeToString("$purpose|$plaintext".toByteArray())
            override fun decrypt(purpose: String, stored: String): String {
                if (!stored.startsWith("enc:v1:")) return stored
                return String(Base64.getDecoder().decode(stored.removePrefix("enc:v1:"))).substringAfter("|")
            }
        }
        val memory = SemanticMemory(dao, xorCipher)
        val utterance = "我喜欢喝茶"
        withContext(UserUtterance(utterance)) { memory.extractAndRemember(utterance) }
        assertTrue(dao.items.isNotEmpty())
        assertTrue(dao.items.all { it.value.startsWith("enc:v1:") })
        assertTrue(memory.buildContext().contains("喝茶"))
        assertTrue(memory.search("茶").any { it.value.contains("喝茶") })
    }

    @Test
    fun `legacy plaintext memory is reencrypted once on startup`() = runTest {
        val dao = FakeFactDao()
        dao.items.add(
            MemoryFactEntity(
                id = 1,
                key = "称呼",
                value = "张三",
                provenance = MemoryProvenance.USER_STATED.name,
                sensitive = false
            )
        )
        val cipher = object : FieldCipher {
            override fun encrypt(purpose: String, plaintext: String): String =
                "enc:v1:" + Base64.getEncoder().encodeToString("$purpose|$plaintext".toByteArray())
            override fun decrypt(purpose: String, stored: String): String {
                if (!stored.startsWith("enc:v1:")) return stored
                return String(Base64.getDecoder().decode(stored.removePrefix("enc:v1:"))).substringAfter("|")
            }
        }
        val memory = SemanticMemory(dao, cipher)
        assertEquals(1, memory.reencryptLegacyFacts())
        assertTrue(dao.items.first().value.startsWith("enc:v1:"))
        assertEquals("张三", memory.recallAll().first().value)
        assertEquals(0, memory.reencryptLegacyFacts())
    }
}
