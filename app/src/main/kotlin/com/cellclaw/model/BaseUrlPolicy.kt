package com.cellclaw.model

import java.net.URI

/**
 * API 地址安全策略：
 * - 只允许 http / https，禁止 file / javascript / content 等协议
 * - 内置服务商与中转站预设必须使用 HTTPS
 * - 仅 providerType == "custom"（用户显式选择的自定义 / 本机 Ollama / LM Studio）允许 http://
 */
object BaseUrlPolicy {
    fun validate(providerType: String, baseUrl: String): String? {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return "请填写 API 地址"
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return "API 地址格式不正确"
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            return "API 地址必须以 https:// 或 http:// 开头"
        }
        if (uri.host.isNullOrBlank()) return "API 地址缺少主机名"
        if (scheme == "http" && providerType != "custom") {
            return "该服务商必须使用 HTTPS 地址；仅「自定义」模型允许本机 HTTP"
        }
        return null
    }
}
