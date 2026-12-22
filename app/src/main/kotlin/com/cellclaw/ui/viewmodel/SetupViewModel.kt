package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.config.AppConfig
import com.cellclaw.provider.ProviderManager
import com.cellclaw.provider.ProviderInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val appConfig: AppConfig,
    private val providerManager: ProviderManager,
    private val autonomyPolicy: AutonomyPolicy
) : ViewModel() {

    private val _selectedProvider = MutableStateFlow(providerManager.activeType())
    val selectedProvider: StateFlow<String> = _selectedProvider.asStateFlow()

    private val _selectedProfile = MutableStateFlow(PermissionProfile.FULL_AUTO)
    val selectedProfile: StateFlow<PermissionProfile> = _selectedProfile.asStateFlow()

    val availableProviders: List<ProviderInfo> = providerManager.availableProviders()

    fun selectProvider(type: String) {
        _selectedProvider.value = type
        providerManager.switchProvider(type)
        // 切换服务商时同步该服务商的默认模型，避免保留上一家的模型 ID（如 DeepSeek 挂 claude）
        defaultModel(type).takeIf { it.isNotBlank() }?.let { appConfig.model = it }
    }

    fun saveApiKey(provider: String, apiKey: String) {
        providerManager.setApiKey(provider, apiKey)
    }

    fun saveUserName(name: String) {
        appConfig.userName = name
    }

    fun setOnboardingMode(mode: String) {
        appConfig.onboardingMode = mode
        if (mode == "inapp") {
            // 仅应用内使用：不开启全场景入口，后续可在设置中单独打开
            appConfig.overlayEnabled = false
        }
    }

    fun markOverlayDemoSeen() {
        appConfig.overlayDemoSeen = true
    }

    fun enableNotificationReply() {
        appConfig.notificationReplyEnabled = true
    }

    fun selectProfile(profile: PermissionProfile) {
        _selectedProfile.value = profile
        appConfig.permissionProfile = profile.name
        appConfig.savedPolicies = ""
        appConfig.policySnapshot = ""
        appConfig.policySnapshotProfile = ""
        autonomyPolicy.applyProfile(profile)
    }

    fun defaultModel(providerType: String): String {
        return availableProviders.find { it.type == providerType }?.defaultModel ?: ""
    }
}
