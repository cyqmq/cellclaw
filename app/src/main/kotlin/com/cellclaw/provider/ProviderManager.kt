package com.cellclaw.provider

import com.cellclaw.config.AppConfig
import com.cellclaw.config.SecureKeyStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages available AI providers and handles provider switching.
 * Reads the active provider from AppConfig and configures it with
 * the encrypted API key from SecureKeyStore.
 */
@Singleton
class ProviderManager @Inject constructor(
    private val appConfig: AppConfig,
    private val secureKeyStore: SecureKeyStore,
    private val anthropicProvider: AnthropicProvider,
    private val openAIProvider: OpenAIProvider,
    private val geminiProvider: GeminiProvider,
    private val openRouterProvider: OpenRouterProvider,
    private val modelRepository: com.cellclaw.model.ModelRepository
) {
    /**
     * OpenAI 兼容厂商（均走 /chat/completions 协议）。
     * type -> 该厂商的 base URL。
     */
    private val domesticBaseUrls = mapOf(
        "deepseek" to "https://api.deepseek.com/v1",
        "kimi" to "https://api.moonshot.cn/v1",
        "glm" to "https://open.bigmodel.cn/api/paas/v4",
        "qwen" to "https://dashscope.aliyuncs.com/compatible-mode/v1",
        "doubao" to "https://ark.cn-beijing.volces.com/api/v3",
        "minimax" to "https://api.minimax.chat/v1",
        "stepfun" to "https://api.stepfun.com/v1",
        "ernie" to "https://qianfan.baidubce.com/v2",
        "siliconflow" to "https://api.siliconflow.cn/v1"
    )

    private val providers = buildMap {
        put("anthropic", anthropicProvider)
        put("openai", openAIProvider)
        put("gemini", geminiProvider)
        put("openrouter", openRouterProvider)
        // OpenAI 兼容厂商共用同一 Provider
        domesticBaseUrls.keys.forEach { put(it, openAIProvider) }
    }

    /** Get the currently active provider, configured with its API key */
    fun activeProvider(): Provider {
        // 多模型模式：优先使用「我的模型」里设置的当前默认模型
        val activeModel = modelRepository.activeModel()
        if (activeModel != null) {
            val provider = providerFor(activeModel)
            configureModel(provider, activeModel)
            return provider
        }
        // 回退：旧版单供应商配置（Setup 向导）
        val type = appConfig.providerType
        val provider = providers[type] ?: anthropicProvider
        configureProvider(type, provider)
        return provider
    }

    /** 对话请求成功后标记当前模型已验证 */
    fun markActiveVerified() {
        modelRepository.markActiveVerified()
    }

    /** 当前默认模型配置；没有多模型记录时返回 null（旧版单供应商模式） */
    fun activeModelConfig(): com.cellclaw.model.ModelConfig? = modelRepository.activeModel()

    fun activeModelIsLocal(): Boolean =
        modelRepository.activeModel()?.let { com.cellclaw.security.LocalEndpoint.isLocal(it.baseUrl) } ?: false

    fun findLocalModel(): com.cellclaw.model.ModelConfig? =
        modelRepository.models().firstOrNull { com.cellclaw.security.LocalEndpoint.isLocal(it.baseUrl) }

    /** 当前默认模型对应用途的 API Key（用于额度查询等只读诊断） */
    fun apiKeyForActive(): String? {
        val active = modelRepository.activeModel()
        if (active != null) return modelRepository.apiKeyFor(active)
        return secureKeyStore.getApiKey(appConfig.providerType)
    }

    /** 强制端侧：返回已配置的本地模型 Provider；未配置时返回 null */
    fun providerForLocal(): Provider? {
        val local = findLocalModel() ?: return null
        val provider = providerFor(local)
        configureModel(provider, local)
        return provider
    }

    /** 按接口格式选择 Provider 实现 */
    private fun providerFor(model: com.cellclaw.model.ModelConfig): Provider = when (model.apiFormat) {
        "anthropic" -> anthropicProvider
        "gemini" -> geminiProvider
        else -> openAIProvider
    }

    /** 用模型配置（baseUrl/格式/模型 ID/密钥）配置 Provider */
    private fun configureModel(provider: Provider, model: com.cellclaw.model.ModelConfig) {
        val effective = com.cellclaw.model.ModelCompatibility.repair(model)
        com.cellclaw.model.BaseUrlPolicy.validate(effective.providerType, effective.baseUrl)?.let {
            throw ProviderException(it)
        }
        // 自定义 / 中转站（含本机 Ollama、LM Studio）允许不填 Key；其它预设必须有可解密的 Key
        val apiKey = modelRepository.apiKeyFor(effective)
            ?: if (effective.providerType == "custom") "" else throw ProviderException("当前模型缺少 API Key，请重新填写")
        when (effective.apiFormat) {
            "anthropic" -> (provider as? AnthropicProvider)?.configure(apiKey, effective.modelId)
            "gemini" -> (provider as? GeminiProvider)?.configure(apiKey, effective.modelId)
            else -> (provider as? OpenAIProvider)?.configure(apiKey, effective.modelId, effective.baseUrl)
        }
    }

    /** Switch to a different provider */
    fun switchProvider(type: String) {
        if (type in providers) {
            appConfig.providerType = type
        }
    }

    /** Get the active provider type name */
    fun activeType(): String = appConfig.providerType

    /** Get all available provider types */
    fun availableProviders(): List<ProviderInfo> = listOf(
        ProviderInfo("anthropic", "Anthropic (Claude)", "claude-sonnet-4-6",
            secureKeyStore.hasApiKey("anthropic"),
            models = listOf("claude-sonnet-4-6", "claude-opus-4-6", "claude-haiku-4-5")),
        ProviderInfo("openai", "OpenAI (GPT)", "gpt-5.2",
            secureKeyStore.hasApiKey("openai"),
            models = listOf("gpt-5.2", "gpt-5.2-chat-latest", "gpt-5-mini", "gpt-4.1", "gpt-4.1-mini")),
        ProviderInfo("gemini", "Google (Gemini)", "gemini-3-flash-preview",
            secureKeyStore.hasApiKey("gemini"),
            models = listOf("gemini-3.1-pro-preview", "gemini-3-flash-preview", "gemini-2.5-flash", "gemini-2.5-pro")),
        ProviderInfo("openrouter", "OpenRouter", "google/gemini-2.5-flash",
            secureKeyStore.hasApiKey("openrouter"),
            models = listOf("google/gemini-2.5-flash", "google/gemini-2.5-pro", "anthropic/claude-sonnet-4.6", "openai/gpt-5.2")),
        // ---- OpenAI 兼容厂商 ----
        ProviderInfo("deepseek", "DeepSeek 深度求索", "deepseek-chat",
            secureKeyStore.hasApiKey("deepseek"),
            models = listOf("deepseek-chat", "deepseek-reasoner")),
        ProviderInfo("kimi", "Kimi 月之暗面", "moonshot-v1-8k",
            secureKeyStore.hasApiKey("kimi"),
            models = listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k", "kimi-k2-0711-preview", "kimi-latest")),
        ProviderInfo("glm", "智谱 GLM", "glm-4-flash",
            secureKeyStore.hasApiKey("glm"),
            models = listOf("glm-4-flash", "glm-4-plus", "glm-4-air", "glm-4-long", "glm-4v-flash")),
        ProviderInfo("qwen", "通义千问 Qwen", "qwen-plus",
            secureKeyStore.hasApiKey("qwen"),
            models = listOf("qwen-max", "qwen-plus", "qwen-turbo", "qwen2.5-72b-instruct", "qwen-vl-plus")),
        ProviderInfo("doubao", "豆包 Doubao (火山方舟)", "doubao-pro-32k",
            secureKeyStore.hasApiKey("doubao"),
            models = listOf("doubao-pro-32k", "doubao-pro-128k", "doubao-lite-32k", "doubao-1-5-pro-32k-250115")),
        ProviderInfo("minimax", "MiniMax", "MiniMax-Text-01",
            secureKeyStore.hasApiKey("minimax"),
            models = listOf("MiniMax-Text-01", "abab6.5s-chat", "abab6.5g-chat")),
        ProviderInfo("stepfun", "阶跃星辰 StepFun", "step-2-16k",
            secureKeyStore.hasApiKey("stepfun"),
            models = listOf("step-2-16k", "step-1-8k", "step-1-32k")),
        ProviderInfo("ernie", "百度文心 (千帆)", "ernie-4.0-8k",
            secureKeyStore.hasApiKey("ernie"),
            models = listOf("ernie-4.0-8k", "ernie-4.0-turbo-8k", "ernie-3.5-8k", "ernie-speed-8k")),
        ProviderInfo("siliconflow", "硅基流动 SiliconFlow", "deepseek-ai/DeepSeek-V3",
            secureKeyStore.hasApiKey("siliconflow"),
            models = listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-72B-Instruct", "THUDM/glm-4-9b-chat"))
    )

    /** Check if a provider has an API key configured */
    fun hasKey(type: String): Boolean = secureKeyStore.hasApiKey(type)

    /** Store an API key for a provider */
    fun setApiKey(type: String, apiKey: String) {
        secureKeyStore.storeApiKey(type, apiKey)
    }

    /** Remove an API key for a provider */
    fun removeApiKey(type: String) {
        secureKeyStore.deleteApiKey(type)
    }

    private fun configureProvider(type: String, provider: Provider) {
        val apiKey = secureKeyStore.getApiKey(type) ?: return
        val configuredModel = appConfig.model
        val model = com.cellclaw.model.ModelCompatibility.resolvedModelId(type, configuredModel)
        val openAiBaseUrl = domesticBaseUrls[type] ?: OpenAIProvider.DEFAULT_BASE_URL
        com.cellclaw.model.BaseUrlPolicy.validate(type, openAiBaseUrl)?.let {
            throw ProviderException(it)
        }
        when (provider) {
            is AnthropicProvider -> provider.configure(apiKey, model)
            is OpenAIProvider -> provider.configure(apiKey, model, openAiBaseUrl)
            is GeminiProvider -> provider.configure(apiKey, model)
            is OpenRouterProvider -> provider.configure(apiKey, model)
        }
    }

    /**
     * 为子代理创建独立的 Provider 实例（不与主对话共享可变配置，避免并发时模型/密钥互相覆盖）。
     * modelIdOrConfigId 为空 → 当前默认模型（旧版单供应商配置也可用）；否则按模型配置 id / modelId / 备注名查找。
     */
    fun newProviderForModel(modelIdOrConfigId: String?): SubAgentProviderHandle {
        if (!modelIdOrConfigId.isNullOrBlank()) {
            val wanted = modelIdOrConfigId.trim()
            val model = modelRepository.models().firstOrNull {
                it.id == wanted || it.modelId == wanted || it.displayName == wanted
            } ?: throw ProviderException("找不到子代理模型：$wanted")
            val provider = when (model.apiFormat) {
                "anthropic" -> AnthropicProvider()
                "gemini" -> GeminiProvider()
                else -> OpenAIProvider()
            }
            configureModel(provider, model)
            return SubAgentProviderHandle(provider, "${model.providerType}:${model.modelId}")
        }
        val active = modelRepository.activeModel()
        if (active != null) {
            val provider = when (active.apiFormat) {
                "anthropic" -> AnthropicProvider()
                "gemini" -> GeminiProvider()
                else -> OpenAIProvider()
            }
            configureModel(provider, active)
            return SubAgentProviderHandle(provider, "${active.providerType}:${active.modelId}")
        }
        val type = appConfig.providerType
        val provider: Provider = when (type) {
            "anthropic" -> AnthropicProvider()
            "gemini" -> GeminiProvider()
            "openrouter" -> OpenRouterProvider()
            else -> OpenAIProvider()
        }
        configureProvider(type, provider)
        val model = com.cellclaw.model.ModelCompatibility.resolvedModelId(type, appConfig.model)
        return SubAgentProviderHandle(provider, "$type:$model")
    }
}

data class SubAgentProviderHandle(val provider: Provider, val modelLabel: String)

data class ProviderInfo(
    val type: String,
    val displayName: String,
    val defaultModel: String,
    val hasKey: Boolean,
    val models: List<String> = emptyList()
)
