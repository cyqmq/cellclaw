package com.cellclaw.model

import kotlinx.serialization.Serializable

/**
 * 一个用户管理的模型配置。
 * API Key 不落盘于此，由 [com.cellclaw.config.SecureKeyStore] 以模型 id 为键加密保存。
 */
@Serializable
data class ModelConfig(
    val id: String,
    /** 备注名（展示用），为空时回退到 modelId */
    val displayName: String = "",
    /** 服务商类型，如 deepseek / openai / custom */
    val providerType: String,
    /** 模型 ID，如 deepseek-chat */
    val modelId: String,
    /** API 地址，如 https://api.deepseek.com/v1 */
    val baseUrl: String,
    /** 接口格式：openai / anthropic / gemini */
    val apiFormat: String,
    /** 上下文长度 */
    val contextLength: Int = 0,
    /** 输出长度 */
    val outputLength: Int = 0,
    /** 支持思考（推理） */
    val supportsThinking: Boolean = false,
    /** 支持视觉 */
    val supportsVision: Boolean = false,
    /** 自定义请求头，JSON 字符串 */
    val customHeaders: String = "",
    /** 是否已通过连接测试 */
    val tested: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    /** 展示名：备注名优先，否则模型 ID */
    val title: String get() = displayName.ifBlank { modelId }
}
