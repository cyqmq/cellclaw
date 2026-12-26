package com.cellclaw.ui.screens

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.view.accessibility.AccessibilityManager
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.R
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolRisk
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.model.ModelStatus
import com.cellclaw.model.ProviderPresets
import com.cellclaw.screen.ScreenContextReader
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRisk
import com.cellclaw.skills.skillExamplePrompt
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.modelStatusColor
import com.cellclaw.ui.theme.modelStatusLabel
import com.cellclaw.ui.viewmodel.ChatViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天主页 · Bloom 版
 *
 * 视觉骨架：品牌顶栏 → 空态 Hero / 消息流 → 运行态卡片 → 悬浮输入坞（模型胶囊 + 附件 + 工具栏）。
 * 抽屉承载个人资料与全局导航，所有入口收进大圆角 tonal 卡片，保持「一屏专注对话」。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToSkills: () -> Unit,
    onNavigateToApprovals: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToAbout: () -> Unit = {},
    onNavigateToToolApprovals: () -> Unit = {},
    versionName: String = "0.4.6",
    initialMessage: String? = null,
    viewModel: ChatViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    bottomInset: Dp = 0.dp
) {
    val messages by viewModel.messages.collectAsState()
    val agentState by viewModel.agentState.collectAsState()
    val pendingApprovals by viewModel.pendingApprovals.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val needsModelSetup by viewModel.needsModelSetup.collectAsState()
    val models by viewModel.models.collectAsState()
    val activeModelId by viewModel.activeModelId.collectAsState()
    val pendingSkillConfirm by viewModel.pendingSkillConfirm.collectAsState()
    val pendingPrompt by viewModel.pendingPrompt.collectAsState()
    val pendingPromptConfirmed by viewModel.pendingPromptConfirmed.collectAsState()
    val pendingConversation by viewModel.pendingConversation.collectAsState()
    val thinkingText by viewModel.thinkingText.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val enabledSkills by viewModel.enabledSkills.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val userName by settingsViewModel.userName.collectAsState()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showNameDialog by remember { mutableStateOf(false) }
    var showClearConversationDialog by remember { mutableStateOf(false) }
    var overlayBannerDismissed by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var inputText by rememberSaveable { mutableStateOf("") }
    var showVoiceDisabledDialog by remember { mutableStateOf(false) }
    var showMicPermissionDialog by remember { mutableStateOf(false) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }
    var overlayPermissionPending by rememberSaveable { mutableStateOf(false) }

    var pendingScreenContext by remember { mutableStateOf<ScreenContextReader.ScreenContext?>(null) }
    var pendingFile by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingImage by remember { mutableStateOf<Pair<String, String>?>(null) }
    var readingScreen by remember { mutableStateOf(false) }
    var screenDialogMessage by remember { mutableStateOf<String?>(null) }
    var showPlusSheet by remember { mutableStateOf(false) }
    var showPlusSkills by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }

    var accessibilityConnected by remember { mutableStateOf(false) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var overlayRunning by remember { mutableStateOf(OverlayService.isRunning) }

    fun startOverlayFromUi() {
        if (!Settings.canDrawOverlays(context)) {
            overlayPermissionPending = true
            showOverlayPermissionDialog = true
        } else {
            viewModel.setOverlayEnabled(true)
            ContextCompat.startForegroundService(
                context,
                Intent(context, OverlayService::class.java)
            )
        }
    }

    // 回到聊天页时刷新模型 / 技能 / 权限 / 语音 / 全场景开关
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshStatus()
                overlayGranted = Settings.canDrawOverlays(context)
                overlayRunning = OverlayService.isRunning
                if (overlayPermissionPending && overlayGranted) {
                    overlayPermissionPending = false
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
    LaunchedEffect(Unit) { viewModel.refreshStatus() }

    // 从 adb 或外部 Intent 传入的消息只自动发送一次
    var initialHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialMessage) {
        if (!initialMessage.isNullOrBlank() && !initialHandled) {
            initialHandled = true
            viewModel.requestSend(initialMessage)
        }
    }

    // 从技能页点击「运行」返回聊天页（技能页已完成真实运行确认）
    LaunchedEffect(pendingPrompt) {
        val prompt = pendingPrompt
        if (!prompt.isNullOrBlank()) {
            val confirmed = pendingPromptConfirmed
            viewModel.consumePendingPrompt()
            viewModel.consumePendingPromptConfirmed()
            if (confirmed) viewModel.runConfirmedPrompt(prompt) else viewModel.requestSend(prompt)
        }
    }

    // 从历史页打开会话或新建会话
    LaunchedEffect(pendingConversation) {
        val target = pendingConversation
        if (!target.isNullOrBlank()) {
            viewModel.consumePendingConversation()
            if (target == ChatViewModel.NEW_CONVERSATION) {
                viewModel.newConversation()
            } else {
                viewModel.openConversation(target)
            }
        }
    }

    // 全场景状态轮询（无障碍 / 悬浮球）
    LaunchedEffect(Unit) {
        val am = context.getSystemService(AccessibilityManager::class.java)
        while (true) {
            accessibilityConnected = runCatching {
                am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    .any { it.id?.contains(context.packageName) == true }
            }.getOrDefault(false)
            overlayGranted = Settings.canDrawOverlays(context)
            overlayRunning = OverlayService.isRunning
            delay(2_000)
        }
    }

    // ── 权限与系统入口 ───────────────────────────────────────────────────

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startVoiceInput() else showMicPermissionDialog = true
    }

    fun readScreenForContext() {
        if (readingScreen) return
        readingScreen = true
        scope.launch {
            val result = viewModel.readScreenContext()
            readingScreen = false
            result.onSuccess { ctx ->
                if (ctx.packageName == context.packageName) {
                    screenDialogMessage = "读到的是 CellClaw 自己的界面。\n识屏用于读取你正在看的其他应用：请切到目标应用后，从悬浮球点「识屏提问」，或在输入框工具栏点这里重新读取。"
                } else {
                    pendingScreenContext = ctx
                }
            }.onFailure { error ->
                val msg = error.message ?: "读取屏幕失败"
                screenDialogMessage = if (accessibilityConnected) {
                    "识屏失败：$msg"
                } else {
                    "还没有开启无障碍服务，无法读取当前屏幕文字。\n到「设置 → 无障碍 → CellClaw」开启后即可识屏。"
                }
            }
        }
    }

    // ── 文件与图片选择 ───────────────────────────────────────────────────

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = queryDisplayName(context, uri) ?: "文件"
                        val bytes = context.contentResolver.openInputStream(uri)
                            ?.use { it.readBytes() } ?: ByteArray(0)
                        name to String(bytes, Charsets.UTF_8).take(12000)
                    }.getOrNull()
                }
                if (loaded != null) {
                    pendingFile = loaded
                    pendingImage = null
                } else {
                    screenDialogMessage = "读取文件失败，请换一个文件重试。"
                }
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                        val bytes = context.contentResolver.openInputStream(uri)
                            ?.use { it.readBytes() } ?: ByteArray(0)
                        if (bytes.isEmpty()) null
                        else if (bytes.size > 4 * 1024 * 1024) null
                        else Base64.encodeToString(bytes, Base64.NO_WRAP) to mime
                    }.getOrNull()
                }
                if (loaded != null) {
                    pendingImage = loaded
                    pendingFile = null
                } else {
                    screenDialogMessage = "图片读取失败或超过 4MB，请换一张更小的图片。"
                }
            }
        }
    }

    fun submitInput() {
        val text = inputText.trim()
        val ctx = pendingScreenContext
        val file = pendingFile
        val image = pendingImage
        if (text.isEmpty() && ctx == null && file == null && image == null) return
        val sent = when {
            image != null -> viewModel.sendWithImage(text, image.first, image.second)
            ctx != null -> viewModel.sendWithScreenContext(text, ctx)
            file != null -> viewModel.sendWithFile(text, file.first, file.second)
            else -> viewModel.requestSend(text)
        }
        // 模型未连接时保留已输入的内容和附件，连好模型回来可以直接发
        if (!sent) return
        inputText = ""
        pendingScreenContext = null
        pendingFile = null
        pendingImage = null
        scope.launch {
            if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
        }
    }

    val isAgentRunning = agentState != "idle"
    val overlayActive = overlayEnabled && overlayGranted && overlayRunning
    // 模型胶囊：确实有可用模型（或已配好的旧版单服务商）才显示具体模型，否则显示「连接 AI 模型」
    val modelChipStatus = modelStatus?.takeIf { models.isNotEmpty() || (it.legacy && it.hasUsableKey) }
    val chipNeedsFix = modelChipStatus?.needsConfig == true
    val chipStateColor = modelChipStatus?.let { modelStatusColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    val hasPayload = inputText.isNotBlank() || pendingScreenContext != null ||
        pendingFile != null || pendingImage != null

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(316.dp),
                drawerShape = RoundedCornerShape(topEnd = 36.dp, bottomEnd = 36.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                DrawerPanel(
                    userName = userName,
                    versionName = versionName,
                    overlayActive = overlayActive,
                    onEditName = { showNameDialog = true },
                    onNavigate = { action ->
                        scope.launch { drawerState.close() }
                        action()
                    },
                    onHistory = onNavigateToHistory,
                    onSkills = onNavigateToSkills,
                    onApprovals = onNavigateToToolApprovals,
                    onSettings = onNavigateToSettings,
                    onAbout = onNavigateToAbout
                )
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(360.dp).align(Alignment.TopCenter))

            Column(modifier = Modifier.fillMaxSize()) {
                // ── 品牌顶栏 ───────────────────────────────────────────
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ClawIconButton(
                        icon = Icons.Rounded.Menu,
                        contentDescription = "菜单",
                        onClick = { scope.launch { drawerState.open() } }
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CellClaw",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(chipStateColor)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = modelChipStatus?.let {
                                    "${it.providerShortName} · ${it.modelId.substringAfterLast('/')} · ${modelStatusLabel(it)}"
                                } ?: "还没有连接模型",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    ClawIconButton(
                        icon = Icons.Rounded.AddComment,
                        contentDescription = "新对话",
                        onClick = {
                            inputText = ""
                            pendingScreenContext = null
                            pendingFile = null
                            pendingImage = null
                            viewModel.newConversation()
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Box {
                        ClawIconButton(
                            icon = Icons.Rounded.MoreHoriz,
                            contentDescription = "更多",
                            onClick = { showOverflowMenu = true }
                        )
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            shape = RoundedCornerShape(24.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            DropdownMenuItem(
                                text = { Text("切换模型", style = MaterialTheme.typography.titleSmall) },
                                leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showOverflowMenu = false
                                    showModelPicker = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("清空当前对话", style = MaterialTheme.typography.titleSmall) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null, tint = MaterialTheme.colorScheme.tertiary) },
                                onClick = {
                                    showOverflowMenu = false
                                    showClearConversationDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("设置", style = MaterialTheme.typography.titleSmall) },
                                leadingIcon = { Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.secondary) },
                                onClick = {
                                    showOverflowMenu = false
                                    onNavigateToSettings()
                                }
                            )
                        }
                    }
                }

                // ── 悬浮球轻提示（仅空态显示，可关闭）──────────────────
                if (!overlayActive && messages.isEmpty() && !overlayBannerDismissed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (overlayEnabled && !overlayGranted) {
                                    overlayPermissionPending = true
                                    showOverlayPermissionDialog = true
                                } else {
                                    startOverlayFromUi()
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.PictureInPictureAlt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (overlayEnabled && !overlayGranted) "悬浮球未授权｜去授权"
                                    else "悬浮球未开启｜去开启",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        ClawIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "关闭提示",
                            onClick = { overlayBannerDismissed = true },
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            size = 32.dp,
                            iconSize = 16.dp
                        )
                    }
                }

                if (pendingApprovals.isNotEmpty()) {
                    Surface(
                        onClick = onNavigateToApprovals,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "有 ${pendingApprovals.size} 项操作等待你审批",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.error,
                                shape = CircleShape
                            ) {
                                Text(
                                    "去处理",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // ── 消息列表 / 空态 ────────────────────────────────────
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    if (messages.isEmpty()) {
                        item(key = "empty_state") {
                            EmptyChatState(
                                userName = userName,
                                modelStatus = modelStatus,
                                overlayActive = overlayActive,
                                onOpenModels = onNavigateToModels,
                                onSuggestion = { suggestion -> viewModel.requestSend(suggestion) }
                            )
                        }
                    } else {
                        items(messages, key = { it.id }) { message ->
                            ChatBubble(message = message)
                        }
                    }
                }

                // 自动滚动到最新消息
                LaunchedEffect(messages.size, agentState) {
                    if (messages.isNotEmpty()) {
                        listState.animateScrollToItem(messages.size - 1)
                    }
                }

                // ── 运行中 / 待审批卡片 ─────────────────────────────────
                var thinkingExpanded by remember { mutableStateOf(false) }
                AnimatedVisibility(
                    visible = isAgentRunning,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    val waitingApproval = agentState == "waiting_approval"
                    ClawCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        containerColor = if (waitingApproval) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(26.dp),
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (!waitingApproval) {
                                Box(
                                    modifier = Modifier.size(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.4.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                ClawIconBadge(
                                    icon = Icons.Rounded.Shield,
                                    tint = MaterialTheme.colorScheme.error,
                                    container = MaterialTheme.colorScheme.errorContainer,
                                    size = 32.dp,
                                    iconSize = 17.dp
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (agentState) {
                                        "thinking" -> "思考中…"
                                        "executing_tools" -> "正在执行工具…"
                                        "waiting_approval" -> "需要你确认后才能继续"
                                        "paused" -> "已暂停"
                                        else -> agentState
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (waitingApproval) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.primary
                                )
                                if (!waitingApproval && thinkingText != null) {
                                    Text(
                                        text = if (thinkingExpanded) "收起思考过程" else "点开查看思考过程",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            ClawIconButton(
                                icon = Icons.Rounded.Stop,
                                contentDescription = "停止",
                                onClick = { viewModel.stopAgent() },
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                size = 34.dp,
                                iconSize = 17.dp
                            )
                        }

                        if (waitingApproval && pendingApprovals.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            InlineApprovalCard(
                                request = pendingApprovals.first(),
                                onRespond = { result ->
                                    viewModel.respondToApproval(pendingApprovals.first().id, result)
                                }
                            )
                        }

                        if (thinkingText != null && !waitingApproval) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = thinkingText ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (thinkingExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .clawPressable(onClick = { thinkingExpanded = !thinkingExpanded })
                                    .padding(10.dp)
                                    .then(
                                        if (thinkingExpanded) Modifier
                                            .heightIn(max = 200.dp)
                                            .verticalScroll(rememberScrollState())
                                        else Modifier
                                    )
                            )
                        }
                    }
                }

                // ── 输入坞：模型胶囊 + 附件 + 输入框 + 工具栏 ──────────
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (bottomInset > 0.dp) Modifier.padding(bottom = bottomInset)
                                else Modifier.navigationBarsPadding()
                            )
                            .padding(horizontal = 12.dp)
                            .padding(top = 12.dp, bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val chipContainer = if (chipNeedsFix) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                            val chipContent = if (chipNeedsFix) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onSurface
                            Surface(
                                onClick = {
                                    if (modelChipStatus == null) onNavigateToModels() else showModelPicker = true
                                },
                                shape = CircleShape,
                                color = chipContainer,
                                border = BorderStroke(
                                    1.dp,
                                    if (chipNeedsFix) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                                ),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (modelChipStatus != null) {
                                        ModelAvatar(
                                            providerType = modelChipStatus.providerType,
                                            fallbackText = modelChipStatus.modelId,
                                            size = 24.dp
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            "${modelChipStatus.providerShortName} · ${modelChipStatus.modelId.substringAfterLast('/')}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = chipContent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(chipStateColor)
                                        )
                                        Spacer(Modifier.width(2.dp))
                                        Icon(
                                            Icons.Rounded.ArrowDropDown,
                                            contentDescription = "切换模型",
                                            tint = if (chipNeedsFix) chipContent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            "连接 AI 模型",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = chipContent,
                                            maxLines = 1
                                        )
                                        Spacer(Modifier.width(2.dp))
                                        Icon(
                                            Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            if (isListening) {
                                Spacer(Modifier.weight(1f))
                                ClawTag(
                                    text = "正在聆听…",
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    icon = Icons.Rounded.GraphicEq
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }

                        // 已附加资料胶囊
                        if (pendingScreenContext != null || pendingFile != null || pendingImage != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pendingScreenContext?.let { ctx ->
                                    AttachmentChip(
                                        icon = Icons.Rounded.CenterFocusStrong,
                                        label = "屏幕：${ctx.appLabel}"
                                    ) { pendingScreenContext = null }
                                }
                                pendingFile?.let { file ->
                                    AttachmentChip(
                                        icon = Icons.Rounded.AttachFile,
                                        label = "文件：${file.first}"
                                    ) { pendingFile = null }
                                }
                                pendingImage?.let {
                                    AttachmentChip(
                                        icon = Icons.Rounded.Image,
                                        label = "图片"
                                    ) { pendingImage = null }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    placeholder = {
                                        Text(
                                            when {
                                                isAgentRunning -> "正在回复，可点停止后再发送…"
                                                overlayActive -> "发消息，或在任意应用点悬浮球唤起我…"
                                                else -> "发消息，问 CellClaw 任何问题…"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    shape = RoundedCornerShape(24.dp),
                                    maxLines = 5,
                                    textStyle = MaterialTheme.typography.bodyLarge,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                        disabledBorderColor = Color.Transparent,
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        cursorColor = MaterialTheme.colorScheme.primary
                                    )
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ToolbarIcon(
                                        icon = if (isListening) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                        active = isListening,
                                        activeColor = MaterialTheme.colorScheme.error,
                                        contentDescription = when {
                                            !voiceEnabled -> "语音输入未开启"
                                            isListening -> "停止录音"
                                            else -> "语音输入"
                                        },
                                        onClick = {
                                            when {
                                                !voiceEnabled -> showVoiceDisabledDialog = true
                                                isListening -> viewModel.stopVoiceInput()
                                                else -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        }
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    ToolbarIcon(
                                        icon = Icons.Rounded.CenterFocusStrong,
                                        active = pendingScreenContext != null || readingScreen,
                                        contentDescription = "识屏：读取当前屏幕文字作为资料",
                                        onClick = { readScreenForContext() }
                                    )
                                    Spacer(Modifier.weight(1f))
                                    ToolbarIcon(
                                        icon = Icons.Rounded.Add,
                                        active = false,
                                        contentDescription = "添加到对话：文件、图片、技能",
                                        onClick = {
                                            showPlusSkills = false
                                            showPlusSheet = true
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    FilledIconButton(
                                        onClick = { submitInput() },
                                        enabled = hasPayload && !isAgentRunning,
                                        shape = CircleShape,
                                        modifier = Modifier.size(44.dp),
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        )
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = if (isAgentRunning) "正在回复，暂不可发送" else "发送",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 弹窗 ────────────────────────────────────────────────────────────

    if (needsModelSetup) {
        ClawDialog(
            onDismissRequest = { viewModel.dismissModelSetupPrompt() },
            icon = Icons.Rounded.Key,
            title = "先连接一个 AI 模型",
            confirmLabel = "去连接",
            onConfirm = {
                viewModel.dismissModelSetupPrompt()
                onNavigateToModels()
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

    if (showVoiceDisabledDialog) {
        ClawDialog(
            onDismissRequest = { showVoiceDisabledDialog = false },
            icon = Icons.Rounded.RecordVoiceOver,
            title = "语音输入未开启",
            confirmLabel = "去设置",
            onConfirm = {
                showVoiceDisabledDialog = false
                onNavigateToSettings()
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "到「设置 → 设备能力」开启「语音输入」后，就可以在聊天输入栏直接用语音提问。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    if (showMicPermissionDialog) {
        ClawDialog(
            onDismissRequest = { showMicPermissionDialog = false },
            icon = Icons.Rounded.MicOff,
            iconTint = MaterialTheme.colorScheme.error,
            title = "需要麦克风权限",
            confirmLabel = "去授权",
            onConfirm = {
                showMicPermissionDialog = false
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "语音输入需要使用麦克风。请授予权限后重试，或在系统设置中为 CellClaw 开启麦克风权限。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    if (showOverlayPermissionDialog) {
        ClawDialog(
            onDismissRequest = {
                showOverlayPermissionDialog = false
                overlayPermissionPending = false
            },
            icon = Icons.Rounded.PictureInPictureAlt,
            title = "开启悬浮球需要系统授权",
            confirmLabel = "去授权",
            onConfirm = {
                showOverlayPermissionDialog = false
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            dismissLabel = "稍后",
            onDismiss = {
                showOverlayPermissionDialog = false
                overlayPermissionPending = false
            },
            text = {
                Text(
                    "不离开当前应用，点悬浮球就能直接问。\n\n请在系统设置里允许「显示在其他应用的上层」，返回 CellClaw 后会自动开启悬浮球。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    screenDialogMessage?.let { message ->
        val needAccessibility = !accessibilityConnected &&
            (message.contains("无障碍") || message.contains("识屏失败"))
        ClawDialog(
            onDismissRequest = { screenDialogMessage = null },
            icon = Icons.Rounded.CenterFocusStrong,
            iconTint = MaterialTheme.colorScheme.secondary,
            title = "识屏提问",
            confirmLabel = if (needAccessibility) "去开启无障碍" else "知道了",
            onConfirm = {
                screenDialogMessage = null
                if (needAccessibility) openAccessibilitySettings(context)
            },
            dismissLabel = if (!overlayActive) "开启悬浮球" else null,
            onDismiss = {
                screenDialogMessage = null
                startOverlayFromUi()
            },
            text = {
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        )
    }

    if (showClearConversationDialog) {
        ClawDialog(
            onDismissRequest = { showClearConversationDialog = false },
            icon = Icons.Rounded.DeleteSweep,
            iconTint = MaterialTheme.colorScheme.error,
            title = "清空当前对话？",
            confirmLabel = "清空",
            onConfirm = {
                showClearConversationDialog = false
                viewModel.clearCurrentConversation()
            },
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            dismissLabel = "取消",
            text = {
                Text(
                    "将删除当前会话的全部消息，此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    if (showNameDialog) {
        var nameInput by remember(userName) { mutableStateOf(userName) }
        ClawDialog(
            onDismissRequest = { showNameDialog = false },
            icon = Icons.Rounded.Person,
            iconTint = MaterialTheme.colorScheme.secondary,
            title = "设置称呼",
            confirmLabel = "保存",
            onConfirm = {
                settingsViewModel.setUserName(nameInput.trim())
                showNameDialog = false
            },
            dismissLabel = "取消",
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("你的名字") },
                    placeholder = { Text("怎么称呼你（可选）") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }

    // 高风险技能运行前确认
    pendingSkillConfirm?.let { pending ->
        ClawDialog(
            onDismissRequest = { viewModel.cancelPendingSkill() },
            icon = Icons.Rounded.Shield,
            iconTint = MaterialTheme.colorScheme.error,
            title = "运行高风险技能？",
            confirmLabel = "仍要运行",
            onConfirm = { viewModel.confirmPendingSkill() },
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            dismissLabel = "取消",
            text = {
                Text(
                    "「${pending.skill.name}」${pending.skill.description}",
                    style = MaterialTheme.typography.bodyMedium
                )
                ClawTonalBox(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Text(
                        "此技能声明需批准",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "即使全局权限是「全自动」，运行中的发送消息、截屏、执行脚本等高危操作也会逐项停下来征求你的同意。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (pending.skill.riskTools.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "会用到：${pending.skill.riskTools.joinToString("、") { it.title }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        )
    }

    // “+” 面板：只放高频对话动作（文件 / 图片 / 技能快捷触发）
    if (showPlusSheet) {
        ClawSheet(
            onDismissRequest = { showPlusSheet = false },
            scrollable = true
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showPlusSkills) {
                    ClawIconButton(
                        icon = Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        onClick = { showPlusSkills = false },
                        size = 36.dp,
                        iconSize = 18.dp
                    )
                    Spacer(Modifier.width(10.dp))
                }
                ClawSheetTitle(
                    title = if (showPlusSkills) "选择技能" else "添加到对话",
                    subtitle = if (showPlusSkills) "点一下立即发送示例指令；高风险技能会先确认"
                    else "把资料或技能带进当前对话"
                )
            }

            if (!showPlusSkills) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickAddTile(
                        icon = Icons.Rounded.AttachFile,
                        label = "文件",
                        subtitle = "文本资料",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            showPlusSheet = false
                            filePicker.launch(arrayOf("text/*", "application/json", "application/xml"))
                        }
                    )
                    QuickAddTile(
                        icon = Icons.Rounded.Image,
                        label = "图片",
                        subtitle = "视觉问答",
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            showPlusSheet = false
                            imagePicker.launch("image/*")
                        }
                    )
                    QuickAddTile(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "技能",
                        subtitle = "快捷指令",
                        tint = MaterialTheme.colorScheme.tertiary,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.weight(1f),
                        onClick = { showPlusSkills = true }
                    )
                }
                Spacer(Modifier.height(14.dp))
                ClawTonalBox(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        "文件按文本附在问题后；图片需支持视觉的模型，单张 ≤ 4MB。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                if (enabledSkills.isEmpty()) {
                    ClawEmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "还没有启用的技能",
                        message = "去技能页开启，或新建一个技能。",
                        actionLabel = "去技能页",
                        onAction = {
                            showPlusSheet = false
                            onNavigateToSkills()
                        }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (skill in enabledSkills) {
                            SkillQuickRow(
                                skill = skill,
                                onClick = {
                                    showPlusSheet = false
                                    viewModel.requestSend(skillExamplePrompt(skill))
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    ClawSoftDivider()
                    ClawTextButton(
                        text = "管理技能",
                        onClick = {
                            showPlusSheet = false
                            onNavigateToSkills()
                        }
                    )
                }
            }
        }
    }

    // 模型快速切换面板
    if (showModelPicker) {
        ClawSheet(
            onDismissRequest = { showModelPicker = false },
            scrollable = true
        ) {
            ClawSheetTitle(title = "切换模型", subtitle = "选择当前对话使用的模型")
            if (models.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (model in models) {
                        val selected = model.id == activeModelId
                        ModelPickerRow(
                            providerType = model.providerType,
                            fallbackText = model.modelId,
                            title = model.title,
                            subtitle = "${ProviderPresets.byType(model.providerType)?.shortName ?: model.providerType} · ${model.modelId}",
                            selected = selected,
                            onClick = {
                                viewModel.selectModel(model.id)
                                showModelPicker = false
                            }
                        )
                    }
                }
            } else {
                // 旧版单服务商配置：只有真的填过 Key 才值得作为「当前模型」展示
                if (modelStatus?.let { it.legacy && it.hasUsableKey } == true) {
                    modelStatus?.let { status ->
                        ModelPickerRow(
                            providerType = status.providerType,
                            fallbackText = status.modelId,
                            title = status.modelId,
                            subtitle = "${status.providerName} · 当前模型",
                            selected = true,
                            onClick = null
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        "还没有保存的模型配置，去「管理模型」添加后可快速切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                } else {
                    Text(
                        "还没有连接模型。添加一个之后，就能在这里快速切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            ClawSoftDivider()
            Spacer(Modifier.height(6.dp))
            SheetActionRow(
                icon = Icons.Rounded.Tune,
                title = "管理模型",
                subtitle = "添加、切换或删除模型",
                onClick = {
                    showModelPicker = false
                    onNavigateToModels()
                }
            )
        }
    }
}

// ── 抽屉 ────────────────────────────────────────────────────────────────

@Composable
private fun DrawerPanel(
    userName: String,
    versionName: String,
    overlayActive: Boolean,
    onEditName: () -> Unit,
    onNavigate: (() -> Unit) -> Unit,
    onHistory: () -> Unit,
    onSkills: () -> Unit,
    onApprovals: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        ClawHeroCard(
            modifier = Modifier.fillMaxWidth(),
            gradient = ClawAccents.gradientHero,
            shape = RoundedCornerShape(28.dp),
            contentPadding = PaddingValues(18.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "CellClaw",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Text(
                            "会动手的全场景 AI 助手",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.86f)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClawTag(
                        text = "v$versionName",
                        containerColor = Color.White.copy(alpha = 0.22f),
                        contentColor = Color.White
                    )
                    ClawTag(
                        text = if (overlayActive) "悬浮球运行中" else "悬浮球未开启",
                        containerColor = Color.White.copy(alpha = 0.22f),
                        contentColor = Color.White,
                        icon = if (overlayActive) Icons.Rounded.Bolt else Icons.Rounded.PictureInPictureAlt
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            onClick = onEditName,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        userName.ifBlank { "未设置名字" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "点这里设置称呼",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Rounded.Edit,
                    contentDescription = "编辑名字",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "导航",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp, bottom = 4.dp)
        )
        DrawerItem(
            icon = Icons.Rounded.History,
            label = "聊天历史",
            subtitle = "查看与继续之前的对话",
            tint = MaterialTheme.colorScheme.primary,
            container = MaterialTheme.colorScheme.primaryContainer,
            onClick = { onNavigate(onHistory) }
        )
        DrawerItem(
            icon = Icons.Rounded.AutoAwesome,
            label = "技能",
            subtitle = "让 AI 按固定流程办事",
            tint = MaterialTheme.colorScheme.secondary,
            container = MaterialTheme.colorScheme.secondaryContainer,
            onClick = { onNavigate(onSkills) }
        )
        DrawerItem(
            icon = Icons.Rounded.Shield,
            label = "工具与权限审批",
            subtitle = "精细控制每个工具的权限",
            tint = MaterialTheme.colorScheme.tertiary,
            container = MaterialTheme.colorScheme.tertiaryContainer,
            onClick = { onNavigate(onApprovals) }
        )
        DrawerItem(
            icon = Icons.Rounded.Settings,
            label = "设置",
            subtitle = "模型、语音、悬浮球与数据",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceContainerHighest,
            onClick = { onNavigate(onSettings) }
        )

        Spacer(Modifier.weight(1f))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Spacer(Modifier.height(6.dp))
        DrawerItem(
            icon = Icons.Rounded.Info,
            label = "关于 CellClaw",
            subtitle = "版本 v$versionName",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            onClick = { onNavigate(onAbout) }
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun DrawerItem(
    icon: ImageVector,
    label: String,
    subtitle: String,
    tint: Color,
    container: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(22.dp))
            .clawPressable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ClawIconBadge(icon = icon, tint = tint, container = container, size = 42.dp, iconSize = 21.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
}

// ── 小组件 ─────────────────────────────────────────────────────────────

@Composable
private fun ToolbarIcon(
    icon: ImageVector,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val container = if (active) activeColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest
    val tint = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
    ClawIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        containerColor = container,
        contentColor = tint,
        size = 40.dp,
        iconSize = 20.dp
    )
}

@Composable
private fun AttachmentChip(
    icon: ImageVector,
    label: String,
    onRemove: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 11.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "移除$label",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clawPressable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ClawIconBadge(
            icon = icon,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            container = MaterialTheme.colorScheme.primaryContainer,
            size = 42.dp,
            iconSize = 21.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun QuickAddTile(
    icon: ImageVector,
    label: String,
    subtitle: String,
    tint: Color,
    container: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ClawIconBadge(icon = icon, tint = tint, container = container, size = 46.dp, iconSize = 23.dp)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SkillQuickRow(
    skill: Skill,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clawPressable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ClawIconBadge(
            icon = Icons.Rounded.AutoAwesome,
            tint = MaterialTheme.colorScheme.tertiary,
            container = MaterialTheme.colorScheme.tertiaryContainer,
            size = 38.dp,
            iconSize = 19.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                skill.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                skill.description.ifBlank { "点击发送示例指令" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (skill.risk == SkillRisk.HIGH) {
            Spacer(Modifier.width(8.dp))
            ClawTag(
                text = "需确认",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Rounded.PlayArrow,
            contentDescription = "运行",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ModelPickerRow(
    providerType: String,
    fallbackText: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: (() -> Unit)?
) {
    val shape = RoundedCornerShape(22.dp)
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
    val rowModifier = if (onClick != null) base.clawPressable(onClick = onClick) else base
    Row(
        modifier = rowModifier
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                else Color.Transparent
            )
            .padding(vertical = 9.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModelAvatar(providerType = providerType, fallbackText = fallbackText, size = 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = "当前模型",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyChatState(
    userName: String,
    modelStatus: ModelStatus?,
    overlayActive: Boolean,
    onOpenModels: () -> Unit,
    onSuggestion: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp, start = 6.dp, end = 6.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 品牌 Hero 标识
        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(36.dp))
                .background(Brush.linearGradient(ClawAccents.gradientHero)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = if (userName.isNotBlank()) "你好，$userName" else "嗨，我是 CellClaw",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                modelStatus?.needsConfig == true -> "先连接一个 AI 模型，就能开始提问。"
                overlayActive -> "直接输入，或在任意应用点悬浮球唤起我。"
                else -> "直接输入，问 CellClaw 任何问题。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (modelStatus != null && modelStatus.needsConfig) {
            // 只是还没配置（例如首次跳过）用主色引导；只有配置冲突才用错误色警示
            val conflict = modelStatus.mismatch != null
            val chipText = when {
                conflict -> "模型和服务商对不上 · 去调整"
                !modelStatus.baseUrlPresent -> "模型地址还没填 · 去补上"
                !modelStatus.hasUsableKey -> "还没连接 AI 模型 · 去连接"
                else -> "模型配置需要检查 · 去看看"
            }
            val container = if (conflict) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
            val content = if (conflict) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onPrimaryContainer
            Spacer(Modifier.height(14.dp))
            Surface(
                onClick = onOpenModels,
                color = container,
                shape = CircleShape,
                border = BorderStroke(1.dp, content.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (conflict) Icons.Rounded.WarningAmber else Icons.Rounded.Key,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        chipText,
                        style = MaterialTheme.typography.labelMedium,
                        color = content
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "试试这样问",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SuggestionChipView(
                icon = Icons.Rounded.BatteryFull,
                text = "现在手机电量多少？",
                tint = MaterialTheme.colorScheme.secondary,
                container = MaterialTheme.colorScheme.secondaryContainer,
                onClick = { onSuggestion("现在手机电量多少？") }
            )
            SuggestionChipView(
                icon = Icons.Rounded.ContentPaste,
                text = "看看剪贴板里有什么",
                tint = MaterialTheme.colorScheme.primary,
                container = MaterialTheme.colorScheme.primaryContainer,
                onClick = { onSuggestion("看看剪贴板里有什么") }
            )
            SuggestionChipView(
                icon = Icons.Rounded.Public,
                text = "搜一下今天的科技新闻",
                tint = MaterialTheme.colorScheme.tertiary,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                onClick = { onSuggestion("搜一下今天的科技新闻") }
            )
        }
    }
}

@Composable
private fun SuggestionChipView(
    icon: ImageVector,
    text: String,
    tint: Color,
    container: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(start = 7.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClawIconBadge(icon = icon, tint = tint, container = container, size = 28.dp, iconSize = 15.dp)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun InlineApprovalCard(
    request: ApprovalRequest,
    onRespond: (ApprovalResult) -> Unit
) {
    val meta = ToolCatalog.meta(request.toolName)
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        shape = RoundedCornerShape(20.dp),
        border = if (meta.risk == ToolRisk.HIGH) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
        } else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "允许执行「${meta.title}」？",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
                ClawTag(
                    text = meta.risk.label,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = request.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            val paramsText = request.parameters.toString()
            if (paramsText.length > 2) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = paramsText.take(160),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                ClawTonalButton(
                    text = "拒绝",
                    onClick = { onRespond(ApprovalResult.DENIED) },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                ClawPrimaryButton(
                    text = "允许",
                    onClick = { onRespond(ApprovalResult.APPROVED) },
                    modifier = Modifier.weight(1f)
                )
            }
            ClawTextButton(
                text = "总是允许这类操作",
                onClick = { onRespond(ApprovalResult.ALWAYS_ALLOW) },
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
fun ChatBubble(message: ChatMessage) {
    when {
        message.role == "user" -> {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Text(
                    text = message.content,
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomEnd = 8.dp, bottomStart = 24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.86f)
                                )
                            )
                        )
                        .padding(horizontal = 15.dp, vertical = 11.dp)
                )
            }
        }
        message.toolName != null -> {
            val toolMeta = ToolCatalog.meta(message.toolName)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClawIconBadge(
                    icon = Icons.Rounded.Build,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    size = 28.dp,
                    iconSize = 14.dp
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = toolMeta.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.5f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
        message.role == "error" -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                ClawIconBadge(
                    icon = Icons.Rounded.ErrorOutline,
                    tint = MaterialTheme.colorScheme.error,
                    container = MaterialTheme.colorScheme.errorContainer,
                    size = 30.dp,
                    iconSize = 17.dp
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = message.content,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(ClawAccents.gradientHero)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 24.dp, bottomEnd = 24.dp, bottomStart = 24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = message.content,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}

private fun openAccessibilitySettings(context: Context) {
    val cn = ComponentName(context, "com.cellclaw.service.CellClawAccessibility")
    var opened = false
    if (Build.VERSION.SDK_INT >= 36) {
        try {
            context.startActivity(
                Intent("android.settings.ACCESSIBILITY_DETAIL_SETTINGS").apply {
                    putExtra(Intent.EXTRA_COMPONENT_NAME, cn.flattenToString())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            opened = true
        } catch (_: Exception) {
        }
    }
    if (!opened) {
        context.startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

data class ChatMessage(
    val id: Long,
    val role: String,
    val content: String,
    val toolName: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
