package com.cellclaw.model

/**
 * 服务商预设。选择预设后自动填充接口格式与 API 地址。
 * apiFormat 决定运行时使用哪个 Provider：openai / anthropic / gemini。
 */
data class ProviderPreset(
    val type: String,
    val displayName: String,
    val apiFormat: String,
    val baseUrl: String
)

object ProviderPresets {
    val all: List<ProviderPreset> = listOf(
        ProviderPreset("deepseek", "DeepSeek 深度求索", "openai", "https://api.deepseek.com/v1"),
        ProviderPreset("kimi", "Kimi 月之暗面", "openai", "https://api.moonshot.cn/v1"),
        ProviderPreset("glm", "智谱 GLM", "openai", "https://open.bigmodel.cn/api/paas/v4"),
        ProviderPreset("qwen", "通义千问 Qwen", "openai", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
        ProviderPreset("doubao", "豆包 Doubao（火山方舟）", "openai", "https://ark.cn-beijing.volces.com/api/v3"),
        ProviderPreset("minimax", "MiniMax", "openai", "https://api.minimax.chat/v1"),
        ProviderPreset("stepfun", "阶跃星辰 StepFun", "openai", "https://api.stepfun.com/v1"),
        ProviderPreset("ernie", "百度文心（千帆）", "openai", "https://qianfan.baidubce.com/v2"),
        ProviderPreset("anthropic", "Anthropic (Claude)", "anthropic", "https://api.anthropic.com/v1"),
        ProviderPreset("openai", "OpenAI (GPT)", "openai", "https://api.openai.com/v1"),
        ProviderPreset("gemini", "Google (Gemini)", "gemini", "https://generativelanguage.googleapis.com/v1beta"),
        ProviderPreset("openrouter", "OpenRouter", "openai", "https://openrouter.ai/api/v1"),
        ProviderPreset("custom", "自定义", "openai", "")
    )

    fun byType(type: String): ProviderPreset? = all.find { it.type == type }
}
