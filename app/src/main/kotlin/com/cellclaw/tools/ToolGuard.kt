package com.cellclaw.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/**
 * 工具参数层的硬校验：不完全依赖 System Prompt 的「软防护」。
 * 针对 URL、电话、邮箱、Shell 命令做格式与危险操作拦截。
 */
object ToolInputValidator {

    private val phoneRegex = Regex("""^\+?\d{5,20}$""")
    private val emailRegex = Regex("""^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")

    fun validate(toolName: String, params: JsonObject): String? = when (toolName) {
        "browser.open" -> validateHttpUrl(params.string("url"))
        "sms.send" -> validatePhone(params.string("to"), "to")
        "phone.call" -> validatePhone(params.string("number"), "number")
        "messaging.open" -> params.string("phone_number")?.takeIf { it.isNotBlank() }?.let {
            validatePhone(it, "phone_number")
        }
        "email.send" -> validateEmail(params.string("to"))
        "script.exec" -> ScriptCommandGuard.check(params.string("command") ?: "")
        else -> null
    }

    fun validateHttpUrl(url: String?): String? {
        if (url.isNullOrBlank()) return "缺少 url 参数"
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return "URL 格式不正确"
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return "仅允许打开 http:// 或 https:// 链接"
        }
        if (uri.host.isNullOrBlank()) return "URL 缺少主机名"
        return null
    }

    fun validatePhone(raw: String?, field: String): String? {
        if (raw.isNullOrBlank()) return "缺少 $field 参数"
        val normalized = raw.trim().replace(Regex("[\\s\\-()]"), "")
        if (!phoneRegex.matches(normalized)) return "电话号码格式不正确"
        return null
    }

    fun validateEmail(raw: String?): String? {
        if (raw.isNullOrBlank()) return "缺少收件人邮箱"
        if (raw.length > 254 || !emailRegex.matches(raw.trim())) return "邮箱格式不正确"
        return null
    }

    private fun JsonObject.string(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        return value.contentOrNull
    }
}

/** Shell 命令危险操作阻断（配合用户审批与本地审计日志）。 */
object ScriptCommandGuard {

    private val blockedPatterns = listOf(
        Regex("""(?i)\bpm\s+(install|uninstall|grant|revoke|clear|disable|enable|disable-user|set-installer)\b"""),
        Regex("""(?i)\bsettings\s+put\b"""),
        Regex("""(?i)\b(am|cmd)\s+(start|force-stop|broadcast|instrument|package|activity)\b"""),
        Regex("""(?i)(^|[;&|]\s*)su(\s|$)"""),
        Regex("""(?i)\b(reboot|shutdown|poweroff|halt)\b"""),
        Regex("""(?i)\b(rm|dd)\b.*\s+/(system|data|vendor|proc|sys|sdcard|storage)\b"""),
        Regex("""(?i)\b(chmod|chown)\b.*\s+/(system|data|vendor|proc|sys)\b"""),
        Regex("""(?i)\b(curl|wget|nc|netcat|socat)\b.*\|\s*(sh|bash|su)\b"""),
        Regex("""(?i)\b(setprop|appops|svc|wipe|monkey)\b"""),
        Regex("""(?i)\b(content)\s+(delete|update|insert)\b"""),
        Regex("""(?i)\bmount\b.*\bremount\b"""),
        Regex("""(?i)(^|[^2])>\s*/(system|data|vendor|proc|sys)\b"""),
        Regex("""(?i)\b(input\s+(text|keyevent|tap|swipe))\b""")
    )

    fun check(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return "命令不能为空"
        if (trimmed.length > 2000) return "命令过长"
        if (blockedPatterns.any { it.containsMatchIn(trimmed) }) {
            return "该命令包含系统级修改或高风险操作，已被拦截；请改用应用内受控工具"
        }
        return null
    }
}
