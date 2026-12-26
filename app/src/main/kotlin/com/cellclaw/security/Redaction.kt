package com.cellclaw.security

/**
 * 统一脱敏入口：通知、工具结果、长期记忆等外部数据进入模型前都经过这里。
 * 覆盖验证码 / 银行卡号 / 手机号 / API Key / 密码 / PIN。
 */
object Redaction {

    private val bearer = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-]{8,}""")
    private val keyAssignment = Regex(
        """(?i)\b(api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|token|secret|password|passwd|pwd|authorization)\b\s*[:=：]\s*(?:Bearer\s+)?[^\s，。；,;]{4,}"""
    )
    private val knownKey = Regex(
        """\b(?:sk-ant-[A-Za-z0-9_-]{12,}|sk-[A-Za-z0-9_-]{12,}|AIza[0-9A-Za-z_-]{20,}|gh[pousr]_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]{10,})\b"""
    )
    private val otp = Regex(
        """(?i)((?:验证码|校验码|动态码|安全码|OTP|verification\s*code|code)[^\d\n]{0,10})(\d{4,8})"""
    )
    private val pin = Regex(
        """(?i)((?:密码|口令|PIN|passcode|password)[^\d\n]{0,6})(\d{4,8})"""
    )
    private val passwordText = Regex(
        """(?i)((?:密码|口令|PIN|password|passwd|passcode)\s*(?:是|为|[:：=])\s*)(?!\[)([^\s，。；,;]{1,32})"""
    )
    private val cardCandidate = Regex("""(?<!\d)(?:\d[ -]?){13,19}(?!\d)""")
    private val cnMobile = Regex("""(?<!\d)(?:\+?86[-\s]?)?1[3-9]\d{9}(?!\d)""")
    private val intlPhone = Regex("""(?<!\d)\+[1-9]\d{7,14}(?!\d)""")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        result = bearer.replace(result, "[密钥已脱敏]")
        result = knownKey.replace(result, "[密钥已脱敏]")
        result = keyAssignment.replace(result) { match ->
            val field = match.groupValues[1]
            "$field=[密钥已脱敏]"
        }
        result = otp.replace(result) { match ->
            "${match.groupValues[1]}[OTP已脱敏]"
        }
        result = pin.replace(result) { match ->
            val prefix = match.groupValues[1]
            val placeholder = if (prefix.contains("密码") || prefix.contains("口令")) "[密码已脱敏]" else "[PIN已脱敏]"
            "$prefix$placeholder"
        }
        result = passwordText.replace(result) { match ->
            "${match.groupValues[1]}[密码已脱敏]"
        }
        result = redactCards(result)
        result = cnMobile.replace(result, "[手机号已脱敏]")
        result = intlPhone.replace(result, "[手机号已脱敏]")
        return result
    }

    fun containsSensitive(text: String): Boolean = text.isNotEmpty() && redact(text) != text

    private fun redactCards(text: String): String = cardCandidate.replace(text) { match ->
        val digits = match.value.filter { it.isDigit() }
        if (digits.length in 13..19 && luhnValid(digits)) "[卡号已脱敏]" else match.value
    }

    private fun luhnValid(digits: String): Boolean {
        var sum = 0
        var double = false
        for (i in digits.lastIndex downTo 0) {
            var n = digits[i] - '0'
            if (double) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            double = !double
        }
        return sum % 10 == 0
    }
}
