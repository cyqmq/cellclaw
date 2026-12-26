package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ModelCompatibility
import com.cellclaw.model.ModelRepository
import com.cellclaw.model.ModelStatus
import com.cellclaw.model.ProviderPresets
import com.cellclaw.provider.ModelApiTester
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ModelViewModel @Inject constructor(
    private val repository: ModelRepository,
    private val apiTester: ModelApiTester
) : ViewModel() {

    private val _models = MutableStateFlow(repository.models())
    val models: StateFlow<List<ModelConfig>> = _models.asStateFlow()

    private val _activeId = MutableStateFlow(repository.activeModelId())
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    init {
        // 多个页面各自持有 ViewModel，订阅仓库变更保证列表实时刷新
        viewModelScope.launch {
            repository.revision.collect { refresh() }
        }
    }

    fun refresh() {
        _models.value = repository.models()
        _activeId.value = repository.activeModelId()
    }

    /** 统一状态计算（供设置页等展示全局一致的状态色与文案）。 */
    fun statusOf(model: ModelConfig): ModelStatus {
        val preset = ProviderPresets.byType(model.providerType)
        return ModelStatus(
            modelId = model.modelId,
            providerName = preset?.displayName ?: model.providerType,
            providerShortName = preset?.shortName ?: model.providerType,
            providerType = model.providerType,
            hasKey = repository.hasKey(model),
            baseUrlPresent = model.baseUrl.isNotBlank(),
            tested = model.tested,
            legacy = false,
            mismatch = ModelCompatibility.mismatchReason(model.providerType, model.modelId)
        )
    }

    fun setActive(id: String) {
        repository.setActive(id)
        refresh()
    }

    fun removeModel(id: String) {
        repository.removeModel(id)
        refresh()
    }

    fun updateModel(model: ModelConfig, apiKey: String? = null) {
        repository.updateModel(model)
        if (!apiKey.isNullOrBlank()) {
            repository.storeApiKey(model, apiKey)
        }
        refresh()
    }

    fun addModel(model: ModelConfig, apiKey: String): String {
        val id = repository.addModel(model)
        if (apiKey.isNotBlank()) repository.storeApiKey(model, apiKey)
        refresh()
        return id
    }

    /** 拉取某服务商的模型列表 */
    suspend fun fetchModels(baseUrl: String, apiKey: String, apiFormat: String) =
        apiTester.fetchModels(baseUrl, apiKey, apiFormat)

    /** 测试连接 */
    suspend fun testConnection(baseUrl: String, apiKey: String, apiFormat: String, modelId: String) =
        apiTester.test(baseUrl, apiKey, apiFormat, modelId)

    /** 对已保存模型测试连接，并更新测试状态 */
    suspend fun testSavedModel(model: ModelConfig): Result<String> {
        // 自定义 / 中转站（含本机模型）允许不填 Key；其他服务商必须已保存密钥
        val key = repository.apiKeyFor(model)
            ?: if (model.providerType == "custom") ""
            else return Result.failure(IllegalStateException("这个模型还没有保存 Key，请先编辑补上，再测试连接"))
        val result = apiTester.test(model.baseUrl, key, model.apiFormat, model.modelId)
        result.onSuccess {
            repository.updateModel(model.copy(tested = true))
        }
        result.onFailure {
            repository.updateModel(model.copy(tested = false))
        }
        refresh()
        return result
    }
}
