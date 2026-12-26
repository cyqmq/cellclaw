package com.cellclaw.ui.screens

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.service.CellClawService
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.service.receivers.NotificationActionReceiver
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.ChatViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel
import com.cellclaw.wakeword.WakeWordService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通知栏 · Shade 版首页
 *
 * 把「通知栏」当作应用的第一界面：顶部下拉把手 + 大标题「通知栏」→ 控制中心快捷开关（真实联动）
 * → 常驻通知样式的助手卡片（直接提问、解释屏幕、停止）→ 待审批通知 → 最近动态 → 快捷提问。
 * 所有开关均联动真实的 SettingsViewModel / OverlayService / WakeWordService / CellClawService。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShadeHomeScreen(
    onOpenChat: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    onOpenFullSettings: () -> Unit = {},
    onOpenApprovals: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    bottomInset: Dp = 0.dp,
    viewModel: SettingsViewModel = hiltViewModel(),
    chatViewModel: ChatViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()

    val messages by chatViewModel.messages.collectAsState()
    val agentState by chatViewModel.agentState.collectAsState()
    val thinkingText by chatViewModel.thinkingText.collectAsState()
    val pendingApprovals by chatViewModel.pendingApprovals.collectAsState()
    val modelStatus by chatViewModel.modelStatus.collectAsState()
    val models by chatViewModel.models.collectAsState()
    // 没有任何已连接模型时（例如首次跳过配置）不把默认服务商当作当前模型
    val hasModel = modelStatus?.isReady == true
    val modelTagStatus = modelStatus?.takeIf { hasModel && (models.isNotEmpty() || (it.legacy && it.hasUsableKey)) }
    val needsModelSetup by chatViewModel.needsModelSetup.collectAsState()

    var hasNotificationPermission by remember { mutableStateOf(shadeHasNotificationPermission(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var micGranted by remember { mutableStateOf(shadeHasMicPermission(context)) }
    var notificationListenerEnabled by remember { mutableStateOf(shadeHasNotificationListener(context)) }
    var accessibilityConnected by remember { mutableStateOf(shadeHasAccessibility(context)) }
    var serviceRunning by remember { mutableStateOf(CellClawService.isRunning) }
    var awaitingOverlayGrant by remember { mutableStateOf(false) }

    var draft by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (granted) {
            viewModel.setNotificationReplyEnabled(true)
            shadeRefreshServiceNotification(context)
        }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
    }

    fun refreshAll() {
        hasNotificationPermission = shadeHasNotificationPermission(context)
        overlayGranted = Settings.canDrawOverlays(context)
        micGranted = shadeHasMicPermission(context)
        notificationListenerEnabled = shadeHasNotificationListener(context)
        accessibilityConnected = shadeHasAccessibility(context)
        serviceRunning = CellClawService.isRunning
        chatViewModel.refreshStatus()
    }

    LaunchedEffect(Unit) {
        chatViewModel.refreshStatus()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAll()
                if (awaitingOverlayGrant && overlayGranted) {
                    awaitingOverlayGrant = false
                    viewModel.setOverlayEnabled(true)
                    runCatching {
                        ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 麦克风已授权且唤醒词开启时，确保监听服务在运行
    LaunchedEffect(micGranted, wakeWordEnabled) {
        if (wakeWordEnabled && micGranted) {
            runCatching {
                context.startForegroundService(
                    Intent(context, WakeWordService::class.java).apply {
                        action = WakeWordService.ACTION_START
                    }
                )
            }
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            kotlinx.coroutines.delay(2600)
            notice = null
        }
    }

    fun toggleNotificationReply() {
        val target = !notificationReplyEnabled
        if (!target) {
            viewModel.setNotificationReplyEnabled(false)
            shadeRefreshServiceNotification(context)
        } else if (hasNotificationPermission || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            hasNotificationPermission = true
            viewModel.setNotificationReplyEnabled(true)
            shadeRefreshServiceNotification(context)
        } else {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun toggleOverlay() {
        val active = overlayEnabled && overlayGranted
        if (active) {
            viewModel.setOverlayEnabled(false)
            context.stopService(Intent(context, OverlayService::class.java))
        } else if (overlayGranted) {
            viewModel.setOverlayEnabled(true)
            if (viewModel.overlayStartExpanded.value) {
                OverlayService.showPanel(context)
            } else {
                runCatching {
                    ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
                }
            }
        } else {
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
    }

    fun toggleVoice() {
        val target = !voiceEnabled
        viewModel.setVoiceEnabled(target)
        if (target && !micGranted) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun toggleWakeWord() {
        val target = !wakeWordEnabled
        viewModel.setWakeWordEnabled(target)
        if (!target) {
            runCatching {
                context.startService(
                    Intent(context, WakeWordService::class.java).apply {
                        action = WakeWordService.ACTION_STOP
                    }
                )
            }
        } else if (!micGranted) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun toggleService() {
        if (serviceRunning) {
            runCatching {
                context.startService(
                    Intent(context, CellClawService::class.java).apply { action = CellClawService.ACTION_STOP }
                )
            }
            serviceRunning = false
        } else {
            runCatching {
                context.startForegroundService(
                    Intent(context, CellClawService::class.java).apply { action = CellClawService.ACTION_START }
                )
            }
            serviceRunning = true
        }
    }

    fun sendFromShade(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        // 没有可用模型时 sendMessage 会触发下方的「先连接一个 AI 模型」弹窗
        val sent = chatViewModel.sendMessage(trimmed)
        if (sent) notice = "已从通知栏发送给 CellClaw"
        return sent
    }

    // 统一状态机：未连接模型 → 未连接；有模型但后台未运行 → 待命；后台常驻 → 后台运行；生成中 → 处理中
    val assistantStateLabel = when {
        !hasModel -> "未连接模型"
        agentState != "idle" -> "处理中"
        serviceRunning -> "后台运行"
        else -> "待命"
    }
    val assistantRunning = hasModel && agentState != "idle"
    val assistantBackground = hasModel && serviceRunning
    val latestMessage = messages.lastOrNull { it.role == "assistant" || it.role == "error" }
    val recentMessages = messages.takeLast(4).reversed()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(360.dp).align(Alignment.TopCenter))

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = bottomInset + 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── 下拉把手 + 大标题 ─────────────────────────────────────
            item(key = "header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 42.dp, height = 5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "CELLCLAW · 通知中心",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "通知栏",
                                style = MaterialTheme.typography.headlineLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        ClawIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "刷新状态",
                            onClick = { refreshAll() }
                        )
                        Spacer(Modifier.width(8.dp))
                        ClawIconButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "打开设置",
                            onClick = onOpenSettingsTab
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val assistantActive = hasModel && (assistantRunning || assistantBackground)
                        ClawTag(
                            text = assistantStateLabel,
                            containerColor = if (assistantActive) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (assistantActive) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            icon = when {
                                !hasModel -> Icons.Rounded.Key
                                assistantRunning -> Icons.Rounded.AutoAwesome
                                assistantBackground -> Icons.Rounded.Bolt
                                else -> Icons.Rounded.PowerSettingsNew
                            }
                        )
                        ClawTag(
                            text = modelTagStatus?.let { "${it.providerShortName} · ${it.modelId.substringAfterLast('/')}" }
                                ?: "仅本地预览",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            icon = if (modelTagStatus != null) Icons.Rounded.AutoAwesome else Icons.Rounded.Smartphone
                        )
                        if (pendingApprovals.isNotEmpty()) {
                            ClawTag(
                                text = "${pendingApprovals.size} 项待确认",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                icon = Icons.Rounded.Shield
                            )
                        }
                    }
                }
            }

            // ── 控制中心：只放高频开关，权限单独弱化展示 ─────────────
            item(key = "control_center") {
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "控制中心",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "点按即可开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickTile(
                            icon = Icons.Rounded.NotificationsActive,
                            label = "通知栏提问",
                            status = if (notificationReplyEnabled) "已开启" else "未开启",
                            active = notificationReplyEnabled,
                            onClick = { toggleNotificationReply() },
                            modifier = Modifier.weight(1f)
                        )
                        QuickTile(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            label = "悬浮球",
                            status = when {
                                overlayEnabled && overlayGranted -> "已开启"
                                overlayEnabled -> "待授权"
                                else -> "未开启"
                            },
                            active = overlayEnabled && overlayGranted,
                            onClick = { toggleOverlay() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickTile(
                            icon = Icons.Rounded.Mic,
                            label = "语音输入",
                            status = if (voiceEnabled) "已开启" else "未开启",
                            active = voiceEnabled,
                            onClick = { toggleVoice() },
                            modifier = Modifier.weight(1f)
                        )
                        QuickTile(
                            icon = Icons.Rounded.RecordVoiceOver,
                            label = "唤醒词",
                            status = when {
                                wakeWordEnabled && !micGranted -> "待授权"
                                wakeWordEnabled -> "监听中"
                                else -> "未开启"
                            },
                            active = wakeWordEnabled && micGranted,
                            onClick = { toggleWakeWord() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "系统权限（可选）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PermissionPill(
                            icon = Icons.Rounded.Notifications,
                            label = "读取通知",
                            granted = notificationListenerEnabled,
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        PermissionPill(
                            icon = Icons.Rounded.CenterFocusStrong,
                            label = "识屏能力",
                            granted = accessibilityConnected,
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // ── 常驻通知样式的助手卡片 ───────────────────────────────
            item(key = "ongoing_notification") {
                OngoingAssistantCard(
                    agentState = agentState,
                    modelReady = hasModel,
                    online = serviceRunning,
                    latestText = latestMessage?.content,
                    thinkingText = thinkingText,
                    draft = draft,
                    onDraftChange = { draft = it },
                    onSend = {
                        if (sendFromShade(draft)) draft = ""
                    },
                    onOpenModels = onOpenModels,
                    onExplainScreen = {
                        runCatching {
                            context.sendBroadcast(
                                Intent(context, NotificationActionReceiver::class.java).apply {
                                    action = NotificationActionReceiver.ACTION_SCREENSHOT_EXPLAIN
                                }
                            )
                        }
                        notice = "已请求截屏解释，结果会出现在通知栏"
                    },
                    onStop = { chatViewModel.stopAgent() },
                    onOpenChat = onOpenChat
                )
            }

            // 发送提示
            item(key = "notice") {
                AnimatedVisibility(visible = notice != null) {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                notice.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // ── 待审批通知 ───────────────────────────────────────────
            if (pendingApprovals.isNotEmpty()) {
                item(key = "approval_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, start = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "待确认 · ${pendingApprovals.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        ClawTextButton(text = "全部处理", onClick = onOpenApprovals)
                    }
                }
                items(pendingApprovals, key = { "approval-${it.id}" }) { request ->
                    ApprovalShadeCard(
                        request = request,
                        onAllow = { chatViewModel.respondToApproval(request.id, ApprovalResult.APPROVED) },
                        onDeny = { chatViewModel.respondToApproval(request.id, ApprovalResult.DENIED) }
                    )
                }
            }

            // ── 快捷提问（连接模型后才有意义）─────────────────────────
            if (hasModel) {
                item(key = "suggestions") {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 4.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "快捷提问",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "直接发到对话",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val suggestions = listOf(
                                "帮我总结当前屏幕的重点",
                                "今天有什么安排？",
                                "整理一下未读通知",
                                "你现在在做什么？"
                            )
                            for (s in suggestions) {
                                ClawPill(
                                    text = s,
                                    selected = false,
                                    onClick = { sendFromShade(s) },
                                    leadingIcon = Icons.Rounded.AutoAwesome
                                )
                            }
                        }
                    }
                }
            }

            // ── 最近动态 ─────────────────────────────────────────────
            item(key = "recent") {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 4.dp, bottom = 8.dp, top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "最近对话",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        if (messages.isNotEmpty()) {
                            ClawTextButton(text = "查看全部", onClick = onOpenChat)
                        }
                    }
                    ClawCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(28.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        if (recentMessages.isEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ClawIconBadge(
                                    icon = Icons.Rounded.NotificationsNone,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    size = 40.dp,
                                    iconSize = 20.dp
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "还没有对话",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        if (hasModel) "在上方或「对话」页提问，回复会按时间显示在这里。"
                                        else "连接 AI 模型后，就能在这里提问，对话记录会显示在这里。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            recentMessages.forEachIndexed { index, message ->
                                RecentMessageRow(message = message, onClick = onOpenChat)
                                if (index != recentMessages.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 70.dp, end = 18.dp),
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "footer") {
                Text(
                    text = when {
                        !hasModel -> "未连接 AI 模型：现在只能浏览界面，连接后才能提问。"
                        !notificationReplyEnabled -> "提示：开启「通知栏提问」后，下拉通知栏就能直接提问。"
                        else -> "提示：下拉通知栏就能直接向 CellClaw 提问。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // 没连模型时从通知栏直接发消息 → 同样弹窗引导，而不是静默失败
        if (needsModelSetup) {
            ClawDialog(
                onDismissRequest = { chatViewModel.dismissModelSetupPrompt() },
                icon = Icons.Rounded.Key,
                title = "先连接一个 AI 模型",
                confirmLabel = "去连接",
                onConfirm = {
                    chatViewModel.dismissModelSetupPrompt()
                    onOpenModels()
                },
                dismissLabel = "再等等",
                text = {
                    Text(
                        "发消息前需要一个 AI 模型来回答。Key 只保存在这台手机上，费用由服务商直接收取，不经过 CellClaw。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            )
        }
    }
}

/* ─────────────────────────── 快捷开关卡片 ─────────────────────────── */

@Composable
private fun QuickTile(
    icon: ImageVector,
    label: String,
    status: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val sub = if (active) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
    else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = container,
        modifier = modifier.height(66.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(23.dp)
            )
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/* ─────────────────────────── 权限状态（弱化）─────────────────────────── */

@Composable
private fun PermissionPill(
    icon: ImageVector,
    label: String,
    granted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (granted) MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (granted) "已授权" else "未授权 · 去授权",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/* ─────────────────────────── 通知卡片 ─────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OngoingAssistantCard(
    agentState: String,
    modelReady: Boolean,
    online: Boolean,
    latestText: String?,
    thinkingText: String?,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onOpenModels: () -> Unit,
    onExplainScreen: () -> Unit,
    onStop: () -> Unit,
    onOpenChat: () -> Unit
) {
    val running = agentState != "idle"
    // 统一状态机：未连接模型 / 待命 / 后台运行 / 处理中 / 等待确认
    val stateLabel = when {
        !modelReady -> "未连接模型"
        agentState == "thinking" || agentState == "executing_tools" -> "处理中"
        agentState == "waiting_approval" -> "等待确认"
        agentState == "paused" -> "已暂停"
        agentState == "error" -> "出错了"
        online -> "后台运行"
        else -> "待命"
    }
    val stateColor = when {
        !modelReady -> MaterialTheme.colorScheme.onSurfaceVariant
        agentState == "thinking" || agentState == "executing_tools" -> MaterialTheme.colorScheme.primary
        agentState == "waiting_approval" -> StatusPending
        agentState == "error" -> MaterialTheme.colorScheme.error
        agentState == "paused" -> MaterialTheme.colorScheme.onSurfaceVariant
        online -> StatusConnected
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val body = when {
        !modelReady -> "还没有连接 AI 模型。连接后，就能在这里直接提问，或点「解释屏幕」看当前画面。"
        agentState == "thinking" && !thinkingText.isNullOrBlank() -> thinkingText
        latestText != null -> latestText
        else -> "输入问题，或点「解释屏幕」看看当前画面。"
    }

    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(30.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        // 通知卡片头部
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "CellClaw",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (modelReady && online) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(stateColor)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        stateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = stateColor
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )

        if (modelReady) {
            Spacer(Modifier.height(12.dp))
            // 快捷回复输入框
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend() }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (draft.isEmpty()) {
                                    Text(
                                        "问 CellClaw…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    ClawIconButton(
                        icon = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "发送到对话",
                        onClick = onSend,
                        enabled = draft.isNotBlank(),
                        containerColor = if (draft.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (draft.isNotBlank()) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 38.dp,
                        iconSize = 17.dp
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (modelReady) {
                ClawTonalButton(
                    text = "解释屏幕",
                    onClick = onExplainScreen,
                    icon = Icons.Rounded.CenterFocusStrong,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.height(40.dp)
                )
                ClawTonalButton(
                    text = "打开对话",
                    onClick = onOpenChat,
                    icon = Icons.Rounded.ChatBubble,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.height(40.dp)
                )
                if (running) {
                    ClawTonalButton(
                        text = "停止",
                        onClick = onStop,
                        icon = Icons.Rounded.Stop,
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.height(40.dp)
                    )
                }
            } else {
                ClawTonalButton(
                    text = "连接 AI 模型",
                    onClick = onOpenModels,
                    icon = Icons.Rounded.Key,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.height(40.dp)
                )
                ClawTonalButton(
                    text = "打开对话",
                    onClick = onOpenChat,
                    icon = Icons.Rounded.ChatBubble,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.height(40.dp)
                )
            }
        }
    }
}

/* ─────────────────────────── 待审批通知 ─────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalShadeCard(
    request: ApprovalRequest,
    onAllow: () -> Unit,
    onDeny: () -> Unit
) {
    val meta = ToolCatalog.meta(request.toolName)
    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(26.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.32f)),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ClawIconBadge(
                icon = Icons.Rounded.Shield,
                tint = MaterialTheme.colorScheme.error,
                container = MaterialTheme.colorScheme.errorContainer,
                size = 40.dp,
                iconSize = 20.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "等待你确认 · ${meta.title}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    request.description.ifBlank { meta.description },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ClawTag(
                text = meta.risk.label,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ClawTonalButton(
                text = "拒绝",
                onClick = onDeny,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            )
            ClawPrimaryButton(
                text = "允许",
                onClick = onAllow,
                icon = Icons.Rounded.Check,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            )
        }
    }
}

/* ─────────────────────────── 最近动态行 ─────────────────────────── */

@Composable
private fun RecentMessageRow(
    message: ChatMessage,
    onClick: () -> Unit
) {
    val (icon, tint, container, title) = when (message.role) {
        "user" -> RecentStyle(Icons.Rounded.Person, MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer, "你")
        "error" -> RecentStyle(Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer, "出错了")
        "tool" -> RecentStyle(Icons.Rounded.Build, MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer, message.toolName ?: "工具")
        else -> RecentStyle(Icons.Rounded.AutoAwesome, MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer, "CellClaw")
    }
    val timeText = remember(message.timestamp) {
        runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp)) }.getOrDefault("")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clawPressable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        ClawIconBadge(icon = icon, tint = tint, container = container, size = 40.dp, iconSize = 19.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (timeText.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                message.content.ifBlank { "（空）" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class RecentStyle(
    val icon: ImageVector,
    val tint: Color,
    val container: Color,
    val title: String
)

/* ─────────────────────────── 权限 / 状态辅助 ─────────────────────────── */

private fun shadeHasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun shadeHasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private fun shadeHasNotificationListener(context: Context): Boolean {
    val enabled = runCatching {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    }.getOrNull().orEmpty()
    return enabled.split(':').any { component ->
        component.startsWith(context.packageName + "/")
    }
}

private fun shadeHasAccessibility(context: Context): Boolean = runCatching {
    val am = context.getSystemService(AccessibilityManager::class.java)
    am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.id?.contains(context.packageName) == true }
}.getOrDefault(false)

private fun shadeRefreshServiceNotification(context: Context) {
    if (!CellClawService.isRunning) return
    runCatching {
        context.startService(
            Intent(context, CellClawService::class.java).apply {
                action = CellClawService.ACTION_REFRESH
            }
        )
    }
}
