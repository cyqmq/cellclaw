package com.cellclaw.ui.screens

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.ui.viewmodel.SetupViewModel

/**
 * 首次引导：
 * 1) 连接模型（紧凑选择服务商 + API 密钥，不再铺满厂商列表）
 * 2) 选择使用方式（仅应用内使用 / 全场景助手推荐）并按需授权；
 *    全场景助手在悬浮球授权后立刻拉起悬浮球与迷你工作台，展示 3 步可关闭演示
 * 3) 演示完成（或随时关闭）进入主界面
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    onComplete: () -> Unit,
    onStartOverlay: () -> Unit = {},
    viewModel: SetupViewModel = hiltViewModel()
) {
    val selectedProvider by viewModel.selectedProvider.collectAsState()
    val providerInfo = viewModel.availableProviders.find { it.type == selectedProvider }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var apiKey by rememberSaveable { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var selectedMode by rememberSaveable { mutableStateOf("") }
    var awaitingOverlayGrant by rememberSaveable { mutableStateOf(false) }

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var accessibilityGranted by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    var notifListenerGranted by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var notificationPermissionGranted by remember { mutableStateOf(hasPostNotificationPermission(context)) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPermissionGranted = granted
        if (granted) viewModel.enableNotificationReply()
    }

    fun startDemo() {
        viewModel.setOnboardingMode("full")
        viewModel.enableNotificationReply()
        onStartOverlay()
        currentStep = 2
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                accessibilityGranted = isAccessibilityEnabled(context)
                notifListenerGranted = isNotificationListenerEnabled(context)
                notificationPermissionGranted = hasPostNotificationPermission(context)
                if (awaitingOverlayGrant && overlayGranted && currentStep == 1 && selectedMode == "full") {
                    awaitingOverlayGrant = false
                    startDemo()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (currentStep) {
                            0 -> "连接模型"
                            1 -> "选择使用方式"
                            else -> "即时演示"
                        }
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (currentStep < 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (currentStep >= 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (currentStep >= 1) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                    )
                }
            }

            when (currentStep) {
                0 -> ConnectModelStep(
                    selectedProvider = selectedProvider,
                    providerName = providerInfo?.displayName ?: selectedProvider,
                    defaultModel = providerInfo?.defaultModel ?: "",
                    providers = viewModel.availableProviders,
                    providerMenuExpanded = providerMenuExpanded,
                    onToggleMenu = { providerMenuExpanded = !providerMenuExpanded },
                    onSelectProvider = { type ->
                        viewModel.selectProvider(type)
                        apiKey = ""
                        providerMenuExpanded = false
                    },
                    apiKey = apiKey,
                    onApiKeyChange = { apiKey = it },
                    showApiKey = showApiKey,
                    onToggleShowKey = { showApiKey = !showApiKey },
                    onContinue = {
                        viewModel.saveApiKey(selectedProvider, apiKey.trim())
                        currentStep = 1
                    }
                )

                1 -> ModeStep(
                    selectedMode = selectedMode,
                    overlayGranted = overlayGranted,
                    accessibilityGranted = accessibilityGranted,
                    notifListenerGranted = notifListenerGranted,
                    notificationPermissionGranted = notificationPermissionGranted,
                    onSelectMode = { mode ->
                        selectedMode = mode
                        viewModel.setOnboardingMode(mode)
                    },
                    onOpenOverlaySettings = {
                        awaitingOverlayGrant = true
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenAccessibility = { openAccessibilitySettings(context) },
                    onOpenNotificationListener = {
                        context.startActivity(
                            Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    onStartFull = {
                        if (overlayGranted) startDemo()
                        else {
                            awaitingOverlayGrant = true
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    },
                    onStartInApp = {
                        viewModel.setOnboardingMode("inapp")
                        viewModel.markOverlayDemoSeen()
                        onComplete()
                    },
                    onBack = { currentStep = 0 }
                )

                else -> OverlayDemoStep(
                    localizedHint = if (!accessibilityGranted || !notifListenerGranted) {
                        "无障碍或通知读取现在没开也没关系，之后可以在「设置 → 设备能力」里随时补齐。"
                    } else null,
                    onFinish = {
                        viewModel.markOverlayDemoSeen()
                        onComplete()
                    }
                )
            }
        }
    }
}

@Composable
private fun ConnectModelStep(
    selectedProvider: String,
    providerName: String,
    defaultModel: String,
    providers: List<com.cellclaw.provider.ProviderInfo>,
    providerMenuExpanded: Boolean,
    onToggleMenu: () -> Unit,
    onSelectProvider: (String) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    showApiKey: Boolean,
    onToggleShowKey: () -> Unit,
    onContinue: () -> Unit
) {
    Text(
        "连接 AI 模型",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
    )
    Text(
        "填入你的 API 密钥即可开始。模型和密钥只保存在这台设备上。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    // 紧凑的服务商选择器（默认收起，不铺厂商列表）
    Surface(
        onClick = onToggleMenu,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    providerName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (defaultModel.isNotBlank()) {
                    Text(
                        "默认模型：$defaultModel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                if (providerMenuExpanded) "收起" else "更换服务商",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                if (providerMenuExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (providerMenuExpanded) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                for (provider in providers) {
                    val isSelected = provider.type == selectedProvider
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectProvider(provider.type) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                provider.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(
                                provider.defaultModel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Text(
                    "还有更多服务商可在「设置 → 模型」中添加",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    } else {
        Text(
            "下拉可更换，或稍后在「设置 → 模型」里添加更多服务商",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    OutlinedTextField(
        value = apiKey,
        onValueChange = onApiKeyChange,
        label = { Text("$providerName API 密钥") },
        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onToggleShowKey) {
                Icon(
                    if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (showApiKey) "隐藏密钥" else "显示密钥"
                )
            }
        },
        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )

    Text(
        "完成后可随时测试连接；若服务商与模型不匹配，CellClaw 会阻止保存并提示切换。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Button(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth(),
        enabled = apiKey.trim().length >= 8
    ) {
        Text("下一步：选择使用方式")
    }
}

@Composable
private fun ModeStep(
    selectedMode: String,
    overlayGranted: Boolean,
    accessibilityGranted: Boolean,
    notifListenerGranted: Boolean,
    notificationPermissionGranted: Boolean,
    onSelectMode: (String) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenNotificationListener: () -> Unit,
    onStartFull: () -> Unit,
    onStartInApp: () -> Unit,
    onBack: () -> Unit
) {
    Text(
        "怎么使用 CellClaw？",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
    )
    Text(
        "先选一种，之后在设置里随时可改，不必一次把所有权限都给完。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    // 仅应用内使用
    ModeCard(
        selected = selectedMode == "inapp",
        title = "仅应用内使用",
        subtitle = "只做基础聊天：打开 CellClaw 就能用。不申请显示在其他应用上层、无障碍和通知读取权限。",
        onClick = { onSelectMode("inapp") }
    )

    // 全场景助手
    ModeCard(
        selected = selectedMode == "full",
        title = "全场景助手",
        badge = "推荐",
        subtitle = "不离开当前应用，点悬浮球直接问；通知栏随时唤起，看完即走。\n只需要先授权悬浮球（显示在其他应用上层）；识屏与通知读取可按需开启。",
        onClick = { onSelectMode("full") }
    )

    if (selectedMode == "full") {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    "全场景授权",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                PermissionLine(
                    title = "悬浮球（必需）",
                    description = "在任意应用上层显示悬浮球，点开就是迷你工作台",
                    granted = overlayGranted,
                    actionLabel = "去授权",
                    onClick = onOpenOverlaySettings
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PermissionLine(
                        title = "通知（推荐）",
                        description = "通知栏常驻，直接输入问题与看回复",
                        granted = notificationPermissionGranted,
                        actionLabel = "允许",
                        onClick = onRequestNotificationPermission
                    )
                }
                PermissionLine(
                    title = "无障碍（识屏与自动操作）",
                    description = "读取当前屏幕文字作为资料，或帮你点按界面",
                    granted = accessibilityGranted,
                    actionLabel = "去开启",
                    onClick = onOpenAccessibility
                )
                PermissionLine(
                    title = "通知使用权（读取通知）",
                    description = "早报、智能回复等技能会读取通知内容",
                    granted = notifListenerGranted,
                    actionLabel = "去开启",
                    onClick = onOpenNotificationListener
                )
            }
        }
    }

    Spacer(Modifier.height(2.dp))

    when (selectedMode) {
        "inapp" -> {
            Button(
                onClick = onStartInApp,
                modifier = Modifier.fillMaxWidth()
            ) { Text("开始使用") }
        }
        "full" -> {
            Button(
                onClick = onStartFull,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (overlayGranted) "启动悬浮球并看演示" else "授权悬浮球权限后继续")
            }
            if (!overlayGranted) {
                TextButton(
                    onClick = onStartInApp,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("先不授权，用「仅应用内使用」进入") }
            }
            Text(
                "授权后会自动回到这里并立刻弹出悬浮球，用 3 步演示告诉你怎么用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        else -> {
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth()
            ) { Text("先选择一种使用方式") }
        }
    }

    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
        Text("返回修改 API 密钥")
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    badge: String? = null
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick
            )
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionLine(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = "已开启",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    "已开启",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            TextButton(
                onClick = onClick,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) { Text(actionLabel, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
private fun OverlayDemoStep(
    localizedHint: String?,
    onFinish: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "悬浮球已经就绪",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "它就在屏幕边缘，点一下就能展开迷你工作台。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onFinish) {
            Icon(Icons.Default.Close, contentDescription = "关闭演示")
        }
    }

    Spacer(Modifier.height(2.dp))

    DemoStepCard(
        number = "1",
        title = "点悬浮球，直接问",
        description = "展开迷你工作台：对话气泡、语音和文字输入都在这里，不用切回 CellClaw。"
    )
    DemoStepCard(
        number = "2",
        title = "长按或点「识屏」提问",
        description = "在任意应用里读取当前屏幕文字，作为资料附在你的问题后，比如「帮我总结这一页」。"
    )
    DemoStepCard(
        number = "3",
        title = "通知栏随时唤起",
        description = "下拉通知栏即可固定快捷输入，问完就收起；看完即走。"
    )

    if (localizedHint != null) {
        Text(
            localizedHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Text(
        "悬浮球可以拖动、贴边隐藏；位置、透明度、大小和默认形态都能在「设置 → 悬浮球外观」里预览调整。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Button(
        onClick = onFinish,
        modifier = Modifier.fillMaxWidth()
    ) { Text("进入 CellClaw") }

    TextButton(
        onClick = onFinish,
        modifier = Modifier.fillMaxWidth()
    ) { Text("跳过演示") }
}

@Composable
private fun DemoStepCard(
    number: String,
    title: String,
    description: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(26.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        number,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun hasPostNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun openAccessibilitySettings(context: Context) {
    val componentName = ComponentName(context, "com.cellclaw.service.CellClawAccessibility")
    if (Build.VERSION.SDK_INT >= 36) {
        try {
            context.startActivity(
                Intent("android.settings.ACCESSIBILITY_DETAIL_SETTINGS").apply {
                    putExtra(Intent.EXTRA_COMPONENT_NAME, componentName.flattenToString())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            return
        } catch (_: Exception) { /* OEM 不支持时走通用设置 */ }
    }
    context.startActivity(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val expectedComponent = ComponentName(context, "com.cellclaw.service.CellClawNotificationListener")
    val flat = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false
    return flat.split(':').any {
        ComponentName.unflattenFromString(it) == expectedComponent
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val expectedComponent = ComponentName(context, "com.cellclaw.service.CellClawAccessibility")
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabledServices.split(':').any {
        ComponentName.unflattenFromString(it) == expectedComponent
    }
}
