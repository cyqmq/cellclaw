package com.cellclaw.ui.screens

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.ui.viewmodel.SetupViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    onComplete: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel()
) {
    val selectedProvider by viewModel.selectedProvider.collectAsState()
    val selectedProfile by viewModel.selectedProfile.collectAsState()
    var apiKey by remember { mutableStateOf("") }
    var userName by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var currentStep by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("欢迎使用 CellClaw") })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LinearProgressIndicator(
                progress = { (currentStep + 1) / 4f },
                modifier = Modifier.fillMaxWidth()
            )

            when (currentStep) {
                0 -> {
                    Text(
                        "选择你的 AI 服务商",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "CellClaw 支持多家 AI 服务商。选择一个并填入你的 API 密钥。",
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Spacer(Modifier.height(8.dp))

                    // Provider selection cards
                    for (provider in viewModel.availableProviders) {
                        val isSelected = selectedProvider == provider.type
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectProvider(provider.type)
                                    apiKey = ""
                                }
                                .then(
                                    if (isSelected) Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(12.dp)
                                    ) else Modifier
                                ),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected)
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        provider.displayName,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        "默认模型: ${provider.defaultModel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    RadioButton(selected = true, onClick = null)
                                } else {
                                    RadioButton(selected = false, onClick = {
                                        viewModel.selectProvider(provider.type)
                                        apiKey = ""
                                    })
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = {
                            Text(
                                when (selectedProvider) {
                                    "anthropic" -> "Anthropic API 密钥"
                                    "openai" -> "OpenAI API 密钥"
                                    "gemini" -> "Google AI API 密钥"
                                    else -> "API 密钥"
                                }
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Key, null) },
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    if (showApiKey) Icons.Default.VisibilityOff
                                    else Icons.Default.Visibility,
                                    "Toggle visibility"
                                )
                            }
                        },
                        visualTransformation = if (showApiKey) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    val keyHint = when (selectedProvider) {
                        "anthropic" -> "以 sk-ant- 开头"
                        "openai" -> "以 sk- 开头"
                        "gemini" -> "以 AIza 开头"
                        else -> ""
                    }
                    if (keyHint.isNotEmpty()) {
                        Text(
                            keyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = {
                            viewModel.saveApiKey(selectedProvider, apiKey)
                            currentStep = 1
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = apiKey.length >= 10
                    ) {
                        Text("继续")
                    }
                }

                1 -> {
                    Text(
                        "介绍一下你自己",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "这有助于 CellClaw 个性化它的回答。",
                        style = MaterialTheme.typography.bodyLarge
                    )

                    OutlinedTextField(
                        value = userName,
                        onValueChange = { userName = it },
                        label = { Text("你的名字") },
                        leadingIcon = { Icon(Icons.Default.Person, null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Button(
                        onClick = {
                            viewModel.saveUserName(userName)
                            currentStep = 2
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("继续")
                    }

                    TextButton(
                        onClick = { currentStep = 2 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("跳过")
                    }
                }

                2 -> {
                    Text(
                        "选择自主级别",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "CellClaw 应该有多大的自由度？你可以在设置里随时更改。",
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Spacer(Modifier.height(8.dp))

                    for (profile in PermissionProfile.entries) {
                        val isSelected = selectedProfile == profile
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectProfile(profile) }
                                .then(
                                    if (isSelected) Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(12.dp)
                                    ) else Modifier
                                ),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected)
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        profile.displayName,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        profile.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    RadioButton(selected = true, onClick = null)
                                } else {
                                    RadioButton(
                                        selected = false,
                                        onClick = { viewModel.selectProfile(profile) }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = { currentStep = 3 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("继续")
                    }
                }

                3 -> {
                    val context = LocalContext.current
                    val lifecycleOwner = LocalLifecycleOwner.current

                    // Re-check permissions when user returns from settings
                    var overlayGranted by remember {
                        mutableStateOf(Settings.canDrawOverlays(context))
                    }
                    var accessibilityGranted by remember {
                        mutableStateOf(isAccessibilityEnabled(context))
                    }
                    var notifListenerGranted by remember {
                        mutableStateOf(isNotificationListenerEnabled(context))
                    }
                    DisposableEffect(lifecycleOwner) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                overlayGranted = Settings.canDrawOverlays(context)
                                accessibilityGranted = isAccessibilityEnabled(context)
                                notifListenerGranted = isNotificationListenerEnabled(context)
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    Text(
                        "权限",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "CellClaw 需要这些权限才能工作。点击每一项打开系统设置。",
                        style = MaterialTheme.typography.bodyLarge
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Overlay permission
                    PermissionRow(
                        title = "在其他应用上层显示",
                        description = "悬浮球悬浮窗所需",
                        granted = overlayGranted,
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Accessibility permission
                    PermissionRow(
                        title = "无障碍服务",
                        description = "读取屏幕和操作应用所需",
                        granted = accessibilityGranted,
                        onClick = { openAccessibilitySettings(context) }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Notification listener
                    PermissionRow(
                        title = "通知使用权",
                        description = "读取和操作通知所需",
                        granted = notifListenerGranted,
                        onClick = {
                            context.startActivity(
                                Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    val allGranted = overlayGranted && accessibilityGranted && notifListenerGranted

                    Button(
                        onClick = onComplete,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = allGranted
                    ) {
                        Text("启动 CellClaw")
                    }

                    if (!allGranted) {
                        Text(
                            "请先授予以上所有权限",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (granted)
                MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (granted) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "已授予",
                    tint = MaterialTheme.colorScheme.primary
                )
            } else {
                TextButton(onClick = onClick) { Text("授权") }
            }
        }
    }
}

private fun openAccessibilitySettings(context: android.content.Context) {
    val componentName = ComponentName(context, "com.cellclaw.service.CellClawAccessibility")

    // Try direct detail page first (AOSP API 36+), catch if OEM doesn't support it
    if (Build.VERSION.SDK_INT >= 36) {
        try {
            context.startActivity(
                Intent("android.settings.ACCESSIBILITY_DETAIL_SETTINGS").apply {
                    putExtra(Intent.EXTRA_COMPONENT_NAME, componentName.flattenToString())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            return
        } catch (_: Exception) { /* OEM doesn't support, fall through */ }
    }

    // Fallback: generic accessibility settings
    context.startActivity(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )
}

private fun isNotificationListenerEnabled(context: android.content.Context): Boolean {
    val expectedComponent = ComponentName(context, "com.cellclaw.service.CellClawNotificationListener")
    val flat = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false
    return flat.split(':').any {
        ComponentName.unflattenFromString(it) == expectedComponent
    }
}

private fun isAccessibilityEnabled(context: android.content.Context): Boolean {
    val expectedComponent = ComponentName(context, "com.cellclaw.service.CellClawAccessibility")
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabledServices.split(':').any {
        ComponentName.unflattenFromString(it) == expectedComponent
    }
}

