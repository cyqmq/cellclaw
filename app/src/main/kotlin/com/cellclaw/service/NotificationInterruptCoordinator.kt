package com.cellclaw.service

import android.util.Log
import com.cellclaw.agent.AgentLoop
import com.cellclaw.config.AppConfig
import com.cellclaw.crash.Breadcrumbs
import com.cellclaw.notifications.BatchClearRequest
import com.cellclaw.notifications.CapturedNotification
import com.cellclaw.notifications.ClearGateResult
import com.cellclaw.notifications.EvidenceSearcher
import com.cellclaw.notifications.FeedbackLearning
import com.cellclaw.notifications.FeedbackVote
import com.cellclaw.notifications.InterruptAction
import com.cellclaw.notifications.InterruptDecisionLog
import com.cellclaw.notifications.InterruptDecisionRecord
import com.cellclaw.notifications.InterruptEngine
import com.cellclaw.notifications.InterruptionState
import com.cellclaw.notifications.NotificationBatcher
import com.cellclaw.notifications.NotificationClearGate
import com.cellclaw.notifications.NotificationDecisionPolicy
import com.cellclaw.notifications.NotificationDigest
import com.cellclaw.notifications.NotificationIngressFilter
import com.cellclaw.notifications.NotificationStore
import com.cellclaw.notifications.SerpApiSearcher
import com.cellclaw.notifications.StoredNotification
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * 通知中断总协调器：采集入库 → 触发类通知批量交给助手 → 证据核验 → 替换/静默/保留原通知 → 反馈学习。
 * 进程内单例；所有内容仅在内存中流转，不落盘。
 */
@Singleton
class NotificationInterruptCoordinator @Inject constructor(
    @ApplicationContext private val context: android.content.Context,
    private val appConfig: AppConfig,
    val store: NotificationStore,
    val decisionLog: InterruptDecisionLog,
    val feedback: FeedbackLearning,
    private val serpApi: SerpApiSearcher,
    private val notifier: InterruptNotifier,
    private val agentLoopProvider: Provider<AgentLoop>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val postedIds = ConcurrentHashMap<String, Int>()

    private val batcher: NotificationBatcher by lazy {
        NotificationBatcher(
            scope = scope,
            onDropped = { batch, error ->
                Log.w(TAG, "Dropped batched notifications: count=${batch.size} reason=${error.javaClass.simpleName}")
            },
            handler = { batch -> deliverBatch(batch) }
        )
    }

    fun ingressReject(packageName: String): String? = NotificationIngressFilter.rejectReason(
        packageName = packageName,
        ownPackage = context.packageName,
        blocklist = NotificationIngressFilter.parseList(appConfig.notificationBlocklist),
        allowlist = NotificationIngressFilter.parseList(appConfig.notificationAllowlist)
    )

    fun onCaptured(notification: CapturedNotification) {
        Breadcrumbs.add("notif.capture pkg=${notification.packageName} level=${notification.importance.wire}")
        store.add(notification)
        if (notification.packageName in CellClawNotificationListener.triggerApps) {
            batcher.submit(notification)
        }
        scope.launch { decideAndDeliver(notification) }
    }

    fun onRemoved(packageName: String, key: String) {
        if (key.isBlank()) return
        store.markOpened(CapturedNotification.makeId(packageName, key, 0L))
    }

    fun markOpened(notificationIds: Collection<String>): Int {
        var marked = 0
        for (id in notificationIds) {
            if (store.markOpened(id)) marked++
        }
        return marked
    }

    fun markOpenedByNotificationId(notificationId: String) {
        if (notificationId.isBlank()) return
        store.markOpened(notificationId)
        postedIds.remove(notificationId)?.let { notifier.cancelInterruption(it) }
    }

    fun recordFeedback(decisionId: String, vote: FeedbackVote): InterruptDecisionRecord? {
        val record = decisionLog.find(decisionId) ?: return null
        feedback.record(record.planType, vote)
        val updated = decisionLog.setFeedback(decisionId, vote)
        when {
            vote == FeedbackVote.REMIND && record.action == InterruptAction.QUIET -> notifier.postReminder(record)
            vote == FeedbackVote.QUIET -> postedIds.remove(record.notificationId)?.let { notifier.cancelInterruption(it) }
        }
        return updated
    }

    fun reasonOf(stored: StoredNotification) =
        NotificationDecisionPolicy.reasonOf(stored, decisionLog.findByNotification(stored.notification.id))

    fun dismissSingle(id: String): Pair<ClearGateResult, Int> {
        val stored = store.find(id)
            ?: return ClearGateResult(false, target = id, message = "通知不在内存环中（可能已过期或未被采集）") to 0
        val gate = NotificationClearGate.planSingle(stored, reasonOf(stored))
        return gate to applyDismiss(gate)
    }

    fun dismissBatch(request: BatchClearRequest): Pair<ClearGateResult, Int> {
        val gate = NotificationClearGate.planBatch(
            items = store.all(),
            reasonLookup = { reasonOf(it) },
            request = request
        )
        return gate to applyDismiss(gate)
    }

    fun applyDismiss(gate: ClearGateResult): Int {
        if (gate.allowedIds.isEmpty()) return 0
        val cleared = store.remove(gate.allowedIds)
        gate.allowedIds.forEach { id -> postedIds.remove(id)?.let { notifier.cancelInterruption(it) } }
        return cleared
    }

    private suspend fun decideAndDeliver(notification: CapturedNotification) {
        try {
            val evidenceEnabled = appConfig.notificationEvidenceEnabled
            val searcher: EvidenceSearcher? = if (evidenceEnabled && serpApi.isConfigured()) serpApi else null
            val engine = InterruptEngine(
                searcher = searcher,
                feedback = feedback,
                log = decisionLog,
                clock = System::currentTimeMillis
            )
            val record = engine.decide(notification, evidenceEnabled = evidenceEnabled)
            Breadcrumbs.add("notif.decision action=${record.action.wire} code=${record.reasonCode}")
            when (record.action) {
                InterruptAction.REPLACED -> {
                    store.markState(notification.id, InterruptionState.REPLACED, record.id, record.summary)
                    store.emitDelivered(notification)
                    postedIds[notification.id] = notifier.postReplacement(record)
                }
                InterruptAction.QUIET -> {
                    store.markState(notification.id, InterruptionState.QUIETED, record.id, record.reason)
                    notifier.postQuietRecap(store.quieted(), decisionLog.reviewRecommended())
                }
                InterruptAction.DELIVER_ORIGINAL -> {
                    store.markState(notification.id, InterruptionState.DELIVERED, record.id)
                    store.emitDelivered(notification)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 失败兜底：保留原通知，绝不因评估失败而压制
            Log.w(TAG, "Interrupt decision failed, delivering original: ${e.javaClass.simpleName}")
            store.markState(notification.id, InterruptionState.DELIVERED)
            store.emitDelivered(notification)
        }
    }

    private suspend fun deliverBatch(batch: List<CapturedNotification>) {
        val agent = agentLoopProvider.get()
        val digest = NotificationDigest.digest(batch).render()
        if (!agent.submitExternalTriggerIfIdle(source = "notifications", text = digest)) {
            throw IllegalStateException("agent_busy")
        }
    }

    companion object {
        private const val TAG = "NotifCoordinator"
    }
}
