package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.agent.ToolApprovalPolicy
import com.cellclaw.capability.CapabilityGate
import com.cellclaw.capability.CapabilitySnapshot
import com.cellclaw.capability.CapabilityTier
import com.cellclaw.config.AppConfig
import com.cellclaw.config.SecureKeyStore
import com.cellclaw.crash.CrashGuard
import com.cellclaw.crash.CrashReport
import com.cellclaw.mcp.McpClientManager
import com.cellclaw.mcp.McpServerConfig
import com.cellclaw.mcp.McpServerStatus
import com.cellclaw.notifications.SerpApiSearcher
import com.cellclaw.provider.ProviderInfo
import com.cellclaw.provider.ProviderManager
import com.cellclaw.service.NotificationMcpServer
import com.cellclaw.ui.theme.ThemeModeHolder
import com.cellclaw.update.UpdateManager
import com.cellclaw.voice.VoiceManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appConfig: AppConfig,
    private val providerManager: ProviderManager,
    private val autonomyPolicy: AutonomyPolicy,
    private val voiceManager: VoiceManager,
    private val notificationMcpServer: NotificationMcpServer,
    private val secureKeyStore: SecureKeyStore,
    private val capabilityGate: CapabilityGate,
    private val mcpClientManager: McpClientManager,
    private val updateManager: UpdateManager
) : ViewModel() {

    private val _permissionProfile = MutableStateFlow(
        try { PermissionProfile.valueOf(appConfig.permissionProfile) }
        catch (_: Exception) { PermissionProfile.BALANCED }
    )
    val permissionProfile: StateFlow<PermissionProfile> = _permissionProfile.asStateFlow()

    private val _activeProvider = MutableStateFlow(providerManager.activeType())
    val activeProvider: StateFlow<String> = _activeProvider.asStateFlow()

    private val _providers = MutableStateFlow(providerManager.availableProviders())
    val providers: StateFlow<List<ProviderInfo>> = _providers.asStateFlow()

    private val _model = MutableStateFlow(appConfig.model)
    val model: StateFlow<String> = _model.asStateFlow()

    private val _userName = MutableStateFlow(appConfig.userName)
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _themeMode = MutableStateFlow(appConfig.themeMode)
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _personality = MutableStateFlow(appConfig.personalityPrompt)
    val personality: StateFlow<String> = _personality.asStateFlow()

    private val _autoStartOnBoot = MutableStateFlow(appConfig.autoStartOnBoot)
    val autoStartOnBoot: StateFlow<Boolean> = _autoStartOnBoot.asStateFlow()

    private val _policies = MutableStateFlow<Map<String, ToolApprovalPolicy>>(emptyMap())
    val policies: StateFlow<Map<String, ToolApprovalPolicy>> = _policies.asStateFlow()

    private val _customizedCount = MutableStateFlow(0)
    val customizedCount: StateFlow<Int> = _customizedCount.asStateFlow()

    data class PolicySnapshot(val count: Int, val profile: PermissionProfile)

    private val _snapshot = MutableStateFlow<PolicySnapshot?>(null)
    val snapshot: StateFlow<PolicySnapshot?> = _snapshot.asStateFlow()

    private val _voiceEnabled = MutableStateFlow(appConfig.voiceEnabled)
    val voiceEnabled: StateFlow<Boolean> = _voiceEnabled.asStateFlow()

    private val _autoSpeakResponses = MutableStateFlow(appConfig.autoSpeakResponses)
    val autoSpeakResponses: StateFlow<Boolean> = _autoSpeakResponses.asStateFlow()

    private val _ttsSpeechRate = MutableStateFlow(appConfig.ttsSpeechRate)
    val ttsSpeechRate: StateFlow<Float> = _ttsSpeechRate.asStateFlow()

    private val _ttsPitch = MutableStateFlow(appConfig.ttsPitch)
    val ttsPitch: StateFlow<Float> = _ttsPitch.asStateFlow()

    val ttsReady: StateFlow<Boolean> = voiceManager.isTtsReady
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking

    private val _overlayEnabled = MutableStateFlow(appConfig.overlayEnabled)
    val overlayEnabled: StateFlow<Boolean> = _overlayEnabled.asStateFlow()

    private val _overlayOpacity = MutableStateFlow(appConfig.overlayOpacity)
    val overlayOpacity: StateFlow<Float> = _overlayOpacity.asStateFlow()

    private val _overlayPanelWidthDp = MutableStateFlow(appConfig.overlayPanelWidthDp)
    val overlayPanelWidthDp: StateFlow<Int> = _overlayPanelWidthDp.asStateFlow()

    private val _overlayStartExpanded = MutableStateFlow(appConfig.overlayStartExpanded)
    val overlayStartExpanded: StateFlow<Boolean> = _overlayStartExpanded.asStateFlow()

    private val _overlayEdgeSnap = MutableStateFlow(appConfig.overlayEdgeSnap)
    val overlayEdgeSnap: StateFlow<Boolean> = _overlayEdgeSnap.asStateFlow()

    private val _notificationReplyEnabled = MutableStateFlow(appConfig.notificationReplyEnabled)
    val notificationReplyEnabled: StateFlow<Boolean> = _notificationReplyEnabled.asStateFlow()

    private val _maxIterations = MutableStateFlow(appConfig.maxIterations)
    val maxIterations: StateFlow<Int> = _maxIterations.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(appConfig.wakeWordEnabled)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _autoCheckUpdates = MutableStateFlow(appConfig.autoCheckUpdates)
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    private val _showDeveloperOptions = MutableStateFlow(appConfig.showDeveloperOptions)
    val showDeveloperOptions: StateFlow<Boolean> = _showDeveloperOptions.asStateFlow()

    private val _mcpServerEnabled = MutableStateFlow(appConfig.mcpServerEnabled)
    val mcpServerEnabled: StateFlow<Boolean> = _mcpServerEnabled.asStateFlow()

    private val _mcpAccessToken = MutableStateFlow(appConfig.mcpAccessToken)
    val mcpAccessToken: StateFlow<String> = _mcpAccessToken.asStateFlow()

    private val _notificationEvidenceEnabled = MutableStateFlow(appConfig.notificationEvidenceEnabled)
    val notificationEvidenceEnabled: StateFlow<Boolean> = _notificationEvidenceEnabled.asStateFlow()

    private val _serpApiConfigured = MutableStateFlow(false)
    val serpApiConfigured: StateFlow<Boolean> = _serpApiConfigured.asStateFlow()

    private val _notificationBlocklist = MutableStateFlow(appConfig.notificationBlocklist)
    val notificationBlocklist: StateFlow<String> = _notificationBlocklist.asStateFlow()

    private val _notificationAllowlist = MutableStateFlow(appConfig.notificationAllowlist)
    val notificationAllowlist: StateFlow<String> = _notificationAllowlist.asStateFlow()

    private val _capabilityTierLock = MutableStateFlow(CapabilityTier.fromName(appConfig.capabilityTierLock))
    val capabilityTierLock: StateFlow<CapabilityTier> = _capabilityTierLock.asStateFlow()

    private val _capabilitySnapshot = MutableStateFlow(capabilityGate.snapshot())
    val capabilitySnapshot: StateFlow<CapabilitySnapshot> = _capabilitySnapshot.asStateFlow()

    val mcpClientStatuses: StateFlow<Map<String, McpServerStatus>> = mcpClientManager.statuses

    private val _mcpClientConfigs = MutableStateFlow(mcpClientManager.loadConfigs())
    val mcpClientConfigs: StateFlow<List<McpServerConfig>> = _mcpClientConfigs.asStateFlow()

    private val _updateMirrorSummary = MutableStateFlow(updateManager.mirrorSummary())
    val updateMirrorSummary: StateFlow<String> = _updateMirrorSummary.asStateFlow()

    private val _updateMirrorStatus = MutableStateFlow("")
    val updateMirrorStatus: StateFlow<String> = _updateMirrorStatus.asStateFlow()

    private val _updateSourceFixed = MutableStateFlow(updateManager.fixedSourceOrigin() != null)
    val updateSourceFixed: StateFlow<Boolean> = _updateSourceFixed.asStateFlow()

    private val _updateSourceOrigin = MutableStateFlow(updateManager.fixedSourceOrigin().orEmpty())
    val updateSourceOrigin: StateFlow<String> = _updateSourceOrigin.asStateFlow()

    private val _updateSourceOptions = MutableStateFlow(updateManager.availableSourceOrigins())
    val updateSourceOptions: StateFlow<List<String>> = _updateSourceOptions.asStateFlow()

    private val _availableModels = MutableStateFlow(modelsForProvider(_activeProvider.value))
    val availableModels: StateFlow<List<String>> = _availableModels.asStateFlow()

    private fun modelsForProvider(type: String): List<String> =
        providerManager.availableProviders().find { it.type == type }?.models ?: emptyList()

    fun switchProvider(type: String) {
        providerManager.switchProvider(type)
        _activeProvider.value = type
        // Update model to the default for this provider
        val defaultModel = providerManager.availableProviders()
            .find { it.type == type }?.defaultModel ?: ""
        if (defaultModel.isNotEmpty()) {
            appConfig.model = defaultModel
            _model.value = defaultModel
        }
        _providers.value = providerManager.availableProviders()
        _availableModels.value = modelsForProvider(type)
    }

    fun saveApiKey(providerType: String, apiKey: String) {
        providerManager.setApiKey(providerType, apiKey)
        _providers.value = providerManager.availableProviders()
    }

    fun removeApiKey(providerType: String) {
        providerManager.removeApiKey(providerType)
        _providers.value = providerManager.availableProviders()
    }

    fun setModel(model: String) {
        appConfig.model = model
        _model.value = model
    }

    fun setUserName(name: String) {
        appConfig.userName = name
        _userName.value = name
    }

    fun setThemeMode(mode: String) {
        appConfig.themeMode = mode
        _themeMode.value = mode
        ThemeModeHolder.update(mode)
    }

    fun setPersonality(text: String) {
        appConfig.personalityPrompt = text
        _personality.value = text
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        appConfig.autoStartOnBoot = enabled
        _autoStartOnBoot.value = enabled
    }

    fun setVoiceEnabled(enabled: Boolean) {
        appConfig.voiceEnabled = enabled
        _voiceEnabled.value = enabled
    }

    fun setAutoSpeakResponses(enabled: Boolean) {
        appConfig.autoSpeakResponses = enabled
        _autoSpeakResponses.value = enabled
    }

    /** 初始化 TTS 引擎（进入语音设置页时调用） */
    fun prepareTts() {
        voiceManager.initialize()
    }

    fun setTtsSpeechRate(rate: Float) {
        voiceManager.setSpeechRate(rate)
        _ttsSpeechRate.value = appConfig.ttsSpeechRate
    }

    fun setTtsPitch(pitch: Float) {
        voiceManager.setPitch(pitch)
        _ttsPitch.value = appConfig.ttsPitch
    }

    fun previewSpeech() {
        voiceManager.previewSpeech("你好，我是 CellClaw，这是当前的朗读效果。")
    }

    fun stopSpeech() {
        voiceManager.stopSpeaking()
    }

    fun setOverlayEnabled(enabled: Boolean) {
        appConfig.overlayEnabled = enabled
        _overlayEnabled.value = enabled
    }

    fun setOverlayOpacity(value: Float) {
        appConfig.overlayOpacity = value
        _overlayOpacity.value = appConfig.overlayOpacity
    }

    fun setOverlayPanelWidthDp(value: Int) {
        appConfig.overlayPanelWidthDp = value
        _overlayPanelWidthDp.value = appConfig.overlayPanelWidthDp
    }

    fun setOverlayStartExpanded(enabled: Boolean) {
        appConfig.overlayStartExpanded = enabled
        _overlayStartExpanded.value = enabled
    }

    fun setOverlayEdgeSnap(enabled: Boolean) {
        appConfig.overlayEdgeSnap = enabled
        _overlayEdgeSnap.value = enabled
    }

    fun resetOverlayPositions() {
        appConfig.overlayX = -1
        appConfig.overlayY = -1
        appConfig.overlayPanelX = -1
        appConfig.overlayPanelY = -1
    }

    fun refreshOverlayConfig() {
        _overlayEnabled.value = appConfig.overlayEnabled
        _overlayOpacity.value = appConfig.overlayOpacity
        _overlayPanelWidthDp.value = appConfig.overlayPanelWidthDp
        _overlayStartExpanded.value = appConfig.overlayStartExpanded
        _overlayEdgeSnap.value = appConfig.overlayEdgeSnap
    }

    fun setNotificationReplyEnabled(enabled: Boolean) {
        appConfig.notificationReplyEnabled = enabled
        _notificationReplyEnabled.value = enabled
    }

    fun setMaxIterations(value: Int) {
        appConfig.maxIterations = value
        _maxIterations.value = value
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        appConfig.wakeWordEnabled = enabled
        _wakeWordEnabled.value = enabled
    }

    fun setShowDeveloperOptions(enabled: Boolean) {
        appConfig.showDeveloperOptions = enabled
        _showDeveloperOptions.value = enabled
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        appConfig.autoCheckUpdates = enabled
        _autoCheckUpdates.value = enabled
    }

    fun setMcpServerEnabled(enabled: Boolean) {
        appConfig.mcpServerEnabled = enabled
        _mcpServerEnabled.value = enabled
        if (enabled) {
            val token = appConfig.ensureMcpAccessToken()
            _mcpAccessToken.value = token
            notificationMcpServer.start()
        } else {
            notificationMcpServer.stop()
        }
    }

    fun ensureMcpToken(): String {
        val token = appConfig.ensureMcpAccessToken()
        _mcpAccessToken.value = token
        return token
    }

    fun mcpEndpoint(): String = notificationMcpServer.endpoint()

    fun isMcpServerRunning(): Boolean = notificationMcpServer.isRunning()

    fun setNotificationEvidenceEnabled(enabled: Boolean) {
        appConfig.notificationEvidenceEnabled = enabled
        _notificationEvidenceEnabled.value = enabled
    }

    fun refreshSerpApiStatus() {
        _serpApiConfigured.value = secureKeyStore.hasApiKey(SerpApiSearcher.KEY_NAME)
    }

    fun saveSerpApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            secureKeyStore.deleteApiKey(SerpApiSearcher.KEY_NAME)
        } else {
            secureKeyStore.storeApiKey(SerpApiSearcher.KEY_NAME, trimmed)
        }
        refreshSerpApiStatus()
    }

    fun clearSerpApiKey() {
        secureKeyStore.deleteApiKey(SerpApiSearcher.KEY_NAME)
        refreshSerpApiStatus()
    }

    fun setNotificationLists(blocklist: String, allowlist: String) {
        appConfig.notificationBlocklist = blocklist
        appConfig.notificationAllowlist = allowlist
        _notificationBlocklist.value = blocklist
        _notificationAllowlist.value = allowlist
    }

    // ── 更新下载源（多镜像两轮测速）──────────────────────────────────

    private fun syncUpdateSourceState() {
        _updateMirrorSummary.value = updateManager.mirrorSummary()
        _updateSourceFixed.value = updateManager.fixedSourceOrigin() != null
        _updateSourceOrigin.value = updateManager.fixedSourceOrigin().orEmpty()
        _updateSourceOptions.value = updateManager.availableSourceOrigins()
    }

    fun refreshUpdateMirrorDialog() {
        syncUpdateSourceState()
        _updateMirrorStatus.value = updateManager.mirrorSummary()
    }

    /** 下载源切回自动：测速排序、逐源尝试、失败自动换源，末位直连 GitHub。 */
    fun selectAutoUpdateSource() {
        updateManager.setAutoSource()
        syncUpdateSourceState()
        _updateMirrorStatus.value = _updateMirrorSummary.value
    }

    /** 指定单一来源（镜像 origin 或 "direct"）；地址无效时在状态区提示并保持原设置。 */
    fun selectFixedUpdateSource(origin: String) {
        if (updateManager.setFixedSource(origin)) {
            syncUpdateSourceState()
            _updateMirrorStatus.value = _updateMirrorSummary.value
        } else {
            _updateMirrorStatus.value = "地址无效：请填写 http(s):// 开头的镜像地址（不要填 GitHub 自身）"
        }
    }

    fun fetchUpdateMirrors() {
        viewModelScope.launch {
            _updateMirrorStatus.value = "正在获取推荐下载源并测速，请稍候…"
            _updateMirrorStatus.value = runCatching { updateManager.refreshMirrors() }
                .getOrElse { "测速失败：${it.message ?: it.javaClass.simpleName}" }
            syncUpdateSourceState()
        }
    }

    // ── 能力档位（显式锁定最高档，绝不静默提权）────────────────────────

    fun refreshCapabilitySnapshot() {
        _capabilitySnapshot.value = capabilityGate.snapshot()
    }

    fun setCapabilityTierLock(tier: CapabilityTier) {
        appConfig.capabilityTierLock = tier.name
        _capabilityTierLock.value = tier
        refreshCapabilitySnapshot()
    }

    // ── 崩溃报告（下次启动读取 pending / 清除标记）─────────────────────

    fun pendingCrashReport(): CrashReport? = CrashGuard.pendingReport()

    fun clearCrashReport() {
        CrashGuard.clearReport()
    }

    // ── MCP 客户端（http / sse / stdio）───────────────────────────────

    fun refreshMcpClientConfigs() {
        _mcpClientConfigs.value = mcpClientManager.loadConfigs()
    }

    fun refreshMcpClients() {
        viewModelScope.launch {
            runCatching { mcpClientManager.refresh() }
            _mcpClientConfigs.value = mcpClientManager.loadConfigs()
        }
    }

    fun saveMcpClientServer(
        name: String,
        transport: String,
        url: String,
        command: String,
        token: String,
        tokenMode: String = "bearer",
        tokenParam: String = "",
        headersText: String = ""
    ) {
        runCatching {
            mcpClientManager.upsertServer(
                McpServerConfig(
                    name = name,
                    transport = transport,
                    url = url,
                    command = command,
                    headers = parseHeaderLines(headersText),
                    tokenMode = tokenMode,
                    tokenParam = tokenParam
                ),
                token = token
            )
        }
        _mcpClientConfigs.value = mcpClientManager.loadConfigs()
        refreshMcpClients()
    }

    /** 每行 "Name: Value" → 请求头映射；忽略空行与不含冒号的行。 */
    private fun parseHeaderLines(text: String): Map<String, String> =
        text.lineSequence().mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@mapNotNull null
            val key = line.substring(0, idx).trim()
            if (key.isEmpty() || key.any { it == '\n' || it == '\r' }) null
            else key to line.substring(idx + 1).trim()
        }.toMap()

    fun removeMcpClientServer(name: String) {
        runCatching { mcpClientManager.removeServer(name) }
        _mcpClientConfigs.value = mcpClientManager.loadConfigs()
        refreshMcpClients()
    }

    init {
        refreshSerpApiStatus()
        val profile = _permissionProfile.value
        autonomyPolicy.applyProfile(profile)
        val saved = autonomyPolicy.decode(appConfig.savedPolicies)
        if (saved.isNotEmpty()) autonomyPolicy.restore(saved)
        refreshPolicies()
        refreshSnapshot()
    }

    private fun persistPolicies() {
        appConfig.savedPolicies = autonomyPolicy.encode(autonomyPolicy.allPolicies())
    }

    private fun refreshPolicies() {
        _policies.value = autonomyPolicy.allPolicies()
        _customizedCount.value = autonomyPolicy.customizedCount(_permissionProfile.value)
    }

    private fun refreshSnapshot() {
        val snap = autonomyPolicy.decode(appConfig.policySnapshot)
        val profile = runCatching {
            PermissionProfile.valueOf(appConfig.policySnapshotProfile)
        }.getOrNull()
        _snapshot.value = if (snap.isEmpty() || profile == null) {
            null
        } else {
            val baseline = AutonomyPolicy.baseline(profile)
            val changed = snap.count { (tool, policy) -> baseline[tool] != policy }
            if (changed == 0) null else PolicySnapshot(changed, profile)
        }
    }

    fun setPermissionProfile(profile: PermissionProfile, backupCurrent: Boolean = false) {
        if (profile == _permissionProfile.value) return
        val customized = autonomyPolicy.customizedCount(_permissionProfile.value)
        if (backupCurrent && customized > 0) {
            appConfig.policySnapshot = autonomyPolicy.encode(autonomyPolicy.allPolicies())
            appConfig.policySnapshotProfile = _permissionProfile.value.name
        }
        appConfig.permissionProfile = profile.name
        autonomyPolicy.applyProfile(profile)
        _permissionProfile.value = profile
        persistPolicies()
        refreshPolicies()
        refreshSnapshot()
    }

    fun resetPolicies() {
        autonomyPolicy.applyProfile(_permissionProfile.value)
        persistPolicies()
        refreshPolicies()
    }

    fun setPolicy(toolName: String, policy: ToolApprovalPolicy) {
        autonomyPolicy.setPolicy(toolName, policy)
        persistPolicies()
        refreshPolicies()
    }

    fun togglePolicy(toolName: String) {
        val current = autonomyPolicy.getPolicy(toolName)
        val next = when (current) {
            ToolApprovalPolicy.AUTO -> ToolApprovalPolicy.ASK
            ToolApprovalPolicy.ASK -> ToolApprovalPolicy.DENY
            ToolApprovalPolicy.DENY -> ToolApprovalPolicy.AUTO
        }
        setPolicy(toolName, next)
    }

    fun bulkSetPolicy(toolNames: Collection<String>, policy: ToolApprovalPolicy) {
        autonomyPolicy.bulkSetPolicy(toolNames, policy)
        persistPolicies()
        refreshPolicies()
    }

    fun restoreSnapshot() {
        val snap = autonomyPolicy.decode(appConfig.policySnapshot)
        if (snap.isEmpty()) return
        val profile = runCatching {
            PermissionProfile.valueOf(appConfig.policySnapshotProfile)
        }.getOrDefault(_permissionProfile.value)
        appConfig.permissionProfile = profile.name
        _permissionProfile.value = profile
        autonomyPolicy.restore(snap)
        persistPolicies()
        refreshPolicies()
        discardSnapshot()
    }

    fun discardSnapshot() {
        appConfig.policySnapshot = ""
        appConfig.policySnapshotProfile = ""
        refreshSnapshot()
    }
}
