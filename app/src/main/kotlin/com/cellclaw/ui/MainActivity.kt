package com.cellclaw.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cellclaw.config.AppConfig
import com.cellclaw.BuildConfig
import com.cellclaw.provider.ProviderManager
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.ClawDialog
import com.cellclaw.ui.components.ClawIconBadge
import com.cellclaw.ui.components.ClawTonalBox
import com.cellclaw.ui.screens.*
import com.cellclaw.ui.theme.CellClawTheme
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.ThemeModeHolder
import com.cellclaw.update.UpdateManager
import com.cellclaw.update.UpdateState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var appConfig: AppConfig
    @Inject lateinit var providerManager: ProviderManager
    @Inject lateinit var updateManager: UpdateManager

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // 应用内更新不依赖应用通知权限（下载进度由系统 DownloadManager 展示）
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeModeHolder.init(this)
        ThemeModeHolder.update(appConfig.themeMode)
        handleUpdateIntent(intent)

        // Handle debug setup via adb: am start -n com.cellclaw/.ui.MainActivity
        //   --es provider "openrouter" --es api_key "sk-or-..." --es model "google/gemini-2.5-flash"
        intent?.let { handleSetupIntent(it) }

        // Start foreground service to maintain network access when backgrounded
        if (appConfig.isSetupComplete) {
            startService()
            // Start overlay if enabled and permission granted
            if (appConfig.overlayEnabled && Settings.canDrawOverlays(this)) {
                startForegroundService(Intent(this, OverlayService::class.java))
            }
            // 申请通知权限（Android 13+），审批/提醒类通知需要
            requestNotificationPermissionIfNeeded()
        }

        val pendingMessage = intent?.getStringExtra("message")

        setContent {
            val themeMode by ThemeModeHolder.mode.collectAsState()
            val accentId by ThemeModeHolder.accent.collectAsState()
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as Activity).window
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }
            CellClawTheme(themeMode = themeMode, accentId = accentId) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    val startDest = if (appConfig.isSetupComplete) "home" else "setup"

                    NavHost(navController = navController, startDestination = startDest) {
                        composable("setup") {
                            SetupScreen(
                                onStartOverlay = {
                                    if (Settings.canDrawOverlays(this@MainActivity)) {
                                        appConfig.overlayEnabled = true
                                        OverlayService.showPanel(this@MainActivity)
                                    }
                                },
                                onComplete = {
                                    appConfig.isSetupComplete = true
                                    startService()
                                    navController.navigate("home") {
                                        popUpTo("setup") { inclusive = true }
                                    }
                                }
                            )
                        }
                        composable("home") {
                            HomeShell(
                                versionName = BuildConfig.VERSION_NAME,
                                initialMessage = pendingMessage,
                                onOpenFullSettings = { navController.navigate("settings") },
                                onOpenHistory = { navController.navigate("history") },
                                onOpenSkills = { navController.navigate("skills") },
                                onOpenApprovals = { navController.navigate("approvals") },
                                onOpenToolApprovals = { navController.navigate("settings_approvals") },
                                onOpenModels = { navController.navigate("model_settings") },
                                onOpenAbout = { navController.navigate("about") },
                                onOpenProfile = { navController.navigate("profile") },
                                onOpenVoice = { navController.navigate("voice") },
                                onOpenDataSettings = { navController.navigate("data_settings") },
                                onOpenQuickStart = { navController.navigate("quickstart") }
                            )
                        }
                        composable("chat") {
                            ChatScreen(
                                onNavigateToSettings = { navController.navigate("settings") },
                                onNavigateToSkills = { navController.navigate("skills") },
                                onNavigateToApprovals = { navController.navigate("approvals") },
                                onNavigateToModels = { navController.navigate("model_settings") },
                                onNavigateToHistory = { navController.navigate("history") },
                                onNavigateToAbout = { navController.navigate("about") },
                                onNavigateToToolApprovals = { navController.navigate("settings_approvals") },
                                versionName = BuildConfig.VERSION_NAME,
                                initialMessage = pendingMessage
                            )
                        }
                        composable("history") {
                            HistoryScreen(
                                onBack = { navController.popBackStack() },
                                onNewConversation = {
                                    navController.previousBackStackEntry
                                        ?.savedStateHandle
                                        ?.set(
                                            com.cellclaw.ui.viewmodel.ChatViewModel.KEY_PENDING_CONVERSATION,
                                            com.cellclaw.ui.viewmodel.ChatViewModel.NEW_CONVERSATION
                                        )
                                    navController.popBackStack()
                                },
                                onOpenConversation = { id ->
                                    navController.previousBackStackEntry
                                        ?.savedStateHandle
                                        ?.set(
                                            com.cellclaw.ui.viewmodel.ChatViewModel.KEY_PENDING_CONVERSATION,
                                            id
                                        )
                                    navController.popBackStack()
                                }
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                onBack = { navController.popBackStack() },
                                onOpenModels = { navController.navigate("model_settings") },
                                onOpenApprovals = { navController.navigate("settings_approvals") },
                                onOpenAbout = { navController.navigate("about") },
                                onOpenOverlayCustomize = { navController.navigate("overlay_settings") },
                                onOpenProfile = { navController.navigate("profile") },
                                onOpenVoice = { navController.navigate("voice") },
                                onOpenDataSettings = { navController.navigate("data_settings") },
                                onOpenQuickStart = { navController.navigate("quickstart") },
                                onOpenSystemPermissions = {
                                    this@MainActivity.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${this@MainActivity.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            )
                        }
                        composable("profile") {
                            ProfileScreen(onBack = { navController.popBackStack() })
                        }
                        composable("voice") {
                            VoiceScreen(onBack = { navController.popBackStack() })
                        }
                        composable("data_settings") {
                            DataSettingsScreen(onBack = { navController.popBackStack() })
                        }
                        composable("quickstart") {
                            QuickStartScreen(
                                onBack = { navController.popBackStack() },
                                onOpenModels = { navController.navigate("model_settings") },
                                onOpenSettings = { navController.navigate("settings") }
                            )
                        }
                        composable("overlay_settings") {
                            OverlayCustomizeScreen(onBack = { navController.popBackStack() })
                        }
                        composable("about") {
                            AboutScreen(onBack = { navController.popBackStack() })
                        }
                        composable("settings_approvals") {
                            ApprovalSettingsScreen(onBack = { navController.popBackStack() })
                        }
                        composable("model_settings") {
                            ModelSettingsScreen(
                                onBack = { navController.popBackStack() },
                                onAddModel = { navController.navigate("model_add") },
                                onOpenModel = { id ->
                                    navController.navigate("model_edit/$id")
                                }
                            )
                        }
                        composable("model_add") {
                            AddModelScreen(
                                onBack = { navController.popBackStack() },
                                onSaved = {
                                    navController.popBackStack(
                                        "model_settings",
                                        inclusive = false
                                    )
                                }
                            )
                        }
                        composable(
                            route = "model_edit/{modelId}",
                            arguments = listOf(
                                androidx.navigation.navArgument("modelId") {
                                    type = androidx.navigation.NavType.StringType
                                }
                            )
                        ) { entry ->
                            val id = entry.arguments?.getString("modelId").orEmpty()
                            ModelEditScreen(
                                modelId = id,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("skills") {
                            SkillsScreen(
                                onBack = { navController.popBackStack() },
                                onRunSkill = { skill ->
                                    navController.previousBackStackEntry
                                        ?.savedStateHandle
                                        ?.set(
                                            com.cellclaw.ui.viewmodel.ChatViewModel.KEY_PENDING_PROMPT,
                                            com.cellclaw.skills.skillExamplePrompt(skill)
                                        )
                                    // 技能页的「试着运行」已做过真实读取/风险确认，聊天页直接提交
                                    navController.previousBackStackEntry
                                        ?.savedStateHandle
                                        ?.set(
                                            com.cellclaw.ui.viewmodel.ChatViewModel.KEY_PENDING_PROMPT_CONFIRMED,
                                            true
                                        )
                                    navController.popBackStack()
                                }
                            )
                        }
                        composable("approvals") {
                            ApprovalScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }

                // ── 应用内更新状态对话框 ─────────────────────────────────
                val updateState by updateManager.state.collectAsState()
                val showInstallPermission by updateManager.showInstallPermissionPrompt.collectAsState()
                var dismissedUpdateKey by remember { mutableStateOf<String?>(null) }

                val dialogKey = when (val s = updateState) {
                    is UpdateState.Available -> "available:${s.info.version}"
                    is UpdateState.Downloading -> "downloading:${s.info.version}"
                    is UpdateState.Ready -> "ready:${s.info.version}"
                    is UpdateState.Failed -> "failed:${s.message}:${s.info?.version}"
                    else -> null
                }

                if (dialogKey != null && dismissedUpdateKey != dialogKey) {
                    when (val s = updateState) {
                        is UpdateState.Available -> {
                            ClawDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                icon = Icons.Rounded.SystemUpdate,
                                title = "发现新版本 v${s.info.version}",
                                confirmLabel = "更新",
                                onConfirm = {
                                    dismissedUpdateKey = dialogKey
                                    updateManager.startDownload(s.info)
                                },
                                dismissLabel = "忽略",
                                onDismiss = {
                                    dismissedUpdateKey = dialogKey
                                    updateManager.ignoreUpdate(s.info)
                                },
                                text = {
                                    s.info.publishedAt?.takeIf { it.isNotBlank() }?.let { date ->
                                        Text(
                                            "发布时间：${formatReleaseDate(date)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    changelogLines(s.info.body)?.let { lines ->
                                        Text(
                                            "更新内容",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            lines.forEach { line ->
                                                Text(
                                                    "•  $line",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    UpdateApkCard(
                                        fileName = s.info.assetName ?: "CellClaw-v${s.info.version}.apk",
                                        size = s.info.assetSize
                                    )
                                }
                            )
                        }
                        is UpdateState.Downloading -> {
                            ClawDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                icon = Icons.Rounded.CloudDownload,
                                title = "正在后台下载 v${s.info.version}",
                                confirmLabel = "隐藏",
                                onConfirm = { dismissedUpdateKey = dialogKey },
                                text = {
                                    Text(
                                        "系统下载服务会在后台继续下载，通知栏可查看进度；下载并校验完成后会提示你选择安装。",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            )
                        }
                        is UpdateState.Ready -> {
                            ClawDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                icon = Icons.Rounded.CheckCircle,
                                iconTint = StatusConnected,
                                title = "新版本 v${s.info.version} 已下载",
                                confirmLabel = "立即安装",
                                onConfirm = {
                                    dismissedUpdateKey = dialogKey
                                    updateManager.installReady()
                                },
                                dismissLabel = "稍后",
                                onDismiss = { dismissedUpdateKey = dialogKey },
                                text = {
                                    Text(
                                        "已校验安装包签名。点击「立即安装」会调起系统安装器完成更新。",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            )
                        }
                        is UpdateState.Failed -> {
                            ClawDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                icon = Icons.Rounded.ErrorOutline,
                                iconTint = MaterialTheme.colorScheme.error,
                                title = "更新失败",
                                confirmLabel = if (s.info?.apkUrl != null) "重试" else "重新检查",
                                onConfirm = {
                                    dismissedUpdateKey = dialogKey
                                    if (s.info?.apkUrl != null) {
                                        updateManager.startDownload(s.info)
                                    } else {
                                        updateManager.manualCheck()
                                    }
                                },
                                dismissLabel = "关闭",
                                onDismiss = { dismissedUpdateKey = dialogKey },
                                text = {
                                    Text(s.message, style = MaterialTheme.typography.bodyMedium)
                                }
                            )
                        }
                        else -> Unit
                    }
                }

                if (showInstallPermission) {
                    ClawDialog(
                        onDismissRequest = { updateManager.dismissInstallPermissionPrompt() },
                        icon = Icons.Rounded.Security,
                        title = "需要允许安装未知应用",
                        confirmLabel = "去授权",
                        onConfirm = {
                            updateManager.dismissInstallPermissionPrompt()
                            updateManager.installReady()
                        },
                        dismissLabel = "稍后",
                        onDismiss = { updateManager.dismissInstallPermissionPrompt() },
                        text = {
                            Text(
                                "系统要求为 CellClaw 开启「安装未知应用」才能安装更新。授权后返回会自动继续安装。",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (appConfig.isSetupComplete) updateManager.onAppForeground()
    }

    override fun onResume() {
        super.onResume()
        updateManager.onHostResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateManager.EXTRA_INSTALL_UPDATE, false) == true) {
            // 通知点击进入后由 Ready 对话框让用户确认安装，不自动安装
            intent.removeExtra(UpdateManager.EXTRA_INSTALL_UPDATE)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun handleSetupIntent(intent: Intent) {
        val provider = intent.getStringExtra("provider") ?: return
        val apiKey = intent.getStringExtra("api_key") ?: return
        val model = intent.getStringExtra("model")

        providerManager.switchProvider(provider)
        providerManager.setApiKey(provider, apiKey)
        if (model != null) {
            appConfig.model = model
        }
        appConfig.isSetupComplete = true
    }

    private fun startService() {
        val intent = Intent(this, CellClawService::class.java).apply {
            action = CellClawService.ACTION_START
        }
        startForegroundService(intent)
    }
}

/** 更新弹窗里的 APK 下载卡片：图标 + 文件名 + 大小。 */
@Composable
private fun UpdateApkCard(fileName: String, size: Long) {
    ClawTonalBox(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClawIconBadge(
                icon = Icons.Rounded.CloudDownload,
                tint = MaterialTheme.colorScheme.primary,
                container = MaterialTheme.colorScheme.primaryContainer,
                size = 36.dp,
                iconSize = 18.dp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                fileName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val sizeText = formatFileSize(size)
            if (sizeText.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    sizeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    return when {
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/** GitHub ISO 时间（2026-12-23T10:00:00Z）→ 2026年12月23日。 */
private fun formatReleaseDate(iso: String): String {
    val date = iso.take(10)
    val parts = date.split("-")
    if (parts.size == 3) {
        val y = parts[0].toIntOrNull()
        val m = parts[1].toIntOrNull()
        val d = parts[2].toIntOrNull()
        if (y != null && m != null && d != null) return "${y}年${m}月${d}日"
    }
    return date
}

/** 从 Release body 提取更新要点（去 markdown 标记，最多 8 条）。 */
private fun changelogLines(body: String?): List<String>? {
    if (body.isNullOrBlank()) return null
    val lines = body.lines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .map { it.removePrefix("-").removePrefix("*").trim().trimStart('*', '-', ' ', '\t') }
        .filter { it.isNotBlank() }
        .take(8)
    return lines.takeIf { it.isNotEmpty() }
}
