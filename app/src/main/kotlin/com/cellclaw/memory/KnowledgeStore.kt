package com.cellclaw.memory

import com.cellclaw.security.FieldCipher
import com.cellclaw.security.Redaction
import javax.inject.Inject
import javax.inject.Singleton

data class KnowledgeHit(
    val id: Long,
    val docId: String,
    val title: String,
    val content: String,
    val headingPath: String,
    val sourceName: String,
    val score: Double,
    val sensitive: Boolean
)

data class KnowledgeAddResult(
    val docId: String,
    val title: String,
    val chunkCount: Int,
    val sensitive: Boolean
)

@Singleton
class KnowledgeStore @Inject constructor(
    private val dao: KnowledgeDao,
    private val fieldCipher: FieldCipher
) {
    /**
     * 导入文本资料：内容寻址（SHA-256 作 docId），同内容重复导入会覆盖重建同一文档；
     * 同名不同内容生成新的 docId 追加。片段内容使用字段级 AES-GCM 加密落盘。
     */
    suspend fun addDocument(
        title: String,
        text: String,
        sourceName: String = "导入"
    ): KnowledgeAddResult {
        val normalizedTitle = title.trim().ifBlank { "未命名资料" }.take(120)
        val normalizedText = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        require(normalizedText.isNotEmpty()) { "资料内容为空" }
        require(normalizedText.length <= MAX_DOC_CHARS) { "资料过长（最多 ${MAX_DOC_CHARS / 1000}k 字符）" }

        val drafts = DocumentChunker.chunk(normalizedText)
        require(drafts.isNotEmpty()) { "无法切分资料内容" }
        val docId = ContentHash.sha256(normalizedText)
        val sensitive = Redaction.containsSensitive(normalizedText)
        val now = System.currentTimeMillis()
        val encryptedChunks = drafts.map { draft ->
            KnowledgeChunkEntity(
                docId = docId,
                title = normalizedTitle,
                content = fieldCipher.encrypt(PURPOSE, draft.content),
                contentHash = ContentHash.sha256(draft.content),
                chunkIndex = draft.chunkIndex,
                chunkType = draft.chunkType.name,
                headingPath = draft.headingPath,
                sourceName = sourceName.take(120),
                sensitive = sensitive,
                createdAt = now
            )
        }
        dao.deleteDocument(docId)
        dao.insertAll(encryptedChunks)
        return KnowledgeAddResult(docId, normalizedTitle, encryptedChunks.size, sensitive)
    }

    suspend fun search(
        query: String,
        includeSensitive: Boolean,
        limit: Int = 5
    ): List<KnowledgeHit> {
        val entities = dao.getAll()
        val candidates = entities
            .filter { includeSensitive || !it.sensitive }
            .mapNotNull { entity ->
                val content = fieldCipher.decrypt(PURPOSE, entity.content)
                if (content.isBlank()) return@mapNotNull null
                RankCandidate(
                    id = entity.id,
                    docId = entity.docId,
                    title = entity.title,
                    headingPath = entity.headingPath,
                    content = content,
                    sourceName = entity.sourceName,
                    sensitive = entity.sensitive
                )
            }
        return HybridRanker.rank(query, candidates, limit = limit).map { hit ->
            KnowledgeHit(
                id = hit.candidate.id,
                docId = hit.candidate.docId,
                title = hit.candidate.title,
                content = hit.candidate.content,
                headingPath = hit.candidate.headingPath,
                sourceName = hit.candidate.sourceName,
                score = hit.score,
                sensitive = hit.candidate.sensitive
            )
        }
    }

    suspend fun stats(): Pair<Int, Int> = dao.documentCount() to dao.chunkCount()

    suspend fun clear() = dao.clear()

    suspend fun deleteDocument(docId: String) = dao.deleteDocument(docId)

    companion object {
        private const val PURPOSE = "knowledge"
        private const val MAX_DOC_CHARS = 200_000
    }
}
