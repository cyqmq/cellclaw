package com.cellclaw.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cellclaw.config.AppConfig
import com.cellclaw.provider.ProviderManager
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.screens.*
import com.cellclaw.ui.theme.CellClawTheme
import com.cellclaw.update.UpdateChecker
import dagger.hilt.android.AndroidEntryPoint
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var appConfig: AppConfig
    @Inject lateinit var providerManager: ProviderManager
    @Inject lateinit var updateChecker: UpdateChecker

    private var pendingUpdate by mutableStateOf<UpdateChecker.UpdateInfo?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) checkUpdates()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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
            // 申请通知权限（Android 13+），否则更新/审批通知会被系统静默丢弃
            requestNotificationPermissionIfNeeded()
            // 自动检查更新（没有通知权限时改用应用内对话框提示）
            checkUpdates()
        }

        val pendingMessage = intent?.getStringExtra("message")

        setContent {
            CellClawTheme {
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
                                onOpenOverlayCustomize = { navController.navigate("overlay_settings") }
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

                // 无通知权限/通知未弹出时，在应用内提示更新
                pendingUpdate?.let { info ->
                    val url = info.apkUrl ?: info.releaseUrl
                    AlertDialog(
                        onDismissRequest = { pendingUpdate = null },
                        title = { Text("发现新版本 v${info.version}") },
                        text = { Text("CellClaw 新版本已发布，前往下载安装。") },
                        confirmButton = {
                            TextButton(onClick = {
                                pendingUpdate = null
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: Exception) {}
                            }) { Text("前往下载") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingUpdate = null }) { Text("稍后") }
                        }
                    )
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun checkUpdates() {
        if (!appConfig.autoCheckUpdates) return
        // 先展示上次因无法发通知而暂存的更新
        val pendingVersion = appConfig.pendingUpdateVersion
        val pendingUrl = appConfig.pendingUpdateUrl
        if (pendingVersion.isNotBlank() && pendingUrl.isNotBlank() && updateChecker.isNewer(pendingVersion)) {
            if (updateChecker.canNotify()) {
                appConfig.pendingUpdateVersion = ""
                appConfig.pendingUpdateUrl = ""
            } else {
                pendingUpdate = UpdateChecker.UpdateInfo(
                    version = pendingVersion,
                    tag = "v$pendingVersion",
                    releaseUrl = pendingUrl,
                    apkUrl = pendingUrl
                )
            }
        }
        lifecycleScope.launch {
            val info = updateChecker.check() ?: return@launch
            if (!updateChecker.isNewer(info.version)) return@launch
            val notified = updateChecker.notifyUpdate(info)
            if (!notified) {
                val url = info.apkUrl ?: info.releaseUrl
                appConfig.pendingUpdateVersion = info.version
                appConfig.pendingUpdateUrl = url
                pendingUpdate = info
            }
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
