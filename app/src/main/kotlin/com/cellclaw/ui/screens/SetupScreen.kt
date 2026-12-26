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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.R
import com.cellclaw.provider.ProviderInfo
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.viewmodel.SetupViewModel

/**
 * 首次引导 · Bloom 版
 * 1) 连接模型：渐变 Hero + 展开式服务商选择 + 密钥输入
 * 2) 选择使用方式：仅应用内 / 全场景助手（推荐），按需授权
 * 3) 悬浮球 3 步演示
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
                        text = "步骤 ${currentStep + 1} / 2",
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

            Spacer(Modifier.height(12.dp))
        }
    }
}

/* ─────────────────────────── 步骤 1：连接模型 ─────────────────────────── */

@Composable
private fun ConnectModelStep(
    selectedProvider: String,
    providerName: String,
    defaultModel: String,
    providers: List<ProviderInfo>,
    providerMenuExpanded: Boolean,
    onToggleMenu: () -> Unit,
    onSelectProvider: (String) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    showApiKey: Boolean,
    onToggleShowKey: () -> Unit,
    onContinue: () -> Unit
) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Text(
            "连接 AI 模型",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "填入你的 API 密钥即可开始。模型和密钥只保存在这台设备上。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    // 当前服务商 Hero 卡，点击展开/收起列表
    ClawHeroCard(
        modifier = Modifier.fillMaxWidth(),
        gradient = ClawAccents.gradientHero,
        shape = RoundedCornerShape(30.dp),
        onClick = onToggleMenu,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(20.dp), color = Color.White.copy(alpha = 0.92f)) {
                Box(Modifier.padding(6.dp)) {
                    ModelAvatar(
                        providerType = selectedProvider,
                        fallbackText = providerName,
                        size = 46.dp
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "当前服务商",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.82f)
                )
                Text(
                    providerName,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (defaultModel.isNotBlank()) {
                    Text(
                        "默认模型 · $defaultModel",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.22f),
                contentColor = Color.White
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (providerMenuExpanded) "收起" else "更换",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                    Icon(
                        if (providerMenuExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = providerMenuExpanded,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        ClawCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (provider in providers) {
                    val isSelected = provider.type == selectedProvider
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                else Color.Transparent
                            )
                            .clawPressable(onClick = { onSelectProvider(provider.type) })
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelAvatar(
                            providerType = provider.type,
                            fallbackText = provider.displayName,
                            size = 36.dp
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                provider.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                provider.defaultModel.ifBlank { "自定义模型" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Text(
                    "还有更多服务商可在「设置 → 模型」中添加",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }

    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Text(
            "API 密钥",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKeyChange,
            label = { Text("$providerName API 密钥") },
            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = onToggleShowKey) {
                    Icon(
                        if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showApiKey) "隐藏密钥" else "显示密钥"
                    )
                }
            },
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Top) {
            ClawIconBadge(
                icon = Icons.Rounded.Lock,
                tint = MaterialTheme.colorScheme.secondary,
                container = MaterialTheme.colorScheme.secondaryContainer,
                size = 30.dp,
                iconSize = 15.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "密钥由系统 Keystore 加密保存，不会随聊天或备份导出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "完成后可随时测试连接；若服务商与模型不匹配，CellClaw 会阻止保存并提示切换。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
        }
    }

    ClawPrimaryButton(
        text = "下一步：选择使用方式",
        onClick = onContinue,
        enabled = apiKey.trim().length >= 8,
        icon = Icons.Rounded.ArrowForward,
        modifier = Modifier.fillMaxWidth()
    )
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
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Text(
            "怎么使用 CellClaw？",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "先选一种，之后在设置里随时可改，不必一次把所有权限都给完。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    ModeCard(
        selected = selectedMode == "inapp",
        title = "仅应用内使用",
        subtitle = "只做基础聊天：打开 CellClaw 就能用。不申请显示在其他应用上层、无障碍和通知读取权限。",
        icon = Icons.Rounded.Chat,
        tint = MaterialTheme.colorScheme.primary,
        container = MaterialTheme.colorScheme.primaryContainer,
        onClick = { onSelectMode("inapp") }
    )

    ModeCard(
        selected = selectedMode == "full",
        title = "全场景助手",
        badge = "推荐",
        subtitle = "不离开当前应用，点悬浮球直接问；通知栏随时唤起，看完即走。\n只需要先授权悬浮球（显示在其他应用上层）；识屏与通知读取可按需开启。",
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
                    "全场景授权",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                ClawTag(
                    text = "按需开启",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.height(8.dp))
            PermissionLine(
                icon = Icons.Rounded.PictureInPictureAlt,
                title = "悬浮球（必需）",
                description = "在任意应用上层显示悬浮球，点开就是迷你工作台",
                granted = overlayGranted,
                actionLabel = "去授权",
                onClick = onOpenOverlaySettings
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionLine(
                    icon = Icons.Rounded.Notifications,
                    title = "通知（推荐）",
                    description = "通知栏常驻，直接输入问题与看回复",
                    granted = notificationPermissionGranted,
                    actionLabel = "允许",
                    onClick = onRequestNotificationPermission
                )
            }
            PermissionLine(
                icon = Icons.Rounded.AccessibilityNew,
                title = "无障碍（识屏与自动操作）",
                description = "读取当前屏幕文字作为资料，或帮你点按界面",
                granted = accessibilityGranted,
                actionLabel = "去开启",
                onClick = onOpenAccessibility
            )
            PermissionLine(
                icon = Icons.Rounded.NotificationsActive,
                title = "通知使用权（读取通知）",
                description = "早报、智能回复等技能会读取通知内容",
                granted = notifListenerGranted,
                actionLabel = "去开启",
                onClick = onOpenNotificationListener
            )
        }
    }

    when (selectedMode) {
        "inapp" -> {
            ClawPrimaryButton(
                text = "开始使用",
                onClick = onStartInApp,
                icon = Icons.Rounded.RocketLaunch,
                modifier = Modifier.fillMaxWidth()
            )
        }
        "full" -> {
            ClawPrimaryButton(
                text = if (overlayGranted) "启动悬浮球并看演示" else "授权悬浮球权限后继续",
                onClick = onStartFull,
                icon = Icons.Rounded.PictureInPictureAlt,
                modifier = Modifier.fillMaxWidth()
            )
            if (!overlayGranted) {
                ClawTonalButton(
                    text = "先不授权，用「仅应用内使用」进入",
                    onClick = onStartInApp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                "授权后会自动回到这里并立刻弹出悬浮球，用 3 步演示告诉你怎么用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
        else -> {
            ClawPrimaryButton(
                text = "先选择一种使用方式",
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    ClawTextButton(
        text = "返回修改 API 密钥",
        onClick = onBack,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ModeCard(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    Column(modifier = Modifier.padding(top = 6.dp)) {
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
                    "悬浮球已经就绪",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "它就在屏幕边缘，点一下就能展开迷你工作台。",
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
        description = "展开迷你工作台：对话气泡、语音和文字输入都在这里，不用切回 CellClaw。"
    )
    DemoStepCard(
        number = "2",
        icon = Icons.Rounded.CenterFocusStrong,
        title = "长按或点「识屏」提问",
        description = "在任意应用里读取当前屏幕文字，作为资料附在你的问题后，比如「帮我总结这一页」。"
    )
    DemoStepCard(
        number = "3",
        icon = Icons.Rounded.NotificationsActive,
        title = "通知栏随时唤起",
        description = "下拉通知栏即可固定快捷输入，问完就收起；看完即走。"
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
        "悬浮球可以拖动、贴边隐藏；位置、透明度、大小和默认形态都能在「设置 → 悬浮球外观」里预览调整。",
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
