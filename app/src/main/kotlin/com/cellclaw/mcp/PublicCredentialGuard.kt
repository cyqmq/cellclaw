package com.cellclaw.mcp

import okhttp3.HttpUrl

/** 端点安全策略拒绝某次交换（公网明文 + 敏感头、危险的 TLS 例外等）。 */
class EndpointSecurityException(message: String) : SecurityException(message)

/**
 * 公共凭据守卫（纯词法判断，绝不做 DNS 解析）：
 * 1. “形似私网 IPv4”的主机（含十进制整数 2130706433、十六进制 0x7f000001、八进制 0177.0.0.1、
 *    简写 127.1 等 inet_aton 形式）永远不会获得任何 TLS 例外，即使被显式列在例外名单里。
 * 2. 公网主机 + http 明文 + 任一敏感头（Authorization / Cookie / X-API-Key 等）→ 抛异常；
 *    每一次交换都要检查，包括重定向的每一跳（由传输层逐跳调用）。
 * 3. 私网/本机（同样只按字面量判断）允许明文，例如本机 MCP 服务 127.0.0.1:8765 使用 Bearer 令牌。
 */
object PublicCredentialGuard {
    private val exactSensitiveHeaders = setOf(
        "authorization", "proxy-authorization", "cookie", "set-cookie",
        "x-api-key", "api-key", "apikey", "x-auth-token", "x-access-token",
        "x-goog-api-key", "private-token", "x-token", "x-secret-key", "x-api-token",
        "x-session-token", "x-csrf-token", "x-xsrf-token", "mcp-session-id"
    )

    fun isSensitiveHeader(name: String): Boolean {
        val n = name.trim().lowercase()
        if (n in exactSensitiveHeaders) return true
        if (n.startsWith("x-") && (n.contains("token") || n.contains("secret") || n.contains("key") || n.contains("auth"))) return true
        return n.endsWith("-api-key") || n.endsWith("-access-token") || n.endsWith("-auth-token")
    }

    /** 把主机名归一化为纯词法形式：小写、去方括号与结尾点。 */
    fun normalizeHost(host: String): String =
        host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')

    /** 解析 inet_aton 风格的 IPv4 字面量（1~4 段、十进制/0x 十六进制/前导 0 八进制）；域名返回 null。 */
    fun parseIpv4Literal(host: String): Int? {
        val h = normalizeHost(host)
        if (h.isEmpty()) return null
        val parts = h.split('.')
        if (parts.size !in 1..4) return null
        val nums = LongArray(parts.size)
        for (i in parts.indices) {
            val p = parts[i]
            if (p.isEmpty()) return null
            val v = when {
                p.startsWith("0x") -> {
                    val hex = p.substring(2)
                    if (hex.isEmpty() || hex.length > 16 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
                    hex.toLongOrNull(16) ?: return null
                }
                p.length > 1 && p.startsWith("0") -> {
                    if (!p.all { it in '0'..'7' }) return null
                    p.toLongOrNull(8) ?: return null
                }
                p.all { it.isDigit() } -> p.toLongOrNull(10) ?: return null
                else -> return null
            }
            nums[i] = v
        }
        for (i in 0 until parts.size - 1) if (nums[i] > 0xFF) return null
        val maxLast = when (parts.size) {
            1 -> 0xFFFFFFFFL
            2 -> 0xFFFFFFL
            3 -> 0xFFFFL
            else -> 0xFFL
        }
        val last = nums.last()
        if (last > maxLast) return null
        var value = 0L
        for (i in 0 until parts.size - 1) value = value or (nums[i] shl (8 * (3 - i)))
        value = value or last
        return (value and 0xFFFFFFFFL).toInt()
    }

    fun looksLikeIpv4Literal(host: String): Boolean = parseIpv4Literal(host) != null

    fun looksLikePrivateIpv4Literal(host: String): Boolean {
        val ip = parseIpv4Literal(host) ?: return false
        return isPrivateV4(ip.toLong() and 0xFFFFFFFFL)
    }

    /** 纯词法判断是否为本机/私网/保留地址；域名一律按公网处理（不做 DNS 解析）。 */
    fun isPrivateOrLocalHost(host: String): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost")) return true
        if (h.contains(':')) return isPrivateIpv6(h)
        val ip = parseIpv4Literal(h) ?: return false
        return isPrivateV4(ip.toLong() and 0xFFFFFFFFL)
    }

    /**
     * TLS 例外只对显式名单中的主机成立；任何“形似私网 IPv4”的字面量（含 127.1 / 2130706433 / 0x7f000001）
     * 永远不获例外。判断不做 DNS 解析。
     */
    fun tlsExceptionAllowed(host: String, explicitExceptionHosts: Set<String>): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        if (looksLikePrivateIpv4Literal(h)) return false
        return explicitExceptionHosts.any { normalizeHost(it) == h }
    }

    /**
     * 每次 HTTP 交换（含重定向的每一跳）都必须调用的守卫：
     * - 私网/本机（只按字面量判断，不做 DNS 解析）或 https 放行
     * - 公网 + http：无论是否携带敏感头一律拒绝（明文传输工具参数/结果同样不可接受）；
     *   有敏感头时错误信息明确点出该头，且绝不回显头的值
     * - headerNames 需包含本次实际发送的全部头（含 Mcp-Session-Id 等会话头）
     */
    fun guardExchange(url: HttpUrl, headerNames: Collection<String>) {
        if (url.scheme != "http") return
        if (isPrivateOrLocalHost(url.host)) return
        val sensitive = headerNames.firstOrNull { isSensitiveHeader(it) }
        if (sensitive != null) {
            throw EndpointSecurityException(
                "Refusing to send sensitive header '$sensitive' over cleartext HTTP to public host '${url.host}'"
            )
        }
        throw EndpointSecurityException(
            "Refusing cleartext HTTP to public host '${url.host}'; use HTTPS or a loopback/private address"
        )
    }

    private fun isPrivateV4(ip: Long): Boolean {
        val b0 = ((ip ushr 24) and 0xFF).toInt()
        val b1 = ((ip ushr 16) and 0xFF).toInt()
        return when {
            b0 == 0 || b0 == 10 || b0 == 127 -> true
            b0 == 100 && b1 in 64..127 -> true
            b0 == 169 && b1 == 254 -> true
            b0 == 172 && b1 in 16..31 -> true
            b0 == 192 && b1 == 168 -> true
            b0 == 198 && (b1 == 18 || b1 == 19) -> true
            b0 >= 224 -> true
            else -> false
        }
    }

    private fun isPrivateIpv6(h: String): Boolean {
        val v = h.removePrefix("[").removeSuffix("]")
        if (v == "::1" || v == "::" || v == "0:0:0:0:0:0:0:1" || v == "0:0:0:0:0:0:0:0") return true
        if (v.startsWith("fe80:") || v.startsWith("fc") || v.startsWith("fd") || v.startsWith("ff")) return true
        if (v.startsWith("::ffff:")) {
            val mapped = v.removePrefix("::ffff:")
            if (mapped.contains('.')) {
                val ip = parseIpv4Literal(mapped) ?: return true
                return isPrivateV4(ip.toLong() and 0xFFFFFFFFL)
            }
            return true
        }
        return false
    }
}
