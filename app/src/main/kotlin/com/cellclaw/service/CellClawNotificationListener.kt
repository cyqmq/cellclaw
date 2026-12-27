package com.cellclaw.service

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.cellclaw.notifications.CapturedNotification
import com.cellclaw.notifications.NotificationIngressFilter
import com.cellclaw.notifications.NotificationTriage
import com.cellclaw.security.Redaction
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Collections

class CellClawNotificationListener : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface NotificationListenerEntryPoint {
        fun notificationInterruptCoordinator(): NotificationInterruptCoordinator
    }

    private val coordinator: NotificationInterruptCoordinator by lazy {
        EntryPointAccessors.fromApplication(
            applicationContext, NotificationListenerEntryPoint::class.java
        ).notificationInterruptCoordinator()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // 连接/恢复时抑制连接前的存量通知，防止瞬间触发一串 MCP/LLM 事件
        suppressBefore = System.currentTimeMillis()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            handlePosted(sbn)
        } catch (e: Exception) {
            // 采集入口 fail-open：单条通知解析失败只记录类型，不影响监听服务继续工作
            Log.w(TAG, "Notification handling failed: ${e.javaClass.simpleName}")
        }
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        if (suppressBefore > 0 && sbn.postTime > 0 && sbn.postTime < suppressBefore) return

        // 入口拒收：自身包 / 银行 / 验证码 / 2FA / 健康 / blocklist / allowlist 在进入内存与 MCP 之前直接丢弃
        val rejected = coordinator.ingressReject(sbn.packageName)
        if (rejected != null) {
            Log.d(TAG, "Notification rejected at ingress: $rejected")
            return
        }

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val channelId = notification.channelId
        val rawTitle = extras.getCharSequence("android.title")?.toString().orEmpty()
        val rawText = extras.getCharSequence("android.text")?.toString().orEmpty()
        val isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (isGroupSummary && rawTitle.isBlank() && rawText.isBlank()) return
        val isOngoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0

        // 先脱敏 + 截断 500，再做启发式分级（纯函数、零 token、同步计算）
        val title = NotificationIngressFilter.truncate(Redaction.redact(rawTitle), MAX_TITLE_LENGTH)
        val text = NotificationIngressFilter.truncate(Redaction.redact(rawText), MAX_TEXT_LENGTH)
        val triage = NotificationTriage.triage(
            priority = notification.priority,
            category = notification.category,
            title = title,
            text = text,
            isOngoing = isOngoing
        )

        val messagingHistory = runCatching {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            raw?.mapNotNull { item ->
                (item as? android.os.Bundle)?.getCharSequence("text")?.toString()
            }.orEmpty()
        }.getOrDefault(emptyList())

        val actions = runCatching {
            notification.actions
                ?.mapIndexedNotNull { index, action ->
                    NotificationActionInfo(
                        index = index,
                        title = NotificationIngressFilter.truncate(
                            Redaction.redact(action.title?.toString().orEmpty()), 100
                        ),
                        acceptsText = action.remoteInputs?.isNotEmpty() == true
                    )
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val progress = extras.getInt(Notification.EXTRA_PROGRESS, -1).takeIf { it >= 0 }
        val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0).takeIf { it > 0 }
        val badgeNumber = notification.number.takeIf { it > 0 }
        val color = if (notification.color != 0) {
            String.format("#%06X", 0xFFFFFF and notification.color)
        } else null
        val hasPicture = extras.containsKey(Notification.EXTRA_PICTURE) ||
            extras.containsKey(Notification.EXTRA_LARGE_ICON_BIG)

        val captured = CapturedNotification(
            packageName = sbn.packageName,
            title = title,
            text = text,
            timestamp = sbn.postTime,
            key = sbn.key,
            history = messagingHistory.takeLast(10).map {
                NotificationIngressFilter.truncate(Redaction.redact(it), MAX_TEXT_LENGTH)
            },
            actions = actions,
            progress = progress,
            progressMax = progressMax,
            badgeNumber = badgeNumber,
            color = color,
            channelId = channelId,
            isGroupSummary = isGroupSummary,
            hasPicture = hasPicture,
            id = CapturedNotification.makeId(sbn.packageName, sbn.key, sbn.postTime),
            category = triage.category,
            importance = triage.importance,
            triageReason = triage.reason,
            priority = notification.priority,
            isOngoing = isOngoing
        )

        coordinator.onCaptured(captured)
        Log.d(TAG, "Captured notification: ${triage.importance.wire}/${triage.category}")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        try {
            coordinator.onRemoved(sbn.packageName, sbn.key)
        } catch (e: Exception) {
            Log.w(TAG, "onNotificationRemoved failed: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "NotifListener"
        private const val MAX_TITLE_LENGTH = 200
        private const val MAX_TEXT_LENGTH = 500

        @Volatile
        var suppressBefore: Long = 0L
            private set

        val triggerApps: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())
    }
}
