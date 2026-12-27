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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.cellclaw.BuildConfig
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.capability.CapabilityTier
import com.cellclaw.model.ProviderPresets
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccent
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.ThemeModeHolder
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.theme.modelStatusColor
import com.cellclaw.ui.theme.modelStatusLabel
import com.cellclaw.ui.viewmodel.ModelViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/** 设置页分页：一屏只展示一个分组，避免二十多行设置项堆在一起。 */
private enum class SettingsTab(val label: String, val icon: ImageVector) {
    COMMON("常用", Icons.Rounded.Tune),
    APPEARANCE("外观", Icons.Rounded.Palette),
    NOTIFY("通知", Icons.Rounded.NotificationsActive),
    SERVICES("服务", Icons.Rounded.Extension),
    ADVANCED("高级", Icons.Rounded.Build)
}

/**
 * 设置 · Shade 版（底部导航「设置」标签页）
 *
 * 大标题「设置」→ 分页胶囊（常用 / 外观 / 通知 / 服务 / 高级）→ 墨灰卡片。
 * 面向普通用户的文案一律用大白话；原始地址、令牌方式、工具清单等专业术语收进「高级」分页的开发者选项。
 */
@Composable
fun HubSettingsScreen(
    bottomInset: Dp = 0.dp,
    onOpenModels: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onOpenApprovals: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenDataSettings: () -> Unit = {},
    onOpenQuickStart: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenOverlay: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    modelViewModel: ModelViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val themeMode by viewModel.themeMode.collectAsState()
    val accentId by ThemeModeHolder.accent.collectAsState()
    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val autoStartOnBoot by viewModel.autoStartOnBoot.collectAsState()
    val autoCheckUpdates by viewModel.autoCheckUpdates.collectAsState()
    val showDeveloperOptions by viewModel.showDeveloperOptions.collectAsState()
    val maxIterations by viewModel.maxIterations.collectAsState()
    val mcpServerEnabled by viewModel.mcpServerEnabled.collectAsState()
    val mcpAccessToken by viewModel.mcpAccessToken.collectAsState()
    val notificationEvidenceEnabled by viewModel.notificationEvidenceEnabled.collectAsState()
    val serpApiConfigured by viewModel.serpApiConfigured.collectAsState()
    val notificationBlocklist by viewModel.notificationBlocklist.collectAsState()
    val notificationAllowlist by viewModel.notificationAllowlist.collectAsState()
    val capabilityTierLock by viewModel.capabilityTierLock.collectAsState()
    val capabilitySnapshot by viewModel.capabilitySnapshot.collectAsState()
    val mcpClientStatuses by viewModel.mcpClientStatuses.collectAsState()
    val mcpClientConfigs by viewModel.mcpClientConfigs.collectAsState()
    val updateMirrorSummary by viewModel.updateMirrorSummary.collectAsState()
    val updateMirrorStatus by viewModel.updateMirrorStatus.collectAsState()
    val updateSourceFixed by viewModel.updateSourceFixed.collectAsState()
    val updateSourceOrigin by viewModel.updateSourceOrigin.collectAsState()
    val updateSourceOptions by viewModel.updateSourceOptions.collectAsState()
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val modelList by modelViewModel.models.collectAsState()
    val activeModelId by modelViewModel.activeId.collectAsState()
    val activeModel = modelList.find { it.id == activeModelId }
    var selectedTab by rememberSaveable { mutableStateOf(SettingsTab.COMMON) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var awaitingOverlayGrant by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember { mutableStateOf(isNotificationPermissionGranted(context)) }
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    var showIterationsDialog by rememberSaveable { mutableStateOf(false) }
    var showMcpDialog by rememberSaveable { mutableStateOf(false) }
    var showSerpApiDialog by rememberSaveable { mutableStateOf(false) }
    var showFilterDialog by rememberSaveable { mutableStateOf(false) }
    var serpApiInput by rememberSaveable { mutableStateOf("") }
    var blocklistInput by rememberSaveable { mutableStateOf("") }
    var allowlistInput by rememberSaveable { mutableStateOf("") }
    var showCapabilityDialog by rememberSaveable { mutableStateOf(false) }
    var showMirrorDialog by rememberSaveable { mutableStateOf(false) }
    var customSourceInput by rememberSaveable { mutableStateOf("") }
    var showCrashDialog by rememberSaveable { mutableStateOf(false) }
    var crashDialogTitle by rememberSaveable { mutableStateOf("崩溃报告") }
    var crashDialogText by rememberSaveable { mutableStateOf("") }
    var crashDialogHasPending by rememberSaveable { mutableStateOf(false) }
    var showMcpClientDialog by rememberSaveable { mutableStateOf(false) }
    var mcpNameInput by rememberSaveable { mutableStateOf("") }
    var mcpTransportInput by rememberSaveable { mutableStateOf("http") }
    var mcpUrlInput by rememberSaveable { mutableStateOf("") }
    var mcpCommandInput by rememberSaveable { mutableStateOf("") }
    var mcpTokenInput by rememberSaveable { mutableStateOf("") }
    var mcpTokenModeInput by rememberSaveable { mutableStateOf("bearer") }
    var mcpTokenParamInput by rememberSaveable { mutableStateOf("") }
    var mcpHeadersInput by rememberSaveable { mutableStateOf("") }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (granted) {
            viewModel.setNotificationReplyEnabled(true)
            refreshServiceNotification(context)
        }
    }

    fun enableOverlay() {
        viewModel.setOverlayEnabled(true)
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
        }
    }

    fun requestOverlayPermission() {
        awaitingOverlayGrant = true
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val onToggleNotificationReply: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            viewModel.setNotificationReplyEnabled(false)
            refreshServiceNotification(context)
        } else if (hasNotificationPermission) {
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

    val onToggleOverlay: (Boolean) -> Unit = { checked ->
        if (checked) {
            if (Settings.canDrawOverlays(context)) enableOverlay()
            else requestOverlayPermission()
        } else {
            viewModel.setOverlayEnabled(false)
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }

    val onToggleMcpServer: (Boolean) -> Unit = { enabled ->
        viewModel.setMcpServerEnabled(enabled)
        if (enabled) {
            viewModel.ensureMcpToken()
            showMcpDialog = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                hasNotificationPermission = isNotificationPermissionGranted(context)
                modelViewModel.refresh()
                if (awaitingOverlayGrant && overlayGranted) {
                    awaitingOverlayGrant = false
                    enableOverlay()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        modelViewModel.refresh()
        overlayGranted = Settings.canDrawOverlays(context)
        hasNotificationPermission = isNotificationPermissionGranted(context)
    }

    val overlayOn = overlayEnabled && overlayGranted
    val profileSubtitle = when (permissionProfile) {
        PermissionProfile.FULL_AUTO -> "当前：全自动 · 所有操作自动放行（高风险）"
        else -> "当前：${permissionProfile.displayName} · ${permissionProfile.description}"
    }
    val availableTierText = capabilitySnapshot.available
        .sortedBy { it.level }
        .joinToString(" / ") { it.plainLabel() }
    val notificationReplySubtitle = when {
        !hasNotificationPermission -> "需要通知权限才能开启：点按后会跳转系统授权或应用通知设置"
        notificationReplyEnabled -> "在通知栏直接输入问题、查看回复"
        else -> "已关闭；开启后可在通知栏直接输入问题、查看回复"
    }
    val overlaySubtitle = when {
        overlayOn -> "已开启：在其他应用上层显示"
        overlayEnabled && !overlayGranted -> "需要系统授权「显示在其他应用的上层」"
        else -> "点开关启用，会先跳转系统授权"
    }
    val mcpServerSubtitle = if (mcpServerEnabled) {
        "已开启：仅本机可访问，需要访问口令"
    } else {
        "关闭；开启后本机其他应用（如桌面端）可以读取和等待通知"
    }
    val evidenceSubtitle = if (notificationEvidenceEnabled) {
        "对限时、降价、订票等可疑说法，先联网核实再决定是否提醒"
    } else {
        "已关闭：通知直接送达，不做核实"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(340.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Text(
                "设置",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 2.dp)
            )

            // 设置分页：常用 / 外观 / 通知 / 服务 / 高级
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (tab in SettingsTab.entries) {
                    ClawPill(
                        text = tab.label,
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        leadingIcon = tab.icon
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                when (selectedTab) {
                    // ── 常用 ──────────────────────────────────────────
                    SettingsTab.COMMON -> {
                        ShadeSectionLabel("AI 模型")
                        val activeStatus = activeModel?.let { modelViewModel.statusOf(it) }
                        val modelStatusColorValue = modelStatusColor(activeStatus)
                        ClawHeroCard(
                            modifier = Modifier.fillMaxWidth(),
                            gradient = ClawAccents.gradientHero,
                            shape = RoundedCornerShape(30.dp),
                            onClick = onOpenModels,
                            contentPadding = PaddingValues(18.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeModel != null) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.White.copy(alpha = 0.94f)
                                    ) {
                                        Box(Modifier.padding(4.dp)) {
                                            ModelAvatar(
                                                providerType = activeModel.providerType,
                                                fallbackText = activeModel.title,
                                                size = 42.dp
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Color.White.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Memory,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "我的模型",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White.copy(alpha = 0.82f)
                                    )
                                    Text(
                                        text = activeModel?.title ?: "还没有连接模型",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (activeModel != null) modelStatusColorValue else Color.White.copy(alpha = 0.6f))
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = activeModel?.let {
                                                val provider = ProviderPresets.byType(it.providerType)?.shortName ?: it.providerType
                                                "$provider · ${modelStatusLabel(activeStatus)}"
                                            } ?: "点这里连接 AI 模型",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.9f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        ClawGroupCard {
                            ClawSettingRow(
                                icon = Icons.Rounded.RocketLaunch,
                                title = "快速入门",
                                subtitle = "一步步配置服务商与模型",
                                tint = MaterialTheme.colorScheme.tertiary,
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                onClick = onOpenQuickStart,
                                showDivider = false
                            )
                        }

                        ShadeSectionLabel("常用开关")
                        ClawGroupCard {
                            ClawToggleRow(
                                icon = Icons.Rounded.NotificationsActive,
                                title = "通知栏提问",
                                subtitle = notificationReplySubtitle,
                                checked = notificationReplyEnabled,
                                onCheckedChange = onToggleNotificationReply,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            ClawToggleRow(
                                icon = Icons.Rounded.RestartAlt,
                                title = "开机自启",
                                subtitle = if (autoStartOnBoot) {
                                    "重启后自动启动后台服务，悬浮球与通知栏提问随即可用"
                                } else {
                                    "重启后需打开应用才恢复后台；期间悬浮球与通知栏提问不可用"
                                },
                                checked = autoStartOnBoot,
                                onCheckedChange = { viewModel.setAutoStartOnBoot(it) },
                                tint = MaterialTheme.colorScheme.primary
                            )
                            ClawToggleRow(
                                icon = Icons.Rounded.PictureInPictureAlt,
                                title = "悬浮球",
                                subtitle = overlaySubtitle,
                                checked = overlayOn,
                                onCheckedChange = onToggleOverlay,
                                tint = if (overlayEnabled && !overlayGranted) StatusPending else MaterialTheme.colorScheme.secondary
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Mic,
                                title = "唤醒词与语音",
                                subtitle = "语音输入、自动朗读与唤醒词「CellClaw」",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenVoice
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Shield,
                                title = "权限模式与操作确认",
                                subtitle = profileSubtitle,
                                tint = if (permissionProfile == PermissionProfile.FULL_AUTO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                onClick = onOpenApprovals,
                                trailing = if (permissionProfile == PermissionProfile.FULL_AUTO) {
                                    {
                                        ClawTag(
                                            text = "高风险",
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                } else null,
                                showDivider = false
                            )
                        }

                        ShadeSectionLabel("数据与关于")
                        ClawGroupCard {
                            ClawSettingRow(
                                icon = Icons.Rounded.Person,
                                title = "个人资料与人格",
                                subtitle = "用户名、人设与称呼",
                                onClick = onOpenProfile
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Backup,
                                title = "数据备份与存储",
                                subtitle = "导出 / 导入配置与个人资料（不含 API Key），清理缓存与会话",
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = onOpenDataSettings
                            )
                            ClawToggleRow(
                                icon = Icons.Rounded.SystemUpdateAlt,
                                title = "自动检查更新",
                                subtitle = "打开应用时检查新版本，发现后弹窗提示，可忽略",
                                checked = autoCheckUpdates,
                                onCheckedChange = { viewModel.setAutoCheckUpdates(it) },
                                tint = MaterialTheme.colorScheme.primary
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Info,
                                title = "关于 CellClaw",
                                subtitle = "版本、更新检查、项目主页与开源协议",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                onClick = onOpenAbout,
                                showDivider = false
                            )
                        }
                    }

                    // ── 外观 ──────────────────────────────────────────
                    SettingsTab.APPEARANCE -> {
                        ShadeSectionLabel("外观与主题")
                        ClawCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(28.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Palette,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "颜色模式",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            "跟随系统 / 浅色 / 深色",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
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
                                            onClick = { viewModel.setThemeMode(value) },
                                            leadingIcon = icon,
                                            modifier = Modifier.weight(1f),
                                            fillWidth = true
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 18.dp),
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )

                            val currentAccent = ClawAccent.fromId(accentId)
                            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.ColorLens,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "内置主题色",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            ClawTag(
                                                text = "当前：${currentAccent.label}",
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                icon = Icons.Rounded.Check
                                            )
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "点按色板立即切换",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    for (accent in ClawAccent.entries) {
                                        AccentSwatch(
                                            accent = accent,
                                            selected = accent.id == currentAccent.id,
                                            onClick = { ThemeModeHolder.setAccent(accent.id) }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }

                        ShadeSectionLabel("悬浮球")
                        ClawGroupCard {
                            ClawSettingRow(
                                icon = Icons.Rounded.Tune,
                                title = "悬浮球外观与位置",
                                subtitle = "大小、不透明度、默认展开、贴边",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenOverlay,
                                showDivider = false
                            )
                        }
                    }

                    // ── 通知 ──────────────────────────────────────────
                    SettingsTab.NOTIFY -> {
                        ShadeSectionLabel("通知")
                        ClawGroupCard {
                            ClawToggleRow(
                                icon = Icons.Rounded.NotificationsActive,
                                title = "通知栏提问",
                                subtitle = notificationReplySubtitle,
                                checked = notificationReplyEnabled,
                                onCheckedChange = onToggleNotificationReply,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Notifications,
                                title = "通知使用权",
                                subtitle = "仅在本机读取最近通知用于整理；你提问或触发规则时，相关内容才会发给你配置的 AI 服务商",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = { openShadeSystemPage(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
                            )
                            ClawToggleRow(
                                icon = Icons.Rounded.Shield,
                                title = "通知证据核验",
                                subtitle = evidenceSubtitle,
                                checked = notificationEvidenceEnabled,
                                onCheckedChange = { viewModel.setNotificationEvidenceEnabled(it) },
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Key,
                                title = "网络证据检索 Key",
                                subtitle = if (serpApiConfigured) {
                                    "已配置（加密保存）；仅用于核实可疑的营销或订票信息"
                                } else {
                                    "未配置：缺少 Key 时不会联网核实，也不会拦下通知"
                                },
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    serpApiInput = ""
                                    showSerpApiDialog = true
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Tune,
                                title = "通知过滤名单",
                                subtitle = "银行、验证码、健康类应用的通知始终不接收；可另设不接收与只接收名单",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    blocklistInput = notificationBlocklist
                                    allowlistInput = notificationAllowlist
                                    showFilterDialog = true
                                },
                                showDivider = false
                            )
                        }
                    }

                    // ── 服务 ──────────────────────────────────────────
                    SettingsTab.SERVICES -> {
                        ShadeSectionLabel("助手服务")
                        ClawGroupCard {
                            ClawToggleRow(
                                icon = Icons.Rounded.PictureInPictureAlt,
                                title = "悬浮球",
                                subtitle = overlaySubtitle,
                                checked = overlayOn,
                                onCheckedChange = onToggleOverlay,
                                tint = if (overlayEnabled && !overlayGranted) StatusPending else MaterialTheme.colorScheme.secondary
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Tune,
                                title = "悬浮球外观与位置",
                                subtitle = "大小、不透明度、默认展开、贴边",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenOverlay
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Mic,
                                title = "唤醒词与语音",
                                subtitle = "语音输入、自动朗读与唤醒词「CellClaw」",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenVoice
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Shield,
                                title = "权限模式与操作确认",
                                subtitle = profileSubtitle,
                                tint = if (permissionProfile == PermissionProfile.FULL_AUTO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                onClick = onOpenApprovals
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Shield,
                                title = "能力档位",
                                subtitle = "最高权限档：${capabilityTierLock.plainLabel()} · 已就绪 ${capabilitySnapshot.available.size} 项",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    viewModel.refreshCapabilitySnapshot()
                                    showCapabilityDialog = true
                                },
                                trailing = {
                                    ClawTag(
                                        text = "详情",
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "技能",
                                subtitle = "用日常中文描述想让助手替你完成的事",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenSkills
                            )
                            ClawToggleRow(
                                icon = Icons.Rounded.Public,
                                title = "通知共享服务",
                                subtitle = mcpServerSubtitle,
                                checked = mcpServerEnabled,
                                onCheckedChange = onToggleMcpServer,
                                tint = MaterialTheme.colorScheme.primary,
                                showDivider = mcpServerEnabled
                            )
                            if (mcpServerEnabled) {
                                ClawSettingRow(
                                    icon = Icons.Rounded.Key,
                                    title = "访问口令",
                                    subtitle = "点按查看本机地址与访问口令（请勿分享给不可信应用）",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    onClick = {
                                        viewModel.ensureMcpToken()
                                        showMcpDialog = true
                                    },
                                    showDivider = false
                                )
                            }
                        }
                    }

                    // ── 高级 ──────────────────────────────────────────
                    SettingsTab.ADVANCED -> {
                        ShadeSectionLabel("高级")
                        ClawGroupCard {
                            ClawToggleRow(
                                icon = Icons.Rounded.Build,
                                title = "开发者选项",
                                subtitle = "显示专业术语、原始地址与工具清单；普通使用无需开启",
                                checked = showDeveloperOptions,
                                onCheckedChange = { viewModel.setShowDeveloperOptions(it) },
                                tint = MaterialTheme.colorScheme.primary,
                                showDivider = false
                            )
                        }

                        ShadeSectionLabel("工具与服务")
                        ClawGroupCard {
                            ClawToggleRow(
                                icon = Icons.Rounded.Public,
                                title = if (showDeveloperOptions) "本地通知 MCP（服务端）" else "通知共享服务",
                                subtitle = mcpServerSubtitle,
                                checked = mcpServerEnabled,
                                onCheckedChange = onToggleMcpServer,
                                tint = MaterialTheme.colorScheme.primary,
                                showDivider = mcpServerEnabled
                            )
                            if (mcpServerEnabled) {
                                ClawSettingRow(
                                    icon = Icons.Rounded.Key,
                                    title = "访问口令",
                                    subtitle = "点按查看本机地址与访问口令（请勿分享给不可信应用）",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    onClick = {
                                        viewModel.ensureMcpToken()
                                        showMcpDialog = true
                                    }
                                )
                            }
                            ClawSettingRow(
                                icon = Icons.Rounded.Public,
                                title = if (showDeveloperOptions) "MCP 客户端" else "外部工具服务",
                                subtitle = if (mcpClientConfigs.isEmpty()) {
                                    "未配置；可连接外部工具服务（网址 / 实时通道 / 本地命令），使用前默认需要你同意"
                                } else {
                                    mcpClientConfigs.joinToString("，") { cfg ->
                                        "${cfg.name}（${mcpStatusLabel(cfg, mcpClientStatuses[cfg.name])}）"
                                    }
                                },
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    viewModel.refreshMcpClientConfigs()
                                    // 打开列表时后台重试连接，状态由 mcpClientManager.statuses StateFlow 实时驱动
                                    viewModel.refreshMcpClients()
                                    showMcpClientDialog = true
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Shield,
                                title = "能力档位",
                                subtitle = "最高权限档：${capabilityTierLock.plainLabel()} · 已就绪 ${capabilitySnapshot.available.size} 项",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    viewModel.refreshCapabilitySnapshot()
                                    showCapabilityDialog = true
                                },
                                trailing = {
                                    ClawTag(
                                        text = "详情",
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Info,
                                title = "崩溃报告",
                                subtitle = "记录异常退出信息，仅保存在本机；下次启动会提示，可随时清除",
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    val report = viewModel.pendingCrashReport()
                                    if (report == null) {
                                        crashDialogTitle = "崩溃报告"
                                        crashDialogText = buildString {
                                            append("没有待处理的崩溃报告。\n\n")
                                            append("已开启：异常退出时自动记录出错位置与最近的操作，脱敏后只保存在本机（最多保留 20 份），下次启动会提醒你，可随时清除。")
                                            if (showDeveloperOptions) {
                                                append("\n\n技术细节：最近 100 条面包屑（每条 ≤200 字）、链到上一崩溃处理器、线程+堆栈+轨迹脱敏落盘、最多 20 份、下次启动后台通知、2 分钟内最多自动重启 3 次防崩溃循环。")
                                            }
                                        }
                                        crashDialogHasPending = false
                                    } else {
                                        crashDialogTitle = "上次运行崩溃 · ${report.threadName}"
                                        crashDialogText = report.content
                                        crashDialogHasPending = true
                                    }
                                    showCrashDialog = true
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Tune,
                                title = "单次任务步数上限",
                                subtitle = "达到上限自动停止，避免模型反复调用工具消耗额度",
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = { showIterationsDialog = true },
                                trailing = {
                                    ClawTag(
                                        text = "$maxIterations 步",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            )
                            ClawSettingRow(
                                icon = Icons.Rounded.Public,
                                title = "更新下载源",
                                subtitle = updateMirrorSummary,
                                tint = MaterialTheme.colorScheme.secondary,
                                onClick = {
                                    viewModel.refreshUpdateMirrorDialog()
                                    showMirrorDialog = true
                                },
                                showDivider = false
                            )
                        }
                    }
                }

                // 给底部悬浮导航留出完整空间，避免末尾内容被遮住半截
                Spacer(Modifier.height(bottomInset + 24.dp))

                Text(
                    text = "CellClaw v${BuildConfig.VERSION_NAME} · Shade 设计",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                )
            }
        }
    }

    if (showMcpDialog) {
        val token = mcpAccessToken.ifBlank { "生成中…" }
        ClawDialog(
            onDismissRequest = { showMcpDialog = false },
            icon = Icons.Rounded.Public,
            title = if (showDeveloperOptions) "本地通知 MCP" else "本机通知服务",
            confirmLabel = "复制口令并关闭",
            onConfirm = {
                val generated = viewModel.ensureMcpToken()
                runCatching {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("CellClaw MCP Token", generated))
                }
                showMcpDialog = false
            },
            dismissLabel = "关闭",
            text = {
                Text(
                    "仅本机可访问，其他设备无法连接。把下面的访问口令填到桌面端或 IDE 的设置里即可。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ClawTonalBox(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = token,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    "访问口令：仅本机可用；支持三种方式（请求头、基础认证或网址参数）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showDeveloperOptions) {
                    Text(
                        "端点：${viewModel.mcpEndpoint()}\n" +
                            "鉴权：Authorization: Bearer <令牌>（兼容 Basic 或 ?token=，仅 127.0.0.1）\n" +
                            "工具：getCurrentNotifications / waitForNotification / stopWaitingForNotification / getNotificationDigest / getInterruptDecisions / recordInterruptionFeedback / dismissNotification / dismissNotifications / markNotificationsOpened；支持 ?level=critical 过滤；SSE 推送 notifications/message；限流 100 次/15 分钟。",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    if (showSerpApiDialog) {
        ClawDialog(
            onDismissRequest = { showSerpApiDialog = false },
            icon = Icons.Rounded.Shield,
            title = "网络证据检索 Key",
            confirmLabel = "保存",
            onConfirm = {
                viewModel.saveSerpApiKey(serpApiInput)
                serpApiInput = ""
                showSerpApiDialog = false
            },
            dismissLabel = if (serpApiConfigured) "清除 Key" else "取消",
            onDismiss = {
                if (serpApiConfigured) viewModel.clearSerpApiKey()
                serpApiInput = ""
                showSerpApiDialog = false
            },
            text = {
                Text(
                    "用于对「限时、降价、订票」等可疑说法做联网核实。Key 加密保存在这台手机上，不会出现在导出备份中。未配置或检索失败时保留原通知，不会悄悄拦下。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = serpApiInput,
                    onValueChange = { serpApiInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (serpApiConfigured) "输入新 Key 以替换" else "网络证据检索 Key") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )
                if (showDeveloperOptions) {
                    Text(
                        "服务：SerpApi（支持通过 Key 做实时网页检索）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    if (showFilterDialog) {
        ClawDialog(
            onDismissRequest = { showFilterDialog = false },
            icon = Icons.Rounded.Tune,
            title = "通知过滤名单",
            confirmLabel = "保存",
            onConfirm = {
                viewModel.setNotificationLists(blocklistInput, allowlistInput)
                showFilterDialog = false
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "银行、验证码、两步验证、健康类应用以及 CellClaw 自己的通知始终在入口拦下：不保存、不共享、也不参与核实。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showDeveloperOptions) {
                    Text(
                        "匹配规则：包名包含 .banking/.bank/.authenticator/.otp/.health/.medical/.2fa/.totp。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = blocklistInput,
                    onValueChange = { blocklistInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("不接收的应用（包名，逗号或空格分隔）") }
                )
                OutlinedTextField(
                    value = allowlistInput,
                    onValueChange = { allowlistInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("只接收这些应用（留空=不限制）") }
                )
            }
        )
    }

    if (showMirrorDialog) {
        ClawDialog(
            onDismissRequest = { showMirrorDialog = false },
            icon = Icons.Rounded.Public,
            title = "更新下载源",
            confirmLabel = "完成",
            onConfirm = { showMirrorDialog = false },
            dismissLabel = "关闭",
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "下载方式",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ClawPill(
                            text = "自动选择",
                            selected = !updateSourceFixed,
                            onClick = { viewModel.selectAutoUpdateSource() },
                            leadingIcon = Icons.Rounded.AutoAwesome,
                            modifier = Modifier.weight(1f),
                            fillWidth = true
                        )
                        ClawPill(
                            text = "指定来源",
                            selected = updateSourceFixed,
                            onClick = {
                                if (!updateSourceFixed) {
                                    viewModel.selectFixedUpdateSource(
                                        updateSourceOrigin.ifBlank {
                                            updateSourceOptions.firstOrNull() ?: "direct"
                                        }
                                    )
                                }
                            },
                            leadingIcon = Icons.Rounded.Public,
                            modifier = Modifier.weight(1f),
                            fillWidth = true
                        )
                    }
                    Text(
                        if (updateSourceFixed) {
                            "只用所选来源下载，失败不会自动换其他来源；可随时切回自动选择。"
                        } else {
                            "下载前自动测速并排序，依次尝试、失败自动换下一个，最后直连 GitHub。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (updateSourceFixed) {
                        Text(
                            "选择下载源",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (origin in updateSourceOptions) {
                                ClawPill(
                                    text = sourceDisplayName(origin),
                                    selected = updateSourceOrigin == origin,
                                    onClick = { viewModel.selectFixedUpdateSource(origin) },
                                    leadingIcon = Icons.Rounded.Public,
                                    modifier = Modifier.fillMaxWidth(),
                                    fillWidth = true
                                )
                            }
                            ClawPill(
                                text = "直连 GitHub",
                                selected = updateSourceOrigin == "direct",
                                onClick = { viewModel.selectFixedUpdateSource("direct") },
                                leadingIcon = Icons.Rounded.Link,
                                modifier = Modifier.fillMaxWidth(),
                                fillWidth = true
                            )
                        }
                        OutlinedTextField(
                            value = customSourceInput,
                            onValueChange = { customSourceInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("自定义镜像地址（如 https://mirror.example）") },
                            trailingIcon = {
                                TextButton(
                                    onClick = { viewModel.selectFixedUpdateSource(customSourceInput.trim()) },
                                    enabled = customSourceInput.isNotBlank()
                                ) {
                                    Text("使用")
                                }
                            }
                        )
                    }

                    ClawTonalButton(
                        text = "重新获取推荐源并测速",
                        onClick = { viewModel.fetchUpdateMirrors() },
                        icon = Icons.Rounded.Speed,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = updateMirrorStatus.ifBlank { updateMirrorSummary },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = if (showDeveloperOptions) androidx.compose.ui.text.font.FontFamily.Monospace
                            else androidx.compose.ui.text.font.FontFamily.Default,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                    Text(
                        "安装包会先下载为临时文件，确认完整、未被篡改且签名一致后才会提示安装。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (showDeveloperOptions) {
                        Text(
                            "内置 ghproxy.net / ghfast.top / fastgit.cc / gh-proxy.com；推荐源清单 git.hiwiki.org/zh-CN/mirrors；两轮测速：2.2 秒快筛 + 7 秒复测，真实 Range 请求，返回 text/html 或超时的节点判为不可用。\n安装包先写入 .part 临时文件，fsync 后通过 zip/CRC/sha256 完整性校验才改名为正式 APK。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        )
    }

    if (showCapabilityDialog) {
        ClawDialog(
            onDismissRequest = { showCapabilityDialog = false },
            icon = Icons.Rounded.Shield,
            title = "能力档位",
            confirmLabel = "完成",
            onConfirm = { showCapabilityDialog = false },
            text = {
                Text(
                    "选择助手最多可以使用的权限档。助手只会用到这一档以内、并且已经开启的能力，不会悄悄提权。当前版本已接入「读取屏幕」；更高档位尚未接入，选了也不会自动获得能力。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tier in CapabilityTier.entries) {
                        ClawPill(
                            text = if (capabilityTierLock == tier) "已锁定 · ${tier.plainLabel()}" else tier.plainLabel(),
                            selected = capabilityTierLock == tier,
                            onClick = { viewModel.setCapabilityTierLock(tier) },
                            modifier = Modifier.fillMaxWidth(),
                            fillWidth = true
                        )
                    }
                }
                Text(
                    "档位从低到高：仅文字 → 读取屏幕 → 更高系统权限 → 最高权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "已就绪：$availableTierText。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showDeveloperOptions) {
                    Text(
                        "工具被拦截时：tier_locked = 已锁定档位未就绪（先显式提升档位）；missing_permission = 档位允许但权限/服务未开启（只提示授予权限）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    if (showCrashDialog) {
        ClawDialog(
            onDismissRequest = { showCrashDialog = false },
            icon = Icons.Rounded.Info,
            title = crashDialogTitle,
            confirmLabel = if (crashDialogHasPending) "清除待处理标记" else "知道了",
            onConfirm = {
                if (crashDialogHasPending) viewModel.clearCrashReport()
                showCrashDialog = false
            },
            dismissLabel = if (crashDialogHasPending) "关闭" else null,
            text = {
                Text(
                    text = crashDialogText,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        )
    }

    if (showMcpClientDialog) {
        ClawDialog(
            onDismissRequest = { showMcpClientDialog = false },
            icon = Icons.Rounded.Public,
            title = if (showDeveloperOptions) "MCP 客户端" else "外部工具服务",
            confirmLabel = "保存并连接",
            onConfirm = {
                if (mcpNameInput.isNotBlank()) {
                    viewModel.saveMcpClientServer(
                        name = mcpNameInput,
                        transport = mcpTransportInput,
                        url = mcpUrlInput,
                        command = mcpCommandInput,
                        token = mcpTokenInput,
                        tokenMode = if (showDeveloperOptions) mcpTokenModeInput else "bearer",
                        tokenParam = if (showDeveloperOptions) mcpTokenParamInput else "",
                        headersText = if (showDeveloperOptions) mcpHeadersInput else ""
                    )
                    mcpNameInput = ""
                    mcpUrlInput = ""
                    mcpCommandInput = ""
                    mcpTokenInput = ""
                    mcpTokenParamInput = ""
                    mcpHeadersInput = ""
                    mcpTokenModeInput = "bearer"
                }
            },
            dismissLabel = "关闭",
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "连接外部工具服务后，它的工具会出现在助手里，默认每次使用前都需要你同意。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((value, label) in listOf(
                            "http" to if (showDeveloperOptions) "http" else "网址",
                            "sse" to if (showDeveloperOptions) "sse" else "实时通道",
                            "stdio" to if (showDeveloperOptions) "stdio" else "本地命令"
                        )) {
                            ClawPill(
                                text = label,
                                selected = mcpTransportInput == value,
                                onClick = { mcpTransportInput = value },
                                modifier = Modifier.weight(1f),
                                fillWidth = true
                            )
                        }
                    }
                    OutlinedTextField(
                        value = mcpNameInput,
                        onValueChange = { mcpNameInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("服务名称（≤32 字符）") }
                    )
                    if (mcpTransportInput == "stdio") {
                        OutlinedTextField(
                            value = mcpCommandInput,
                            onValueChange = { mcpCommandInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("启动命令（含参数，支持引号）") }
                        )
                    } else {
                        OutlinedTextField(
                            value = mcpUrlInput,
                            onValueChange = { mcpUrlInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = {
                                Text(
                                    when {
                                        showDeveloperOptions && mcpTransportInput == "sse" -> "SSE 地址（…/sse）"
                                        showDeveloperOptions -> "MCP 地址（https://… 或本机 http://…）"
                                        mcpTransportInput == "sse" -> "实时通道地址"
                                        else -> "服务地址（https://… 或本机 http://…）"
                                    }
                                )
                            }
                        )
                    }
                    if (mcpTransportInput != "stdio" && showDeveloperOptions) {
                        Text(
                            "令牌传递方式（公网 http 携带 Bearer 令牌会被拒绝；跨主机重定向会剥离敏感头）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (mode in listOf("bearer", "basic", "header", "query")) {
                                ClawPill(
                                    text = mode,
                                    selected = mcpTokenModeInput == mode,
                                    onClick = { mcpTokenModeInput = mode },
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true
                                )
                            }
                        }
                        if (mcpTokenModeInput == "header" || mcpTokenModeInput == "query") {
                            OutlinedTextField(
                                value = mcpTokenParamInput,
                                onValueChange = { mcpTokenParamInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text(if (mcpTokenModeInput == "query") "令牌查询参数名（如 token）" else "令牌请求头名（如 X-Api-Key）") }
                            )
                        }
                        OutlinedTextField(
                            value = mcpHeadersInput,
                            onValueChange = { mcpHeadersInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("自定义请求头（每行 Name: Value，可空）") }
                        )
                    }
                    if (mcpTransportInput != "stdio") {
                        OutlinedTextField(
                            value = mcpTokenInput,
                            onValueChange = { mcpTokenInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = {
                                Text(
                                    if (showDeveloperOptions) "令牌（${mcpTokenModeInput}；可空，仅保存在 Keystore）"
                                    else "访问口令（选填，加密保存）"
                                )
                            },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                        )
                    }
                    if (mcpClientConfigs.isNotEmpty()) {
                        Text(
                            "已配置服务（保存并连接后会重新连接）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        mcpClientConfigs.forEach { cfg ->
                            val status = mcpClientStatuses[cfg.name]
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (showDeveloperOptions) {
                                        "${cfg.name} · ${cfg.transport} · ${mcpStatusLabel(cfg, status)}"
                                    } else {
                                        "${cfg.name} · ${mcpStatusLabel(cfg, status)}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                ClawPill(text = "移除", selected = false, onClick = { viewModel.removeMcpClientServer(cfg.name) })
                            }
                        }
                    }
                }
            }
        )
    }

    if (showIterationsDialog) {
        ClawDialog(
            onDismissRequest = { showIterationsDialog = false },
            icon = Icons.Rounded.Tune,
            title = "单次任务步数上限",
            confirmLabel = "完成",
            onConfirm = { showIterationsDialog = false },
            text = {
                Text(
                    "模型连续调用工具的轮数达到上限后会自动停止，避免停不下来持续消耗额度。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (value in listOf(5, 10, 15, 25)) {
                        ClawPill(
                            text = "$value 步",
                            selected = maxIterations == value,
                            onClick = {
                                viewModel.setMaxIterations(value)
                                showIterationsDialog = false
                            },
                            modifier = Modifier.weight(1f),
                            fillWidth = true
                        )
                    }
                }
            }
        )
    }
}

/** 下载源在界面上的展示名：直连显示中文名，镜像只显示域名（含非默认端口）。 */
private fun sourceDisplayName(origin: String): String =
    if (origin == "direct") "直连 GitHub"
    else origin.substringAfter("://").substringBefore('/').removePrefix("www.")

/** 档位在界面上的大白话名称（避免直接暴露 Shizuku / Root 等术语）。 */
private fun CapabilityTier.plainLabel(): String = when (this) {
    CapabilityTier.STANDARD -> "标准"
    CapabilityTier.ACCESSIBILITY -> "读取屏幕"
    CapabilityTier.SHIZUKU -> "更高系统权限"
    CapabilityTier.ROOT -> "最高权限"
}

/** 把 MCP 客户端状态翻译成用户可读文案（UX-3 / UX-9：状态实时来自 StateFlow，缺失时显示连接中/已停用）。 */
private fun mcpStatusLabel(
    config: com.cellclaw.mcp.McpServerConfig,
    status: com.cellclaw.mcp.McpServerStatus?
): String {
    if (!config.enabled) return "已停用"
    if (status == null) return "连接中…"
    return when (status.state) {
        com.cellclaw.mcp.McpClientState.READY ->
            "已连接" + (status.tools.takeIf { it > 0 }?.let { " · $it 个工具" } ?: "")
        com.cellclaw.mcp.McpClientState.CONNECTING -> "连接中…"
        com.cellclaw.mcp.McpClientState.RECONNECTING ->
            "重连中…" + (status.error?.takeIf { it.isNotBlank() }?.let { "（${it.take(40)}）" } ?: "")
        com.cellclaw.mcp.McpClientState.FAILED ->
            "连接失败" + (status.error?.takeIf { it.isNotBlank() }?.let { "：${it.take(48)}" } ?: "")
        com.cellclaw.mcp.McpClientState.DISCONNECTED -> "未连接"
    }
}

@Composable
private fun AccentSwatch(
    accent: ClawAccent,
    selected: Boolean,
    onClick: () -> Unit
) {
    val ringColor = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clawPressable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp)
    ) {
        // 选中：加粗主题色外环 + 留白间隙；未选中：细中性描边
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = ringColor,
                    shape = CircleShape
                )
                .padding(5.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(accent.swatch),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0E1318)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = "当前主题：${accent.label}",
                            tint = accent.swatch,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = accent.label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun openShadeSystemPage(context: Context, action: String) {
    runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
