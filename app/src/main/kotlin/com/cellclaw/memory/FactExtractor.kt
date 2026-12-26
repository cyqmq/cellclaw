package com.cellclaw.memory

data class ExtractedFact(
    val key: String,
    val value: String,
    val category: String
)

/**
 * 从用户消息中提取可长期记住的事实（纯本地规则，不额外消耗模型调用）。
 * 只提取明确的自我介绍与偏好；带「记住…」前缀的其它内容会作为备注保存。
 */
object FactExtractor {

    private val explicitPrefix = Regex("""^(?:请|麻烦)?(?:你)?(?:帮我)?(?:记住|记一下|记录一下)[：:，,\s]*""")

    private val chineseNamePatterns = listOf(
        Regex("""我的名字(?:是|叫)\s*([^，。,.!！?？;；\s]{1,16})"""),
        Regex("""我叫\s*([^，。,.!！?？;；\s]{1,16})"""),
        Regex("""(?:你)?叫我\s*([^，。,.!！?？;；\s]{1,16})""")
    )
    private val englishNamePatterns = listOf(
        Regex("""\bmy name is\s+([A-Za-z][A-Za-z .'-]{0,30})""", RegexOption.IGNORE_CASE),
        Regex("""\bcall me\s+([A-Za-z][A-Za-z .'-]{0,30})""", RegexOption.IGNORE_CASE)
    )

    private val positivePreferencePatterns = listOf(
        Regex("""我(?:(?:很|特别|最|超|挺|真|非常))?(?:喜欢|爱)\s*([^，。,.!！?？;；\n]{1,30})"""),
        Regex("""\bI (?:really |also )?(?:like|love)\s+([^.,!?;\n]{1,40})""", RegexOption.IGNORE_CASE)
    )
    private val negativePreferencePatterns = listOf(
        Regex("""我(?:(?:很|特别|最|超|挺|真|非常))?(?:不喜欢|不爱|讨厌)\s*([^，。,.!！?？;；\n]{1,30})"""),
        Regex("""\bI (?:really )?(?:don't like|do not like|hate|dislike)\s+([^.,!?;\n]{1,40})""", RegexOption.IGNORE_CASE)
    )

    private val locationPattern = Regex("""我(?:现在)?(?:住在|来自)\s*([^，。,.!！?？;；\n]{1,20})""")
    private val birthdayPattern = Regex("""我的生日(?:是|在)?\s*([^，。,.!！?？;；\n]{1,24})""")

    private val nameStopWords = Regex("""(?:今年|现在|来自|住在|喜欢|爱吃|不喜欢|讨厌|是).*$""")
    private val callMeSuffix = Regex("""(?:就好|就行|吧|哦|呀|啊)+$""")
    private val trailingPunctuation = Regex("""[，。,.!！?？;；:：\s]+$""")

    fun extract(rawText: String): List<ExtractedFact> {
        val original = rawText.trim()
        if (original.isEmpty()) return emptyList()

        val prefixMatch = explicitPrefix.find(original)
        val text = if (prefixMatch != null) original.removeRange(prefixMatch.range).trim() else original
        if (text.isEmpty()) return emptyList()

        val facts = LinkedHashMap<Pair<String, String>, ExtractedFact>()
        fun add(key: String, value: String, category: String) {
            val cleaned = cleanValue(value)
            if (cleaned.length >= 1) facts[key to cleaned] = ExtractedFact(key, cleaned, category)
        }

        // 称呼
        for (pattern in chineseNamePatterns) {
            val match = pattern.find(text) ?: continue
            var candidate = match.groupValues[1].trim()
            candidate = candidate.replace(callMeSuffix, "")
            candidate = candidate.replace(nameStopWords, "").trim()
            if (candidate.isNotEmpty()) {
                add("称呼", candidate, "profile")
                break
            }
        }
        if (facts.keys.none { it.first == "称呼" }) {
            for (pattern in englishNamePatterns) {
                val match = pattern.find(text) ?: continue
                val candidate = match.groupValues[1].trim().split(Regex("\\s+")).take(4).joinToString(" ")
                if (candidate.isNotEmpty()) {
                    add("称呼", candidate, "profile")
                    break
                }
            }
        }

        // 偏好（先匹配否定，避免「不喜欢」被正向规则吃掉）
        for (pattern in negativePreferencePatterns) {
            val match = pattern.find(text) ?: continue
            add("不喜欢", match.groupValues[1], "preference")
        }
        for (pattern in positivePreferencePatterns) {
            val match = pattern.find(text) ?: continue
            var value = match.groupValues[1]
            // 正向规则会先命中「我不喜欢」，跳过已被否定规则处理或含否定词的情况
            val full = match.value
            if (full.contains("不喜欢") || full.contains("不爱") || full.contains("讨厌")) continue
            add("喜欢", value, "preference")
        }

        // 居住地 / 生日
        locationPattern.find(text)?.let { add("居住地", it.groupValues[1], "profile") }
        birthdayPattern.find(text)?.let { add("生日", it.groupValues[1], "profile") }

        // 显式「记住…」且没有被上面规则识别的内容 → 作为备注
        if (prefixMatch != null && facts.isEmpty()) {
            add("备注", text, "general")
        }

        return facts.values.toList()
    }

    private fun cleanValue(raw: String): String =
        raw.trim()
            .replace(trailingPunctuation, "")
            .replace(Regex("\\s+"), " ")
            .take(80)
}
