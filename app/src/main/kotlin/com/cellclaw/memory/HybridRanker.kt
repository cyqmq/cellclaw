package com.cellclaw.memory

data class RankCandidate(
    val id: Long,
    val docId: String,
    val title: String,
    val headingPath: String,
    val content: String,
    val sourceName: String,
    val sensitive: Boolean
)

data class RankedHit(
    val candidate: RankCandidate,
    val score: Double,
    val lexicalScore: Double,
    val trigramScore: Double
)

/**
 * 轻量混合召回：词项命中 + 字符 trigram（CJK 子串/精确兜底），用 RRF(k=60) 融合排名，
 * 再做过绝对阈值、相对阈值和单文档限量。无向量模型依赖，作为本地证据召回的基础实现。
 */
object HybridRanker {

    private const val RRF_K = 60.0
    private const val MIN_ABSOLUTE_SCORE = 0.016
    private const val RELATIVE_THRESHOLD = 0.4

    fun rank(
        query: String,
        candidates: List<RankCandidate>,
        limit: Int = 5,
        perDocumentLimit: Int = 2
    ): List<RankedHit> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty() || candidates.isEmpty()) return emptyList()
        val terms = queryTerms(trimmed)
        val queryGrams = charGrams(trimmed)

        data class Signals(val candidate: RankCandidate, val lex: Double, val tri: Double)

        val signals = candidates.map { c ->
            val haystack = "${c.title} ${c.headingPath} ${c.content}".lowercase()
            val matchedTerms = terms.count { haystack.contains(it) }
            var lex = if (terms.isEmpty()) 0.0 else matchedTerms.toDouble() / terms.size
            if (lex > 0 && c.title.lowercase().split(Regex("\\s+")).any { it.isNotBlank() && haystack.contains(it) && trimmed.contains(it) }) {
                lex += 0.15
            }
            val titleText = c.title.lowercase()
            val triHits = queryGrams.count { titleText.contains(it) || haystack.contains(it) }
            val tri = if (queryGrams.isEmpty()) 0.0 else triHits.toDouble() / queryGrams.size
            Signals(c, lex, tri)
        }

        val lexRanks = signals
            .filter { it.lex > 0.05 }
            .sortedByDescending { it.lex }
            .mapIndexed { index, s -> s.candidate.id to index + 1 }
            .toMap()
        val triRanks = signals
            .filter { it.tri > 0.08 }
            .sortedByDescending { it.tri }
            .mapIndexed { index, s -> s.candidate.id to index + 1 }
            .toMap()

        val fused = signals.mapNotNull { s ->
            var score = 0.0
            lexRanks[s.candidate.id]?.let { score += 1.0 / (RRF_K + it) }
            triRanks[s.candidate.id]?.let { score += 1.0 / (RRF_K + it) }
            if (score <= 0.0) null else RankedHit(s.candidate, score, s.lex, s.tri)
        }.sortedByDescending { it.score }

        val topScore = fused.firstOrNull()?.score ?: return emptyList()
        val threshold = maxOf(MIN_ABSOLUTE_SCORE, topScore * RELATIVE_THRESHOLD)
        val perDoc = mutableMapOf<String, Int>()
        val results = mutableListOf<RankedHit>()
        for (hit in fused) {
            if (hit.score < threshold) continue
            val used = perDoc[hit.candidate.docId] ?: 0
            if (used >= perDocumentLimit) continue
            perDoc[hit.candidate.docId] = used + 1
            results.add(hit)
            if (results.size >= limit) break
        }
        return results
    }

    private fun queryTerms(lowerQuery: String): Set<String> {
        val terms = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(lowerQuery).forEach { terms.add(it.value) }
        Regex("[\\u4e00-\\u9fff]+").findAll(lowerQuery).forEach { match ->
            val run = match.value
            if (run.length == 1) {
                terms.add(run)
            } else {
                for (i in 0 until run.length - 1) terms.add(run.substring(i, i + 2))
            }
        }
        if (terms.isEmpty()) {
            lowerQuery.filterNot { it.isWhitespace() }.forEach { terms.add(it.toString()) }
        }
        return terms
    }

    private fun charGrams(lowerQuery: String): Set<String> {
        val compact = lowerQuery.filterNot { it.isWhitespace() }
        if (compact.isEmpty()) return emptySet()
        val n = if (compact.length >= 3) 3 else compact.length
        if (compact.length <= n) return setOf(compact)
        return (0..compact.length - n).map { compact.substring(it, it + n) }.toSet()
    }
}
