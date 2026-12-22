package com.cellclaw.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ProviderPresets
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.viewmodel.ModelViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel
import com.cellclaw.wakeword.WakeWordService

/**
 * 一级设置页（概览）。
 * 只放高频入口与摘要，枚举、细项、专家配置下沉到二级页：
 *  - 模型接入管理 -> ModelSettingsScreen
 *  - 高级权限与工具审批 -> ApprovalSettingsScreen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenApprovals: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenOverlayCustomize: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    modelViewModel: ModelViewModel = hiltViewModel()
) {
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val userName by viewModel.userName.collectAsState()
    val autoStartOnBoot by viewModel.autoStartOnBoot.collectAsState()
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val autoSpeakResponses by viewModel.autoSpeakResponses.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val maxIterations by viewModel.maxIterations.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val autoCheckUpdates by viewModel.autoCheckUpdates.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasNotificationPermission by remember { mutableStateOf(isNotificationPermissionGranted(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var awaitingOverlayGrant by rememberSaveable { mutableStateOf(false) }
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (granted) {
            viewModel.setNotificationReplyEnabled(true)
            refreshServiceNotification(context)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = isNotificationPermissionGranted(context)
                overlayGranted = Settings.canDrawOverlays(context)
                if (awaitingOverlayGrant && overlayGranted) {
                    awaitingOverlayGrant = false
                    viewModel.setOverlayEnabled(true)
                    ContextCompat.startForegroundService(
                        context,
                        Intent(context, OverlayService::class.java)
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val modelList by modelViewModel.models.collectAsState()
    val activeModelId by modelViewModel.activeId.collectAsState()
    val activeModel = modelList.find { it.id == activeModelId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 卡片 1：AI 与模型
            SettingsCard(title = "AI 与模型") {
                if (activeModel != null) {
                    val providerName = ProviderPresets.byType(activeModel.providerType)?.displayName
                        ?: activeModel.providerType
                    Text(
                        activeModel.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Text(
                        "$providerName · ${activeModel.modelId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Text(
                        if (activeModel.tested) "已连接"
                        else "待验证",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activeModel.tested) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        "尚未配置模型",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                EntryButton(onClick = onOpenModels, text = "管理模型")
            }

            // 卡片 2：智能体与权限
            SettingsCard(title = "智能体与权限") {
                Text(
                    "当前权限模式：${permissionProfile.displayName}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    permissionProfile.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "最大迭代次数",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            viewModel.setMaxIterations((maxIterations - 1).coerceAtLeast(0))
                        }
                    ) {
                        Icon(Icons.Default.Remove, "减少")
                    }
                    Text(
                        if (maxIterations == 0) "不限" else "$maxIterations",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.widthIn(min = 48.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    IconButton(
                        onClick = {
                            viewModel.setMaxIterations((maxIterations + 1).coerceAtMost(50))
                        }
                    ) {
                        Icon(Icons.Default.Add, "增加")
                    }
                }
                Text(
                    "限制智能体最多执行的轮数，减到「不限」即不限制。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                EntryButton(onClick = onOpenApprovals, text = "高级权限与工具审批")
            }

            // 卡片 3：设备能力（高频轻量开关合并）
            SettingsCard(title = "设备能力") {
                SettingSwitchRow(
                    label = "开机自启",
                    checked = autoStartOnBoot,
                    onCheckedChange = { viewModel.setAutoStartOnBoot(it) }
                )
                SettingSwitchRow(
                    label = "悬浮球",
                    checked = overlayEnabled && overlayGranted,
                    onCheckedChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            awaitingOverlayGrant = true
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        } else if (enabled) {
                            viewModel.setOverlayEnabled(true)
                            ContextCompat.startForegroundService(
                                context,
                                Intent(context, OverlayService::class.java)
                            )
                        } else {
                            viewModel.setOverlayEnabled(false)
                            context.stopService(Intent(context, OverlayService::class.java))
                        }
                    },
                    subtitle = "半透明悬浮球 + 迷你工作台，不离开当前应用直接问",
                    showError = overlayEnabled && !overlayGranted,
                    errorText = "需要「显示在其他应用上层」权限，点击这里去授权。"
                )
                OutlinedButton(
                    onClick = onOpenOverlayCustomize,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("自定义悬浮球外观、大小与默认形态")
                }
                SettingSwitchRow(
                    label = "通知栏提问",
                    checked = notificationReplyEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            viewModel.setNotificationReplyEnabled(false)
                            refreshServiceNotification(context)
                        } else if (isNotificationPermissionGranted(context)) {
                            hasNotificationPermission = true
                            viewModel.setNotificationReplyEnabled(true)
                            refreshServiceNotification(context)
                        } else {
                            val activity = context.findActivity()
                            val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (
                                activity == null ||
                                    activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ||
                                    !askedNotificationPermission
                                )
                            if (canAsk) {
                                askedNotificationPermission = true
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openNotificationSettings(context)
                            }
                        }
                    },
                    subtitle = "通知栏常驻，直接输入问题与看回复",
                    showError = notificationReplyEnabled && !hasNotificationPermission,
                    errorText = "需要通知权限才能使用通知栏提问，点击这里去开启。",
                    onErrorClick = { openNotificationSettings(context) }
                )
                SettingSwitchRow(
                    label = "语音输入",
                    checked = voiceEnabled,
                    onCheckedChange = { viewModel.setVoiceEnabled(it) }
                )
                SettingSwitchRow(
                    label = "自动朗读回复",
                    checked = autoSpeakResponses,
                    onCheckedChange = { viewModel.setAutoSpeakResponses(it) }
                )
                SettingSwitchRow(
                    label = "唤醒词",
                    checked = wakeWordEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setWakeWordEnabled(enabled)
                        if (enabled) {
                            context.startForegroundService(
                                Intent(context, WakeWordService::class.java).apply {
                                    action = WakeWordService.ACTION_START
                                }
                            )
                        } else {
                            context.startService(
                                Intent(context, WakeWordService::class.java).apply {
                                    action = WakeWordService.ACTION_STOP
                                }
                            )
                        }
                    },
                    subtitle = "说出 \"CellClaw\" 来激活语音指令",
                    showError = wakeWordEnabled,
                    errorText = "唤醒词检测会持续使用麦克风，可能增加耗电。"
                )
                SettingSwitchRow(
                    label = "自动检查更新",
                    checked = autoCheckUpdates,
                    onCheckedChange = { viewModel.setAutoCheckUpdates(it) },
                    subtitle = "启动时检查 GitHub Releases 新版本"
                )
            }

            // 卡片 4：高级 / 开发者（默认折叠）
            var advancedExpanded by remember { mutableStateOf(false) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("高级 / 开发者", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "用户名等专家选项",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            if (advancedExpanded) Icons.Default.ExpandLess
                            else Icons.Default.ExpandMore,
                            contentDescription = if (advancedExpanded) "收起" else "展开"
                        )
                    }
                    if (advancedExpanded) {
                        HorizontalDivider()
                        Column(modifier = Modifier.padding(16.dp)) {
                            var nameInput by remember { mutableStateOf(userName) }
                            OutlinedTextField(
                                value = nameInput,
                                onValueChange = { nameInput = it },
                                label = { Text("你的名字") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            if (nameInput != userName) {
                                TextButton(onClick = { viewModel.setUserName(nameInput) }) {
                                    Text("保存")
                                }
                            }
                        }
                    }
                }
            }

            // 关于入口
            TextButton(
                onClick = onOpenAbout,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                Text("关于 CellClaw", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun EntryButton(onClick: () -> Unit, text: String) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text)
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    showError: Boolean = false,
    errorText: String = "",
    onErrorClick: (() -> Unit)? = null
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            CellClawSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
        if (showError && errorText.isNotEmpty()) {
            Text(
                errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .then(
                        if (onErrorClick != null) Modifier.clickable(onClick = onErrorClick)
                        else Modifier
                    )
            )
        }
    }
}

private fun isNotificationPermissionGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun refreshServiceNotification(context: Context) {
    if (!CellClawService.isRunning) return
    context.startService(
        Intent(context, CellClawService::class.java).apply {
            action = CellClawService.ACTION_REFRESH
        }
    )
}
