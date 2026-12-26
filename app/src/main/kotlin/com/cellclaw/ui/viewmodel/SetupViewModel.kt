package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.config.AppConfig
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ModelRepository
import com.cellclaw.model.ProviderPresets
import com.cellclaw.provider.ProviderManager
import com.cellclaw.provider.ProviderInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val appConfig: AppConfig,
    private val providerManager: ProviderManager,
    private val autonomyPolicy: AutonomyPolicy,
    private val modelRepository: ModelRepository
) : ViewModel() {

    private val _selectedProvider = MutableStateFlow(providerManager.activeType())
    val selectedProvider: StateFlow<String> = _selectedProvider.asStateFlow()

    private val _selectedProfile = MutableStateFlow(PermissionProfile.FULL_AUTO)
    val selectedProfile: StateFlow<PermissionProfile> = _selectedProfile.asStateFlow()

    val availableProviders: List<ProviderInfo> = providerManager.availableProviders()

    /** 只切换引导页里选中的服务商，不写任何配置；用户点「下一步」才真正保存 */
    fun selectProvider(type: String) {
        _selectedProvider.value = type
    }

    /**
     * 把引导页填写的服务商 / Key / 地址 / 模型保存为一条「我的模型」并设为当前。
     * 支持普通预设（Key 必填）与自定义 / 中转站（可只填地址和模型 ID，例如本机 Ollama）。
     */
    fun saveInitialModel(
        providerType: String,
        apiKey: String,
        baseUrl: String = "",
        modelId: String = ""
    ) {
        val preset = ProviderPresets.byType(providerType)
        val resolvedBase = baseUrl.trim().trimEnd('/').ifBlank { preset?.baseUrl.orEmpty() }
        val resolvedModel = modelId.trim().ifBlank { preset?.defaultModel.orEmpty() }
        val resolvedFormat = preset?.apiFormat ?: "openai"
        val key = apiKey.trim()

        val existing = modelRepository.models().find {
            it.providerType == providerType && it.modelId == resolvedModel && it.baseUrl == resolvedBase
        }
        val id: String
        if (existing != null) {
            id = existing.id
            if (key.isNotEmpty()) {
                modelRepository.storeApiKey(existing, key)
            } else if (existing.tested) {
                modelRepository.updateModel(existing.copy(tested = false))
            }
        } else {
            val model = ModelConfig(
                id = UUID.randomUUID().toString(),
                providerType = providerType,
                modelId = resolvedModel,
                baseUrl = resolvedBase,
                apiFormat = resolvedFormat,
                tested = false
            )
            id = modelRepository.addModel(model)
            if (key.isNotEmpty()) modelRepository.storeApiKey(model, key)
        }
        modelRepository.setActive(id)

        // 同步旧字段：仍有一些路径直接读 appConfig.providerType / model
        appConfig.providerType = providerType
        if (resolvedModel.isNotBlank()) appConfig.model = resolvedModel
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
        return availableProviders.find { it.type == providerType }?.defaultModel
            ?: ProviderPresets.byType(providerType)?.defaultModel
            ?: ""
    }
}
