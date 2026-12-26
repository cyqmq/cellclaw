package com.cellclaw.service.receivers

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.cellclaw.CellClawApp
import com.cellclaw.R
import com.cellclaw.agent.AgentLoop
import com.cellclaw.approval.ApprovalQueue
import com.cellclaw.notifications.FeedbackVote
import com.cellclaw.service.NotificationInterruptCoordinator
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.tools.ScreenCaptureTool
import com.cellclaw.tools.VisionAnalyzeTool
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class NotificationActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun agentLoop(): AgentLoop
        fun approvalQueue(): ApprovalQueue
        fun screenCaptureTool(): ScreenCaptureTool
        fun visionAnalyzeTool(): VisionAnalyzeTool
        fun notificationInterruptCoordinator(): NotificationInterruptCoordinator
    }

    override fun onReceive(context: Context, intent: Intent) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext, ReceiverEntryPoint::class.java
        )

        when (intent.action) {
            ACTION_REPLY -> handleReply(context, intent, entryPoint)
            ACTION_SCREENSHOT_EXPLAIN -> handleScreenshotExplain(context, entryPoint)
            ACTION_APPROVE_ONE -> {
                val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
                if (!requestId.isNullOrBlank()) {
                    entryPoint.approvalQueue().respond(requestId, ApprovalResult.APPROVED)
                }
            }
            ACTION_DENY_ONE -> {
                val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
                if (!requestId.isNullOrBlank()) {
                    entryPoint.approvalQueue().respond(requestId, ApprovalResult.DENIED)
                }
            }
            ACTION_INTERRUPT_FEEDBACK -> {
                val decisionId = intent.getStringExtra(EXTRA_DECISION_ID)
                val vote = FeedbackVote.fromWire(intent.getStringExtra(EXTRA_VOTE))
                if (!decisionId.isNullOrBlank() && vote != null) {
                    runCatching {
                        entryPoint.notificationInterruptCoordinator().recordFeedback(decisionId, vote)
                    }.onFailure {
                        Log.w(TAG, "Interrupt feedback failed: ${it.javaClass.simpleName}")
                    }
                }
            }
            // 通知栏不再提供「全部允许」：审批必须逐项查看参数后再确认
            ACTION_APPROVE_ALL, ACTION_DENY_ALL -> {
                Log.w(TAG, "Ignoring legacy bulk approval action: ${intent.action}")
            }
        }
    }

    private fun handleReply(context: Context, intent: Intent, entryPoint: ReceiverEntryPoint) {
        val remoteInput = RemoteInput.getResultsFromIntent(intent)
        val text = remoteInput?.getCharSequence(KEY_REPLY)?.toString()
        if (text.isNullOrBlank()) return

        Log.d(TAG, "Reply received: $text")
        entryPoint.agentLoop().submitMessage(text)
    }

    private fun handleScreenshotExplain(context: Context, entryPoint: ReceiverEntryPoint) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val screenCapture = entryPoint.screenCaptureTool()
                val visionAnalyze = entryPoint.visionAnalyzeTool()

                val captureResult = screenCapture.execute(
                    buildJsonObject { put("include_base64", false) }
                )
                if (!captureResult.success) {
                    postResultNotification(context, "截图失败: ${captureResult.error}")
                    return@launch
                }

                val filePath = captureResult.data?.let { data ->
                    (data as? kotlinx.serialization.json.JsonObject)?.get("file_path")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                }
                if (filePath == null) {
                    postResultNotification(context, "截图失败: 无文件路径")
                    return@launch
                }

                val analyzeResult = visionAnalyze.execute(buildJsonObject {
                    put("file_path", filePath)
                    put("question", "Describe what you see on the screen. What app is open? What is the user looking at?")
                })

                if (analyzeResult.success) {
                    val analysis = analyzeResult.data?.let { data ->
                        (data as? kotlinx.serialization.json.JsonObject)?.get("analysis")
                            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    } ?: "分析完成"
                    postResultNotification(context, analysis)
                } else {
                    postResultNotification(context, "分析失败：${analyzeResult.error}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot explain failed: ${e.message}")
                postResultNotification(context, "出错了：${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postResultNotification(context: Context, text: String) {
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setContentTitle("屏幕分析")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(EXPLAIN_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val TAG = "NotifActionReceiver"
        const val ACTION_REPLY = "com.cellclaw.NOTIFICATION_REPLY"
        const val ACTION_SCREENSHOT_EXPLAIN = "com.cellclaw.SCREENSHOT_EXPLAIN"
        const val ACTION_APPROVE_ONE = "com.cellclaw.APPROVE_ONE"
        const val ACTION_DENY_ONE = "com.cellclaw.DENY_ONE"
        const val ACTION_APPROVE_ALL = "com.cellclaw.APPROVE_ALL"
        const val ACTION_DENY_ALL = "com.cellclaw.DENY_ALL"
        const val ACTION_INTERRUPT_FEEDBACK = "com.cellclaw.INTERRUPT_FEEDBACK"
        const val EXTRA_DECISION_ID = "decision_id"
        const val EXTRA_VOTE = "vote"
        const val EXTRA_REQUEST_ID = "request_id"
        const val KEY_REPLY = "key_reply_text"
        const val EXPLAIN_NOTIFICATION_ID = 100
    }
}
