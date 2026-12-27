package com.cellclaw.update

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
import com.cellclaw.crash.Breadcrumbs
import com.cellclaw.ui.MainActivity
import com.cellclaw.update.UpdateChecker.UpdateInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** 更新流程的界面状态，由 UpdateManager 驱动，MainActivity / AboutScreen 订阅。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(
        val info: UpdateInfo,
        val progress: Int? = null,
        val sourceLabel: String? = null
    ) : UpdateState
    data class Ready(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateState
}

/**
 * 应用内更新：检查 GitHub Releases -> 应用内 OkHttp 下载（多源镜像自动换源 + 分片并发 + 完整性门禁）
 * -> 签名校验 -> 拉起安装器。
 * - 下载前按两轮测速（2.2s 快筛 + 7s 复测）延迟排序镜像，逐源尝试并自动换下一个，末位兜底直连 GitHub
 * - 只写 `<名称>.<任务ID>.part`，交付层完整性校验（PK 魔数 / zip EOCD / 逐条 CRC / GitHub sha256）通过且 fsync 后才 rename
 * - 签名校验保留为最终屏障；前台完成由弹窗提示，后台完成发「点击安装」通知，绝不自动安装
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

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mirrorProber = MirrorProber()
    private val downloader = UpdateDownloader()
    private val directoryClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile private var downloadJob: Job? = null
    @Volatile private var downloadingVersion: String? = null
    @Volatile private var lastProgressPercent: Int = -1
    @Volatile private var lastProgressNotifyAt: Long = 0L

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

    // ── 镜像测速 / 一键抓取推荐源 ─────────────────────────────────────────

    /** 当前指定源（`direct` 或镜像 origin）；自动模式或配置无效时返回 null。 */
    fun fixedSourceOrigin(): String? =
        UpdateSourceSelection.fixedOrigin(appConfig.updateSourceMode, appConfig.updateSourceOrigin)

    /** 切回自动模式：下载前测速并按延迟逐源尝试、校验失败自动换源。 */
    fun setAutoSource() {
        appConfig.updateSourceMode = MirrorDefaults.SOURCE_MODE_AUTO
    }

    /** 设为指定来源；返回 false 表示地址无效（保持原设置不变）。 */
    fun setFixedSource(origin: String): Boolean {
        val normalized = UpdateSourceSelection.normalizeFixed(origin) ?: return false
        appConfig.updateSourceOrigin = normalized
        appConfig.updateSourceMode = MirrorDefaults.SOURCE_MODE_FIXED
        return true
    }

    /** 可供指定的镜像来源：已测速缓存的镜像 + 内置镜像（按 host 去重，保持顺序）。 */
    fun availableSourceOrigins(): List<String> {
        val cached = loadCachedMirrors().map { it.origin }
        val fixed = fixedSourceOrigin()?.takeIf { it != MirrorDefaults.DIRECT_SOURCE }?.let { listOf(it) }.orEmpty()
        val seen = mutableSetOf<String>()
        return (fixed + cached + MirrorDefaults.BUILTIN_ORIGINS)
            .mapNotNull { MirrorNormalizer.normalizeOrigin(it) }
            .filter { seen.add(it) }
    }

    /** 设置页展示的当前下载源摘要。 */
    fun mirrorSummary(): String {
        val fixed = fixedSourceOrigin()
        if (fixed != null) {
            return if (fixed == MirrorDefaults.DIRECT_SOURCE) {
                "手动指定：直连 GitHub（仅使用该来源）"
            } else {
                "手动指定：${MirrorNormalizer.displayName(fixed)}（仅使用该来源，失败不自动换源）"
            }
        }
        val cached = loadCachedMirrors()
        return if (cached.isEmpty()) {
            "自动选择：内置 ${MirrorDefaults.BUILTIN_ORIGINS.size} 个下载源 + GitHub 兜底，下载前自动测速"
        } else {
            val top = cached.take(4).joinToString("、") { "${MirrorNormalizer.displayName(it.origin)} ${it.latencyMs}ms" }
            val more = if (cached.size > 4) " 等 ${cached.size} 个" else ""
            "按速度排序：$top$more；失败自动换下一个，最后直连 GitHub"
        }
    }

    /**
     * 一键抓取推荐源（git.hiwiki.org/zh-CN/mirrors）并做两轮分级测速：
     * 2.2s 快筛（最多 66 候选）→ 7s 复测（前 12 名）→ 按延迟保存有效镜像。
     * 返回多行中文摘要供设置页展示。
     */
    suspend fun refreshMirrors(): String = withContext(Dispatchers.IO) {
        val apkUrl = currentProbeApkUrl()
            ?: return@withContext "无法获取安装包地址：请检查网络后先点一次「检查更新」，再回来抓取推荐源"
        val fetched = runCatching { fetchDirectoryText() }
        val parsed = MirrorListParser.extractOrigins(fetched.getOrNull().orEmpty())
        val candidates = (MirrorDefaults.BUILTIN_ORIGINS + parsed)
            .mapNotNull { MirrorNormalizer.normalizeOrigin(it) }
            .distinct()
        val report = mirrorProber.twoStage(candidates, apkUrl)
        if (report.results.isNotEmpty()) saveMirrorCache(report.results)
        val dirLine = if (fetched.isSuccess) {
            "推荐源清单：解析到 ${parsed.size} 个候选（${MirrorDefaults.DIRECTORY_URL}）"
        } else {
            "推荐源清单抓取失败（${fetched.exceptionOrNull()?.message?.take(40) ?: "网络错误"}），仅测内置 ${MirrorDefaults.BUILTIN_ORIGINS.size} 个"
        }
        val orderLine = if (report.results.isEmpty()) {
            "当前顺序：无可用镜像，下载将直连 GitHub"
        } else {
            "当前顺序（按延迟）：\n" + report.results.joinToString("\n") { "· ${it.host}  ${it.latencyMs}ms" }
        }
        buildString {
            appendLine(dirLine)
            appendLine("快筛（2.2s）通过 ${report.quickPassed}/${report.quickCandidates} 个；复测（7s）保留 ${report.results.size} 个")
            append(orderLine)
        }.trim()
    }

    private fun loadCachedMirrors(): List<MirrorEndpoint> =
        runCatching { json.decodeFromString<List<MirrorEndpoint>>(appConfig.updateMirrorsJson) }
            .getOrDefault(emptyList())
            .filter { MirrorNormalizer.normalizeOrigin(it.origin) != null }

    private fun saveMirrorCache(results: List<MirrorProbeResult>) {
        val endpoints = results.take(MirrorDefaults.MAX_RETAINED_MIRRORS).map { MirrorEndpoint(it.origin, it.latencyMs) }
        appConfig.updateMirrorsJson = json.encodeToString(endpoints)
        appConfig.updateMirrorsAt = System.currentTimeMillis()
    }

    private fun fetchDirectoryText(): String {
        val request = Request.Builder()
            .url(MirrorDefaults.DIRECTORY_URL)
            .header("User-Agent", MirrorDefaults.USER_AGENT)
            .header("Accept", "application/json, text/html;q=0.9, */*;q=0.5")
            .get()
            .build()
        directoryClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("清单为空")
            return body.take(2 * 1024 * 1024)
        }
    }

    private suspend fun currentProbeApkUrl(): String? {
        val fromState = when (val s = _state.value) {
            is UpdateState.Available -> s.info.apkUrl
            is UpdateState.Downloading -> s.info.apkUrl
            is UpdateState.Ready -> s.info.apkUrl
            is UpdateState.Failed -> s.info?.apkUrl
            else -> null
        }
        if (!fromState.isNullOrBlank()) return fromState
        storedInfo()?.apkUrl?.takeIf { it.isNotBlank() }?.let { return it }
        return runCatching { updateChecker.check()?.apkUrl }.getOrNull()
    }

    /**
     * 解析下载候选：
     * - 指定来源：只用所选镜像（失败不换源）或只直连 GitHub；
     * - 自动模式：缓存新鲜则直接用；否则对「已缓存 + 内置」源做两轮测速并按延迟排序，末位始终直连 GitHub。
     */
    private suspend fun resolveDownloadCandidates(apkUrl: String, onProbing: (String) -> Unit): List<UpdateDownloadCandidate> {
        if (!MirrorNormalizer.shouldMirror(apkUrl)) return MirrorNormalizer.buildCandidates(apkUrl, emptyList())
        if (fixedSourceOrigin() != null) {
            return UpdateSourceSelection.buildCandidates(
                apkUrl, appConfig.updateSourceMode, appConfig.updateSourceOrigin, emptyList()
            )
        }
        val cached = loadCachedMirrors()
        val cacheAge = System.currentTimeMillis() - appConfig.updateMirrorsAt
        val fresh = cached.isNotEmpty() && appConfig.updateMirrorsAt > 0L && cacheAge in 0..MirrorDefaults.MIRROR_CACHE_TTL_MS
        if (fresh) return MirrorNormalizer.buildCandidates(apkUrl, cached.map { it.origin })
        val base = (cached.map { it.origin } + MirrorDefaults.BUILTIN_ORIGINS)
            .mapNotNull { MirrorNormalizer.normalizeOrigin(it) }
            .distinct()
        onProbing("正在测速镜像源…")
        val report = runCatching { mirrorProber.twoStage(base, apkUrl) }.getOrNull()
        if (report != null && report.results.isNotEmpty()) {
            saveMirrorCache(report.results)
            return MirrorNormalizer.buildCandidates(apkUrl, report.results.map { it.origin })
        }
        // 测速全失败（可能整体网络抖动）：仍按内置顺序逐源尝试，失败会自动换下一个并兜底直连
        return MirrorNormalizer.buildCandidates(apkUrl, base)
    }

    // ── 下载 ──────────────────────────────────────────────────────────────

    /** 用户确认「更新」：应用内下载（多源自动换源 + 分片并发 + 完整性门禁）。 */
    fun startDownload(info: UpdateInfo) {
        val url = info.apkUrl
        if (url.isNullOrBlank() || !url.startsWith("https://")) {
            _state.value = UpdateState.Failed("该版本没有可用的安装包，请稍后在 GitHub 查看更新", info)
            return
        }
        // 同一版本：已下载完成且文件存在直接复用；正在下载同一版本则不重复启动
        if (info.version == appConfig.updateVersion && appConfig.updateReady) {
            val file = storedFile()
            if (file != null && file.exists()) {
                _state.value = UpdateState.Ready(info)
                return
            }
        }
        if (downloadingVersion == info.version && downloadJob?.isActive == true) return
        downloadJob?.cancel()
        cleanupPreviousDownload()
        downloadJob = scope.launch {
            performDownload(info, url)
        }
    }

    private suspend fun performDownload(info: UpdateInfo, url: String) {
        val myJob = kotlin.coroutines.coroutineContext[Job]
        val fileName = "CellClaw-v${info.version}.apk"
        val finalFile = storedFile(fileName)
        if (finalFile == null) {
            _state.value = UpdateState.Failed("无法创建下载目录，请检查存储空间", info)
            return
        }
        downloadingVersion = info.version
        lastProgressPercent = -1
        lastProgressNotifyAt = 0L
        runCatching { if (finalFile.exists()) finalFile.delete() }
        cleanupPartFiles(finalFile)
        // 下载前记录版本信息与 GitHub digest（如提供）与声明大小；updateReady 只在完整性 + 签名校验都通过后才置 true
        appConfig.updateVersion = info.version
        appConfig.updateTag = info.tag
        appConfig.updateReleaseUrl = info.releaseUrl
        appConfig.updateApkUrl = url
        appConfig.updateFileName = fileName
        appConfig.updateSha256 = info.apkSha256.orEmpty()
        appConfig.updateAssetSize = info.assetSize
        appConfig.updateDownloadId = -1L
        appConfig.updateReady = false
        appConfig.lastUpdateNotifiedTag = ""
        _state.value = UpdateState.Downloading(info, null, "选择下载源…")
        val failures = mutableListOf<String>()
        try {
            val candidates = resolveDownloadCandidates(url) { label ->
                _state.value = UpdateState.Downloading(info, null, label)
            }
            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                lastProgressPercent = -1
                _state.value = UpdateState.Downloading(info, 0, candidate.name)
                val result = downloader.attempt(candidate.url, finalFile, info.assetSize, info.apkSha256) { done, total ->
                    val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else null
                    if (percent != lastProgressPercent) {
                        lastProgressPercent = percent ?: -1
                        _state.value = UpdateState.Downloading(info, percent, candidate.name)
                    }
                    notifyDownloadProgress(info, percent, candidate.name)
                }
                if (!result.success) {
                    failures += "${candidate.name}：${result.reason ?: "下载失败"}"
                    Breadcrumbs.add("update.source.fail ${candidate.name}")
                    continue
                }
                val file = result.file ?: finalFile
                // 最终签名屏障：包名、versionCode、签名证书与当前安装一致（交付层校验已在 rename 前完成）
                if (!verifyApk(file)) {
                    runCatching { file.delete() }
                    failures += "${candidate.name}：安装包签名或版本校验未通过"
                    continue
                }
                appConfig.updateReady = true
                appConfig.updateDownloadId = -1L
                appConfig.lastUpdateNotifiedTag = info.tag
                _state.value = UpdateState.Ready(info)
                cancelUpdateNotification()
                if (!appInForeground) {
                    // 后台完成：发「点击安装」通知；前台完成由弹窗提示，绝不自动安装
                    postInstallNotification(info)
                }
                return
            }
            val fixed = fixedSourceOrigin()
            val detail = buildString {
                if (fixed != null) {
                    append("指定下载源（${UpdateSourceSelection.displayLabel(fixed)}）下载失败：")
                } else {
                    append("所有下载源均失败（已尝试 ${candidates.size} 个，含直连 GitHub）：")
                }
                failures.forEach { append("\n• ").append(it.take(120)) }
                if (fixed != null) append("\n可在 设置 → 高级 → 更新下载源 改回「自动选择」")
            }
            failAllSources(info, detail)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failAllSources(info, "下载失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (downloadJob === myJob && downloadingVersion == info.version) downloadingVersion = null
        }
    }

    private fun failAllSources(info: UpdateInfo, message: String) {
        cancelUpdateNotification()
        val name = appConfig.updateFileName.ifBlank { "CellClaw-v${info.version}.apk" }
        storedFile(name)?.let { file ->
            runCatching { if (file.exists()) file.delete() }
            cleanupPartFiles(file)
        }
        clearStoredDownload(deleteFile = false)
        _state.value = UpdateState.Failed(message, info)
        postFailureNotification(message)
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
            clearStoredDownload(deleteFile = true)
            _state.value = UpdateState.Failed("更新包不存在，请重新下载", ready.info)
            return
        }
        // 进入安装入口前再次校验签名（防止 Ready 之后文件被替换/损坏）
        if (!verifyApk(file)) {
            clearStoredDownload(deleteFile = true)
            _state.value = UpdateState.Failed("安装包校验失败，已删除，请重新下载", ready.info)
            postFailureNotification("安装包校验失败，已删除，请打开应用重试")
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
        // 本进程内正在下载：保持 Downloading 状态，不要把进行中的下载当成“被中断”
        if (downloadingVersion != null) return@withContext
        val storedVersion = appConfig.updateVersion
        if (storedVersion.isNotBlank() && !updateChecker.isNewer(storedVersion)) {
            // 已安装或版本已过时，清理残留
            clearStoredDownload(deleteFile = true)
            return@withContext
        }
        if (appConfig.updateReady) {
            val info = storedInfo()
            val file = storedFile()
            if (info != null && file != null && file.exists()) {
                _state.value = UpdateState.Ready(info)
                return@withContext
            }
            clearStoredDownload(deleteFile = true)
            return@withContext
        }
        if (storedVersion.isNotBlank()) {
            // 上次进程在下载/校验完成前被终止（正式 APK 只在完整性与签名校验通过后才 rename 出现）：
            // 清理残留并按“可更新”重新提示，由用户决定是否再次下载。
            val info = storedInfo()
            clearStoredDownload(deleteFile = true)
            if (info?.apkUrl != null && updateChecker.isNewer(info.version)) {
                if (_state.value is UpdateState.Idle || _state.value is UpdateState.UpToDate || _state.value is UpdateState.Failed) {
                    _state.value = UpdateState.Available(info)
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

    // ── 校验 ──────────────────────────────────────────────────────────────

    /** 最终签名屏障：包名一致、versionCode 更新、签名证书与当前安装一致，防中间人/错误包。 */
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
            apkUrl = apk,
            assetSize = appConfig.updateAssetSize,
            apkSha256 = appConfig.updateSha256.takeIf { it.isNotBlank() }
        )
    }

    private fun storedFile(fileName: String = appConfig.updateFileName): File? {
        val name = fileName.takeIf { it.isNotBlank() } ?: return null
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(dir, name)
    }

    /** 清理 `<name>.<taskId>.part` 形式的临时下载文件（不触碰正式 APK）。 */
    private fun cleanupPartFiles(finalFile: File) {
        val dir = finalFile.parentFile ?: return
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("${finalFile.name}.") && it.name.endsWith(".part") }
            ?.forEach { runCatching { it.delete() } }
    }

    private fun cleanupPreviousDownload() {
        val oldName = appConfig.updateFileName
        if (oldName.isNotBlank()) {
            storedFile(oldName)?.let { file ->
                if (file.exists()) file.delete()
                cleanupPartFiles(file)
            }
        }
        clearStoredDownload(deleteFile = false)
    }

    private fun clearStoredDownload(deleteFile: Boolean) {
        if (deleteFile) {
            val name = appConfig.updateFileName
            if (name.isNotBlank()) {
                storedFile(name)?.let { file ->
                    if (file.exists()) file.delete()
                    cleanupPartFiles(file)
                }
            }
        }
        appConfig.updateDownloadId = -1L
        appConfig.updateVersion = ""
        appConfig.updateTag = ""
        appConfig.updateReleaseUrl = ""
        appConfig.updateApkUrl = ""
        appConfig.updateFileName = ""
        appConfig.updateSha256 = ""
        appConfig.updateAssetSize = 0L
        appConfig.updateReady = false
    }

    private fun clearStoredUpdateIfInstalled() {
        val storedVersion = appConfig.updateVersion
        if (storedVersion.isNotBlank() && !updateChecker.isNewer(storedVersion)) {
            clearStoredDownload(deleteFile = true)
        }
    }

    // ── 通知 ─────────────────────────────────────────────────────────────

    /** 下载进度通知（静默、低优先级；约 800ms 节流，避免高频刷新通知栏）。 */
    private fun notifyDownloadProgress(info: UpdateInfo, percent: Int?, sourceLabel: String) {
        if (!updateChecker.canNotify()) return
        val now = System.currentTimeMillis()
        if (percent != 100 && now - lastProgressNotifyAt < 800L) return
        lastProgressNotifyAt = now
        val builder = NotificationCompat.Builder(context, CellClawApp.CHANNEL_UPDATE_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("正在下载 CellClaw v${info.version}")
            .setContentText(if (percent != null) "${percent}% · 来源：$sourceLabel" else "来源：$sourceLabel")
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (percent != null) builder.setProgress(100, percent, false) else builder.setProgress(0, 0, true)
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, builder.build()) }
    }

    private fun cancelUpdateNotification() {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_UPDATE) }
    }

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
        cancelUpdateNotification()
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("更新失败")
            .setContentText(message.lineSequence().firstOrNull()?.take(120).orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.take(400)))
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
