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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.R
import com.cellclaw.model.ProviderPreset
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.viewmodel.SetupViewModel

/**
 * 首次引导 · Bloom 版
 * 1) 连接模型（可跳过，先进去看界面；自定义 / 中转站入口就在列表里）
 * 2) 选择使用方式：仅应用内 / 全场景助手（推荐），按需授权
 * 3) 悬浮球 3 步演示
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    onComplete: () -> Unit,
    onStartOverlay: () -> Unit = {},
    viewModel: SetupViewModel = hiltViewModel()
) {
    val selectedProvider by viewModel.selectedProvider.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var apiKey by rememberSaveable { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    var modelId by rememberSaveable { mutableStateOf("") }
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(420.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(6.dp))

            // 品牌 + 步骤
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(ClawAccents.gradientHero)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(38.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "CellClaw",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                if (currentStep < 2) {
                    ClawTag(
                        text = "${currentStep + 1} / 2",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else {
                    ClawIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭演示",
                        onClick = {
                            viewModel.markOverlayDemoSeen()
                            onComplete()
                        },
                        size = 40.dp,
                        iconSize = 19.dp
                    )
                }
            }

            if (currentStep < 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    if (currentStep >= 0) ClawAccents.gradientHero
                                    else listOf(
                                        MaterialTheme.colorScheme.surfaceContainerHighest,
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (currentStep >= 1) Brush.horizontalGradient(ClawAccents.gradientHero)
                                else Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceContainerHighest,
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                            )
                    )
                }
            }

            when (currentStep) {
                0 -> ConnectModelStep(
                    selectedProvider = selectedProvider,
                    providers = ProviderPresets.all,
                    apiKey = apiKey,
                    onApiKeyChange = { apiKey = it },
                    showApiKey = showApiKey,
                    onToggleShowKey = { showApiKey = !showApiKey },
                    baseUrl = baseUrl,
                    onBaseUrlChange = { baseUrl = it },
                    modelId = modelId,
                    onModelIdChange = { modelId = it },
                    onSelectProvider = { type ->
                        viewModel.selectProvider(type)
                        apiKey = ""
                        baseUrl = ""
                        modelId = ""
                        showApiKey = false
                    },
                    onOpenConsole = { url ->
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    onContinue = {
                        viewModel.saveInitialModel(
                            providerType = selectedProvider,
                            apiKey = apiKey,
                            baseUrl = baseUrl,
                            modelId = modelId
                        )
                        currentStep = 1
                    },
                    onSkip = {
                        // 暂不配置 Key：直接进入应用，发消息前再引导连接
                        viewModel.markOverlayDemoSeen()
                        onComplete()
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
                        "读屏和读取通知还没开，不影响用悬浮球；以后在「设置 → 设备能力」里随时能开。"
                    } else null,
                    onFinish = {
                        viewModel.markOverlayDemoSeen()
                        onComplete()
                    }
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

/* ─────────────────────────── 步骤 1：连接模型 ─────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectModelStep(
    selectedProvider: String,
    providers: List<ProviderPreset>,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    showApiKey: Boolean,
    onToggleShowKey: () -> Unit,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    modelId: String,
    onModelIdChange: (String) -> Unit,
    onSelectProvider: (String) -> Unit,
    onOpenConsole: (String) -> Unit,
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    val preset = providers.find { it.type == selectedProvider } ?: providers.last()
    val isCustom = preset.type == "custom"
    val trimmedKey = apiKey.trim()
    val httpOk = baseUrl.trim().let { it.startsWith("http://") || it.startsWith("https://") }
    val canContinue = if (isCustom) httpOk && modelId.trim().isNotBlank() else trimmedKey.length >= 8
    val hint: String? = when {
        !isCustom && trimmedKey.isNotEmpty() && trimmedKey.length < 8 -> "Key 好像没粘贴完整，再检查一下。"
        isCustom && baseUrl.isNotBlank() && !httpOk -> "接口地址要以 http:// 或 https:// 开头。"
        else -> null
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(
                "连接你的 AI",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "用你自己的 API Key。费用由服务商直接收取，不经过 CellClaw。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ── 服务商选择 ─────────────────────────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "服务商",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!isCustom && preset.consoleUrl.isNotBlank()) {
                    TextButton(
                        onClick = { onOpenConsole(preset.consoleUrl) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "去${preset.shortName}官网拿 Key",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (p in providers) {
                    ClawPill(
                        text = p.shortName,
                        selected = p.type == preset.type,
                        onClick = { onSelectProvider(p.type) }
                    )
                }
            }
            Text(
                when {
                    isCustom -> "接入任何 OpenAI 兼容接口：第三方中转站、公司网关，或本机的 Ollama、LM Studio。"
                    preset.defaultModel.isNotBlank() -> "默认使用 ${preset.defaultModel}，进去后可以在「我的模型」里换。"
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ── 凭据填写 ───────────────────────────────────────────────
        ClawCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            if (isCustom) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = onBaseUrlChange,
                    label = { Text("接口地址") },
                    placeholder = { Text("https://api.example.com/v1") },
                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    supportingText = { Text("以服务商文档为准，通常以 /v1 结尾") },
                    shape = RoundedCornerShape(20.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = modelId,
                    onValueChange = onModelIdChange,
                    label = { Text("模型 ID") },
                    placeholder = { Text("例如 deepseek-chat、gpt-4o-mini、qwen2.5") },
                    leadingIcon = { Icon(Icons.Rounded.SmartToy, contentDescription = null) },
                    shape = RoundedCornerShape(20.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                label = { Text(if (isCustom) "API Key（选填）" else "API Key") },
                placeholder = {
                    Text(if (isCustom) "接口需要鉴权时再填，本机模型可留空" else "粘贴你的 ${preset.shortName} API Key")
                },
                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onToggleShowKey) {
                        Icon(
                            if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showApiKey) "隐藏 Key" else "显示 Key"
                        )
                    }
                },
                supportingText = {
                    Text(if (isCustom) "只保存在这台手机上；不填就不会发出鉴权信息" else "只保存在这台手机上")
                },
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                shape = RoundedCornerShape(20.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ── 信任说明 ───────────────────────────────────────────────
        ClawCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            TrustRow(
                icon = Icons.Rounded.Lock,
                title = "Key 只存在这台手机上",
                body = "系统加密保存，不上传 CellClaw 服务器，也不会随备份或聊天内容导出。"
            )
            Spacer(Modifier.height(10.dp))
            TrustRow(
                icon = Icons.Rounded.ReceiptLong,
                title = "费用直接付给服务商",
                body = "按服务商官方价格计费，CellClaw 不代收、不抽成，也没有自己的服务器中转你的对话。"
            )
        }

        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        ClawPrimaryButton(
            text = "下一步：选择使用方式",
            onClick = onContinue,
            enabled = canContinue,
            icon = Icons.Rounded.ArrowForward,
            modifier = Modifier.fillMaxWidth()
        )

        ClawTonalButton(
            text = "先逛逛，暂不配置",
            onClick = onSkip,
            icon = Icons.Rounded.Explore,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "不填 Key 也能先看界面和设置；真正要发消息时，会再提醒你回来连接。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
        )
    }
}

@Composable
private fun TrustRow(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        ClawIconBadge(
            icon = icon,
            tint = MaterialTheme.colorScheme.secondary,
            container = MaterialTheme.colorScheme.secondaryContainer,
            size = 34.dp,
            iconSize = 17.dp
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/* ─────────────────────────── 步骤 2：使用方式 ─────────────────────────── */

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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(modifier = Modifier.padding(top = 2.dp)) {
            Text(
                "你打算怎么用？",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "先选一种，之后在设置里随时能改，不用一次把所有权限都给完。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        ModeCard(
            selected = selectedMode == "inapp",
            title = "只在 CellClaw 里聊天",
            subtitle = "打开应用就能用。不申请悬浮球、读屏和通知权限，最省心。",
            icon = Icons.Rounded.Chat,
            tint = MaterialTheme.colorScheme.primary,
            container = MaterialTheme.colorScheme.primaryContainer,
            onClick = { onSelectMode("inapp") }
        )

        ModeCard(
            selected = selectedMode == "full",
            title = "全局助手",
            badge = "推荐",
            subtitle = "在别的应用里点悬浮球就能问，下拉通知栏也能直接发消息。\n先开悬浮球即可，读屏和通知权限用到再给。",
            icon = Icons.Rounded.AutoAwesome,
            tint = MaterialTheme.colorScheme.tertiary,
            container = MaterialTheme.colorScheme.tertiaryContainer,
            onClick = { onSelectMode("full") }
        )

        AnimatedVisibility(
            visible = selectedMode == "full",
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            ClawCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "需要的权限",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    ClawTag(
                        text = "用到再开",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Spacer(Modifier.height(6.dp))
                PermissionLine(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    title = "悬浮球（先开这个）",
                    description = "浮在其他应用上面，点一下就能问 CellClaw",
                    granted = overlayGranted,
                    actionLabel = "去开启",
                    onClick = onOpenOverlaySettings
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PermissionLine(
                        icon = Icons.Rounded.Notifications,
                        title = "通知（推荐）",
                        description = "在通知栏固定一个输入框，下拉就能发消息",
                        granted = notificationPermissionGranted,
                        actionLabel = "允许",
                        onClick = onRequestNotificationPermission
                    )
                }
                PermissionLine(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "读取屏幕（可选）",
                    description = "把当前屏幕文字当资料，也能帮你点按界面",
                    granted = accessibilityGranted,
                    actionLabel = "去开启",
                    onClick = onOpenAccessibility
                )
                PermissionLine(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "读取通知（可选）",
                    description = "早报、通知回复这类技能需要读通知内容",
                    granted = notifListenerGranted,
                    actionLabel = "去开启",
                    onClick = onOpenNotificationListener
                )
            }
        }

        when (selectedMode) {
            "inapp" -> {
                ClawPrimaryButton(
                    text = "进入 CellClaw",
                    onClick = onStartInApp,
                    icon = Icons.Rounded.RocketLaunch,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            "full" -> {
                ClawPrimaryButton(
                    text = if (overlayGranted) "开启悬浮球并继续" else "去开启悬浮球",
                    onClick = onStartFull,
                    icon = Icons.Rounded.PictureInPictureAlt,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!overlayGranted) {
                    ClawTonalButton(
                        text = "先不授权，用「只在应用内」进入",
                        onClick = onStartInApp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    "开启后回到 CellClaw 会直接弹出悬浮球，用 3 步演示告诉你怎么用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )
            }
            else -> {
                // UX-5：未选择用法时不再显示禁用且 onClick 为空的“死按钮”，改为明确指引
                Text(
                    "请先在上方选择一种用法：点选「只在 CellClaw 里聊天」或「全局助手」后继续。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )
            }
        }

        ClawTextButton(
            text = "返回修改模型设置",
            onClick = onBack,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    container: Color,
    onClick: () -> Unit,
    badge: String? = null
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            ClawIconBadge(icon = icon, tint = tint, container = container, size = 48.dp, iconSize = 24.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        ClawTag(
                            text = badge,
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            // 自绘单选指示器
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "已选择",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionLine(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ClawIconBadge(
            icon = icon,
            tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            container = if (granted) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHighest,
            size = 38.dp,
            iconSize = 19.dp
        )
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        if (granted) {
            ClawTag(
                text = "已开启",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                icon = Icons.Rounded.Check
            )
        } else {
            ClawTonalButton(
                text = actionLabel,
                onClick = onClick,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

/* ─────────────────────────── 步骤 3：悬浮球演示 ─────────────────────────── */

@Composable
private fun OverlayDemoStep(
    localizedHint: String?,
    onFinish: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ClawHeroCard(
            modifier = Modifier.fillMaxWidth(),
            gradient = ClawAccents.gradientLagoon,
            shape = RoundedCornerShape(30.dp),
            contentPadding = PaddingValues(20.dp)
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(Color.White.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.PictureInPictureAlt,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "悬浮球已开启",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "它贴在屏幕边缘，点一下就能问 CellClaw，不用切回应用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f)
                )
            }
        }
    }

    DemoStepCard(
        number = "1",
        icon = Icons.Rounded.TouchApp,
        title = "点悬浮球，直接问",
        description = "在任意应用里点一下，弹出输入框，打字或说话都行。"
    )
    DemoStepCard(
        number = "2",
        icon = Icons.Rounded.CenterFocusStrong,
        title = "识屏提问",
        description = "点「识屏」会把当前屏幕上的文字作为资料一起发出去，比如「帮我总结这一页」。"
    )
    DemoStepCard(
        number = "3",
        icon = Icons.Rounded.NotificationsActive,
        title = "通知栏也能用",
        description = "下拉通知栏就能直接发消息，问完自动收起。"
    )

    if (localizedHint != null) {
        ClawTonalBox(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                localizedHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }

    Text(
        "悬浮球可以拖动、贴边隐藏；位置、透明度和大小在「设置 → 悬浮球外观」里调。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )

    ClawPrimaryButton(
        text = "进入 CellClaw",
        onClick = onFinish,
        icon = Icons.Rounded.RocketLaunch,
        modifier = Modifier.fillMaxWidth()
    )

    ClawTextButton(
        text = "跳过演示",
        onClick = onFinish,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DemoStepCard(
    number: String,
    icon: ImageVector,
    title: String,
    description: String
) {
    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Brush.linearGradient(ClawAccents.gradientHero)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    number,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/* ─────────────────────────── 系统状态读取 ─────────────────────────── */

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
