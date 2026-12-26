package com.cellclaw.crash

/**
 * 崩溃报告脱敏：API Key / 令牌 / 密码等凭据与手机号在写入报告前统一替换为占位符。
 * 纯函数，便于单测；宁可多脱敏也不让密钥进入崩溃文件或后台通知。
 */
fun sanitizeSensitiveInfo(text: String): String {
    if (text.isEmpty()) return text
    var out = text

    // Authorization: Bearer xxx / Basic xxx
    out = Regex("""(?i)\b(authorization\s*[:=]\s*)(bearer|basic)\s+[A-Za-z0-9._~+/=\-]+""").replace(out) { m ->
        "${m.groupValues[1]}${m.groupValues[2]} [REDACTED]"
    }
    // URL 内嵌凭据 scheme://user:password@host
    out = Regex("""([a-zA-Z][a-zA-Z0-9+.\-]*://[^/\s:@]+:)([^/\s@]+)(@)""").replace(out) { m ->
        "${m.groupValues[1]}[REDACTED]${m.groupValues[3]}"
    }
    // key=value / key: value 形式的凭据（含 query string 与 JSON 字段）
    out = Regex(
        """(?i)\b((?:x[-_])?(?:api[-_]?key|apikey|access[-_]?token|refresh[-_]?token|id[-_]?token|auth[-_]?token|token|secret|client[-_]?secret|password|passwd|pwd|private[-_]?token|session[-_]?id|sessionid)\s*["']?\s*[=:]\s*)(?:"[^"]*"|'[^']*'|[^\s&,;}\]]+)"""
    ).replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
    // Cookie / Set-Cookie 整行
    out = Regex("""(?i)\b((?:set-)?cookie\s*:\s*)[^\r\n]+""").replace(out) { m ->
        "${m.groupValues[1]}[REDACTED]"
    }
    // 已知前缀的 Key / 令牌
    out = Regex("""\bsk-(?:ant-|proj-|or-)?[A-Za-z0-9_\-]{8,}""").replace(out, "sk-[REDACTED]")
    out = Regex("""\bAIza[0-9A-Za-z_\-]{16,}""").replace(out, "AIza[REDACTED]")
    out = Regex("""\bAKIA[0-9A-Z]{12,}""").replace(out, "AKIA[REDACTED]")
    out = Regex("""\bgh[pousr]_[A-Za-z0-9]{16,}""").replace(out, "gh_[REDACTED]")
    out = Regex("""\bgithub_pat_[A-Za-z0-9_]{16,}""").replace(out, "github_pat_[REDACTED]")
    out = Regex("""\bxox[baprs]-[A-Za-z0-9\-]{8,}""").replace(out, "xox-[REDACTED]")
    // JWT（三段式 base64url）
    out = Regex("""\beyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{4,}""").replace(out, "[JWT REDACTED]")
    // 手机号：中国大陆手机号（可带 +86 前缀）与 E.164 国际号码
    out = Regex("""(?<!\d)(?:\+?86[\s\-]?)?1[3-9]\d{9}(?!\d)""").replace(out, "[PHONE]")
    out = Regex("""(?<![\w+])\+\d{8,15}(?!\d)""").replace(out, "[PHONE]")
    // 座机 0xx(x)-xxxxxxx
    out = Regex("""(?<!\d)0\d{2,3}-\d{7,8}(?!\d)""").replace(out, "[PHONE]")
    return out
}
