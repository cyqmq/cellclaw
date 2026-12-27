package com.cellclaw.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.config.AppConfig
import com.cellclaw.memory.ConversationStore
import com.cellclaw.memory.KnowledgeStore
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ModelRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject

/** 存储统计与备份/恢复。 */
@Serializable
data class BackupPayload(
    val version: Int = 1,
    val userName: String = "",
    val personality: String = "",
    val themeMode: String = "system",
    val models: List<ModelConfig> = emptyList()
)

data class StorageStats(
    val cacheBytes: Long = 0,
    val filesBytes: Long = 0,
    val conversationCount: Int = 0,
    val messageCount: Int = 0,
    val knowledgeDocuments: Int = 0,
    val knowledgeChunks: Int = 0
)

@HiltViewModel
class DataSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig,
    private val modelRepository: ModelRepository,
    private val conversationStore: ConversationStore,
    private val knowledgeStore: KnowledgeStore
) : ViewModel() {

    private val _stats = MutableStateFlow(StorageStats())
    val stats: StateFlow<StorageStats> = _stats.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun refreshStats() {
        viewModelScope.launch {
            _stats.value = withContext(Dispatchers.IO) {
                val cache = dirSize(context.cacheDir)
                val files = dirSize(context.filesDir) + dirSize(context.getExternalFilesDir(null))
                val convos = runCatching { conversationStore.listConversations() }.getOrDefault(emptyList())
                val (knowledgeDocs, knowledgeChunks) = runCatching { knowledgeStore.stats() }
                    .getOrDefault(0 to 0)
                StorageStats(
                    cacheBytes = cache,
                    filesBytes = files,
                    conversationCount = convos.size,
                    messageCount = convos.sumOf { it.messageCount },
                    knowledgeDocuments = knowledgeDocs,
                    knowledgeChunks = knowledgeChunks
                )
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                context.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
            }
            _message.value = "缓存已清理"
            refreshStats()
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val convos = conversationStore.listConversations()
                    convos.forEach { conversationStore.deleteConversation(it.id) }
                }
            }
            _message.value = "聊天记录已清空"
            refreshStats()
        }
    }

    fun importKnowledge(fileName: String, text: String) {
        viewModelScope.launch {
            runCatching {
                knowledgeStore.addDocument(
                    title = fileName.substringBeforeLast('.').ifBlank { fileName.ifBlank { "未命名资料" } },
                    text = text,
                    sourceName = fileName.ifBlank { "导入" }
                )
            }.onSuccess { result ->
                _message.value = if (result.sensitive) {
                    "已导入「${result.title}」，共 ${result.chunkCount} 个片段。检测到敏感信息：仅端侧模型可检索，云端请求前会过滤。"
                } else {
                    "已导入「${result.title}」，共 ${result.chunkCount} 个片段，可用资料检索带编号引用。"
                }
                refreshStats()
            }.onFailure {
                _message.value = "导入失败：${it.message ?: "文件无法读取"}"
            }
        }
    }

    fun clearKnowledge() {
        viewModelScope.launch {
            runCatching { knowledgeStore.clear() }
            _message.value = "本地资料已清空"
            refreshStats()
        }
    }

    fun notifyMessage(text: String) {
        _message.value = text
    }

    fun consumeMessage() {
        _message.value = null
    }

    /** 生成不含 API Key 的备份 JSON。 */
    fun buildBackup(): String {
        val payload = BackupPayload(
            userName = appConfig.userName,
            personality = appConfig.personalityPrompt,
            themeMode = appConfig.themeMode,
            models = modelRepository.models().map { it.copy(tested = false) }
        )
        return json.encodeToString(BackupPayload.serializer(), payload)
    }

    /** 恢复备份：合并模型（跳过已存在 id），不导入 API Key（走 Keystore，需重新填写）。 */
    fun restoreBackup(raw: String): String? {
        return try {
            val payload = json.decodeFromString(BackupPayload.serializer(), raw)
            appConfig.userName = payload.userName
            if (payload.personality.isNotBlank()) appConfig.personalityPrompt = payload.personality
            if (payload.themeMode in setOf("system", "light", "dark")) {
                appConfig.themeMode = payload.themeMode
                com.cellclaw.ui.theme.ThemeModeHolder.update(payload.themeMode)
            }
            val existing = modelRepository.models().map { it.id }.toSet()
            payload.models.forEach { m ->
                if (m.id !in existing) modelRepository.addModel(m.copy(tested = false))
            }
            null
        } catch (e: Exception) {
            "恢复失败：${e.message ?: "文件格式不正确"}"
        }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = 1024.0
            val mb = kb * 1024
            return when {
                bytes >= mb -> String.format("%.1f MB", bytes / mb)
                bytes >= kb -> String.format("%.0f KB", bytes / kb)
                else -> "$bytes B"
            }
        }
    }
}
