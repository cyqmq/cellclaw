package com.cellclaw.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.cellclaw.CellClawApp
import com.cellclaw.R
import com.cellclaw.agent.AgentEvent
import com.cellclaw.agent.AgentLoop
import com.cellclaw.agent.AgentState
import com.cellclaw.agent.HeartbeatManager
import com.cellclaw.agent.HeartbeatState
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.approval.ApprovalQueue
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.config.AppConfig
import com.cellclaw.memory.ConversationStore
import com.cellclaw.model.ModelRepository
import com.cellclaw.service.receivers.NotificationActionReceiver
import com.cellclaw.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import javax.inject.Inject

@AndroidEntryPoint
class CellClawService : Service() {

    @Inject lateinit var agentLoop: AgentLoop
    @Inject lateinit var approvalQueue: ApprovalQueue
    @Inject lateinit var heartbeatManager: HeartbeatManager
    @Inject lateinit var appConfig: AppConfig
    @Inject lateinit var conversationStore: ConversationStore
    @Inject lateinit var modelRepository: ModelRepository

    private var wakeLock: PowerManager.WakeLock? = null
    private var serviceScope: CoroutineScope? = null
    private var observersStarted = false
    private var isForeground = false
    private var historyLoaded = false

    private data class NotificationMessage(
        val text: String,
        val fromUser: Boolean,
        val timestamp: Long
    )

    private val chatMessages = ArrayDeque<NotificationMessage>()
    private var pendingAssistant: StringBuilder? = null
    private var latestSnapshot: StateSnapshot? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, buildCurrentNotification("CellClaw 正在运行"))
                isForeground = true
                agentLoop.loadHistory()
                startObserving()
                heartbeatManager.start(wakeLock)
            }
            ACTION_STOP -> {
                heartbeatManager.stop()
                agentLoop.stop()
                serviceScope?.cancel()
                serviceScope = null
                observersStarted = false
                isForeground = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_PAUSE -> {
                agentLoop.pause()
            }
            ACTION_RESUME -> {
                agentLoop.resume()
            }
            ACTION_REFRESH -> {
                val notification = buildCurrentNotification(currentStatusText())
                if (!isForeground) {
                    startForeground(NOTIFICATION_ID, notification)
                    isForeground = true
                    startObserving()
                } else {
                    notifyManager().notify(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        heartbeatManager.stop()
        serviceScope?.cancel()
        serviceScope = null
        observersStarted = false
        isForeground = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun startObserving() {
        if (observersStarted) return
        observersStarted = true
        serviceScope?.cancel()
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        // 载入最近会话，让通知栏提问在服务重启后仍能看到上下文
        serviceScope?.launch {
            if (!historyLoaded) {
                historyLoaded = true
                runCatching {
                    conversationStore.getRecentMessages(6)
                        .filter { it.role == "user" || it.role == "assistant" }
                        .forEach { row ->
                            chatMessages.addLast(
                                NotificationMessage(
                                    text = row.content.trim(),
                                    fromUser = row.role == "user",
                                    timestamp = row.timestamp
                                )
                            )
                        }
                    trimMessages()
                    publishChatNotification()
                }
            }
        }

        // 观察智能体输出，实时更新通知里的对话内容
        serviceScope?.launch {
            agentLoop.events.drop(1).collect { event -> onAgentEvent(event) }
        }

        serviceScope?.launch {
            combine(
                agentLoop.state,
                approvalQueue.requests,
                heartbeatManager.state,
                heartbeatManager.activeTaskContext
            ) { agentState, requests, heartbeatState, taskContext ->
                StateSnapshot(agentState, requests, heartbeatState, taskContext)
            }.collect { snapshot ->
                latestSnapshot = snapshot
                notifyManager().notify(NOTIFICATION_ID, buildCurrentNotification(currentStatusText(snapshot)))
            }
        }
    }

    private fun onAgentEvent(event: AgentEvent) {
        when (event) {
            is AgentEvent.UserMessage -> {
                pendingAssistant = null
                chatMessages.addLast(
                    NotificationMessage(event.text.trim(), fromUser = true, timestamp = System.currentTimeMillis())
                )
                trimMessages()
                publishChatNotification()
            }
            is AgentEvent.AssistantText -> {
                val text = event.text
                if (text.isBlank()) return
                val buffer = pendingAssistant ?: StringBuilder().also { pendingAssistant = it }
                buffer.append(text)
                val last = chatMessages.lastOrNull()
                if (last != null && !last.fromUser) {
                    chatMessages.removeLast()
                }
                chatMessages.addLast(
                    NotificationMessage(buffer.toString().trim(), fromUser = false, timestamp = System.currentTimeMillis())
                )
                trimMessages()
                publishChatNotification()
            }
            is AgentEvent.AssistantTurnComplete -> {
                pendingAssistant = null
            }
            is AgentEvent.Error -> {
                pendingAssistant = null
                chatMessages.addLast(
                    NotificationMessage(event.message, fromUser = false, timestamp = System.currentTimeMillis())
                )
                trimMessages()
                publishChatNotification()
            }
            else -> {}
        }
    }

    private fun trimMessages() {
        while (chatMessages.size > MAX_NOTIFICATION_MESSAGES) {
            chatMessages.removeFirst()
        }
    }

    private fun publishChatNotification() {
        if (!isForeground) return
        notifyManager().notify(NOTIFICATION_ID, buildCurrentNotification(currentStatusText()))
    }

    private fun notifyManager(): NotificationManager =
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private data class StateSnapshot(
        val agentState: AgentState,
        val requests: List<ApprovalRequest>,
        val heartbeatState: HeartbeatState,
        val taskContext: String?
    )

    private fun currentStatusText(snapshot: StateSnapshot? = latestSnapshot): String {
        if (snapshot == null) return "空闲"
        return when (snapshot.agentState) {
            AgentState.IDLE -> {
                when (snapshot.heartbeatState) {
                    HeartbeatState.ACTIVE -> {
                        val ctx = snapshot.taskContext
                        if (ctx != null) "监控中: $ctx" else "空闲"
                    }
                    HeartbeatState.POLLING -> "检查中..."
                    HeartbeatState.STOPPED -> "空闲"
                }
            }
            AgentState.THINKING -> "思考中..."
            AgentState.EXECUTING_TOOLS -> "正在执行工具..."
            AgentState.WAITING_APPROVAL -> "等待你确认 (${snapshot.requests.size} 项)"
            AgentState.PAUSED -> "已暂停"
            AgentState.ERROR -> "发生错误"
        }
    }

    /** 只有确实存在可用模型时才显示「待命 / 在线」；未连接模型统一显示未连接 */
    private fun hasReadyModel(): Boolean {
        val active = modelRepository.activeModel() ?: return false
        val hasUsableKey = active.providerType == "custom" || modelRepository.hasKey(active)
        return hasUsableKey && active.baseUrl.isNotBlank()
    }

    private fun buildCurrentNotification(statusText: String): Notification {
        val snapshot = latestSnapshot
        val state = snapshot?.agentState ?: AgentState.IDLE
        val pendingRequests = snapshot?.requests.orEmpty()
        val ready = hasReadyModel()
        val displayText = if (state == AgentState.IDLE) {
            when {
                !ready -> "未连接模型，连接后即可提问"
                statusText.isBlank() || statusText == "空闲" || statusText == "CellClaw 正在运行" ->
                    "待命 · 下拉通知栏即可提问"
                else -> statusText
            }
        } else {
            statusText
        }
        return buildNotification(displayText, state, pendingRequests)
    }

    private fun buildNotification(
        text: String,
        state: AgentState,
        pendingRequests: List<ApprovalRequest>
    ): Notification {
        val hasPendingApprovals = pendingRequests.isNotEmpty()
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Pause/Resume toggle
        val isPaused = state == AgentState.PAUSED
        val toggleAction = if (isPaused) {
            PendingIntent.getService(
                this, 2,
                Intent(this, CellClawService::class.java).apply { action = ACTION_RESUME },
                PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this, 2,
                Intent(this, CellClawService::class.java).apply { action = ACTION_PAUSE },
                PendingIntent.FLAG_IMMUTABLE
            )
        }

        // Explain Screen action
        val explainIntent = PendingIntent.getBroadcast(
            this, 4,
            Intent(this, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_SCREENSHOT_EXPLAIN
            },
            PendingIntent.FLAG_IMMUTABLE
        )

        val replyEnabled = appConfig.notificationReplyEnabled
        val ready = hasReadyModel()
        val builder = NotificationCompat.Builder(this, CellClawApp.CHANNEL_SERVICE)
            .setContentTitle("CellClaw")
            .setContentText(text)
            .setSubText(
                when {
                    state != AgentState.IDLE -> text
                    ready -> "后台运行 · 待命"
                    else -> "未连接模型"
                }
            )
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(android.graphics.Color.parseColor("#A9DCE8"))
            .setColorized(false)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        val pendingSummary = if (hasPendingApprovals) {
            val first = pendingRequests.first()
            if (pendingRequests.size == 1) {
                "等待确认 · ${ToolCatalog.meta(first.toolName).title}\n${first.description}"
            } else {
                "有 ${pendingRequests.size} 项操作等待你确认，点开逐项查看参数后再决定"
            }
        } else null

        if (pendingSummary != null) {
            val firstLine = pendingSummary.lineSequence().firstOrNull().orEmpty().take(80)
            builder.setContentTitle("CellClaw · 等待你确认")
                .setContentText(firstLine)
                .setSubText("${pendingRequests.size} 项待确认 · 30 秒未处理自动拒绝")
                .setStyle(NotificationCompat.BigTextStyle().bigText(pendingSummary.take(900)))
        } else if (replyEnabled) {
            // 通知栏提问：RemoteInput 直接回复，展开通知即可见「问 CellClaw…」输入框
            val replyIntent = PendingIntent.getBroadcast(
                this, 3,
                Intent(this, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_REPLY
                },
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY)
                .setLabel("问 CellClaw…")
                .setAllowFreeFormInput(true)
                .build()
            val replyAction = NotificationCompat.Action.Builder(R.drawable.ic_notification, "提问", replyIntent)
                .addRemoteInput(remoteInput)
                .build()

            val assistantPerson = Person.Builder().setName("CellClaw").build()
            val userPerson = Person.Builder().setName("我").build()
            val style = NotificationCompat.MessagingStyle(assistantPerson)
                .setConversationTitle("CellClaw")

            val messages = if (chatMessages.isEmpty()) {
                listOf(NotificationMessage(text, fromUser = false, timestamp = System.currentTimeMillis()))
            } else {
                chatMessages.toList()
            }
            for (msg in messages) {
                style.addMessage(
                    msg.text,
                    msg.timestamp,
                    if (msg.fromUser) userPerson else assistantPerson
                )
            }
            builder.setStyle(style)

            // 回复输入放第一条，保证不会被其他操作挤出通知
            builder.addAction(replyAction)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }

        // Android 最多显示 3 个 action，按状态优先排列
        if (hasPendingApprovals) {
            if (pendingRequests.size == 1) {
                // 单项审批：通知栏可直接允许/拒绝，并展示参数摘要；绝不提供盲批「全部允许」
                val req = pendingRequests.first()
                val approveIntent = PendingIntent.getBroadcast(
                    this, 5,
                    Intent(this, NotificationActionReceiver::class.java).apply {
                        action = NotificationActionReceiver.ACTION_APPROVE_ONE
                        putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, req.id)
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val denyIntent = PendingIntent.getBroadcast(
                    this, 6,
                    Intent(this, NotificationActionReceiver::class.java).apply {
                        action = NotificationActionReceiver.ACTION_DENY_ONE
                        putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, req.id)
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.addAction(0, "拒绝", denyIntent)
                builder.addAction(0, "允许", approveIntent)
            } else {
                val reviewIntent = PendingIntent.getActivity(
                    this, 5,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                // 多项审批必须逐项查看，通知栏只提供入口
                builder.addAction(0, "查看并逐项确认", reviewIntent)
            }
        } else {
            builder.addAction(0, if (isPaused) "恢复" else "暂停", toggleAction)
            if (ready) builder.addAction(0, "解释屏幕", explainIntent)
        }

        return builder.build()
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "CellClaw::AgentWakeLock"
        ).apply {
            acquire(HeartbeatManager.WAKE_LOCK_DURATION_MS) // 5 min, renewable by heartbeat
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.cellclaw.START"
        const val ACTION_STOP = "com.cellclaw.STOP"
        const val ACTION_PAUSE = "com.cellclaw.PAUSE"
        const val ACTION_RESUME = "com.cellclaw.RESUME"
        const val ACTION_REFRESH = "com.cellclaw.REFRESH"
        const val NOTIFICATION_ID = 1
        private const val MAX_NOTIFICATION_MESSAGES = 6

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
