package com.cellclaw.notifications

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/** 反馈倾向的持久化抽象：只保存聚合后的 Beta 计数，不保存通知内容。 */
interface FeedbackPersistence {
    fun load(key: String): String?
    fun save(key: String, value: String)
}

class InMemoryFeedbackPersistence : FeedbackPersistence {
    private val map = ConcurrentHashMap<String, String>()
    override fun load(key: String): String? = map[key]
    override fun save(key: String, value: String) {
        map[key] = value
    }
}

/**
 * 反馈倾向的磁盘实现：只保存聚合后的 Beta 计数与更新时间，不含任何通知正文、标题、包名或来源。
 */
class SharedPrefsFeedbackPersistence(context: android.content.Context) : FeedbackPersistence {
    private val prefs = context.applicationContext
        .getSharedPreferences("cellclaw_feedback_tendency", android.content.Context.MODE_PRIVATE)
    override fun load(key: String): String? = prefs.getString(key, null)
    override fun save(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

@Serializable
data class FeedbackAggregate(
    val alpha: Double = 1.0,
    val beta: Double = 1.0,
    val updatedAt: Long = 0L
)

/**
 * 反馈学习：Beta 后验 + 时间衰减。
 * 只形成概率倾向（更愿意安静 / 更愿意提醒），绝不固化成「某应用永远静音」或固定阈值。
 */
class FeedbackLearning(
    private val persistence: FeedbackPersistence = InMemoryFeedbackPersistence(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val halfLifeMs: Long = 30L * 24 * 3600_000L
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val cache = ConcurrentHashMap<String, FeedbackAggregate>()

    fun record(planType: EvidencePlanType?, vote: FeedbackVote, now: Long = clock()): FeedbackAggregate =
        synchronized(lock) {
            val key = keyOf(planType)
            val current = decayed(current(key, now), now)
            val updated = when (vote) {
                FeedbackVote.QUIET -> current.copy(alpha = (current.alpha + 1.0).coerceAtMost(60.0), updatedAt = now)
                FeedbackVote.REMIND -> current.copy(beta = (current.beta + 1.0).coerceAtMost(60.0), updatedAt = now)
            }
            cache[key] = updated
            persistence.save(key, json.encodeToString(updated))
            updated
        }

    /** 范围 [-0.5, 0.5]；正值表示更倾向安静，负值表示更倾向提醒。 */
    fun quietTendency(planType: EvidencePlanType?, now: Long = clock()): Double =
        (quietProbability(planType, now) - 0.5).coerceIn(-0.5, 0.5)

    fun remindTendency(planType: EvidencePlanType?, now: Long = clock()): Double =
        -quietTendency(planType, now)

    fun quietProbability(planType: EvidencePlanType?, now: Long = clock()): Double {
        val agg = decayed(current(keyOf(planType), now), now)
        return agg.alpha / (agg.alpha + agg.beta).coerceAtLeast(1e-9)
    }

    fun snapshot(now: Long = clock()): Map<String, FeedbackAggregate> =
        (listOf("global") + EvidencePlanType.entries.map { it.name.lowercase() })
            .associateWith { decayed(current(it, now), now) }

    private fun current(key: String, now: Long): FeedbackAggregate {
        cache[key]?.let { return it }
        val loaded = persistence.load(key)
            ?.let { runCatching { json.decodeFromString<FeedbackAggregate>(it) }.getOrNull() }
            ?: FeedbackAggregate()
        cache[key] = loaded
        return loaded
    }

    private fun decayed(agg: FeedbackAggregate, now: Long): FeedbackAggregate {
        if (agg.updatedAt <= 0L || now <= agg.updatedAt) return agg
        val factor = Math.pow(0.5, (now - agg.updatedAt).toDouble() / halfLifeMs.toDouble())
        return agg.copy(
            alpha = 1.0 + (agg.alpha - 1.0) * factor,
            beta = 1.0 + (agg.beta - 1.0) * factor
        )
    }

    private fun keyOf(planType: EvidencePlanType?): String =
        planType?.name?.lowercase() ?: "global"
}

/** 中断决策审计日志：仅内存（最多 200 条），不落盘。 */
class InterruptDecisionLog(private val maxRecords: Int = 200) {
    private val lock = Any()
    private val records = ArrayDeque<InterruptDecisionRecord>()

    fun add(record: InterruptDecisionRecord) = synchronized(lock) {
        records.addFirst(record)
        while (records.size > maxRecords) records.removeLast()
    }

    fun recent(limit: Int = 20): List<InterruptDecisionRecord> = synchronized(lock) {
        records.take(limit.coerceIn(1, maxRecords))
    }

    fun find(id: String): InterruptDecisionRecord? = synchronized(lock) {
        records.firstOrNull { it.id == id }
    }

    fun findByNotification(notificationId: String): InterruptDecisionRecord? = synchronized(lock) {
        records.firstOrNull { it.notificationId == notificationId }
    }

    fun setFeedback(id: String, vote: FeedbackVote): InterruptDecisionRecord? = synchronized(lock) {
        val idx = records.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = records[idx].copy(feedback = vote)
        records[idx] = updated
        updated
    }

    /** 建议复核的静默决策：用户已确认“下次安静”的不再列出。 */
    fun reviewRecommended(limit: Int = 5): List<InterruptDecisionRecord> = synchronized(lock) {
        records.filter { it.reviewRecommended && it.feedback != FeedbackVote.QUIET }.take(limit)
    }

    fun clear() = synchronized(lock) { records.clear() }
}
