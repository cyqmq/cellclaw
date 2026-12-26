package com.cellclaw.memory

import android.content.Context
import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ConversationSummary(
    val id: String,
    val title: String,
    val preview: String,
    val lastTimestamp: Long,
    val messageCount: Int
)

/**
 * 会话存储：消息写入 Room 的 messages 表（按 conversation_id 区分），
 * 当前会话 id 持久化在 SharedPreferences 中。
 */
@Singleton
class ConversationStore @Inject constructor(
    private val messageDao: MessageDao,
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("cellclaw_conversations", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Volatile
    private var currentConversationId: String =
        prefs.getString(KEY_CURRENT, DEFAULT_ID)?.takeIf { it.isNotBlank() } ?: DEFAULT_ID

    suspend fun addMessage(role: String, content: String, blocks: List<ContentBlock>? = null) {
        val blocksJson = blocks
            ?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { json.encodeToString(ListSerializer(ContentBlock.serializer()), it) }.getOrNull() }
        messageDao.insert(
            MessageEntity(
                role = role,
                content = content,
                conversationId = currentConversationId,
                blocksJson = blocksJson
            )
        )
    }

    /** 从持久化记录重建发给模型的上下文，保留 tool_use / tool_result 链路。 */
    suspend fun getRecentApiMessages(limit: Int = 200): List<Message> {
        val rows = getRecentMessages(limit)
        val messages = mutableListOf<Message>()
        for (row in rows) {
            val blocks = decodeBlocks(row.blocksJson)
            when (row.role) {
                "user" -> {
                    messages.add(
                        if (blocks != null) Message(Role.USER, blocks)
                        else Message.user(row.content)
                    )
                }
                "assistant" -> {
                    if (blocks != null) {
                        messages.add(Message(Role.ASSISTANT, blocks))
                    } else if (row.content.isNotBlank()) {
                        messages.add(Message.assistant(row.content))
                    }
                }
                "tool" -> {
                    val toolResults = blocks?.filterIsInstance<ContentBlock.ToolResult>()
                    if (!toolResults.isNullOrEmpty()) {
                        messages.add(Message(Role.USER, toolResults))
                    }
                }
            }
        }
        return messages
    }

    private fun decodeBlocks(raw: String?): List<ContentBlock>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(ListSerializer(ContentBlock.serializer()), raw)
        }.getOrNull()
    }

    suspend fun getRecentMessages(
        limit: Int = 50,
        conversationId: String = currentConversationId
    ): List<MessageEntity> {
        return messageDao.getRecent(conversationId, limit).reversed()
    }

    suspend fun getAllMessages(conversationId: String = currentConversationId): List<MessageEntity> {
        return messageDao.getAll(conversationId)
    }

    suspend fun clearCurrentConversation() {
        messageDao.clearConversation(currentConversationId)
    }

    suspend fun messageCount(): Int {
        return messageDao.count(currentConversationId)
    }

    suspend fun deleteConversation(id: String) {
        messageDao.deleteConversation(id)
    }

    fun switchTo(id: String) {
        if (id.isBlank()) return
        currentConversationId = id
        prefs.edit().putString(KEY_CURRENT, id).apply()
    }

    fun createConversation(): String {
        val id = "chat_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}"
        switchTo(id)
        return id
    }

    fun newConversation(id: String) = switchTo(id)

    fun currentId(): String = currentConversationId

    /** 历史会话列表：标题取第一条用户消息，预览取最后一条消息 */
    suspend fun listConversations(): List<ConversationSummary> {
        val ids = messageDao.getConversationIds()
        return ids.mapNotNull { id ->
            val messages = messageDao.getAll(id)
            if (messages.isEmpty()) return@mapNotNull null

            val firstUser = messages.firstOrNull { it.role == "user" }?.content?.trim()
            val rawTitle = firstUser?.takeIf { it.isNotBlank() } ?: messages.first().content.trim()
            val title = shorten(rawTitle, 24).ifBlank { "未命名会话" }
            val last = messages.last()
            val preview = shorten(last.content, 52)
            ConversationSummary(
                id = id,
                title = title,
                preview = preview,
                lastTimestamp = last.timestamp,
                messageCount = messages.size
            )
        }
    }

    private fun shorten(raw: String, max: Int): String {
        val singleLine = raw.replace(Regex("\\s+"), " ").trim()
        return if (singleLine.length > max) singleLine.take(max).trimEnd() + "…" else singleLine
    }

    companion object {
        private const val KEY_CURRENT = "current_conversation_id"
        const val DEFAULT_ID = "default"
    }
}
