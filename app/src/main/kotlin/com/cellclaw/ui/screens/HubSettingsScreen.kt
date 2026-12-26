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

/**
 * 设置 · Shade 版（底部导航「设置」标签页）
 *
 * 大标题「设置」→ 主题色分组标签 → 墨灰卡片：AI 模型（主入口置顶）→ 外观与主题（颜色模式三选一 + 4 枚内置主题色圆形色板）
 * → 助手与通知 → 数据与关于。这里是唯一的设置入口，不再保留第二个完整设置页。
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
    val maxIterations by viewModel.maxIterations.collectAsState()
    val mcpServerEnabled by viewModel.mcpServerEnabled.collectAsState()
    val mcpAccessToken by viewModel.mcpAccessToken.collectAsState()
    val notificationEvidenceEnabled by viewModel.notificationEvidenceEnabled.collectAsState()
    val serpApiConfigured by viewModel.serpApiConfigured.collectAsState()
    val notificationBlocklist by viewModel.notificationBlocklist.collectAsState()
    val notificationAllowlist by viewModel.notificationAllowlist.collectAsState()
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val modelList by modelViewModel.models.collectAsState()
    val activeModelId by modelViewModel.activeId.collectAsState()
    val activeModel = modelList.find { it.id == activeModelId }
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
            // 大标题（唯一设置页，右上角不再放第二个「完整设置」入口）
            Text(
                "设置",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 16.dp, top = 18.dp, bottom = 4.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                // ── AI 模型（主入口置顶）────────────────────────────────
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

                // ── 外观与主题 ──────────────────────────────────────────
                ShadeSectionLabel("外观与主题")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    // 颜色模式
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
                                    style = MaterialTheme.typography.bodySmall,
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

                    // 内置主题色（标题旁明确显示当前主题名）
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
                                    "点按色板立即切换；主色统一用于开关、选中态与分组标题",
                                    style = MaterialTheme.typography.bodySmall,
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

                // ── 助手与通知 ──────────────────────────────────────────
                ShadeSectionLabel("助手与通知")
                val overlayOn = overlayEnabled && overlayGranted
                val profileSubtitle = when (permissionProfile) {
                    PermissionProfile.FULL_AUTO -> "当前：全自动 · 所有操作自动放行（高风险）"
                    else -> "当前：${permissionProfile.displayName} · ${permissionProfile.description}"
                }
                ClawGroupCard {
                    ClawToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "通知栏提问",
                        subtitle = "在通知栏直接输入问题、查看回复",
                        checked = notificationReplyEnabled,
                        onCheckedChange = { enabled ->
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
                        },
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
                        subtitle = when {
                            overlayOn -> "已开启：在其他应用上层显示"
                            overlayEnabled && !overlayGranted -> "需要系统授权「显示在其他应用的上层」"
                            else -> "点开关启用，会先跳转系统授权"
                        },
                        checked = overlayOn,
                        onCheckedChange = { checked ->
                            if (checked) {
                                if (Settings.canDrawOverlays(context)) enableOverlay()
                                else requestOverlayPermission()
                            } else {
                                viewModel.setOverlayEnabled(false)
                                context.stopService(Intent(context, OverlayService::class.java))
                            }
                        },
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
                        icon = Icons.Rounded.Notifications,
                        title = "通知使用权",
                        subtitle = "仅在本机读取最近通知用于整理；你提问或触发规则时，相关内容才会发给你配置的 AI 服务商",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = { openShadeSystemPage(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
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
                        } else null
                    )
                    ClawToggleRow(
                        icon = Icons.Rounded.Public,
                        title = "本地通知 MCP",
                        subtitle = if (mcpServerEnabled) {
                            "已开启：仅监听 127.0.0.1:8765，使用令牌鉴权；仅本机可访问"
                        } else {
                            "关闭；开启后供本地桌面/IDE 通过 MCP 读取与等待通知"
                        },
                        checked = mcpServerEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.setMcpServerEnabled(enabled)
                            if (enabled) {
                                viewModel.ensureMcpToken()
                                showMcpDialog = true
                            }
                        },
                        tint = MaterialTheme.colorScheme.primary
                    )
                    if (mcpServerEnabled) {
                        ClawSettingRow(
                            icon = Icons.Rounded.Key,
                            title = "MCP 访问令牌",
                            subtitle = "点按查看端点与访问令牌（请勿分享给不可信应用）",
                            tint = MaterialTheme.colorScheme.secondary,
                            onClick = {
                                viewModel.ensureMcpToken()
                                showMcpDialog = true
                            }
                        )
                    }
                    ClawToggleRow(
                        icon = Icons.Rounded.Shield,
                        title = "通知证据核验",
                        subtitle = if (notificationEvidenceEnabled) {
                            "对限时/降价/订票等声明先用 SerpApi 实时检索再决定提醒；搜索失败保留原通知；来电、闹钟、消息、导航等直接送达"
                        } else {
                            "已关闭：通过入口过滤的通知直接送达，不做检索"
                        },
                        checked = notificationEvidenceEnabled,
                        onCheckedChange = { viewModel.setNotificationEvidenceEnabled(it) },
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Key,
                        title = "证据核验 SerpApi Key",
                        subtitle = if (serpApiConfigured) {
                            "已配置（Keystore 加密保存）；仅用于核验可疑营销/订票声明"
                        } else {
                            "未配置：缺少 Key 时不会检索，也绝不压制任何通知"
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
                        subtitle = "银行/验证码/2FA/健康类包始终入口拒收；可另设黑名单与白名单",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = {
                            blocklistInput = notificationBlocklist
                            allowlistInput = notificationAllowlist
                            showFilterDialog = true
                        }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "技能",
                        subtitle = "用日常中文描述想让助手替你完成的事",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenSkills,
                        showDivider = false
                    )
                }

                // ── 数据与关于 ──────────────────────────────────────────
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
            title = "本地通知 MCP",
            confirmLabel = "复制令牌并关闭",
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
                    "端点：${viewModel.mcpEndpoint()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "鉴权：Authorization: Bearer <令牌>（兼容 Basic 或 ?token=，仅 127.0.0.1）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    "工具：getCurrentNotifications / waitForNotification / stopWaitingForNotification / getNotificationDigest / getInterruptDecisions / recordInterruptionFeedback / dismissNotification / dismissNotifications / markNotificationsOpened；支持 ?level=critical 过滤；SSE 推送 notifications/message；限流 100 次/15 分钟。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
    }

    if (showSerpApiDialog) {
        ClawDialog(
            onDismissRequest = { showSerpApiDialog = false },
            icon = Icons.Rounded.Shield,
            title = "证据核验 SerpApi Key",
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
                    "用于对“限时、降价、订票”等声明做实时检索核验。Key 以 Android Keystore 加密保存，不会出现在导出备份中。未配置或检索失败时保留原通知，绝不静默。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = serpApiInput,
                    onValueChange = { serpApiInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (serpApiConfigured) "输入新 Key 以替换" else "SerpApi API Key") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                )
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
                    "银行、验证码、2FA、健康类包（.banking/.bank/.authenticator/.otp/.health/.medical/.2fa/.totp）与 CellClaw 自身通知始终在入口拒收，不进入内存、不上送 MCP、也不参与核验。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = blocklistInput,
                    onValueChange = { blocklistInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("黑名单包名（逗号或空格分隔）") }
                )
                OutlinedTextField(
                    value = allowlistInput,
                    onValueChange = { allowlistInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("白名单（留空=不限制；非空时只采集名单内）") }
                )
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
