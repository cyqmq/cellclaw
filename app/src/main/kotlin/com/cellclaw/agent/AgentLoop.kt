package com.cellclaw.agent

import android.util.Log
import com.cellclaw.approval.ApprovalQueue
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.config.AppConfig
import com.cellclaw.config.Identity
import com.cellclaw.memory.ConversationStore
import com.cellclaw.provider.*
import com.cellclaw.provider.ProviderManager
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRegistry
import com.cellclaw.tools.ToolRegistry
import com.cellclaw.tools.ToolResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class AgentLoop @Inject constructor(
    private val providerManager: ProviderManager,
    private val toolRegistry: ToolRegistry,
    private val approvalQueue: ApprovalQueue,
    private val conversationStore: ConversationStore,
    private val identity: Identity,
    private val autonomyPolicy: AutonomyPolicy,
    private val appConfig: AppConfig,
    private val skillRegistry: SkillRegistry,
    private val heartbeatManagerProvider: Provider<HeartbeatManager>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(AgentState.IDLE)
    val state: StateFlow<AgentState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<AgentEvent>(replay = 1, extraBufferCapacity = 64)
    val events: SharedFlow<AgentEvent> = _events.asSharedFlow()

    private val conversationHistory = mutableListOf<Message>()
    private var currentJob: Job? = null
    private var isHeartbeatRun = false
    private var currentSkill: Skill? = null

    fun submitMessage(text: String) {
        submitContent(text, listOf(ContentBlock.Text(text)))
    }

    /** 提交带图片等多媒体内容的消息；displayText 用于会话记录与界面展示 */
    fun submitContent(displayText: String, content: List<ContentBlock>) {
        currentJob?.cancel()
        val activeSkill = skillRegistry.findByTrigger(displayText)
        currentSkill = activeSkill
        currentJob = scope.launch {
            try {
                isHeartbeatRun = false
                _state.value = AgentState.THINKING
                conversationHistory.add(Message(Role.USER, content))
                conversationStore.addMessage("user", displayText)
                _events.emit(AgentEvent.UserMessage(displayText))
                runAgentLoop(activeSkill)
            } catch (e: CancellationException) {
                _state.value = AgentState.IDLE
            } catch (e: Exception) {
                Log.e(TAG, "Agent loop error: ${e::class.simpleName}: ${e.message}")
                Log.e(TAG, "Stack trace: ${e.stackTraceToString()}")
                _state.value = AgentState.ERROR
                _events.emit(AgentEvent.Error(e.message ?: "Unknown error"))
            }
        }
    }

    /** 开启一个全新的空会话（保留历史会话在列表中） */
    fun newConversation() {
        currentJob?.cancel()
        currentSkill = null
        _state.value = AgentState.IDLE
        currentJob = scope.launch {
            val id = conversationStore.createConversation()
            conversationHistory.clear()
            _events.emit(AgentEvent.ConversationChanged(id))
        }
    }

    /** 切换到指定历史会话，并重新载入上下文 */
    fun switchConversation(id: String) {
        currentJob?.cancel()
        currentSkill = null
        _state.value = AgentState.IDLE
        currentJob = scope.launch {
            conversationStore.switchTo(id)
            loadStoredHistory()
            _events.emit(AgentEvent.ConversationChanged(id))
        }
    }

    /** 清空当前会话的全部消息（保留会话 id 与历史列表） */
    fun clearCurrentConversation() {
        currentJob?.cancel()
        currentSkill = null
        _state.value = AgentState.IDLE
        currentJob = scope.launch {
            conversationStore.clearCurrentConversation()
            loadStoredHistory()
            _events.emit(AgentEvent.ConversationChanged(conversationStore.currentId()))
        }
    }

    /**
     * Submit a heartbeat prompt. Unlike submitMessage(), this does NOT cancel the
     * current job. If the agent is busy, it reports SKIPPED_BUSY to the heartbeat manager.
     */
    fun submitHeartbeat(prompt: String) {
        if (_state.value != AgentState.IDLE) {
            heartbeatManagerProvider.get().onHeartbeatResult(HeartbeatResult.SKIPPED_BUSY)
            return
        }

        currentSkill = null
        currentJob = scope.launch {
            try {
                isHeartbeatRun = true
                _state.value = AgentState.THINKING
                // Add to in-memory history but do NOT persist to ConversationStore
                conversationHistory.add(Message.user(prompt))
                _events.emit(AgentEvent.HeartbeatStart)
                runAgentLoop(null)
            } catch (e: CancellationException) {
                _state.value = AgentState.IDLE
                heartbeatManagerProvider.get().onHeartbeatResult(HeartbeatResult.SKIPPED_BUSY)
            } catch (e: Exception) {
                Log.e(TAG, "Heartbeat error: ${e::class.simpleName}: ${e.message}")
                _state.value = AgentState.ERROR
                heartbeatManagerProvider.get().onHeartbeatResult(HeartbeatResult.ERROR)
            } finally {
                isHeartbeatRun = false
            }
        }
    }

    fun stop() {
        currentJob?.cancel()
        currentSkill = null
        _state.value = AgentState.IDLE
    }

    fun pause() {
        _state.value = AgentState.PAUSED
    }

    fun resume() {
        if (_state.value == AgentState.PAUSED) {
            _state.value = AgentState.THINKING
            currentJob = scope.launch { runAgentLoop(currentSkill) }
        }
    }

    private suspend fun runAgentLoop(activeSkill: Skill?) {
        var iterations = 0
        val maxIterations = appConfig.maxIterations
        var hadToolCallsThisRun = false

        while ((maxIterations == 0 || iterations < maxIterations) && _state.value == AgentState.THINKING) {
            iterations++

            val systemPrompt = buildString {
                append(identity.buildSystemPrompt(toolRegistry))
                append(skillRegistry.buildSkillsPrompt())
                if (activeSkill != null) append(skillRegistry.buildActiveSkillPrompt(activeSkill))
            }

            val request = CompletionRequest(
                systemPrompt = systemPrompt,
                messages = conversationHistory.toList(),
                tools = toolRegistry.toApiSchema(),
                maxTokens = 4096
            )

            val response = providerManager.activeProvider().complete(request)
            // 真实请求成功即证明当前模型可用：自动把状态从「待验证」闭环为「已连接」
            providerManager.markActiveVerified()

            // Process response content
            val textParts = mutableListOf<String>()
            val toolCalls = mutableListOf<ContentBlock.ToolUse>()

            for (block in response.content) {
                when (block) {
                    is ContentBlock.Text -> {
                        if (block.thought) {
                            if (!isHeartbeatRun) _events.emit(AgentEvent.ThinkingText(block.text))
                        } else {
                            textParts.add(block.text)
                            if (!isHeartbeatRun) _events.emit(AgentEvent.AssistantText(block.text))
                        }
                    }
                    is ContentBlock.ToolUse -> toolCalls.add(block)
                    else -> {}
                }
            }

            // Add assistant message to history
            conversationHistory.add(Message(Role.ASSISTANT, response.content))

            // Only persist to ConversationStore for non-heartbeat runs,
            // or for heartbeat runs where the agent took action
            if (textParts.isNotEmpty() && (!isHeartbeatRun || hadToolCallsThisRun)) {
                conversationStore.addMessage("assistant", textParts.joinToString(""))
            }

            // If no tool calls, we're done
            Log.d(TAG, "Response: stopReason=${response.stopReason}, " +
                "toolCalls=${toolCalls.size}, blocks=${response.content.size}, " +
                "types=${response.content.map { it::class.simpleName }}")
            if (response.stopReason != StopReason.TOOL_USE || toolCalls.isEmpty()) {
                // Handle heartbeat detection before transitioning to IDLE
                if (isHeartbeatRun) {
                    val detection = HeartbeatDetector.analyze(textParts, hadToolCallsThisRun)
                    _events.emit(AgentEvent.HeartbeatComplete(detection))

                    if (detection.isTaskComplete) {
                        heartbeatManagerProvider.get().clearActiveTaskContext()
                    }

                    // Prune HEARTBEAT_OK exchanges from history to avoid context pollution
                    if (detection.heartbeatResult == HeartbeatResult.OK_NOTHING_TO_DO) {
                        pruneLastHeartbeatExchange()
                    }

                    heartbeatManagerProvider.get().onHeartbeatResult(detection.heartbeatResult)
                }
                _state.value = AgentState.IDLE
                return
            }

            // Execute tool calls
            hadToolCallsThisRun = true
            _state.value = AgentState.EXECUTING_TOOLS
            val toolResults = mutableListOf<ContentBlock>()

            for (call in toolCalls) {
                if (!isHeartbeatRun) _events.emit(AgentEvent.ToolCallStart(call.name, call.input))

                val tool = toolRegistry.get(call.name)
                if (tool == null) {
                    toolResults.add(ContentBlock.ToolResult(
                        call.id, "Error: Unknown tool '${call.name}'", isError = true
                    ))
                    continue
                }

                // Check approval
                val approved = checkApproval(call.name, call.input, activeSkill)
                if (!approved) {
                    toolResults.add(ContentBlock.ToolResult(
                        call.id, "Tool execution denied by user", isError = true
                    ))
                    if (!isHeartbeatRun) _events.emit(AgentEvent.ToolCallDenied(call.name))
                    continue
                }

                // Execute
                val result = try {
                    tool.execute(call.input)
                } catch (e: Exception) {
                    ToolResult.error("Execution failed: ${e.message}")
                }

                val resultStr = if (result.success) {
                    result.data?.toString() ?: "Success"
                } else {
                    result.error ?: "Unknown error"
                }

                toolResults.add(ContentBlock.ToolResult(
                    call.id, resultStr, isError = !result.success
                ))
                if (!isHeartbeatRun) _events.emit(AgentEvent.ToolCallResult(call.name, result))
            }

            // Add tool results to history
            conversationHistory.add(Message(Role.USER, toolResults))
            _state.value = AgentState.THINKING
        }

        if (maxIterations > 0 && iterations >= maxIterations) {
            _events.emit(AgentEvent.Error("已达到最大迭代次数（$maxIterations），已停止本次任务"))
            if (isHeartbeatRun) {
                heartbeatManagerProvider.get().onHeartbeatResult(HeartbeatResult.ERROR)
            }
            _state.value = AgentState.IDLE
        }
    }

    /**
     * Remove the last heartbeat prompt + response pair from conversation history.
     * This mirrors OpenClaw's transcript pruning for HEARTBEAT_OK responses.
     */
    private fun pruneLastHeartbeatExchange() {
        // Walk backwards and remove the heartbeat user message + assistant response.
        // There may be multiple messages if the agent did tool calls before responding.
        // For a simple HEARTBEAT_OK (no tools), it's just 2 messages: user + assistant.
        if (conversationHistory.size >= 2) {
            val last = conversationHistory.last()
            val secondLast = conversationHistory[conversationHistory.size - 2]
            if (last.role == Role.ASSISTANT && secondLast.role == Role.USER) {
                conversationHistory.removeAt(conversationHistory.size - 1)
                conversationHistory.removeAt(conversationHistory.size - 1)
            }
        }
    }

    private suspend fun checkApproval(toolName: String, params: JsonObject, activeSkill: Skill?): Boolean {
        val configured = autonomyPolicy.getPolicy(toolName)
        val meta = ToolCatalog.meta(toolName)
        val decision = SkillToolGuard.decide(configured, toolName, activeSkill)

        return when (decision) {
            SkillToolGuard.Decision.ALLOW -> true
            SkillToolGuard.Decision.DENY -> false
            SkillToolGuard.Decision.ASK -> {
                val forcedBySkill = SkillToolGuard.forcedAskBySkill(configured, toolName, activeSkill)
                _state.value = AgentState.WAITING_APPROVAL
                val description = if (forcedBySkill) {
                    "技能「${activeSkill!!.name}」需要执行高危操作「${meta.title}」。即使全局为「全自动」，也会先征求你的同意。"
                } else {
                    "允许执行「${meta.title}」？${meta.description}"
                }
                val request = ApprovalRequest(
                    toolName = toolName,
                    parameters = params,
                    description = description
                )
                val result = approvalQueue.request(request)
                _state.value = AgentState.EXECUTING_TOOLS
                result == ApprovalResult.APPROVED || result == ApprovalResult.ALWAYS_ALLOW
            }
        }
    }

    private suspend fun loadStoredHistory() {
        conversationHistory.clear()
        val stored = conversationStore.getRecentMessages(200)
        for (msg in stored) {
            val role = if (msg.role == "user") Role.USER else Role.ASSISTANT
            conversationHistory.add(Message(role, listOf(ContentBlock.Text(msg.content))))
        }
    }

    fun loadHistory() {
        scope.launch { loadStoredHistory() }
    }

    companion object {
        private const val TAG = "AgentLoop"
    }
}

enum class AgentState {
    IDLE, THINKING, EXECUTING_TOOLS, WAITING_APPROVAL, PAUSED, ERROR
}

sealed class AgentEvent {
    data class UserMessage(val text: String) : AgentEvent()
    data class AssistantText(val text: String) : AgentEvent()
    data class ThinkingText(val text: String) : AgentEvent()
    data class ToolCallStart(val name: String, val params: JsonObject) : AgentEvent()
    data class ToolCallResult(val name: String, val result: ToolResult) : AgentEvent()
    data class ToolCallDenied(val name: String) : AgentEvent()
    data class Error(val message: String) : AgentEvent()
    data object HeartbeatStart : AgentEvent()
    data class HeartbeatComplete(val detection: HeartbeatDetector.DetectionResult) : AgentEvent()
    data class ConversationChanged(val conversationId: String) : AgentEvent()
}
