package com.cellclaw.crash

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.cellclaw.CellClawApp
import com.cellclaw.R
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 自动重启时间戳的持久化抽象：崩溃后进程立即死亡，计数器必须跨进程存活。 */
interface RestartStampStore {
    fun load(): List<Long>
    fun save(stamps: List<Long>)
}

class InMemoryRestartStampStore : RestartStampStore {
    @Volatile private var stamps: List<Long> = emptyList()
    override fun load(): List<Long> = stamps
    override fun save(stamps: List<Long>) {
        this.stamps = stamps
    }
}

/** SharedPreferences 持久化：用 commit() 同步落盘，确保紧接着的进程死亡不会丢时间戳。 */
class SharedPrefsRestartStampStore(context: Context) : RestartStampStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    override fun load(): List<Long> =
        prefs.getString(KEY_RESTART_STAMPS, "").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }

    override fun save(stamps: List<Long>) {
        prefs.edit().putString(KEY_RESTART_STAMPS, stamps.joinToString(",")).commit()
    }

    companion object {
        private const val PREFS = "cellclaw_crash"
        private const val KEY_RESTART_STAMPS = "restart_stamps"
    }
}

/**
 * 自动重启防循环：窗口内最多重启 N 次，避免崩溃-重启死循环。
 * 时间戳通过 [store] 持久化（应用内使用 [SharedPrefsRestartStampStore]）：
 * 崩溃 → 进程死亡 → 新进程 install() 新建 policy 时仍能读到之前的重启记录，
 * 所以“启动即崩”的确定性 bug 达到上限后不会再自动重启。
 */
class CrashRestartPolicy(
    private val windowMs: Long = 120_000L,
    private val maxRestarts: Int = 3,
    private val store: RestartStampStore = InMemoryRestartStampStore()
) {
    @Synchronized
    fun allowRestart(now: Long): Boolean {
        val recent = ArrayDeque<Long>()
        store.load()
            .filter { it <= now && now - it <= windowMs }
            .sorted()
            .forEach { recent.addLast(it) }
        if (recent.size >= maxRestarts) {
            store.save(recent.toList())
            return false
        }
        recent.addLast(now)
        store.save(recent.toList())
        return true
    }
}

/**
 * 崩溃捕获核心（不依赖 Android，可单测）：
 * 写脱敏报告 → 记录回调 → 满足条件时触发一次自动重启调度。重复进入时直接忽略。
 */
class CrashCapture(
    private val store: CrashReportStore,
    private val breadcrumbProvider: () -> List<Breadcrumb> = { emptyList() },
    private val customDataProvider: () -> Map<String, String> = { emptyMap() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val autoRestartEnabled: () -> Boolean = { false },
    private val restartPolicy: CrashRestartPolicy = CrashRestartPolicy(),
    private val onAutoRestart: (() -> Unit)? = null,
    private val onReported: ((CrashReport) -> Unit)? = null
) {
    private val handling = AtomicBoolean(false)

    fun onCrash(threadName: String, throwable: Throwable): Boolean {
        if (!handling.compareAndSet(false, true)) return false
        var written = false
        try {
            val report = runCatching {
                store.writeCrash(threadName, throwable, breadcrumbProvider(), customDataProvider(), clock())
            }.getOrNull()
            if (report != null) {
                written = true
                runCatching { onReported?.invoke(report) }
                val shouldRestart = runCatching { autoRestartEnabled() }.getOrDefault(false) &&
                    restartPolicy.allowRestart(clock())
                if (shouldRestart) runCatching { onAutoRestart?.invoke() }
            }
        } finally {
            handling.set(false)
        }
        return written
    }
}

/**
 * 链到上一 handler 的 UncaughtExceptionHandler：
 * 自身处理完（写入报告、调度重启）后无条件交给上一 handler（Android 默认杀进程处理器或用户安装的
 * Crashlytics 等），保证第三方崩溃上报继续工作。
 */
class CrashUncaughtExceptionHandler(
    private val capture: CrashCapture,
    private val previous: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        runCatching { capture.onCrash(t.name, e) }
        previous?.uncaughtException(t, e)
    }
}

/**
 * 应用侧的崩溃面包屑 + crash-guard：
 * - Application.onCreate 时安装（只安装一次），并链到上一 handler
 * - 崩溃时写「线程 + 堆栈 + 面包屑 + customData」脱敏报告到 filesDir/crash_reports
 * - 下次启动：[pendingReport] 读取未确认报告，[clearReport] 清除 pending 标记，[notifyPendingCrashIfNeeded] 发后台通知
 * - auto-restart：通过 AlarmManager 1.5 秒后拉起主界面，带防崩溃循环保护，可在偏好中关闭
 */
object CrashGuard {
    private const val PREFS = "cellclaw_crash"
    private const val KEY_AUTO_RESTART = "auto_restart"
    private const val KEY_NOTIFY_ON_CRASH = "notify_on_crash"
    private const val KEY_NOTIFIED_REPORT = "notified_report"
    private const val NOTIFICATION_ID = 5_700_001
    private const val RESTART_ALARM_REQUEST = 5_700_002
    private const val EXTRA_FROM_CRASH_RESTART = "from_crash_restart"

    @Volatile private var installed = false
    @Volatile private var store: CrashReportStore? = null
    @Volatile private var appContext: Context? = null
    private val customData = ConcurrentHashMap<String, String>()

    @Synchronized
    fun install(app: Application) {
        if (installed) return
        installed = true
        appContext = app.applicationContext
        val reportStore = CrashReportStore(File(app.filesDir, "crash_reports"))
        store = reportStore
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val capture = CrashCapture(
            store = reportStore,
            breadcrumbProvider = { Breadcrumbs.snapshot() },
            customDataProvider = { customData.toMap() },
            autoRestartEnabled = { prefs.getBoolean(KEY_AUTO_RESTART, true) },
            restartPolicy = CrashRestartPolicy(store = SharedPrefsRestartStampStore(app)),
            onAutoRestart = { scheduleAutoRestart(app) }
        )
        Thread.setDefaultUncaughtExceptionHandler(CrashUncaughtExceptionHandler(capture, previous))
    }

    fun isInstalled(): Boolean = installed

    fun setCustomData(key: String, value: String) {
        val cleanKey = key.trim().take(40)
        if (cleanKey.isEmpty()) return
        if (customData.size >= 20 && !customData.containsKey(cleanKey)) return
        customData[cleanKey] = sanitizeSensitiveInfo(value).replace(Regex("\\s+"), " ").trim().take(200)
    }

    fun removeCustomData(key: String) {
        customData.remove(key)
    }

    fun clearCustomData() {
        customData.clear()
    }

    /** 最近一次尚未清除的崩溃报告（下次启动后可读取）；没有则返回 null。 */
    fun pendingReport(): CrashReport? = store?.pendingReport()

    /** 清除 pending 标记；归档报告仍按 20 份上限保留。 */
    fun clearReport() {
        store?.clearPending()
        runCatching { appContext?.let { app -> notifyManager(app).cancel(NOTIFICATION_ID) } }
    }

    /** 上次运行崩溃后的后台通知：同一份报告只通知一次，连接到带通知渠道的 Application。 */
    fun notifyPendingCrashIfNeeded(context: Context) {
        val report = pendingReport() ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_NOTIFY_ON_CRASH, true)) return
        if (prefs.getString(KEY_NOTIFIED_REPORT, "") == report.fileName) return
        val thread = report.threadName.ifBlank { "未知线程" }
        val summary = report.summaryLine.ifBlank { report.exceptionType.ifBlank { "未知异常" } }
        val text = "线程：$thread\n异常：$summary\n已保存脱敏后的崩溃报告；可在 设置 → 数据与关于 → 崩溃报告 查看。"
        val launch = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setClassName(context.packageName, "com.cellclaw.ui.MainActivity")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("CellClaw 上次运行异常退出")
            .setContentText("线程 $thread · $summary")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .build()
        val notified = runCatching {
            notifyManager(context).notify(NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
        if (notified) prefs.edit().putString(KEY_NOTIFIED_REPORT, report.fileName).apply()
    }

    fun isAutoRestartEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_RESTART, true)

    fun setAutoRestartEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_RESTART, enabled).apply()
    }

    private fun scheduleAutoRestart(app: Application) {
        runCatching {
            val launch = (app.packageManager.getLaunchIntentForPackage(app.packageName)
                ?: Intent().setClassName(app.packageName, "com.cellclaw.ui.MainActivity")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_FROM_CRASH_RESTART, true)
            }
            val pending = PendingIntent.getActivity(
                app,
                RESTART_ALARM_REQUEST,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 1_500L, pending)
        }
    }

    private fun notifyManager(context: Context): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
}
