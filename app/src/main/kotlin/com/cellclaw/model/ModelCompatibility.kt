package com.cellclaw.model

/**
 * 服务商与模型 ID 的兼容性校验。
 *
 * 对官方服务商（非 OpenRouter / 自定义代理），模型 ID 必须属于对应厂商；
 * 避免出现「DeepSeek 服务商挂 claude-sonnet」这种配置串台、调用必然 404 的情况。
 */
object ModelCompatibility {

    private val strictProviders = setOf(
        "deepseek", "kimi", "glm", "qwen", "doubao", "minimax", "stepfun", "ernie",
        "anthropic", "openai", "gemini"
    )

    /** 从模型 ID 推断所属厂商 */
    fun inferProvider(modelId: String): String? {
        val id = modelId.trim().lowercase()
        if (id.isBlank()) return null
        val bare = id.substringAfterLast('/')
        return when {
            bare.startsWith("claude") -> "anthropic"
            bare.startsWith("gpt") || bare.startsWith("chatgpt") ||
                bare.startsWith("o1") || bare.startsWith("o3") || bare.startsWith("o4") -> "openai"
            bare.startsWith("gemini") || bare.startsWith("gemma") -> "gemini"
            bare.startsWith("deepseek") -> "deepseek"
            bare.startsWith("moonshot") || bare.startsWith("kimi") -> "kimi"
            bare.startsWith("glm") || bare.startsWith("chatglm") -> "glm"
            bare.startsWith("qwen") -> "qwen"
            bare.startsWith("doubao") -> "doubao"
            bare.startsWith("minimax") || bare.startsWith("abab") -> "minimax"
            bare.startsWith("step-") -> "stepfun"
            bare.startsWith("ernie") -> "ernie"
            else -> null
        }
    }

    /** 模型 ID 与服务商是否冲突；冲突时返回中文原因 */
    fun mismatchReason(providerType: String, modelId: String): String? {
        if (providerType !in strictProviders) return null
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return null
        val inferred = inferProvider(trimmed) ?: return null
        if (inferred == providerType) return null
        val expected = ProviderPresets.byType(inferred)?.displayName ?: inferred
        val actual = ProviderPresets.byType(providerType)?.displayName ?: providerType
        return "模型「$trimmed」属于 $expected，与当前服务商「$actual」不匹配；请切换服务商，或改用 OpenRouter / 自定义代理。"
    }

    fun isMismatch(model: ModelConfig): Boolean =
        mismatchReason(model.providerType, model.modelId) != null

    /** 冲突时建议切换到的服务商预设 */
    fun suggestedPreset(providerType: String, modelId: String): ProviderPreset? {
        if (mismatchReason(providerType, modelId) == null) return null
        val inferred = inferProvider(modelId) ?: return null
        return ProviderPresets.byType(inferred)
    }

    /** 旧配置 / 已存配置的模型 ID 兜底：冲突或为空时替换为该服务商默认模型 */
    fun resolvedModelId(providerType: String, modelId: String): String {
        val preset = ProviderPresets.byType(providerType)
        if (preset != null && providerType in strictProviders &&
            (modelId.isBlank() || mismatchReason(providerType, modelId) != null)
        ) {
            preset.defaultModel.takeIf { it.isNotBlank() }?.let { return it }
        }
        return modelId
    }

    /** 修复已存储的串台配置：模型 ID 改为该服务商默认模型，并重置测试状态 */
    fun repair(model: ModelConfig): ModelConfig {
        if (!isMismatch(model)) return model
        val fixedModelId = resolvedModelId(model.providerType, model.modelId)
        if (fixedModelId == model.modelId) return model
        return model.copy(
            modelId = fixedModelId,
            supportsThinking = false,
            supportsVision = false,
            tested = false
        )
    }
}
