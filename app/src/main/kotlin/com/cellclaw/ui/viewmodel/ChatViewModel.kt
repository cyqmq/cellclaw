package com.cellclaw.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.agent.AgentEvent
import com.cellclaw.agent.AgentLoop
import com.cellclaw.agent.AgentState
import com.cellclaw.agent.HeartbeatResult
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.approval.ApprovalQueue
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.config.AppConfig
import com.cellclaw.config.SecureKeyStore
import com.cellclaw.memory.ConversationStore
import com.cellclaw.model.ModelRepository
import com.cellclaw.model.ProviderPresets
import com.cellclaw.provider.AnthropicProvider
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRegistry
import com.cellclaw.skills.SkillRisk
import com.cellclaw.ui.screens.ChatMessage
import com.cellclaw.voice.VoiceManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val agentLoop: AgentLoop,
    private val approvalQueue: ApprovalQueue,
    private val appConfig: AppConfig,
    private val secureKeyStore: SecureKeyStore,
    private val anthropicProvider: AnthropicProvider,
    private val voiceManager: VoiceManager,
    private val conversationStore: ConversationStore,
    private val modelRepository: ModelRepository,
    private val skillRegistry: SkillRegistry,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    data class ModelStatus(
        val modelId: String,
        val providerName: String,
        val providerType: String,
        val hasKey: Boolean,
        val baseUrlPresent: Boolean,
        val tested: Boolean,
        val legacy: Boolean
    ) {
        val isReady: Boolean get() = hasKey && baseUrlPresent
        val stateLabel: String
            get() = when {
                !hasKey -> "未配置密钥"
                !baseUrlPresent -> "缺少 API 地址"
                !tested && !legacy -> "未测试"
                else -> "已配置"
            }
    }

    data class PendingSkillRun(val skill: Skill, val prompt: String)

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _agentState = MutableStateFlow("idle")
    val agentState: StateFlow<String> = _agentState.asStateFlow()

    private val _thinkingText = MutableStateFlow<String?>(null)
    val thinkingText: StateFlow<String?> = _thinkingText.asStateFlow()

    private val _conversationId = MutableStateFlow(conversationStore.currentId())
    val conversationId: StateFlow<String> = _conversationId.asStateFlow()

    private val _modelStatus = MutableStateFlow<ModelStatus?>(null)
    val modelStatus: StateFlow<ModelStatus?> = _modelStatus.asStateFlow()

    private val _enabledSkills = MutableStateFlow<List<Skill>>(emptyList())
    val enabledSkills: StateFlow<List<Skill>> = _enabledSkills.asStateFlow()

    private val _permissionProfile = MutableStateFlow(PermissionProfile.FULL_AUTO)
    val permissionProfile: StateFlow<PermissionProfile> = _permissionProfile.asStateFlow()

    private val _pendingSkillConfirm = MutableStateFlow<PendingSkillRun?>(null)
    val pendingSkillConfirm: StateFlow<PendingSkillRun?> = _pendingSkillConfirm.asStateFlow()

    val pendingApprovals: StateFlow<List<ApprovalRequest>> = approvalQueue.requests

    val pendingPrompt: StateFlow<String?> =
        savedStateHandle.getStateFlow(KEY_PENDING_PROMPT, null)
    val pendingConversation: StateFlow<String?> =
        savedStateHandle.getStateFlow(KEY_PENDING_CONVERSATION, null)

    private var messageCounter = 0L

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val voiceEnabled: Boolean get() = appConfig.voiceEnabled

    init {
        configureProvider()
        observeAgentEvents()
        observeAgentState()
        observeVoiceInput()
        viewModelScope.launch {
            skillRegistry.skills.collect { list -> _enabledSkills.value = list.filter { it.enabled } }
        }
        refreshStatus()
        viewModelScope.launch { loadConversation(conversationStore.currentId()) }
        agentLoop.loadHistory()
        if (appConfig.voiceEnabled) {
            voiceManager.initialize()
        }
    }

    private fun configureProvider() {
        val apiKey = secureKeyStore.getApiKey("anthropic") ?: return
        anthropicProvider.configure(apiKey, appConfig.model)
    }

    /** 回到聊天页时刷新模型、技能和权限模式 */
    fun refreshStatus() {
        refreshModelStatus()
        _permissionProfile.value = runCatching {
            PermissionProfile.valueOf(appConfig.permissionProfile)
        }.getOrDefault(PermissionProfile.FULL_AUTO)
    }

    private fun refreshModelStatus() {
        val active = modelRepository.activeModel()
        _modelStatus.value = if (active != null) {
            val preset = ProviderPresets.byType(active.providerType)
            ModelStatus(
                modelId = active.modelId,
                providerName = preset?.displayName ?: active.providerType,
                providerType = active.providerType,
                hasKey = modelRepository.hasKey(active),
                baseUrlPresent = active.baseUrl.isNotBlank(),
                tested = active.tested,
                legacy = false
            )
        } else {
            val type = appConfig.providerType
            val preset = ProviderPresets.byType(type)
            val hasKey = secureKeyStore.hasApiKey(type)
            ModelStatus(
                modelId = appConfig.model,
                providerName = preset?.displayName ?: type,
                providerType = type,
                hasKey = hasKey,
                baseUrlPresent = true,
                tested = hasKey,
                legacy = true
            )
        }
    }

    private suspend fun loadConversation(id: String) {
        val rows = conversationStore.getAllMessages(id)
        messageCounter = maxOf(messageCounter, rows.maxOfOrNull { it.id } ?: 0L)
        _conversationId.value = id
        _messages.value = rows.map {
            ChatMessage(
                id = it.id,
                role = it.role,
                content = it.content,
                timestamp = it.timestamp
            )
        }
        _thinkingText.value = null
    }

    private fun observeAgentEvents() {
        viewModelScope.launch {
            agentLoop.events.collect { event ->
                when (event) {
                    is AgentEvent.UserMessage -> addMessage("user", event.text)
                    is AgentEvent.AssistantText -> addMessage("assistant", event.text)
                    is AgentEvent.ToolCallStart -> addMessage(
                        "tool",
                        "正在调用「${ToolCatalog.meta(event.name).title}」…",
                        toolName = event.name
                    )
                    is AgentEvent.ToolCallResult -> addMessage(
                        "tool",
                        if (event.result.success) "已完成" else "执行失败：${event.result.error ?: "未知错误"}",
                        toolName = event.name
                    )
                    is AgentEvent.ToolCallDenied -> addMessage(
                        "tool", "已拒绝执行",
                        toolName = event.name
                    )
                    is AgentEvent.ThinkingText -> _thinkingText.value = event.text
                    is AgentEvent.Error -> addMessage("error", event.message)
                    is AgentEvent.HeartbeatStart -> {} // Silent — don't show in chat
                    is AgentEvent.HeartbeatComplete -> {
                        val note = event.detection.statusNote
                        if (note != null && event.detection.heartbeatResult != HeartbeatResult.OK_NOTHING_TO_DO) {
                            addMessage("assistant", note)
                        }
                    }
                    is AgentEvent.ConversationChanged -> {
                        _pendingSkillConfirm.value = null
                        viewModelScope.launch { loadConversation(event.conversationId) }
                    }
                }
            }
        }
    }

    private fun observeAgentState() {
        viewModelScope.launch {
            agentLoop.state.collect { state ->
                _agentState.value = when (state) {
                    AgentState.IDLE -> "idle"
                    AgentState.THINKING -> "thinking"
                    AgentState.EXECUTING_TOOLS -> "executing_tools"
                    AgentState.WAITING_APPROVAL -> "waiting_approval"
                    AgentState.PAUSED -> "paused"
                    AgentState.ERROR -> "error"
                }
                if (state == AgentState.IDLE || state == AgentState.ERROR) {
                    _thinkingText.value = null
                }
            }
        }
    }

    /** 发送消息前检查是否命中高风险技能，命中则先弹确认 */
    fun requestSend(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val skill = skillRegistry.findByTrigger(trimmed)
        if (skill != null && skill.risk == SkillRisk.HIGH) {
            _pendingSkillConfirm.value = PendingSkillRun(skill, trimmed)
        } else {
            agentLoop.submitMessage(trimmed)
        }
    }

    fun sendMessage(text: String) = requestSend(text)

    fun confirmPendingSkill() {
        val pending = _pendingSkillConfirm.value ?: return
        _pendingSkillConfirm.value = null
        agentLoop.submitMessage(pending.prompt)
    }

    fun cancelPendingSkill() {
        _pendingSkillConfirm.value = null
    }

    fun newConversation() {
        _pendingSkillConfirm.value = null
        agentLoop.newConversation()
    }

    fun openConversation(id: String) {
        _pendingSkillConfirm.value = null
        agentLoop.switchConversation(id)
    }

    fun consumePendingPrompt() {
        savedStateHandle[KEY_PENDING_PROMPT] = null
    }

    fun consumePendingConversation() {
        savedStateHandle[KEY_PENDING_CONVERSATION] = null
    }

    fun stopAgent() {
        agentLoop.stop()
        _thinkingText.value = null
    }

    fun respondToApproval(requestId: String, result: ApprovalResult) {
        approvalQueue.respond(requestId, result)
    }

    private fun observeVoiceInput() {
        viewModelScope.launch {
            voiceManager.recognizedText.collect { text ->
                if (text.isNotBlank()) {
                    requestSend(text)
                }
            }
        }
    }

    fun startVoiceInput() {
        if (!appConfig.voiceEnabled) return
        voiceManager.startListening()
    }

    fun stopVoiceInput() {
        voiceManager.stopListening()
    }

    private fun addMessage(role: String, content: String, toolName: String? = null) {
        messageCounter++
        _messages.value = _messages.value + ChatMessage(
            id = messageCounter,
            role = role,
            content = content,
            toolName = toolName
        )
        // Auto-speak assistant responses if enabled
        if (role == "assistant" && appConfig.autoSpeakResponses) {
            voiceManager.speak(content)
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.destroy()
    }

    companion object {
        const val KEY_PENDING_PROMPT = "pending_skill_prompt"
        const val KEY_PENDING_CONVERSATION = "pending_conversation_id"
        const val NEW_CONVERSATION = "__new_conversation__"
    }
}
