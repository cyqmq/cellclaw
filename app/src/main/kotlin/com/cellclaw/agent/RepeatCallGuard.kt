package com.cellclaw.agent

import kotlinx.serialization.json.*

/**
 * 重复调用守卫：签名 = 工具名 + 规范化参数（key 顺序与空白无关）。
 * 连续 3 次相同注入「结果不会变」提示，连续 5 次暂停本轮。
 */
class RepeatCallGuard(
    private val warnAt: Int = 3,
    private val blockAt: Int = 5
) {
    enum class Decision { ALLOW, WARN, BLOCK }

    private var lastSignature: String? = null
    private var consecutive = 0

    fun check(toolName: String, input: JsonObject): Decision {
        val signature = "$toolName|${canonicalJson(input)}"
        if (signature == lastSignature) {
            consecutive++
        } else {
            lastSignature = signature
            consecutive = 1
        }
        return when {
            consecutive >= blockAt -> Decision.BLOCK
            consecutive >= warnAt -> Decision.WARN
            else -> Decision.ALLOW
        }
    }

    fun currentCount(): Int = consecutive

    companion object {
        fun canonicalJson(element: JsonElement): String = when (element) {
            is JsonObject -> element.keys.sorted().joinToString(prefix = "{", postfix = "}", separator = ",") { key ->
                "\"${escape(key)}\":${canonicalJson(element.getValue(key))}"
            }
            is JsonArray -> element.joinToString(prefix = "[", postfix = "]", separator = ",") { canonicalJson(it) }
            is JsonPrimitive -> when {
                element.isString -> "\"${escape(element.content)}\""
                else -> normalizeNumber(element.content) ?: element.content
            }
            JsonNull -> "null"
        }

        private fun normalizeNumber(raw: String): String? {
            val number = raw.toDoubleOrNull() ?: return null
            return if (number == number.toLong().toDouble()) number.toLong().toString() else number.toString()
        }

        private fun escape(text: String): String =
            text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    }
}
