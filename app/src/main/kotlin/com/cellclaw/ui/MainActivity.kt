package com.cellclaw.ui

import android.Manifest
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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.cellclaw.ui.screens.*
import com.cellclaw.ui.theme.CellClawTheme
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

        // 前台下载完成后自动拉起安装器（只消费一次）
        lifecycleScope.launch {
            updateManager.state.collect { state ->
                if (state is UpdateState.Ready &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) {
                    updateManager.tryPendingAutoInstall()
                }
            }
        }

        setContent {
            val themeMode by ThemeModeHolder.mode.collectAsState()
            CellClawTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    val startDest = if (appConfig.isSetupComplete) "chat" else "setup"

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
                                    navController.navigate("chat") {
                                        popUpTo("setup") { inclusive = true }
                                    }
                                }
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
                                onOpenPreferences = { navController.navigate("preferences") },
                                onOpenDefaultModel = { navController.navigate("default_model") },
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
                        composable("preferences") {
                            PreferencesScreen(onBack = { navController.popBackStack() })
                        }
                        composable("default_model") {
                            DefaultModelScreen(
                                onBack = { navController.popBackStack() },
                                onOpenModels = { navController.navigate("model_settings") }
                            )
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
                            AlertDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                title = { Text("发现新版本 v${s.info.version}") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                lines.forEach { line ->
                                                    Text("•  $line", style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }
                                        UpdateApkCard(
                                            fileName = s.info.assetName ?: "CellClaw-v${s.info.version}.apk",
                                            size = s.info.assetSize
                                        )
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        dismissedUpdateKey = dialogKey
                                        updateManager.startDownload(s.info)
                                    }) { Text("后台下载") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { dismissedUpdateKey = dialogKey }) { Text("稍后") }
                                }
                            )
                        }
                        is UpdateState.Downloading -> {
                            AlertDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                title = { Text("正在后台下载 v${s.info.version}") },
                                text = { Text("系统下载服务会在后台继续下载，通知栏可查看进度；完成后会自动调起系统安装器。若应用在后台，会先发「点击安装」通知。") },
                                confirmButton = {
                                    TextButton(onClick = { dismissedUpdateKey = dialogKey }) { Text("隐藏") }
                                }
                            )
                        }
                        is UpdateState.Ready -> {
                            AlertDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                title = { Text("新版本 v${s.info.version} 已下载") },
                                text = { Text("已校验安装包签名。点击「立即安装」会调起系统安装器完成更新。") },
                                confirmButton = {
                                    TextButton(onClick = {
                                        dismissedUpdateKey = dialogKey
                                        updateManager.installReady()
                                    }) { Text("立即安装") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { dismissedUpdateKey = dialogKey }) { Text("稍后") }
                                }
                            )
                        }
                        is UpdateState.Failed -> {
                            AlertDialog(
                                onDismissRequest = { dismissedUpdateKey = dialogKey },
                                title = { Text("更新失败") },
                                text = { Text(s.message) },
                                confirmButton = {
                                    TextButton(onClick = {
                                        dismissedUpdateKey = dialogKey
                                        if (s.info?.apkUrl != null) {
                                            updateManager.startDownload(s.info)
                                        } else {
                                            updateManager.manualCheck()
                                        }
                                    }) { Text(if (s.info?.apkUrl != null) "重试" else "重新检查") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { dismissedUpdateKey = dialogKey }) { Text("关闭") }
                                }
                            )
                        }
                        else -> Unit
                    }
                }

                if (showInstallPermission) {
                    AlertDialog(
                        onDismissRequest = { updateManager.dismissInstallPermissionPrompt() },
                        title = { Text("需要允许安装未知应用") },
                        text = { Text("系统要求为 CellClaw 开启「安装未知应用」才能安装更新。授权后返回会自动继续安装。") },
                        confirmButton = {
                            TextButton(onClick = {
                                updateManager.dismissInstallPermissionPrompt()
                                updateManager.installReady()
                            }) { Text("去授权") }
                        },
                        dismissButton = {
                            TextButton(onClick = { updateManager.dismissInstallPermissionPrompt() }) { Text("稍后") }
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
            updateManager.requestInstallFromNotification()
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

/** 更新弹窗里的 APK 下载卡片：文件名 + 大小。 */
@Composable
private fun UpdateApkCard(fileName: String, size: Long) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                fileName,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            val sizeText = formatFileSize(size)
            if (sizeText.isNotEmpty()) {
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
