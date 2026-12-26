package com.cellclaw.notifications

data class BlockedDismiss(val id: String, val reason: String)

data class ClearGateResult(
    val requiresConfirmation: Boolean,
    val allowedIds: List<String> = emptyList(),
    val blocked: List<BlockedDismiss> = emptyList(),
    val target: String = "",
    val matchedCount: Int = 0,
    val message: String = ""
)

data class BatchClearRequest(
    val target: String?,
    val consent: Boolean = false,
    val confirmedTarget: String? = null,
    val confirmedCount: Int? = null
)

/**
 * 通知决策排序与确认门：
 * - 先按 reason+type 分组，再按 reason（review_requested 最高）与时间排序
 * - 高优先级未打开的通知绝不删除；security_alert 永不清除
 * - mark_all / 批量清除必须点名对象 + 数量 + 明确同意
 * - 清了多少报多少，未清空绝不虚报“已清空”
 */
object NotificationDecisionPolicy {
    const val BLOCK_SECURITY = "security_alert_never_cleared"
    const val BLOCK_UNOPENED = "unopened_high_priority"

    private val reviewKeywords = listOf(
        "待确认", "请确认", "确认登录", "新设备", "审核", "复核", "审批", "待处理", "待审批",
        "review requested", "approval", "confirm login", "verification required"
    )
    private val securityKeywords = listOf(
        "安全提醒", "安全警报", "安全告警", "账号异常", "异常登录", "漏洞", "诈骗", "钓鱼",
        "security alert", "breach", "phishing", "account compromised"
    )

    fun reasonOf(stored: StoredNotification, decision: InterruptDecisionRecord? = null): NotificationReason {
        val n = stored.notification
        if (decision?.planType == EvidencePlanType.SECURITY || decision?.reasonCode == "security_hint") {
            return NotificationReason.SECURITY_ALERT
        }
        val combined = "${n.title} ${n.text}".lowercase()
        if (n.category.equals("security", ignoreCase = true) || securityKeywords.any { combined.contains(it) }) {
            return NotificationReason.SECURITY_ALERT
        }
        if (decision?.reviewRecommended == true || reviewKeywords.any { combined.contains(it) }) {
            return NotificationReason.REVIEW_REQUESTED
        }
        if (
            n.importance == NotificationImportance.CRITICAL ||
            n.importance == NotificationImportance.IMPORTANT ||
            stored.state == InterruptionState.REPLACED
        ) {
            return NotificationReason.ACTION_REQUIRED
        }
        return NotificationReason.NORMAL
    }

    data class TriageGroup(
        val key: String,
        val reason: NotificationReason,
        val category: String,
        val count: Int,
        val latestTimestamp: Long,
        val items: List<StoredNotification>
    )

    /** 先分组（reason + category），组按 reason 再按最新时间排序；组内按时间倒序。 */
    fun group(
        items: List<StoredNotification>,
        decisionLookup: (String) -> InterruptDecisionRecord? = { null }
    ): List<TriageGroup> {
        return items
            .map { it to reasonOf(it, decisionLookup(it.notification.id)) }
            .groupBy { (stored, reason) -> reason to stored.notification.category.ifBlank { "other" } }
            .map { (key, group) ->
                val sorted = group.map { it.first }.sortedByDescending { it.notification.timestamp }
                TriageGroup(
                    key = "${key.first.wire}:${key.second}",
                    reason = key.first,
                    category = key.second,
                    count = sorted.size,
                    latestTimestamp = sorted.maxOf { it.notification.timestamp },
                    items = sorted
                )
            }
            .sortedWith(compareByDescending<TriageGroup> { it.reason.rank }.thenByDescending { it.latestTimestamp })
    }

    fun sorted(
        items: List<StoredNotification>,
        decisionLookup: (String) -> InterruptDecisionRecord? = { null }
    ): List<StoredNotification> = items.sortedWith(
        compareByDescending<StoredNotification> { reasonOf(it, decisionLookup(it.notification.id)).rank }
            .thenByDescending { it.notification.timestamp }
    )

    fun needsOpenedAck(stored: StoredNotification): Boolean =
        !stored.opened && (
            stored.notification.importance == NotificationImportance.CRITICAL ||
                stored.notification.importance == NotificationImportance.IMPORTANT
            )

    fun singleBlock(stored: StoredNotification, reason: NotificationReason): String? = when {
        reason == NotificationReason.SECURITY_ALERT -> BLOCK_SECURITY
        needsOpenedAck(stored) -> BLOCK_UNOPENED
        else -> null
    }

    fun blockMessage(reason: String): String = when (reason) {
        BLOCK_SECURITY -> "安全类通知只提示，绝不自动清除。"
        BLOCK_UNOPENED -> "高优先级通知尚未打开，绝不删除；请先在设备上查看。"
        else -> "该通知不可清除：$reason"
    }
}

object NotificationClearGate {
    const val TARGET_ALL = "all"

    fun planSingle(stored: StoredNotification, reason: NotificationReason): ClearGateResult {
        val block = NotificationDecisionPolicy.singleBlock(stored, reason)
        return if (block != null) {
            ClearGateResult(
                requiresConfirmation = false,
                blocked = listOf(BlockedDismiss(stored.notification.id, block)),
                target = stored.notification.id,
                matchedCount = 1,
                message = NotificationDecisionPolicy.blockMessage(block)
            )
        } else {
            ClearGateResult(
                requiresConfirmation = false,
                allowedIds = listOf(stored.notification.id),
                target = stored.notification.id,
                matchedCount = 1,
                message = "OK"
            )
        }
    }

    fun planBatch(
        items: List<StoredNotification>,
        reasonLookup: (StoredNotification) -> NotificationReason,
        request: BatchClearRequest
    ): ClearGateResult {
        val target = request.target?.trim().orEmpty()
        if (target.isEmpty()) {
            return ClearGateResult(
                requiresConfirmation = true,
                target = "",
                matchedCount = 0,
                message = "需要点名清除对象：请指定包名或 \"all\"，并提供数量并明确同意。"
            )
        }
        val matched = items.filter {
            target.equals(TARGET_ALL, ignoreCase = true) || it.notification.packageName == target
        }
        if (matched.isEmpty()) {
            return ClearGateResult(
                requiresConfirmation = false,
                target = target,
                matchedCount = 0,
                message = "没有匹配 $target 的通知，未清除任何内容。"
            )
        }
        val confirmed = request.consent &&
            request.confirmedTarget?.trim() == target &&
            request.confirmedCount == matched.size
        if (!confirmed) {
            return ClearGateResult(
                requiresConfirmation = true,
                target = target,
                matchedCount = matched.size,
                message = "需要明确同意：将清除 $target 的 ${matched.size} 条通知。请确认对象与数量后重试（consent=true, confirmed_target=\"$target\", confirmed_count=${matched.size}）。"
            )
        }
        val allowed = mutableListOf<String>()
        val blocked = mutableListOf<BlockedDismiss>()
        for (item in matched) {
            val block = NotificationDecisionPolicy.singleBlock(item, reasonLookup(item))
            if (block == null) allowed.add(item.notification.id) else blocked.add(BlockedDismiss(item.notification.id, block))
        }
        val message = if (blocked.isEmpty()) {
            "已清除 ${allowed.size} 条匹配 $target 的通知，当前没有剩余匹配项。"
        } else {
            "已清除 ${allowed.size} 条；仍有 ${blocked.size} 条未清除（${blocked.map { it.reason }.distinct().joinToString("、")}），未清空。"
        }
        return ClearGateResult(
            requiresConfirmation = false,
            allowedIds = allowed,
            blocked = blocked,
            target = target,
            matchedCount = matched.size,
            message = message
        )
    }
}
