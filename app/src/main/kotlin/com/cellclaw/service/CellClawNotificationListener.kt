package com.cellclaw.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.cellclaw.agent.AgentLoop
import com.cellclaw.agent.AgentState
import com.cellclaw.security.Redaction
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Collections
import java.util.LinkedList

class CellClawNotificationListener : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface NotificationListenerEntryPoint {
        fun agentLoop(): AgentLoop
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Filter out our own notifications to avoid recursion
        if (sbn.packageName == packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        val rawTitle = extras.getCharSequence("android.title")?.toString().orEmpty()
        val rawText = extras.getCharSequence("android.text")?.toString().orEmpty()
        // 跳过内容为空的 group summary，避免恢复连接时无意义触发
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 &&
            rawTitle.isBlank() && rawText.isBlank()
        ) return

        val messagingHistory = runCatching {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.mapNotNull { item ->
                    (item as? android.os.Bundle)?.getCharSequence("text")?.toString()
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val captured = CapturedNotification(
            packageName = sbn.packageName,
            title = Redaction.redact(rawTitle),
            text = Redaction.redact(rawText),
            timestamp = sbn.postTime,
            key = sbn.key,
            history = messagingHistory.takeLast(5).map { Redaction.redact(it) }
        )

        synchronized(recentNotifications) {
            recentNotifications.add(0, captured)
            while (recentNotifications.size > MAX_NOTIFICATIONS) {
                recentNotifications.removeAt(recentNotifications.size - 1)
            }
        }

        Log.d(TAG, "Notification from ${sbn.packageName}: ${captured.title}")

        // Check if this app is a trigger
        if (sbn.packageName in triggerApps) {
            try {
                val entryPoint = EntryPointAccessors.fromApplication(
                    applicationContext, NotificationListenerEntryPoint::class.java
                )
                val agentLoop = entryPoint.agentLoop()
                if (agentLoop.state.value == AgentState.IDLE) {
                    // 通知内容属于第三方 DATA，绝不按用户指令直接提交，也不写入长期记忆
                    agentLoop.submitExternalTrigger(
                        source = sbn.packageName,
                        text = "${captured.title}: ${captured.text}"
                    )
                    Log.d(TAG, "Forwarded notification as external data: ${captured.title}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to trigger agent from notification: ${e.message}")
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // No-op
    }

    companion object {
        private const val TAG = "NotifListener"
        private const val MAX_NOTIFICATIONS = 50

        val recentNotifications: MutableList<CapturedNotification> =
            Collections.synchronizedList(LinkedList<CapturedNotification>())

        val triggerApps: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())
    }
}

data class CapturedNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val key: String,
    val history: List<String> = emptyList()
)
