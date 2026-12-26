package com.cellclaw.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.cellclaw.CellClawApp
import com.cellclaw.R
import com.cellclaw.notifications.EvidencePlanType
import com.cellclaw.notifications.FeedbackVote
import com.cellclaw.notifications.InterruptDecisionRecord
import com.cellclaw.notifications.NotificationEvidenceEvaluator
import com.cellclaw.notifications.StoredNotification
import com.cellclaw.service.receivers.NotificationActionReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 双通道通知发布：
 * - interruptions：有声，承载“已核验/安全提醒”替换通知与“应该提醒”补发
 * - quiet_decisions：静音、无角标，只做已静默通知的汇总 recap
 */
@Singleton
class InterruptNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun postReplacement(record: InterruptDecisionRecord): Int {
        val id = REPLACEMENT_BASE + (record.id.hashCode() and 0x0FFFFFFF)
        val sources = record.evidence.take(3)
        val domain = sources.firstOrNull()
            ?.let { NotificationEvidenceEvaluator.domainOf(it.url) }
            ?.ifBlank { "web" } ?: "web"
        val title = if (record.planType == EvidencePlanType.SECURITY) {
            "安全提醒 · 来源 $domain"
        } else {
            "已核验 · 来源 $domain"
        }
        val body = buildString {
            append(record.summary ?: record.reason)
            if (sources.isNotEmpty()) {
                append("\n可检查来源：")
                sources.forEach { source ->
                    val host = NotificationEvidenceEvaluator.domainOf(source.url).ifBlank { "web" }
                    append("\n· $host：${source.url}")
                    if (source.title.isNotBlank()) append("（${source.title.take(40)}）")
                }
            }
        }
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_INTERRUPTIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull()?.take(100).orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(record))
            .addAction(0, "下次安静", feedbackIntent(record.id, FeedbackVote.QUIET))
            .addAction(0, "应该提醒", feedbackIntent(record.id, FeedbackVote.REMIND))
            .build()
        runCatching { manager.notify(id, notification) }
        return id
    }

    fun postReminder(record: InterruptDecisionRecord): Int {
        val id = REMINDER_BASE + (record.id.hashCode() and 0x0FFFFFFF)
        val text = "已记下：这类通知以后更倾向提醒你。\n原通知：${record.title.take(60)}：${record.text.take(200)}"
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_INTERRUPTIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("应该提醒 · 已补发")
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(record))
            .build()
        runCatching { manager.notify(id, notification) }
        return id
    }

    fun postQuietRecap(quieted: List<StoredNotification>, review: List<InterruptDecisionRecord>) {
        if (quieted.isEmpty()) return
        val lines = quieted.take(3).map { (it.summary ?: "已静默").take(60) }
        val reviewLine = if (review.isNotEmpty()) "\n其中 ${review.size} 条建议复核" else ""
        val text = lines.joinToString("\n") + reviewLine
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_QUIET_DECISIONS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("已静默 ${quieted.size} 条通知" + if (review.isNotEmpty()) " · ${review.size} 条建议复核" else "")
            .setContentText(lines.firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openQuietRecapIntent())
            .build()
        runCatching { manager.notify(QUIET_RECAP_ID, notification) }
    }

    fun cancelInterruption(id: Int) {
        runCatching { manager.cancel(id) }
    }

    private fun feedbackIntent(decisionId: String, vote: FeedbackVote): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_INTERRUPT_FEEDBACK
            putExtra(NotificationActionReceiver.EXTRA_DECISION_ID, decisionId)
            putExtra(NotificationActionReceiver.EXTRA_VOTE, vote.wire)
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            RQ_FEEDBACK_BASE + (decisionId + vote.wire).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openAppIntent(record: InterruptDecisionRecord): PendingIntent {
        val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setPackage(context.packageName)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_INTERRUPT_NOTIFICATION_ID, record.notificationId)
            putExtra(EXTRA_INTERRUPT_DECISION_ID, record.id)
        }
        return PendingIntent.getActivity(
            context,
            RQ_OPEN_BASE + record.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openQuietRecapIntent(): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setPackage(context.packageName)
        return PendingIntent.getActivity(
            context,
            RQ_QUIET_RECAP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val EXTRA_INTERRUPT_NOTIFICATION_ID = "interrupt_notification_id"
        const val EXTRA_INTERRUPT_DECISION_ID = "interrupt_decision_id"

        private const val REPLACEMENT_BASE = 5_100_000
        private const val REMINDER_BASE = 5_200_000
        const val QUIET_RECAP_ID = 5_300_001
        private const val RQ_FEEDBACK_BASE = 5_400_000
        private const val RQ_OPEN_BASE = 5_500_000
        private const val RQ_QUIET_RECAP = 5_600_001
    }
}
