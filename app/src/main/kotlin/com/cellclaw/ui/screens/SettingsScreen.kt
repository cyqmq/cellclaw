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
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.model.ProviderPresets
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.theme.modelStatusColor
import com.cellclaw.ui.theme.modelStatusLabel
import com.cellclaw.ui.viewmodel.ModelViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 一级设置页 · Bloom 版：顶部 Hero 概览（模型 + 权限），下方按语义分组的 tonal 卡片目录。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenApprovals: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenOverlayCustomize: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenDataSettings: () -> Unit = {},
    onOpenQuickStart: () -> Unit = {},
    onOpenSystemPermissions: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    modelViewModel: ModelViewModel = hiltViewModel()
) {
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val autoStartOnBoot by viewModel.autoStartOnBoot.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val autoCheckUpdates by viewModel.autoCheckUpdates.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasNotificationPermission by remember { mutableStateOf(isNotificationPermissionGranted(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var accessibilityConnected by remember { mutableStateOf(false) }
    var micGranted by remember { mutableStateOf(hasMicPermission(context)) }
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
                micGranted = hasMicPermission(context)
                accessibilityConnected = runCatching {
                    val am = context.getSystemService(AccessibilityManager::class.java)
                    am.getEnabledAccessibilityServiceList(
                        AccessibilityManager_FeedbackMask
                    ).any { it.id?.contains(context.packageName) == true }
                }.getOrDefault(false)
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

    val missingPermissions = buildList {
        if (!overlayGranted) add("悬浮球权限")
        if (!hasNotificationPermission) add("通知权限")
        if (!accessibilityConnected) add("无障碍服务")
        if (!micGranted) add("麦克风权限")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(380.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            ClawTopBar(
                title = "设置",
                subtitle = "Shade 设计 · 全部选项",
                onBack = onBack
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // ── Hero 概览卡：当前模型 + 权限模式 ───────────────────
                ClawHeroCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 8.dp),
                    gradient = ClawAccents.gradientHero,
                    shape = RoundedCornerShape(32.dp),
                    onClick = onOpenModels,
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (activeModel != null) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.White.copy(alpha = 0.94f)
                                ) {
                                    Box(Modifier.padding(5.dp)) {
                                        ModelAvatar(
                                            providerType = activeModel.providerType,
                                            fallbackText = activeModel.title,
                                            size = 44.dp
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(19.dp))
                                        .background(Color.White.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Memory,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(27.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "当前对话模型",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.82f)
                                )
                                Text(
                                    text = activeModel?.title ?: "尚未选择模型",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusColor = modelStatusColor(activeModel?.let { modelViewModel.statusOf(it) })
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = activeModel?.let {
                                            val label = ProviderPresets.byType(it.providerType)?.shortName
                                                ?: it.providerType
                                            "$label · ${it.modelId} · ${modelStatusLabel(modelViewModel.statusOf(it))}"
                                        } ?: "点这里添加或选择模型",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.88f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "权限 · ${permissionProfile.displayName}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (overlayEnabled && overlayGranted) Icons.Rounded.Bolt
                                        else Icons.Rounded.PictureInPictureAlt,
                                        null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        if (overlayEnabled && overlayGranted) "悬浮球运行中" else "悬浮球未开启",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                // ── 关键权限缺失提示 ────────────────────────────────────
                if (missingPermissions.isNotEmpty()) {
                    ClawCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            ClawIconBadge(
                                icon = Icons.Rounded.WarningAmber,
                                tint = MaterialTheme.colorScheme.error,
                                container = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                size = 40.dp,
                                iconSize = 21.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "有 ${missingPermissions.size} 项关键权限未开启",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    missingPermissions.joinToString("、"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                )
                                if (!accessibilityConnected) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "无障碍服务用于识屏和自动操作应用，不读取输入密码等敏感界面。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        ClawPrimaryButton(
                            text = "去开启系统权限",
                            onClick = onOpenSystemPermissions,
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // ── 通用设置 ────────────────────────────────────────────
                ClawSectionTitle("通用设置")
                ClawGroupCard {
                    ThemeModePicker(themeMode = themeMode, onSelect = { viewModel.setThemeMode(it) })
                    ClawSettingRow(
                        icon = Icons.Rounded.Person,
                        title = "个人资料 / 助手个性",
                        subtitle = "用户名、人设与称呼",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        onClick = onOpenProfile
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Mic,
                        title = "唤醒词与语音",
                        subtitle = "语音输入、自动朗读、唤醒词",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        onClick = onOpenVoice
                    )
                    ClawToggleRow(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        title = "自动检查更新",
                        subtitle = "进入应用时检查新版本，发现后弹窗提示，可忽略",
                        checked = autoCheckUpdates,
                        onCheckedChange = { viewModel.setAutoCheckUpdates(it) },
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        showDivider = false
                    )
                }

                // ── 模型与 AI 服务 ───────────────────────────────────────
                ClawSectionTitle("模型与 AI 服务")
                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.RocketLaunch,
                        title = "快速入门",
                        subtitle = "一步步配服务商与模型",
                        tint = MaterialTheme.colorScheme.tertiary,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        onClick = onOpenQuickStart
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Tune,
                        title = "模型管理（我的模型）",
                        subtitle = "添加、编辑、测试连接、设为当前、删除",
                        tint = MaterialTheme.colorScheme.tertiary,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        onClick = onOpenModels,
                        showDivider = false
                    )
                }

                // ── 设备能力与权限 ───────────────────────────────────────
                ClawSectionTitle("设备能力与权限")
                val permissionSubtitle: String
                val permissionSubtitleColor: Color
                val showHighRisk: Boolean
                when (permissionProfile) {
                    PermissionProfile.FULL_AUTO -> {
                        permissionSubtitle = "当前模式：全自动 · 所有操作自动批准，建议改为「平衡」"
                        permissionSubtitleColor = StatusPending
                        showHighRisk = true
                    }
                    else -> {
                        permissionSubtitle =
                            "当前模式：${permissionProfile.displayName} · ${permissionProfile.description}"
                        permissionSubtitleColor = MaterialTheme.colorScheme.onSurfaceVariant
                        showHighRisk = false
                    }
                }
                val grantedCount = listOf(
                    overlayGranted,
                    hasNotificationPermission,
                    accessibilityConnected,
                    micGranted
                ).count { it }
                val missingCount = 4 - grantedCount
                val permissionSummary =
                    if (missingCount == 0) "全部已授" else "$grantedCount 项已授，$missingCount 项未授"

                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        title = "悬浮球与迷你工作台",
                        subtitle = "开关、外观、大小、默认形态、贴边",
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = onOpenOverlayCustomize,
                        trailing = {
                            ClawTag(
                                text = if (overlayEnabled && overlayGranted) "已开启" else "未开启",
                                containerColor = if (overlayEnabled && overlayGranted)
                                    StatusConnected.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = if (overlayEnabled && overlayGranted)
                                    StatusConnected
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    ClawToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "通知栏提问",
                        subtitle = "通知栏常驻，直接输入问题与看回复",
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
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer
                    )
                    ClawToggleRow(
                        icon = Icons.Rounded.RestartAlt,
                        title = "开机自启",
                        subtitle = if (autoStartOnBoot) {
                            "重启后自动启动后台服务，保持悬浮球与通知栏常驻"
                        } else {
                            "重启后需打开应用才恢复后台；期间悬浮球与通知栏提问不可用"
                        },
                        checked = autoStartOnBoot,
                        onCheckedChange = { viewModel.setAutoStartOnBoot(it) },
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Shield,
                        title = "权限模式与工具审批",
                        subtitle = permissionSubtitle,
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = onOpenApprovals,
                        trailing = if (showHighRisk) {
                            {
                                ClawTag(
                                    text = "高风险",
                                    containerColor = StatusPending.copy(alpha = 0.16f),
                                    contentColor = StatusPending
                                )
                            }
                        } else null
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "系统权限状态",
                        subtitle = permissionSummary,
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = onOpenSystemPermissions,
                        showDivider = false
                    )
                }

                // ── 数据设置 ────────────────────────────────────────────
                ClawSectionTitle("数据设置")
                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.Backup,
                        title = "数据备份与恢复",
                        subtitle = "导出 / 导入聊天模型配置与个人资料",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        onClick = onOpenDataSettings
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Storage,
                        title = "存储管理",
                        subtitle = "缓存、会话与消息占用",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        onClick = onOpenDataSettings,
                        showDivider = false
                    )
                }

                // ── 关于与调试 ──────────────────────────────────────────
                ClawSectionTitle("关于与调试")
                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.Info,
                        title = "关于 CellClaw",
                        subtitle = "版本、项目主页、开源协议",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        onClick = onOpenAbout
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Refresh,
                        title = "检查更新",
                        subtitle = "手动检查新版本",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        onClick = onOpenAbout
                    )
                    AdvancedDebugSection()
                }

                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun ClawSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp)
    )
}

@Composable
private fun ThemeModePicker(themeMode: String, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClawIconBadge(
                icon = Icons.Rounded.Palette,
                tint = MaterialTheme.colorScheme.primary,
                container = MaterialTheme.colorScheme.primaryContainer,
                size = 42.dp,
                iconSize = 21.dp
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("颜色模式", style = MaterialTheme.typography.titleMedium)
                Text(
                    "跟随系统 / 浅色 / 深色",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple("system", "跟随系统", Icons.Rounded.BrightnessAuto),
                Triple("light", "浅色", Icons.Rounded.LightMode),
                Triple("dark", "深色", Icons.Rounded.DarkMode)
            ).forEach { (value, label, icon) ->
                ClawPill(
                    text = label,
                    selected = themeMode == value,
                    onClick = { onSelect(value) },
                    leadingIcon = icon,
                    modifier = Modifier.weight(1f),
                    fillWidth = true
                )
            }
        }
    }
    ClawSoftDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun AdvancedDebugSection() {
    var advancedExpanded by remember { mutableStateOf(false) }
    Column {
        ClawSettingRow(
            icon = Icons.Rounded.BugReport,
            title = "高级 / 开发者",
            subtitle = "调试日志、实验能力与开发配置",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceContainerHighest,
            onClick = { advancedExpanded = !advancedExpanded },
            showDivider = advancedExpanded,
            trailing = {
                Icon(
                    if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (advancedExpanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        AnimatedVisibility(
            visible = advancedExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            ClawTonalBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 70.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(12.dp)
            ) {
                Text(
                    "开发者选项与 HTTP 请求日志将在后续版本开放。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private val AccessibilityManager_FeedbackMask = android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK

private fun hasMicPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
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
