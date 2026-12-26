package com.cellclaw.agent

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CheckpointToolCall(
    val id: String,
    val name: String,
    val inputJson: String = "{}"
)

@Serializable
data class CheckpointToolResult(
    val toolUseId: String,
    val content: String,
    val isError: Boolean = false
)

@Serializable
data class AgentCheckpoint(
    /** thinking / awaiting_tools / completed */
    val phase: String = PHASE_THINKING,
    val step: Int = 0,
    val completed: Boolean = false,
    val lastMessageId: Long? = null,
    val model: String = "",
    val pending: List<CheckpointToolCall> = emptyList(),
    val completedResults: List<CheckpointToolResult> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun sanitized(): AgentCheckpoint = copy(
        completedResults = completedResults.takeLast(MAX_KEPT_RESULTS),
        completed = completed || phase == PHASE_COMPLETED
    )

    companion object {
        const val PHASE_THINKING = "thinking"
        const val PHASE_AWAITING_TOOLS = "awaiting_tools"
        const val PHASE_COMPLETED = "completed"
        const val MAX_KEPT_RESULTS = 20
    }
}

object CheckpointJson {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun encode(checkpoint: AgentCheckpoint): String =
        json.encodeToString(AgentCheckpoint.serializer(), checkpoint.sanitized())

    /** 宽松解码：旧版本字段缺失用默认值；损坏的 JSON 若还能读出 step 则只保留 step。 */
    fun decodeLenient(raw: String?): AgentCheckpoint? {
        if (raw.isNullOrBlank()) return null
        runCatching { json.decodeFromString(AgentCheckpoint.serializer(), raw) }
            .getOrNull()
            ?.let { return it.sanitized() }
        val parsedStep = runCatching {
            json.parseToJsonElement(raw).jsonObject["step"]?.jsonPrimitive?.intOrNull
        }.getOrNull()
        val step = parsedStep ?: Regex("""["']?step["']?\s*:\s*(\d+)""").find(raw)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        return step?.let { AgentCheckpoint(step = it, updatedAt = System.currentTimeMillis()) }
    }
}

@Singleton
class CheckpointStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("cellclaw_checkpoint", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

    fun save(conversationId: String, checkpoint: AgentCheckpoint) {
        if (conversationId.isBlank()) return
        runCatching {
            prefs.edit().putString(key(conversationId), CheckpointJson.encode(checkpoint)).apply()
        }
    }

    fun load(conversationId: String): AgentCheckpoint? {
        if (conversationId.isBlank()) return null
        return CheckpointJson.decodeLenient(prefs.getString(key(conversationId), null))
    }

    /** 仅清除检查点状态（工具进度等）；压缩摘要保存在独立 key 中，继续复用。 */
    fun clear(conversationId: String) {
        if (conversationId.isBlank()) return
        prefs.edit().remove(key(conversationId)).apply()
    }

    /** 已存检查点摘要：run 内压缩与手动压缩共用，重启后仍可复用。 */
    fun saveSummary(conversationId: String, summary: StoredCompactionSummary) {
        if (conversationId.isBlank()) return
        runCatching {
            prefs.edit()
                .putString(summaryKey(conversationId), json.encodeToString(StoredCompactionSummary.serializer(), summary))
                .apply()
        }
    }

    fun loadSummary(conversationId: String): StoredCompactionSummary? {
        if (conversationId.isBlank()) return null
        val raw = prefs.getString(summaryKey(conversationId), null) ?: return null
        return runCatching { json.decodeFromString(StoredCompactionSummary.serializer(), raw) }.getOrNull()
    }

    fun clearSummary(conversationId: String) {
        if (conversationId.isBlank()) return
        prefs.edit().remove(summaryKey(conversationId)).apply()
    }

    fun clearAllSummaries() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(SUMMARY_PREFIX) }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun key(conversationId: String) = "cp_$conversationId"
    private fun summaryKey(conversationId: String) = "$SUMMARY_PREFIX$conversationId"

    companion object {
        private const val SUMMARY_PREFIX = "summary_"
    }
}
