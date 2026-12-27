package com.cellclaw

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.cellclaw.BuildConfig
import com.cellclaw.crash.Breadcrumbs
import com.cellclaw.crash.CrashGuard
import com.cellclaw.mcp.McpClientManager
import com.cellclaw.memory.SemanticMemory
import com.cellclaw.service.NotificationMcpServer
import com.cellclaw.update.UpdateCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.cellclaw.update.UpdateManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import androidx.hilt.work.HiltWorkerFactory
import java.util.concurrent.TimeUnit

@HiltAndroidApp
class CellClawApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var updateManager: UpdateManager

    @Inject
    lateinit var notificationMcpServer: NotificationMcpServer

    @Inject
    lateinit var semanticMemory: SemanticMemory

    @Inject
    lateinit var mcpClientManager: McpClientManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var startedActivities = 0

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        CrashGuard.setCustomData("app_version", BuildConfig.VERSION_NAME)
        Breadcrumbs.add("app.onCreate")
        trackForeground()
        createNotificationChannels()
        CrashGuard.notifyPendingCrashIfNeeded(this)
        scheduleUpdateChecks()
        notificationMcpServer.syncWithConfig()
        appScope.launch {
            runCatching { semanticMemory.reencryptLegacyFacts() }
            runCatching { mcpClientManager.refresh() }
        }
    }

    private fun trackForeground() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                updateManager.setAppInForeground(true)
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0) updateManager.setAppInForeground(false)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun scheduleUpdateChecks() {
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "cellclaw_update_check",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS).build()
        )
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            getString(R.string.notification_channel_service),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "CellClaw 运行状态与前台通知"
            setShowBadge(false)
        }

        val approvalChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            getString(R.string.notification_channel_approvals),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "执行敏感操作前由你确认"
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            getString(R.string.notification_channel_alerts),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "更新与一般提醒"
        }

        val wakeWordChannel = NotificationChannel(
            CHANNEL_WAKE_WORD,
            getString(R.string.notification_channel_wake_word),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "唤醒词监听状态"
            setShowBadge(false)
        }

        val interruptionChannel = NotificationChannel(
            CHANNEL_INTERRUPTIONS,
            "已核验提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "证据核验后的替换通知与需要你处理的重要提醒（有声）"
        }

        val quietChannel = NotificationChannel(
            CHANNEL_QUIET_DECISIONS,
            "已静默通知汇总",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "已为你静默的通知与建议复核汇总（无声、不打扰）"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val downloadChannel = NotificationChannel(
            CHANNEL_UPDATE_DOWNLOAD,
            "更新下载进度",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "应用内更新下载进度（静默、下载完成后提示安装）"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        manager.createNotificationChannels(
            listOf(
                serviceChannel, approvalChannel, alertChannel, wakeWordChannel,
                interruptionChannel, quietChannel, downloadChannel
            )
        )
    }

    companion object {
        const val CHANNEL_SERVICE = "cellclaw_service"
        const val CHANNEL_APPROVALS = "cellclaw_approvals"
        const val CHANNEL_ALERTS = "cellclaw_alerts"
        const val CHANNEL_WAKE_WORD = "cellclaw_wake_word"
        const val CHANNEL_INTERRUPTIONS = "cellclaw_interruptions"
        const val CHANNEL_QUIET_DECISIONS = "cellclaw_quiet_decisions"
        const val CHANNEL_UPDATE_DOWNLOAD = "cellclaw_update_download"
    }
}
