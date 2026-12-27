package com.cellclaw.agent.subagent

import com.cellclaw.provider.CompletionRequest
import com.cellclaw.provider.Message
import com.cellclaw.provider.ProviderManager
import com.cellclaw.provider.SubAgentProviderHandle
import com.cellclaw.tools.ToolApiDefinition
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 子代理 LLM 适配：
 * - 每个模型键复用一个 Provider 句柄（避免每轮都重新读取 Keystore / 重建连接配置）
 * - 所有 Provider 共享同一个 OkHttpClient（[com.cellclaw.provider.SharedProviderHttpClient]），
 *   不会再出现“每轮 LLM 新建 OkHttpClient 且从不关闭”的线程/套接字泄漏
 * - 仍使用独立 Provider 实例，不与主对话的可变配置互相覆盖
 */
@Singleton
class ProviderSubAgentLlm @Inject constructor(
    private val providerManager: ProviderManager
) : SubAgentLlm {
    private val handles = java.util.concurrent.ConcurrentHashMap<String, SubAgentProviderHandle>()

    override suspend fun complete(
        model: String?,
        systemPrompt: String,
        messages: List<Message>,
        tools: List<ToolApiDefinition>
    ): SubAgentLlmResult {
        val handle = handleFor(model)
        val response = handle.provider.complete(
            CompletionRequest(
                systemPrompt = systemPrompt,
                messages = messages,
                tools = tools,
                maxTokens = 2048
            )
        )
        return SubAgentLlmResult(response, handle.modelLabel)
    }

    private fun handleFor(model: String?): SubAgentProviderHandle {
        val key = model?.trim()?.takeIf { it.isNotEmpty() }
            ?: ("active:" + (providerManager.activeModelConfig()?.id ?: "legacy"))
        handles[key]?.let { return it }
        return providerManager.newProviderForModel(model).also { handles[key] = it }
    }
}
