package com.cellclaw.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
            // 自动检查更新
            if (appConfig.autoCheckUpdates) {
                lifecycleScope.launch {
                    updateChecker.check()?.let { info ->
                        if (updateChecker.isNewer(info.version)) {
                            updateChecker.notifyUpdate(info)
                        }
                    }
                }
            }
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
                                initialMessage = pendingMessage
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                onBack = { navController.popBackStack() },
                                onOpenModels = { navController.navigate("model_settings") },
                                onOpenApprovals = { navController.navigate("settings_approvals") },
                                onOpenAbout = { navController.navigate("about") }
                            )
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
                            SkillsScreen(onBack = { navController.popBackStack() })
                        }
                        composable("approvals") {
                            ApprovalScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }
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
