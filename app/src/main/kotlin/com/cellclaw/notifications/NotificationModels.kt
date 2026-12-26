package com.cellclaw.notifications

data class NotificationActionInfo(
    val index: Int,
    val title: String,
    val acceptsText: Boolean
)

/**
 * 单条已采集通知（已脱敏、已截断、仅驻留内存）。[id] 用于去重：
 * 同一包名 + 同一条通知 key 的更新会覆盖旧记录，而不是堆出新条目。
 */
data class CapturedNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val key: String,
    val history: List<String> = emptyList(),
    val actions: List<NotificationActionInfo> = emptyList(),
    val progress: Int? = null,
    val progressMax: Int? = null,
    val badgeNumber: Int? = null,
    val color: String? = null,
    val channelId: String? = null,
    val isGroupSummary: Boolean = false,
    val hasPicture: Boolean = false,
    val id: String = makeId(packageName, key, timestamp),
    val category: String = "",
    val importance: NotificationImportance = NotificationImportance.INFORMATIONAL,
    val triageReason: String = "",
    val priority: Int = 0,
    val isOngoing: Boolean = false
) {
    companion object {
        fun makeId(packageName: String, key: String, timestamp: Long): String =
            if (key.isNotBlank()) "$packageName|$key" else "$packageName|$timestamp"
    }
}

enum class InterruptionState(val wire: String) {
    DELIVERED("delivered"),
    REPLACED("replaced"),
    QUIETED("quieted");

    companion object {
        fun fromWire(raw: String?): InterruptionState =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: DELIVERED
    }
}

/** 通知在内存环中的状态：是否已送达、是否被核验替换、是否被静默、是否已被查看/移除。 */
data class StoredNotification(
    val notification: CapturedNotification,
    val state: InterruptionState = InterruptionState.DELIVERED,
    val decisionId: String? = null,
    val summary: String? = null,
    val opened: Boolean = false
)

/** 展示/清理排序用的原因分类：review_requested 最高，security_alert 永不清除。 */
enum class NotificationReason(val wire: String, val rank: Int) {
    REVIEW_REQUESTED("review_requested", 3),
    SECURITY_ALERT("security_alert", 2),
    ACTION_REQUIRED("action_required", 1),
    NORMAL("normal", 0)
}

enum class FeedbackVote(val wire: String) {
    QUIET("quiet"),
    REMIND("remind");

    companion object {
        fun fromWire(raw: String?): FeedbackVote? =
            entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
    }
}

/** 可审计的中断决策记录（仅驻留内存，不落盘）。 */
data class InterruptDecisionRecord(
    val id: String,
    val notificationId: String,
    val packageName: String,
    val title: String,
    val text: String,
    val category: String,
    val importance: NotificationImportance,
    val action: InterruptAction,
    val reasonCode: String,
    val reason: String,
    val confidence: Double,
    val planType: EvidencePlanType? = null,
    val evidence: List<EvidenceSource> = emptyList(),
    val summary: String? = null,
    val feedback: FeedbackVote? = null,
    val reviewRecommended: Boolean = false,
    val timestamp: Long
)
