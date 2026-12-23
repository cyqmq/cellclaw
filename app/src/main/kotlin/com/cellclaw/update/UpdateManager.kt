package com.cellclaw.update

import android.app.DownloadManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import com.cellclaw.BuildConfig
import com.cellclaw.CellClawApp
import com.cellclaw.R
import com.cellclaw.config.AppConfig
import com.cellclaw.ui.MainActivity
import com.cellclaw.update.UpdateChecker.UpdateInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** 更新流程的界面状态，由 UpdateManager 驱动，MainActivity / AboutScreen 订阅。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo) : UpdateState
    data class Ready(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateState
}

/**
 * 应用内更新：检查 GitHub Releases -> DownloadManager 后台下载 -> 校验 APK -> 拉起安装器。
 * - 前台下载完成：直接调起系统安装器
 * - 后台下载完成：发「点击安装」通知（Android 10+ 禁止后台启动 Activity，这是唯一合法做法）
 * - 首次安装未知来源未授权：引导去「安装未知应用」设置，返回后自动继续
 */
@Singleton
class UpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig,
    private val updateChecker: UpdateChecker
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _showInstallPermissionPrompt = MutableStateFlow(false)
    val showInstallPermissionPrompt: StateFlow<Boolean> = _showInstallPermissionPrompt.asStateFlow()

    @Volatile private var appInForeground = false
    @Volatile private var checking = false
    private var awaitingInstallPermission = false

    private val downloadManager: DownloadManager
        get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    // ── 前台 / 生命周期入口 ───────────────────────────────────────────────

    /** 由 CellClawApp 的 ActivityLifecycleCallbacks 维护，供下载完成时判断前台/后台。 */
    fun setAppInForeground(foreground: Boolean) {
        appInForeground = foreground
    }

    /** 更新逻辑：只检查与提示，绝不自动下载或自动安装，由用户在弹窗里选「更新 / 忽略」。 */
    fun onAppForeground() {
        scope.launch {
            syncState()
            val current = _state.value
            if (current is UpdateState.Checking ||
                current is UpdateState.Downloading ||
                current is UpdateState.Ready
            ) return@launch
            if (!appConfig.autoCheckUpdates) return@launch
            val now = System.currentTimeMillis()
            if (now - appConfig.lastUpdateCheckAt < AUTO_CHECK_INTERVAL_MS &&
                current !is UpdateState.Failed
            ) return@launch
            checkForUpdate(manual = false)
        }
    }

    /** MainActivity.onResume：处理安装未知来源授权返回（用户已主动点过安装）。 */
    fun onHostResume() {
        scope.launch {
            if (_state.value is UpdateState.Idle) syncState()
            if (awaitingInstallPermission) {
                awaitingInstallPermission = false
                if (canInstallPackages()) {
                    _showInstallPermissionPrompt.value = false
                    installReadyInternal()
                } else {
                    _showInstallPermissionPrompt.value = true
                }
            }
        }
    }

    /** 用户点「稍后」关闭授权提示。 */
    fun dismissInstallPermissionPrompt() {
        awaitingInstallPermission = false
        _showInstallPermissionPrompt.value = false
    }

    // ── 检查 ──────────────────────────────────────────────────────────────

    /** 手动检查（About 页 / 关于与调试）：发现新版本只弹提示，不自动下载。 */
    fun manualCheck() {
        scope.launch {
            val current = _state.value
            if (current is UpdateState.Checking ||
                current is UpdateState.Downloading ||
                current is UpdateState.Ready
            ) return@launch
            syncState()
            if (_state.value is UpdateState.Checking ||
                _state.value is UpdateState.Downloading ||
                _state.value is UpdateState.Ready
            ) return@launch
            checkForUpdate(manual = true)
        }
    }

    /** 后台周期任务入口（UpdateCheckWorker）：只检查并提示，不自动下载。 */
    suspend fun checkInBackground() {
        if (!appConfig.autoCheckUpdates) return
        syncState()
        val current = _state.value
        if (current is UpdateState.Checking ||
            current is UpdateState.Downloading ||
            current is UpdateState.Ready
        ) return
        checkForUpdate(manual = false)
    }

    /** 用户选择「忽略」当前新版本：记住该版本，后续自动检查不再打扰；有更新版本时再提示。 */
    fun ignoreUpdate(info: UpdateInfo) {
        appConfig.ignoredUpdateVersion = info.version
        appConfig.pendingUpdateVersion = ""
        appConfig.pendingUpdateUrl = ""
        if (_state.value is UpdateState.Available) {
            _state.value = UpdateState.Idle
        }
    }

    private suspend fun checkForUpdate(manual: Boolean) {
        if (checking) return
        checking = true
        _state.value = UpdateState.Checking
        try {
            val info = updateChecker.check()
            appConfig.lastUpdateCheckAt = System.currentTimeMillis()
            if (info == null) {
                _state.value = UpdateState.Failed("检查更新失败，请检查网络后重试")
                return
            }
            if (!updateChecker.isNewer(info.version)) {
                clearStoredUpdateIfInstalled()
                _state.value = UpdateState.UpToDate
                return
            }
            // 自动检查遇到用户已忽略的版本：静默跳过；手动检查仍展示提示
            if (!manual && info.version == appConfig.ignoredUpdateVersion) {
                _state.value = UpdateState.Idle
                return
            }
            // 只提示，不自动下载；用户点「更新」才开始下载
            appConfig.pendingUpdateVersion = info.version
            appConfig.pendingUpdateUrl = info.apkUrl ?: info.releaseUrl
            _state.value = UpdateState.Available(info)
        } finally {
            checking = false
        }
    }

    // ── 下载 ──────────────────────────────────────────────────────────────

    /** 用户确认「后台下载」。 */
    fun startDownload(info: UpdateInfo) {
        scope.launch { startDownloadInternal(info) }
    }

    private fun startDownloadInternal(info: UpdateInfo): Boolean {
        val url = info.apkUrl
        if (url.isNullOrBlank() || !url.startsWith("https://")) {
            _state.value = UpdateState.Failed("该版本没有可用的安装包，请稍后在 GitHub 查看更新", info)
            return false
        }

        // 同一版本：已有完成/进行中的任务直接复用
        if (info.version == appConfig.updateVersion) {
            val file = storedFile()
            if (appConfig.updateReady && file != null && file.exists()) {
                _state.value = UpdateState.Ready(info)
                return true
            }
            val existingId = appConfig.updateDownloadId
            if (existingId > 0) {
                when (val st = queryDownload(existingId)) {
                    DownloadStatus.Running -> {
                        _state.value = UpdateState.Downloading(info)
                        return true
                    }
                    DownloadStatus.Successful -> {
                        finishDownload(existingId, info)
                        return true
                    }
                    DownloadStatus.Unknown, is DownloadStatus.Failed -> {
                        // 任务已失效或失败，移除后继续走新下载
                        runCatching { downloadManager.remove(existingId) }
                    }
                }
            }
        } else {
            cleanupPreviousDownload()
        }

        appConfig.pendingUpdateVersion = ""
        appConfig.pendingUpdateUrl = ""

        val fileName = "CellClaw-v${info.version}.apk"
        val dest = storedFile(fileName)
        if (dest != null && dest.exists()) dest.delete()

        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle("正在下载 CellClaw v${info.version}")
            setDescription("下载完成后会提示安装")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setMimeType(APK_MIME)
            setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(false)
        }

        return try {
            val id = downloadManager.enqueue(request)
            appConfig.updateDownloadId = id
            appConfig.updateVersion = info.version
            appConfig.updateTag = info.tag
            appConfig.updateReleaseUrl = info.releaseUrl
            appConfig.updateApkUrl = url
            appConfig.updateFileName = fileName
            appConfig.updateReady = false
            appConfig.lastUpdateNotifiedTag = ""
            _state.value = UpdateState.Downloading(info)
            true
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("无法开始下载：${e.message ?: "未知错误"}", info)
            false
        }
    }

    /** DownloadManager 完成广播入口（广播接收器 goAsync 调用）。 */
    suspend fun handleDownloadComplete(downloadId: Long) {
        val savedId = appConfig.updateDownloadId
        if (downloadId <= 0L || downloadId != savedId) return
        withContext(Dispatchers.IO) {
            val info = storedInfo() ?: return@withContext
            finishDownload(downloadId, info)
        }
    }

    private fun finishDownload(downloadId: Long, info: UpdateInfo) {
        val status = queryDownload(downloadId)
        if (status !is DownloadStatus.Successful) {
            failDownload(status, info)
            return
        }
        val file = storedFile()
        if (file == null || !file.exists()) {
            clearStoredDownload(deleteFile = true, removeDownload = true)
            _state.value = UpdateState.Failed("更新包未找到，请重新下载", info)
            postFailureNotification("更新包未找到，请打开应用重试")
            return
        }
        val valid = verifyApk(file)
        if (!valid) {
            file.delete()
            clearStoredDownload(deleteFile = false, removeDownload = true)
            _state.value = UpdateState.Failed("安装包校验失败，已删除，请重新下载", info)
            postFailureNotification("安装包校验失败，已删除，请打开应用重试")
            return
        }
        appConfig.updateReady = true
        appConfig.updateDownloadId = -1L
        appConfig.lastUpdateNotifiedTag = info.tag
        _state.value = UpdateState.Ready(info)
        if (!appInForeground) {
            // 后台完成：发「点击安装」通知，用户点击后才调起安装器
            postInstallNotification(info)
        }
        // 前台完成：由弹窗提示，用户点「立即安装」才安装，绝不自动安装
    }

    private fun failDownload(status: DownloadStatus, info: UpdateInfo) {
        val message = when (status) {
            is DownloadStatus.Failed -> downloadFailureMessage(status.reason)
            else -> "下载失败，请重试"
        }
        clearStoredDownload(deleteFile = true, removeDownload = true)
        _state.value = UpdateState.Failed(message, info)
        postFailureNotification(message)
    }

    private fun downloadFailureMessage(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "存储空间不足，无法下载更新"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "未找到可用的存储设备"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "更新包已存在，请重试"
        DownloadManager.ERROR_FILE_ERROR -> "写入更新包失败"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "下载中断，请检查网络后重试"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "下载服务器返回异常"
        DownloadManager.ERROR_UNKNOWN -> "下载失败，请重试"
        DownloadManager.ERROR_CANNOT_RESUME -> "无法续传下载，请重试"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "下载重定向过多"
        else -> "下载失败，请重试"
    }

    // ── 安装 ──────────────────────────────────────────────────────────────

    /** 用户点「立即安装」。 */
    fun installReady() {
        scope.launch {
            if (_state.value !is UpdateState.Ready) syncState()
            installReadyInternal()
        }
    }

    private fun installReadyInternal() {
        val ready = _state.value as? UpdateState.Ready ?: return
        val file = storedFile()
        if (file == null || !file.exists()) {
            clearStoredDownload(deleteFile = true, removeDownload = true)
            _state.value = UpdateState.Failed("更新包不存在，请重新下载", ready.info)
            return
        }
        if (!canInstallPackages()) {
            awaitingInstallPermission = true
            _showInstallPermissionPrompt.value = true
            openUnknownSourcesSettings()
            return
        }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = buildInstallIntent(uri)
        try {
            context.startActivity(intent)
            _showInstallPermissionPrompt.value = false
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("无法调起系统安装器：${e.message ?: "未知错误"}", ready.info)
        }
    }

    private fun buildInstallIntent(apkUri: Uri): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, APK_MIME)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            clipData = android.content.ClipData.newRawUri("apk", apkUri)
        }

    private fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true

    private fun openUnknownSourcesSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    // ── 状态恢复（进程重建） ─────────────────────────────────────────────

    private suspend fun syncState() = withContext(Dispatchers.IO) {
        val storedVersion = appConfig.updateVersion
        if (storedVersion.isNotBlank() && !updateChecker.isNewer(storedVersion)) {
            // 已安装或版本已过时，清理残留
            clearStoredDownload(deleteFile = true, removeDownload = true)
            return@withContext
        }
        if (appConfig.updateReady) {
            val info = storedInfo()
            val file = storedFile()
            if (info != null && file != null && file.exists()) {
                _state.value = UpdateState.Ready(info)
                return@withContext
            }
            clearStoredDownload(deleteFile = true, removeDownload = true)
        }
        val id = appConfig.updateDownloadId
        if (id > 0) {
            val info = storedInfo()
            when (val st = queryDownload(id)) {
                DownloadStatus.Running -> if (info != null) _state.value = UpdateState.Downloading(info)
                DownloadStatus.Successful -> if (info != null) finishDownload(id, info)
                is DownloadStatus.Failed -> if (info != null) failDownload(st, info)
                DownloadStatus.Unknown -> {
                    clearStoredDownload(deleteFile = true, removeDownload = true)
                    if (info != null) {
                        _state.value = UpdateState.Failed("下载任务已失效，请重试", info)
                    }
                }
            }
            return@withContext
        }
        // 旧版本遗留：未能通知时暂存的待更新（已忽略的版本不恢复提示）
        val pv = appConfig.pendingUpdateVersion
        if (pv.isNotBlank() && pv != appConfig.ignoredUpdateVersion && updateChecker.isNewer(pv)) {
            val url = appConfig.pendingUpdateUrl
            val info = UpdateInfo(
                version = pv,
                tag = "v$pv",
                releaseUrl = url.takeUnless { it.endsWith(".apk") } ?: "",
                apkUrl = url.takeIf { it.endsWith(".apk") }
            )
            if (_state.value is UpdateState.Idle || _state.value is UpdateState.UpToDate) {
                _state.value = UpdateState.Available(info)
            }
        }
    }

    // ── 下载查询 / 校验 ──────────────────────────────────────────────────

    private sealed interface DownloadStatus {
        data object Running : DownloadStatus
        data object Successful : DownloadStatus
        data class Failed(val reason: Int) : DownloadStatus
        data object Unknown : DownloadStatus
    }

    private fun queryDownload(id: Long): DownloadStatus {
        return try {
            val query = DownloadManager.Query().setFilterById(id)
            downloadManager.query(query)?.use { c ->
                if (!c.moveToFirst()) return DownloadStatus.Unknown
                when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED -> DownloadStatus.Running
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.Successful
                    DownloadManager.STATUS_FAILED -> DownloadStatus.Failed(
                        c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    )
                    else -> DownloadStatus.Unknown
                }
            } ?: DownloadStatus.Unknown
        } catch (_: Exception) {
            DownloadStatus.Unknown
        }
    }

    /** 校验 APK：包名一致、versionCode 更新、签名与当前安装一致，防中间人/错误包。 */
    private fun verifyApk(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        return runCatching {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return@runCatching false
            if (archive.packageName != context.packageName) return@runCatching false
            val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archive.longVersionCode
            } else {
                @Suppress("DEPRECATION") archive.versionCode.toLong()
            }
            if (archiveCode <= BuildConfig.VERSION_CODE.toLong()) return@runCatching false

            val self = pm.getPackageInfo(context.packageName, flags)
            val remoteCerts = certDigests(archive)
            val selfCerts = certDigests(self)
            remoteCerts.isNotEmpty() && selfCerts.any { it in remoteCerts }
        }.getOrDefault(false)
    }

    private fun certDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION") info.signatures
        }
        return signatures?.mapNotNull { sig ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }?.toSet().orEmpty()
    }

    // ── 持久化辅助 ───────────────────────────────────────────────────────

    private fun storedInfo(): UpdateInfo? {
        val version = appConfig.updateVersion.takeIf { it.isNotBlank() }
            ?: appConfig.pendingUpdateVersion.takeIf { it.isNotBlank() }
            ?: return null
        val apk = appConfig.updateApkUrl.takeIf { it.isNotBlank() }
            ?: appConfig.pendingUpdateUrl.takeIf { it.endsWith(".apk") }
        val release = appConfig.updateReleaseUrl.takeIf { it.isNotBlank() }
            ?: appConfig.pendingUpdateUrl.takeUnless { it.endsWith(".apk") }.orEmpty()
        return UpdateInfo(
            version = version,
            tag = appConfig.updateTag.takeIf { it.isNotBlank() } ?: "v$version",
            releaseUrl = release,
            apkUrl = apk
        )
    }

    private fun storedFile(fileName: String = appConfig.updateFileName): File? {
        val name = fileName.takeIf { it.isNotBlank() } ?: return null
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(dir, name)
    }

    private fun cleanupPreviousDownload() {
        val oldId = appConfig.updateDownloadId
        if (oldId > 0) {
            runCatching { downloadManager.remove(oldId) }
        }
        val oldName = appConfig.updateFileName
        if (oldName.isNotBlank()) {
            storedFile(oldName)?.let { if (it.exists()) it.delete() }
        }
        clearStoredDownload(deleteFile = false, removeDownload = true)
    }

    private fun clearStoredDownload(deleteFile: Boolean, removeDownload: Boolean) {
        if (removeDownload) {
            val id = appConfig.updateDownloadId
            if (id > 0) runCatching { downloadManager.remove(id) }
        }
        if (deleteFile) {
            val name = appConfig.updateFileName
            if (name.isNotBlank()) {
                storedFile(name)?.let { if (it.exists()) it.delete() }
            }
        }
        appConfig.updateDownloadId = -1L
        appConfig.updateVersion = ""
        appConfig.updateTag = ""
        appConfig.updateReleaseUrl = ""
        appConfig.updateApkUrl = ""
        appConfig.updateFileName = ""
        appConfig.updateReady = false
    }

    private fun clearStoredUpdateIfInstalled() {
        val storedVersion = appConfig.updateVersion
        if (storedVersion.isNotBlank() && !updateChecker.isNewer(storedVersion)) {
            clearStoredDownload(deleteFile = true, removeDownload = true)
        }
    }

    // ── 通知 ─────────────────────────────────────────────────────────────

    private fun postInstallNotification(info: UpdateInfo) {
        if (!updateChecker.canNotify()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_INSTALL_UPDATE, true)
        }
        val pi = PendingIntent.getActivity(
            context,
            REQUEST_CODE_INSTALL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("CellClaw v${info.version} 已下载完成")
            .setContentText("点击安装新版本")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, notification)
        }
    }

    private fun postFailureNotification(message: String) {
        if (!appInForeground || !updateChecker.canNotify()) return
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("更新失败")
            .setContentText(message)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID_UPDATE, notification)
        }
    }

    companion object {
        const val EXTRA_INSTALL_UPDATE = "com.cellclaw.INSTALL_UPDATE"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val NOTIFICATION_ID_UPDATE = 1002
        private const val REQUEST_CODE_INSTALL = 2002
        private const val AUTO_CHECK_INTERVAL_MS = 30 * 60 * 1000L
    }
}
