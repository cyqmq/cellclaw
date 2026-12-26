package com.cellclaw.notifications

import kotlinx.coroutines.CancellationException
import java.util.UUID

/** 证据检索抽象；生产实现为 SerpApi，测试使用假实现。 */
fun interface EvidenceSearcher {
    suspend fun search(query: String): List<EvidenceSource>
}

/**
 * 证据验证后再打扰（interrupt-os）：
 * 1. critical 与即时通信/闹钟/来电/导航/系统/进度等类别 fail-open，直接送达
 * 2. 其余通知先做语义路由与证据计划（commerce / travel / security）
 * 3. 实时检索后判定：替换为「简洁原因 + 可检查来源」/ 静默 / 保留原通知
 * 4. 搜索或评估失败一律保留原通知，绝不因缺证据压制
 * 5. 每条决策写入审计日志（action + reason + confidence + evidence + feedback）
 */
class InterruptEngine(
    private val searcher: EvidenceSearcher?,
    private val feedback: FeedbackLearning,
    private val log: InterruptDecisionLog,
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun decide(
        notification: CapturedNotification,
        evidenceEnabled: Boolean = true
    ): InterruptDecisionRecord {
        val triage = TriageResult(notification.importance, notification.category, notification.triageReason)
        if (NotificationTriage.isFailOpen(triage)) {
            return write(
                notification, InterruptAction.DELIVER_ORIGINAL, "fail_open",
                "即时/受保护类别直接送达，不检索", 1.0
            )
        }
        val plan = EvidencePlanner.plan(triage, notification.title, notification.text)
            ?: return write(
                notification, InterruptAction.DELIVER_ORIGINAL, "no_evidence_plan",
                "非声明类通知，保留原通知", 0.0
            )
        if (!evidenceEnabled || searcher == null) {
            return write(
                notification, InterruptAction.DELIVER_ORIGINAL, "evidence_unavailable",
                "未配置证据检索，保留原通知", 0.0, planType = plan.type
            )
        }

        val sources = mutableListOf<EvidenceSource>()
        var anySuccess = false
        for (query in plan.queries.take(2)) {
            try {
                sources += searcher.search(query)
                anySuccess = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 单条查询失败继续尝试下一条；全部失败按搜索失败处理
            }
        }
        if (!anySuccess) {
            return write(
                notification, InterruptAction.DELIVER_ORIGINAL, "search_failed",
                "搜索失败，保留原通知", 0.0, planType = plan.type
            )
        }

        val deduped = sources.distinctBy { it.url }.take(6)
        val evaluation = NotificationEvidenceEvaluator.evaluate(
            plan = plan,
            results = deduped,
            quietTendency = feedback.quietTendency(plan.type)
        )
        val reviewRecommended = evaluation.action == InterruptAction.QUIET &&
            (evaluation.confidence < 0.8 || feedback.remindTendency(plan.type) > 0.1)
        return write(
            notification = notification,
            action = evaluation.action,
            reasonCode = evaluation.reasonCode,
            reason = evaluation.reason,
            confidence = evaluation.confidence,
            planType = plan.type,
            evidence = evaluation.sources,
            summary = evaluation.summary,
            reviewRecommended = reviewRecommended
        )
    }

    private fun write(
        notification: CapturedNotification,
        action: InterruptAction,
        reasonCode: String,
        reason: String,
        confidence: Double,
        planType: EvidencePlanType? = null,
        evidence: List<EvidenceSource> = emptyList(),
        summary: String? = null,
        reviewRecommended: Boolean = false
    ): InterruptDecisionRecord {
        val record = InterruptDecisionRecord(
            id = "dec_" + UUID.randomUUID().toString().take(8),
            notificationId = notification.id,
            packageName = notification.packageName,
            title = notification.title,
            text = notification.text,
            category = notification.category,
            importance = notification.importance,
            action = action,
            reasonCode = reasonCode,
            reason = reason,
            confidence = confidence,
            planType = planType,
            evidence = evidence,
            summary = summary,
            reviewRecommended = reviewRecommended,
            timestamp = clock()
        )
        log.add(record)
        return record
    }
}
