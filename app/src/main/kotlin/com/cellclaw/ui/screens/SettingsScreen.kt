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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Warning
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
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.components.ModelAvatar
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.theme.modelStatusColor
import com.cellclaw.ui.theme.modelStatusLabel
import com.cellclaw.ui.viewmodel.ModelViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

// 分组图标色系：每组一个主色 —— 通用/数据/关于 = 深青；模型/设备 = 淡紫
private val TealGroup = Color(0xFF2E7D8A)
private val PurpleGroup = Color(0xFF7A6FD0)

/**
 * 一级设置页：分组目录。
 * 通用 / 模型与服务 / 设备能力与权限 / 数据 / 关于与调试。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val autoSpeakResponses by viewModel.autoSpeakResponses.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val maxIterations by viewModel.maxIterations.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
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

    // 关键权限缺失列表（顶部警告条按需出现）
    val missingPermissions = buildList {
        if (!overlayGranted) add("悬浮球权限")
        if (!hasNotificationPermission) add("通知权限")
        if (!accessibilityConnected) add("无障碍服务")
        if (!micGranted) add("麦克风权限")
    }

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
            // ── 按需权限警告条 ─────────────────────────────────────────
            if (missingPermissions.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "有 ${missingPermissions.size} 项关键权限未开启",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            missingPermissions.joinToString("、"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        if (!accessibilityConnected) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "无障碍服务用于识屏和自动操作应用，不读取输入密码等敏感界面。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onOpenSystemPermissions() },
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) { Text("去开启") }
                    }
                }
            }

            // ── 通用设置 ───────────────────────────────────────────────
            SettingsGroup(title = "通用设置") {
                ColorModeRow(themeMode = themeMode, onSelect = { viewModel.setThemeMode(it) })
                Divider()
                DirRow(
                    icon = Icons.Outlined.Person,
                    title = "个人资料 / 助手个性",
                    subtitle = "用户名、人设与称呼",
                    tint = TealGroup,
                    onClick = onOpenProfile
                )
                Divider()
                DirRow(
                    icon = Icons.Outlined.Mic,
                    title = "唤醒词与语音",
                    subtitle = "语音输入、自动朗读、唤醒词",
                    tint = TealGroup,
                    onClick = onOpenVoice
                )
                Divider()
                SwitchDirRow(
                    label = "自动检查更新",
                    subtitle = "进入应用时检查新版本，发现后弹窗提示，可忽略",
                    checked = autoCheckUpdates,
                    onCheckedChange = { viewModel.setAutoCheckUpdates(it) }
                )
            }

            // ── 模型与 AI 服务 ─────────────────────────────────────────
            SettingsGroup(title = "模型与 AI 服务") {
                // 配置引导属于模型服务而非调试，放到本组顶部
                DirRow(
                    icon = Icons.Outlined.RocketLaunch,
                    title = "快速入门",
                    subtitle = "一步步配服务商与模型",
                    tint = PurpleGroup,
                    onClick = onOpenQuickStart
                )
                Divider()
                if (activeModel != null) {
                    val status = modelViewModel.statusOf(activeModel)
                    val statusColor = modelStatusColor(status)
                    val providerLabel = if (activeModel.providerType == "custom") {
                        "自定义服务商"
                    } else {
                        ProviderPresets.byType(activeModel.providerType)?.displayName
                            ?: activeModel.providerType
                    }
                    val summarySubtitle = buildList {
                        add(providerLabel)
                        if (activeModel.displayName.isNotBlank() &&
                            activeModel.modelId.isNotBlank() &&
                            activeModel.modelId != activeModel.displayName
                        ) {
                            add(activeModel.modelId)
                        }
                    }.joinToString(" · ")
                    // 当前模型摘要：纯展示、不可点、无箭头；切换与管理统一走下方「模型管理」
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelAvatar(
                            providerType = activeModel.providerType,
                            fallbackText = activeModel.title,
                            size = 34.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                activeModel.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                summarySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                modelStatusLabel(status),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = statusColor,
                                maxLines = 1
                            )
                        }
                    }
                    Divider()
                }
                DirRow(
                    icon = Icons.Outlined.Settings,
                    title = "模型管理（我的模型）",
                    subtitle = "添加、编辑、测试连接、设为当前、删除",
                    tint = PurpleGroup,
                    onClick = onOpenModels
                )
            }

            // ── 设备能力与权限（整组统一淡紫）──────────────────────────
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

            SettingsGroup(title = "设备能力与权限") {
                DirRow(
                    icon = Icons.Outlined.PictureInPictureAlt,
                    title = "悬浮球与迷你工作台",
                    subtitle = "开关、外观、大小、默认形态、贴边",
                    tint = PurpleGroup,
                    onClick = onOpenOverlayCustomize,
                    trailing = {
                        Text(
                            if (overlayEnabled && overlayGranted) "已开启" else "未开启",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (overlayEnabled && overlayGranted) StatusConnected
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
                Divider()
                SwitchDirRow(
                    label = "通知栏提问",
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
                    }
                )
                Divider()
                SwitchDirRow(
                    label = "开机自启",
                    subtitle = if (autoStartOnBoot) {
                        "重启后自动启动后台服务，保持悬浮球与通知栏常驻"
                    } else {
                        "重启后需打开应用才恢复后台；期间悬浮球与通知栏提问不可用"
                    },
                    checked = autoStartOnBoot,
                    onCheckedChange = { viewModel.setAutoStartOnBoot(it) }
                )
                Divider()
                DirRow(
                    icon = Icons.Outlined.Shield,
                    title = "权限模式与工具审批",
                    subtitle = permissionSubtitle,
                    subtitleColor = permissionSubtitleColor,
                    tint = PurpleGroup,
                    onClick = onOpenApprovals,
                    trailing = if (showHighRisk) {
                        { RiskChip("高风险") }
                    } else null
                )
                Divider()
                DirRow(
                    icon = Icons.Outlined.VerifiedUser,
                    title = "系统权限状态",
                    subtitle = permissionSummary,
                    tint = PurpleGroup,
                    onClick = onOpenSystemPermissions
                )
            }

            // ── 数据设置 ───────────────────────────────────────────────
            SettingsGroup(title = "数据设置") {
                DirRow(
                    icon = Icons.Outlined.SaveAlt,
                    title = "数据备份与恢复",
                    subtitle = "导出 / 导入聊天模型配置与个人资料",
                    tint = TealGroup,
                    onClick = onOpenDataSettings
                )
                Divider()
                DirRow(
                    icon = Icons.Outlined.Storage,
                    title = "存储管理",
                    subtitle = "缓存、会话与消息占用",
                    tint = TealGroup,
                    onClick = onOpenDataSettings
                )
            }

            // ── 关于与调试 ─────────────────────────────────────────────
            SettingsGroup(title = "关于与调试") {
                DirRow(
                    icon = Icons.Outlined.Info,
                    title = "关于 CellClaw",
                    subtitle = "版本、项目主页、开源协议",
                    tint = TealGroup,
                    onClick = onOpenAbout
                )
                Divider()
                DirRow(
                    icon = Icons.Outlined.Refresh,
                    title = "检查更新",
                    subtitle = "手动检查新版本",
                    tint = TealGroup,
                    onClick = onOpenAbout
                )
                Divider()
                AdvancedDebugSection()
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
            )
            content()
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun DirRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupIcon(icon = icon, tint = tint)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** 权限风险徽章：橙/红强调，用于「全自动」等高风险状态。 */
@Composable
private fun RiskChip(text: String) {
    Surface(
        color = StatusPending.copy(alpha = 0.16f),
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = StatusPending,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun GroupIcon(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SwitchDirRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        CellClawSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ColorModeRow(themeMode: String, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text("颜色模式", style = MaterialTheme.typography.bodyLarge)
        Text(
            "跟随系统 / 浅色 / 深色",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (value, label) ->
                FilterChip(
                    selected = themeMode == value,
                    onClick = { onSelect(value) },
                    label = { Text(label) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AdvancedDebugSection() {
    var advancedExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { advancedExpanded = !advancedExpanded }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupIcon(icon = Icons.Outlined.BugReport, tint = TealGroup)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("高级 / 开发者", style = MaterialTheme.typography.bodyLarge)
            Text(
                "调试日志、实验能力与开发配置",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = if (advancedExpanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (advancedExpanded) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(
                "开发者选项与 HTTP 请求日志将在后续版本开放。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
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
