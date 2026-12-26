package com.cellclaw.agent.subagent

import com.cellclaw.provider.CompletionRequest
import com.cellclaw.provider.Message
import com.cellclaw.provider.ProviderManager
import com.cellclaw.tools.ToolApiDefinition
import javax.inject.Inject
import javax.inject.Singleton

/** 子代理 LLM 适配：每次调用使用独立 Provider 实例（主对话继续使用自己的实例）。 */
@Singleton
class ProviderSubAgentLlm @Inject constructor(
    private val providerManager: ProviderManager
) : SubAgentLlm {
    override suspend fun complete(
        model: String?,
        systemPrompt: String,
        messages: List<Message>,
        tools: List<ToolApiDefinition>
    ): SubAgentLlmResult {
        val handle = providerManager.newProviderForModel(model)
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
}
