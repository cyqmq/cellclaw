package com.cellclaw.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.cellclaw.CellClawApp
import com.cellclaw.agent.AgentLoop
import com.cellclaw.agent.AgentState
import com.cellclaw.security.Redaction
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.Collections
import java.util.LinkedList

class CellClawNotificationListener : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface NotificationListenerEntryPoint {
        fun agentLoop(): AgentLoop
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // 连接/恢复时抑制连接前的存量通知，防止瞬间触发一串 MCP/LLM 事件
        suppressBefore = System.currentTimeMillis()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // 过滤自家通知与自家机制频道，避免递归
        if (sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val channelId = notification.channelId
        if (sbn.packageName == packageName && channelId in OWN_CHANNELS) return
        if (suppressBefore > 0 && sbn.postTime > 0 && sbn.postTime < suppressBefore) return

        val rawTitle = extras.getCharSequence("android.title")?.toString().orEmpty()
        val rawText = extras.getCharSequence("android.text")?.toString().orEmpty()
        val isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        // 空 group summary 跳过
        if (isGroupSummary && rawTitle.isBlank() && rawText.isBlank()) return

        val messagingHistory = runCatching {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.mapNotNull { item ->
                    (item as? android.os.Bundle)?.getCharSequence("text")?.toString()
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val actions = runCatching {
            notification.actions
                ?.mapIndexedNotNull { index, action ->
                    NotificationActionInfo(
                        index = index,
                        title = Redaction.redact(action.title?.toString().orEmpty()),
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
            title = Redaction.redact(rawTitle),
            text = Redaction.redact(rawText),
            timestamp = sbn.postTime,
            key = sbn.key,
            history = messagingHistory.takeLast(10).map { Redaction.redact(it) },
            actions = actions,
            progress = progress,
            progressMax = progressMax,
            badgeNumber = badgeNumber,
            color = color,
            channelId = channelId,
            isGroupSummary = isGroupSummary,
            hasPicture = hasPicture
        )

        synchronized(recentNotifications) {
            recentNotifications.add(0, captured)
            while (recentNotifications.size > MAX_NOTIFICATIONS) {
                recentNotifications.removeAt(recentNotifications.size - 1)
            }
        }
        notificationEvents.tryEmit(captured)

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
        private const val MAX_NOTIFICATIONS = 100

        @Volatile
        var suppressBefore: Long = 0L
            private set

        private val OWN_CHANNELS = setOf(
            CellClawApp.CHANNEL_SERVICE,
            CellClawApp.CHANNEL_APPROVALS,
            CellClawApp.CHANNEL_ALERTS,
            CellClawApp.CHANNEL_WAKE_WORD
        )

        val recentNotifications: MutableList<CapturedNotification> =
            Collections.synchronizedList(LinkedList<CapturedNotification>())

        val notificationEvents = MutableSharedFlow<CapturedNotification>(
            replay = 0,
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        val triggerApps: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())
    }
}

data class NotificationActionInfo(
    val index: Int,
    val title: String,
    val acceptsText: Boolean
)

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
    val hasPicture: Boolean = false
)
