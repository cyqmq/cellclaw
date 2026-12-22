package com.cellclaw.model

import android.content.Context
import android.content.SharedPreferences
import com.cellclaw.config.AppConfig
import com.cellclaw.config.SecureKeyStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 管理用户模型列表与当前默认模型。
 * 模型列表以 JSON 存于 SharedPreferences；API Key 存于 [SecureKeyStore]（按模型 id 加密）。
 */
@Singleton
class ModelRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val secureKeyStore: SecureKeyStore,
    private val appConfig: AppConfig
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("cellclaw_models", Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile private var cache: List<ModelConfig>? = null
    @Volatile private var activeId: String? = null
    private var cacheLoaded = false

    private val _revision = MutableStateFlow(0)
    /** 模型列表 / 当前模型的变更通知，供多个页面同时订阅 */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun markChanged() {
        _revision.value = _revision.value + 1
    }

    private fun loadCache() {
        if (cacheLoaded) return
        val raw = prefs.getString(KEY_MODELS, null)
        val initialActive = prefs.getString(KEY_ACTIVE, null)
        val decoded: List<ModelConfig>
        val migrated: Boolean
        if (raw.isNullOrBlank()) {
            decoded = migrateLegacy()
            migrated = decoded.isNotEmpty()
        } else {
            decoded = try {
                json.decodeFromString(ListSerializer(ModelConfig.serializer()), raw)
            } catch (_: Exception) { emptyList() }
            migrated = false
        }
        // 修复历史遗留的「服务商 / 模型」串台配置（如 DeepSeek 服务商挂 claude 模型）
        val repaired = decoded.map { ModelCompatibility.repair(it) }
        val changed = migrated || repaired != decoded
        cache = repaired
        cacheLoaded = true
        activeId = initialActive?.takeIf { id -> repaired.any { it.id == id } }
            ?: if (migrated) repaired.firstOrNull()?.id else null
        val activeChanged = activeId != initialActive
        if (changed || activeChanged || raw == null) {
            persist(repaired, activeId)
        }
    }

    /** 从旧版单供应商配置迁移出一条模型记录 */
    private fun migrateLegacy(): List<ModelConfig> = try {
        val type = appConfig.providerType
        val key = secureKeyStore.getApiKey(type)
        if (key == null || !appConfig.isSetupComplete) {
            emptyList()
        } else {
            val preset = ProviderPresets.byType(type)
            val model = ModelConfig(
                id = UUID.randomUUID().toString(),
                providerType = type,
                modelId = ModelCompatibility.resolvedModelId(type, appConfig.model),
                baseUrl = preset?.baseUrl ?: "https://api.openai.com/v1",
                apiFormat = preset?.apiFormat ?: "openai",
                tested = false
            )
            // 迁移时把 key 从 provider 键转移到模型 id 键
            secureKeyStore.storeApiKey(model.id, key)
            activeId = model.id
            listOf(model)
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun persist(models: List<ModelConfig>, active: String?) {
        prefs.edit()
            .putString(KEY_MODELS, json.encodeToString(ListSerializer(ModelConfig.serializer()), models))
            .apply()
        if (active == null) {
            prefs.edit().remove(KEY_ACTIVE).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE, active).apply()
        }
        markChanged()
    }

    fun models(): List<ModelConfig> {
        loadCache()
        return cache.orEmpty()
    }

    fun getModel(id: String): ModelConfig? {
        loadCache()
        return cache?.find { it.id == id }
    }

    fun activeModel(): ModelConfig? {
        loadCache()
        return cache?.find { it.id == activeId }
    }

    fun activeModelId(): String? {
        loadCache()
        return activeId
    }

    fun isActive(id: String): Boolean {
        loadCache()
        return activeId == id
    }

    fun apiKeyFor(model: ModelConfig): String? = secureKeyStore.getApiKey(model.id)

    fun hasKey(model: ModelConfig): Boolean = secureKeyStore.hasApiKey(model.id)

    fun addModel(model: ModelConfig): String {
        loadCache()
        val list = cache.orEmpty().toMutableList()
        list.add(model)
        cache = list
        // 第一条模型自动设为当前
        if (activeId == null) activeId = model.id
        persist(list, activeId)
        return model.id
    }

    fun updateModel(model: ModelConfig) {
        loadCache()
        val list = cache.orEmpty().toMutableList()
        val idx = list.indexOfFirst { it.id == model.id }
        if (idx >= 0) list[idx] = model
        cache = list
        persist(list, activeId)
    }

    fun removeModel(id: String) {
        loadCache()
        val list = cache.orEmpty().filter { it.id != id }
        cache = list
        if (activeId == id) {
            activeId = list.firstOrNull()?.id
        }
        persist(list, activeId)
        secureKeyStore.deleteApiKey(id)
    }

    fun setActive(id: String) {
        loadCache()
        if (cache?.any { it.id == id } == true) {
            activeId = id
            persist(cache.orEmpty(), activeId)
        }
    }

    /**
     * 真实对话成功后自动把当前模型标记为已验证（已连接）。
     * 仅在尚未标记时写盘，避免每次请求都触发刷新。
     */
    fun markActiveVerified() {
        loadCache()
        val active = cache?.find { it.id == activeId }
        if (active != null) {
            if (!active.tested) {
                val updated = cache.orEmpty().map {
                    if (it.id == active.id) it.copy(tested = true) else it
                }
                cache = updated
                persist(updated, activeId)
            }
            return
        }
        // 旧版单供应商配置（尚未迁移为模型条目）
        val type = appConfig.providerType
        val modelId = ModelCompatibility.resolvedModelId(type, appConfig.model)
        val signature = "$type|$modelId"
        if (appConfig.legacyVerifiedModel != signature) {
            appConfig.legacyVerifiedModel = signature
            markChanged()
        }
    }

    fun storeApiKey(model: ModelConfig, key: String) {
        secureKeyStore.storeApiKey(model.id, key)
        markChanged()
    }

    companion object {
        private const val KEY_MODELS = "models_json"
        private const val KEY_ACTIVE = "active_id"
    }
}
