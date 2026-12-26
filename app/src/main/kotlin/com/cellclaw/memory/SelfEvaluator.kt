package com.cellclaw.memory

/**
 * 证据自评（规则先行）：
 * 1. 引用编号必须全部来自本次检索命中的文档
 * 2. 回答里的成对引号引文必须逐字出现在被引用文档中
 * 3. 回答至少与引用文档存在词项/中文二元组重叠（相关性守卫）
 * 4. 不满足时只返回固定拒答文案，防止模型编造引用或「干净但无关」的回答
 */
object SelfEvaluator {

    data class Verdict(
        val pass: Boolean,
        val answer: String,
        val reason: String
    )

    private val citationRegex = Regex("""\[(\d+)]""")
    private val quoteRegex = Regex("""[“"「]([^”"」]{4,})[”"」]""")

    fun evaluate(
        answer: String,
        evidenceDocs: Map<Int, String>,
        searchPerformed: Boolean
    ): Verdict {
        if (!searchPerformed) return Verdict(true, answer, "no_search")
        val trimmed = answer.trim()
        if (trimmed == EvidencePolicy.REFUSAL) {
            return Verdict(true, EvidencePolicy.REFUSAL, "exact_refusal")
        }
        if (evidenceDocs.isEmpty()) {
            return Verdict(false, EvidencePolicy.REFUSAL, "no_documents")
        }
        val citations = citationRegex.findAll(trimmed)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList()
        if (citations.isEmpty()) {
            return Verdict(false, EvidencePolicy.REFUSAL, "missing_citation")
        }
        if (citations.any { it !in evidenceDocs.keys }) {
            return Verdict(false, EvidencePolicy.REFUSAL, "invalid_citation")
        }
        val citedText = citations.distinct().joinToString("\n") { evidenceDocs[it].orEmpty() }
        // 引号内成对引文必须逐字存在
        for (match in quoteRegex.findAll(trimmed)) {
            val quote = match.groupValues[1].trim()
            if (quote.length >= 4 && !citedText.contains(quote)) {
                return Verdict(false, EvidencePolicy.REFUSAL, "fabricated_quote")
            }
        }
        if (!hasLexicalOverlap(trimmed, citedText)) {
            return Verdict(false, EvidencePolicy.REFUSAL, "ungrounded_or_irrelevant")
        }
        return Verdict(true, answer, "ok")
    }

    private fun hasLexicalOverlap(answer: String, docs: String): Boolean {
        val normalizedDocs = docs.lowercase()
        val terms = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(answer.lowercase()).forEach { terms.add(it.value) }
        Regex("[\\u4e00-\\u9fff]+").findAll(answer).forEach { match ->
            val run = match.value
            if (run.length == 1) terms.add(run)
            else for (i in 0 until run.length - 1) terms.add(run.substring(i, i + 2))
        }
        if (terms.isEmpty()) return false
        return terms.any { normalizedDocs.contains(it) }
    }
}
