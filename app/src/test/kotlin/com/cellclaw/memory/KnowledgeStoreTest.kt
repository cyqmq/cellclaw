package com.cellclaw.memory

import com.cellclaw.security.FieldCipher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeStoreTest {

    private object TestCipher : FieldCipher {
        override fun encrypt(purpose: String, plaintext: String): String = "enc:$purpose:$plaintext"
        override fun decrypt(purpose: String, stored: String): String =
            stored.removePrefix("enc:$purpose:")
    }

    private class FakeKnowledgeDao : KnowledgeDao {
        val items = mutableListOf<KnowledgeChunkEntity>()
        private var nextId = 1L
        override suspend fun insertAll(chunks: List<KnowledgeChunkEntity>) {
            chunks.forEach { items.add(it.copy(id = nextId++)) }
        }
        override suspend fun getAll(): List<KnowledgeChunkEntity> =
            items.sortedWith(compareBy<KnowledgeChunkEntity> { it.docId }.thenBy { it.chunkIndex })
        override suspend fun deleteDocument(docId: String) { items.removeAll { it.docId == docId } }
        override suspend fun chunkCount(): Int = items.size
        override suspend fun documentCount(): Int = items.map { it.docId }.distinct().size
        override suspend fun clear() { items.clear() }
    }

    @Test
    fun `same content reindexes and different content appends`() = runTest {
        val dao = FakeKnowledgeDao()
        val store = KnowledgeStore(dao, TestCipher)
        val first = store.addDocument("手册", "# 备份\n\n导出 JSON 备份文件。", "manual.md")
        val again = store.addDocument("手册", "# 备份\n\n导出 JSON 备份文件。", "manual.md")
        assertEquals(first.docId, again.docId)
        assertEquals(dao.items.size, again.chunkCount)
        assertEquals(1, dao.documentCount())

        val changed = store.addDocument("手册", "# 备份\n\n导出加密备份文件。", "manual.md")
        assertTrue(changed.docId != first.docId)
        assertEquals(2, dao.documentCount())
        assertTrue(dao.items.all { it.content.startsWith("enc:knowledge:") })
    }

    @Test
    fun `sensitive knowledge is excluded from cloud search`() = runTest {
        val dao = FakeKnowledgeDao()
        val store = KnowledgeStore(dao, TestCipher)
        store.addDocument("私人笔记", "我的银行卡号是 4111 1111 1111 1111，密码是 889900。", "note.txt")
        assertTrue(store.search("银行卡", includeSensitive = true).isNotEmpty())
        assertTrue(store.search("银行卡", includeSensitive = false).isEmpty())
    }

    @Test
    fun `search returns relevant chunk`() = runTest {
        val dao = FakeKnowledgeDao()
        val store = KnowledgeStore(dao, TestCipher)
        store.addDocument("备份手册", "# 备份\n\n在数据设置里导出 JSON 备份并恢复。")
        store.addDocument("通知手册", "# 通知\n\n通知栏提问可以直接在通知里输入问题。")
        val hits = store.search("怎么备份", includeSensitive = false)
        assertTrue(hits.isNotEmpty())
        assertEquals("备份手册", hits.first().title)
        assertFalse(hits.first().sensitive)
    }
}
