package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ModelRepository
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

    fun refresh() {
        _models.value = repository.models()
        _activeId.value = repository.activeModelId()
    }

    fun setActive(id: String) {
        repository.setActive(id)
        _activeId.value = id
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
        repository.storeApiKey(model, apiKey)
        refresh()
        return id
    }

    /** 拉取某服务商的模型列表 */
    suspend fun fetchModels(baseUrl: String, apiKey: String, apiFormat: String) =
        apiTester.fetchModels(baseUrl, apiKey, apiFormat)

    /** 测试连接 */
    suspend fun testConnection(baseUrl: String, apiKey: String, apiFormat: String, modelId: String) =
        apiTester.test(baseUrl, apiKey, apiFormat, modelId)
}
