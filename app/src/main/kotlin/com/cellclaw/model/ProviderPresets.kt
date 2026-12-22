package com.cellclaw.model

/**
 * 服务商预设。选择预设后自动填充接口格式、API 地址与默认模型。
 * apiFormat 决定运行时使用哪个 Provider：openai / anthropic / gemini。
 */
data class ProviderPreset(
    val type: String,
    val displayName: String,
    val apiFormat: String,
    val baseUrl: String,
    val defaultModel: String = "",
    /** 允许任意模型 ID（如 OpenRouter、自定义代理） */
    val allowsAnyModel: Boolean = false
)

object ProviderPresets {
    val all: List<ProviderPreset> = listOf(
        ProviderPreset("deepseek", "DeepSeek 深度求索", "openai", "https://api.deepseek.com/v1", "deepseek-chat"),
        ProviderPreset("kimi", "Kimi 月之暗面", "openai", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
        ProviderPreset("glm", "智谱 GLM", "openai", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
        ProviderPreset("qwen", "通义千问 Qwen", "openai", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        ProviderPreset("doubao", "豆包 Doubao（火山方舟）", "openai", "https://ark.cn-beijing.volces.com/api/v3", "doubao-pro-32k"),
        ProviderPreset("minimax", "MiniMax", "openai", "https://api.minimax.chat/v1", "MiniMax-Text-01"),
        ProviderPreset("stepfun", "阶跃星辰 StepFun", "openai", "https://api.stepfun.com/v1", "step-2-16k"),
        ProviderPreset("ernie", "百度文心（千帆）", "openai", "https://qianfan.baidubce.com/v2", "ernie-4.0-8k"),
        ProviderPreset("anthropic", "Anthropic (Claude)", "anthropic", "https://api.anthropic.com/v1", "claude-sonnet-4-6"),
        ProviderPreset("openai", "OpenAI (GPT)", "openai", "https://api.openai.com/v1", "gpt-5.2"),
        ProviderPreset("gemini", "Google (Gemini)", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-3-flash-preview"),
        ProviderPreset("openrouter", "OpenRouter", "openai", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", allowsAnyModel = true),
        ProviderPreset("custom", "自定义", "openai", "", "", allowsAnyModel = true)
    )

    fun byType(type: String): ProviderPreset? = all.find { it.type == type }
}
