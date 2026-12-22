package com.cellclaw.service

import android.app.Notification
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
import com.cellclaw.agent.AgentLoop
import com.cellclaw.agent.AgentState
import com.cellclaw.agent.HeartbeatManager
import com.cellclaw.agent.HeartbeatState
import com.cellclaw.approval.ApprovalQueue
import com.cellclaw.service.receivers.NotificationActionReceiver
import com.cellclaw.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

@AndroidEntryPoint
class CellClawService : Service() {

    @Inject lateinit var agentLoop: AgentLoop
    @Inject lateinit var approvalQueue: ApprovalQueue
    @Inject lateinit var heartbeatManager: HeartbeatManager

    private var wakeLock: PowerManager.WakeLock? = null
    private var serviceScope: CoroutineScope? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, buildNotification("CellClaw 正在运行", AgentState.IDLE, false, HeartbeatState.STOPPED, null))
                agentLoop.loadHistory()
                observeState()
                heartbeatManager.start(wakeLock)
            }
            ACTION_STOP -> {
                heartbeatManager.stop()
                agentLoop.stop()
                serviceScope?.cancel()
                serviceScope = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_PAUSE -> {
                agentLoop.pause()
            }
            ACTION_RESUME -> {
                agentLoop.resume()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        heartbeatManager.stop()
        serviceScope?.cancel()
        serviceScope = null
        releaseWakeLock()
        super.onDestroy()
    }

    private fun observeState() {
        serviceScope?.cancel()
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        serviceScope?.launch {
            combine(
                agentLoop.state,
                approvalQueue.requests,
                heartbeatManager.state,
                heartbeatManager.activeTaskContext
            ) { agentState, requests, heartbeatState, taskContext ->
                StateSnapshot(agentState, requests, heartbeatState, taskContext)
            }.collect { snapshot ->
                val hasPending = snapshot.requests.isNotEmpty()
                val text = when (snapshot.agentState) {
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
                    AgentState.WAITING_APPROVAL -> "等待审批 (${snapshot.requests.size} 个待处理)"
                    AgentState.PAUSED -> "已暂停"
                    AgentState.ERROR -> "发生错误"
                }
                val notification = buildNotification(text, snapshot.agentState, hasPending, snapshot.heartbeatState, snapshot.taskContext)
                val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
                manager.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private data class StateSnapshot(
        val agentState: AgentState,
        val requests: List<Any>,
        val heartbeatState: HeartbeatState,
        val taskContext: String?
    )

    private fun buildNotification(text: String, state: AgentState, hasPendingApprovals: Boolean, heartbeatState: HeartbeatState, taskContext: String?): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, CellClawService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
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

        // Reply action via RemoteInput (rendered as the native inline reply field)
        val replyIntent = PendingIntent.getBroadcast(
            this, 3,
            Intent(this, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_REPLY
            },
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY)
            .setLabel("问 CellClaw...")
            .build()
        val replyAction = NotificationCompat.Action.Builder(R.drawable.ic_notification, "回复", replyIntent)
            .addRemoteInput(remoteInput)
            .build()

        // Explain Screen action
        val explainIntent = PendingIntent.getBroadcast(
            this, 4,
            Intent(this, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_SCREENSHOT_EXPLAIN
            },
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CellClawApp.CHANNEL_SERVICE)
            .setContentTitle("CellClaw")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        // MessagingStyle：原生「回复」输入体验，展开通知即可见「问 CellClaw...」输入框
        val person = Person.Builder().setName("CellClaw").build()
        builder.setStyle(
            NotificationCompat.MessagingStyle(person)
                .setConversationTitle("CellClaw")
                .addMessage(text, System.currentTimeMillis(), person)
        )

        // Android 最多显示 3 个 action —— 回复输入放第一条，保证不被截断
        builder.addAction(replyAction)

        // Android shows max 3 action buttons — prioritize by state
        if (hasPendingApprovals) {
            val approveIntent = PendingIntent.getBroadcast(
                this, 5,
                Intent(this, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_APPROVE_ALL
                },
                PendingIntent.FLAG_IMMUTABLE
            )
            val denyIntent = PendingIntent.getBroadcast(
                this, 6,
                Intent(this, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_DENY_ALL
                },
                PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "全部允许", approveIntent)
            builder.addAction(0, "全部拒绝", denyIntent)
        } else {
            builder.addAction(0, if (isPaused) "恢复" else "暂停", toggleAction)
            builder.addAction(0, "解释屏幕", explainIntent)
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
        const val NOTIFICATION_ID = 1
    }
}
