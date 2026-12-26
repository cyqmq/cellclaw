package com.cellclaw.model

/**
 * 当前模型的统一状态模型。
 * 状态语义全局统一：已连接（绿）/ 待验证（黄）/ 配置问题（红：未配置密钥、缺少地址、配置不匹配）。
 */
data class ModelStatus(
    val modelId: String,
    val providerName: String,
    val providerShortName: String,
    val providerType: String,
    val hasKey: Boolean,
    val baseUrlPresent: Boolean,
    val tested: Boolean,
    val legacy: Boolean,
    val mismatch: String? = null
) {
    /** 自定义 / 中转站（含本机 Ollama、LM Studio 等）允许不填 Key */
    val keyOptional: Boolean get() = providerType == "custom"

    /** 是否已有可用的密钥（或该服务商本来就不需要 Key，例如本机模型） */
    val hasUsableKey: Boolean get() = hasKey || keyOptional

    /** 配置完整且未失配（是否测试通过不影响可否发起对话） */
    val isReady: Boolean get() = hasUsableKey && baseUrlPresent && mismatch == null

    /** 需要用户修复的配置问题；仅「待验证」不属于错误 */
    val needsConfig: Boolean get() = mismatch != null || !hasUsableKey || !baseUrlPresent

    val stateLabel: String
        get() = when {
            mismatch != null -> "配置不匹配"
            !baseUrlPresent -> "缺少地址"
            !hasUsableKey -> "未配置密钥"
            !tested -> "待验证"
            else -> "已连接"
        }

    /** 供模型管理/编辑页展示的服务商展示名 */
    val displaySubtitle: String get() = providerName
}
