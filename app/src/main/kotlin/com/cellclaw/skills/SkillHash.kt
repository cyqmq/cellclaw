package com.cellclaw.skills

import java.security.MessageDigest

/**
 * 技能内容哈希：对去除 `source_hash:` 行后的规范化 Markdown 计算 SHA-256。
 * 内置技能与通过应用保存/导入的技能都带哈希，加载时可校验内容是否被外部修改。
 */
object SkillHash {
    private val hashLine = Regex("""(?m)^[ \t]*source_hash[ \t]*:.*(?:\r?\n|$)""")

    fun compute(markdown: String): String {
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
            .replace(hashLine, "")
            .trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun matches(markdown: String, expectedHash: String?): Boolean {
        if (expectedHash.isNullOrBlank()) return false
        val actual = compute(markdown)
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expectedHash.trim().lowercase().toByteArray(Charsets.UTF_8)
        )
    }
}
