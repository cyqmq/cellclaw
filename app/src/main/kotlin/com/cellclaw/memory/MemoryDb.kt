package com.cellclaw.memory

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cellclaw.scheduler.ScheduledTaskDao
import com.cellclaw.scheduler.ScheduledTaskEntity

@Database(
    entities = [MessageEntity::class, MemoryFactEntity::class, ScheduledTaskEntity::class],
    version = 4,
    exportSchema = false
)
abstract class MemoryDb : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun memoryFactDao(): MemoryFactDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao
}

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "content") val content: String,
    @ColumnInfo(name = "timestamp") val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "conversation_id") val conversationId: String = "default",
    /** 结构化消息块（tool_use / tool_result / 图片）JSON；旧数据为空 */ 
    @ColumnInfo(name = "blocks_json") val blocksJson: String? = null
)

/** v2 → v3：为消息增加结构化内容列，保留全部历史会话与记忆。 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN blocks_json TEXT")
    }
}

/**
 * v3 → v4：长期记忆增加来源与钉住标记。
 * 旧数据来源未知，按 fail-closed 记为 INFERRED，不自动注入提示词，只可 recall。
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE memory_facts ADD COLUMN provenance TEXT NOT NULL DEFAULT 'INFERRED'")
        db.execSQL("ALTER TABLE memory_facts ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
    }
}

val MEMORY_MIGRATIONS = arrayOf<Migration>(MIGRATION_2_3, MIGRATION_3_4)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
    @ColumnInfo(name = "category") val category: String = "general",
    @ColumnInfo(name = "confidence") val confidence: Float = 1.0f,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    /** USER_STATED / INFERRED / DAILY_SUMMARY；默认 fail-closed 为 INFERRED */
    @ColumnInfo(name = "provenance") val provenance: String = MemoryProvenance.INFERRED.name,
    @ColumnInfo(name = "pinned") val pinned: Boolean = false
)

@Dao
interface MessageDao {
    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(conversationId: String = "default", limit: Int = 50): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY timestamp ASC")
    suspend fun getAll(conversationId: String = "default"): List<MessageEntity>

    @Query("DELETE FROM messages WHERE conversation_id = :conversationId")
    suspend fun clearConversation(conversationId: String = "default")

    @Query("SELECT COUNT(*) FROM messages WHERE conversation_id = :conversationId")
    suspend fun count(conversationId: String = "default"): Int

    @Query("SELECT conversation_id FROM messages GROUP BY conversation_id ORDER BY MAX(timestamp) DESC")
    suspend fun getConversationIds(): List<String>

    @Query("DELETE FROM messages WHERE conversation_id = :conversationId")
    suspend fun deleteConversation(conversationId: String)
}

@Dao
interface MemoryFactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: MemoryFactEntity): Long

    @Query("SELECT * FROM memory_facts WHERE category = :category ORDER BY updated_at DESC")
    suspend fun getByCategory(category: String): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts ORDER BY updated_at DESC")
    suspend fun getAll(): List<MemoryFactEntity>

    /** 只注入用户亲口说过或明确钉住的事实；推断与每日摘要绝不自动注入 */
    @Query("SELECT * FROM memory_facts WHERE provenance = 'USER_STATED' OR pinned = 1 ORDER BY pinned DESC, updated_at DESC LIMIT :limit")
    suspend fun getInjectable(limit: Int = 40): List<MemoryFactEntity>

    @Query("UPDATE memory_facts SET pinned = :pinned, updated_at = :updatedAt WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM memory_facts WHERE `key` LIKE '%' || :query || '%' OR `value` LIKE '%' || :query || '%'")
    suspend fun search(query: String): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts WHERE `key` = :key AND value = :value LIMIT 1")
    suspend fun findExact(key: String, value: String): MemoryFactEntity?

    @Query("DELETE FROM memory_facts WHERE `key` = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun delete(id: Long)
}
