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
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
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
import com.cellclaw.model.ProviderPresets
import com.cellclaw.screen.ScreenContextReader
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRisk
import com.cellclaw.skills.skillExamplePrompt
import com.cellclaw.ui.components.ModelAvatar
import com.cellclaw.ui.viewmodel.ChatViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天主页 —— 极简骨架 + 全场景入口。
 * - 顶栏：仅标题与操作入口；新对话 / 历史 / 技能（魔法棒）/ 设置
 * - 空态：一句随悬浮球状态变化的轻提示，不放技能卡片墙或能力胶囊
 * - 输入区：当前模型胶囊（唯一模型入口，点击快速切换）+ 模型状态 + 高对比输入框
 * - 工具栏只保留输入相关动作：语音 / 识屏 / + / 发送
 * - “+” 只收纳高频对话动作：文件、图片、技能快捷触发；工具权限、悬浮球与通知栏统一在设置页
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    settingsViewModel: SettingsViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val agentState by viewModel.agentState.collectAsState()
    val pendingApprovals by viewModel.pendingApprovals.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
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
        when {
            image != null -> viewModel.sendWithImage(text, image.first, image.second)
            ctx != null -> viewModel.sendWithScreenContext(text, ctx)
            file != null -> viewModel.sendWithFile(text, file.first, file.second)
            else -> viewModel.requestSend(text)
        }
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
    val hasPayload = inputText.isNotBlank() || pendingScreenContext != null ||
        pendingFile != null || pendingImage != null

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.width(300.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF14182B), Color(0xFF232748), Color(0xFF343A66))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "CellClaw",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "AI 助手",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 个人资料：头像 + 用户名（点击可编辑）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showNameDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            userName.ifBlank { "未设置名字" },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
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
                        Icons.Default.Edit,
                        contentDescription = "编辑名字",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(6.dp))

                DrawerItem(
                    icon = Icons.Default.History,
                    label = "聊天历史",
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToHistory()
                    }
                )
                DrawerItem(
                    icon = Icons.Default.AutoAwesome,
                    label = "技能",
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToSkills()
                    }
                )
                DrawerItem(
                    icon = Icons.Default.Shield,
                    label = "工具与权限审批",
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToToolApprovals()
                    }
                )
                DrawerItem(
                    icon = Icons.Default.Settings,
                    label = "设置",
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToSettings()
                    }
                )

                Spacer(Modifier.weight(1f))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DrawerItem(
                    icon = Icons.Default.Info,
                    label = "关于 CellClaw",
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToAbout()
                    }
                )
                Text(
                    "版本 v$versionName",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp)
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "菜单")
                        }
                    },
                    title = {
                        Text(
                            "CellClaw",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                inputText = ""
                                pendingScreenContext = null
                                pendingFile = null
                                pendingImage = null
                                viewModel.newConversation()
                            }
                        ) {
                            Icon(Icons.Default.AddComment, contentDescription = "新对话")
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("切换模型") },
                                    leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showModelPicker = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("清空当前对话") },
                                    leadingIcon = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showClearConversationDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("设置") },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onNavigateToSettings()
                                    }
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 未开启 / 未授权时的可点状态胶囊（仅空态显示，可关闭，不常驻）
            if (!overlayActive && messages.isEmpty() && !overlayBannerDismissed) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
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
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.PictureInPictureAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (overlayEnabled && !overlayGranted) "悬浮球未授权｜去授权"
                                else "悬浮球未开启｜去开启",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = { overlayBannerDismissed = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭提示",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (pendingApprovals.isNotEmpty()) {
                Surface(
                    onClick = onNavigateToApprovals,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "有 ${pendingApprovals.size} 项操作等待你审批",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "去处理",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 消息列表 / 空态
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                if (messages.isEmpty()) {
                    item(key = "empty_state") {
                        EmptyChatState(
                            modelStatus = modelStatus,
                            overlayActive = overlayActive,
                            onOpenModels = onNavigateToModels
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

            // 运行中 / 待审批浮层
            var thinkingExpanded by remember { mutableStateOf(false) }
            AnimatedVisibility(
                visible = isAgentRunning,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (agentState != "waiting_approval") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Default.Shield,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (agentState) {
                                    "thinking" -> "思考中..."
                                    "executing_tools" -> "正在执行工具..."
                                    "waiting_approval" -> "需要你确认后才能继续"
                                    "paused" -> "已暂停"
                                    else -> agentState
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (agentState == "waiting_approval")
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.stopAgent() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "停止",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (agentState == "waiting_approval" && pendingApprovals.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            InlineApprovalCard(
                                request = pendingApprovals.first(),
                                onRespond = { result ->
                                    viewModel.respondToApproval(pendingApprovals.first().id, result)
                                }
                            )
                        }

                        if (thinkingText != null && agentState != "waiting_approval") {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = thinkingText ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (thinkingExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .clickable { thinkingExpanded = !thinkingExpanded }
                                    .padding(8.dp)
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
            }

            // ── 输入区：模型胶囊 + 输入框 + 工具栏 ────────────────────────
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // 当前模型唯一的展示与入口：点击弹出快速切换面板（不直接跳管理页）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val needsConfig = modelStatus?.needsConfig == true
                        val stateColor = when {
                            modelStatus == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            modelStatus!!.needsConfig -> MaterialTheme.colorScheme.error
                            !modelStatus!!.tested -> Color(0xFFF59E0B)
                            else -> Color(0xFF22C55E)
                        }
                        Surface(
                            onClick = { showModelPicker = true },
                            shape = RoundedCornerShape(50),
                            color = if (needsConfig) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (needsConfig) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 5.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (modelStatus != null) {
                                    ModelAvatar(
                                        providerType = modelStatus!!.providerType,
                                        fallbackText = modelStatus!!.modelId,
                                        size = 18.dp
                                    )
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    modelStatus?.let {
                                        "${it.providerShortName} · ${it.modelId.substringAfterLast('/')}"
                                    } ?: "选择模型",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (needsConfig) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (modelStatus != null) {
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(stateColor)
                                    )
                                }
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = "切换模型",
                                    tint = if (needsConfig) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // 已附加资料胶囊
                    if (pendingScreenContext != null || pendingFile != null || pendingImage != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pendingScreenContext?.let { ctx ->
                                AttachmentChip(
                                    icon = Icons.Default.CenterFocusStrong,
                                    label = "屏幕：${ctx.appLabel}"
                                ) { pendingScreenContext = null }
                            }
                            pendingFile?.let { file ->
                                AttachmentChip(
                                    icon = Icons.Default.AttachFile,
                                    label = "文件：${file.first}"
                                ) { pendingFile = null }
                            }
                            pendingImage?.let {
                                AttachmentChip(
                                    icon = Icons.Default.Image,
                                    label = "图片"
                                ) { pendingImage = null }
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                shape = RoundedCornerShape(20.dp),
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
                                    .padding(start = 6.dp, end = 6.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ToolbarIcon(
                                    icon = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                    label = "",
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
                                ToolbarIcon(
                                    icon = Icons.Default.CenterFocusStrong,
                                    label = "",
                                    active = pendingScreenContext != null,
                                    contentDescription = "识屏：读取当前屏幕文字作为资料",
                                    onClick = { readScreenForContext() }
                                )
                                // 悬浮球 / 通知栏属于系统级入口，统一收进设置；输入框只保留输入相关动作
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        showPlusSkills = false
                                        showPlusSheet = true
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "添加到对话：文件、图片、技能",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(2.dp))
                                FilledIconButton(
                                    onClick = { submitInput() },
                                    enabled = hasPayload && !isAgentRunning,
                                    modifier = Modifier.size(40.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = if (isAgentRunning) "正在回复，暂不可发送" else "发送"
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

    if (showVoiceDisabledDialog) {
        AlertDialog(
            onDismissRequest = { showVoiceDisabledDialog = false },
            title = { Text("语音输入未开启") },
            text = {
                Text("到「设置 → 设备能力」开启「语音输入」后，就可以在聊天输入栏直接用语音提问。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showVoiceDisabledDialog = false
                        onNavigateToSettings()
                    }
                ) { Text("去设置") }
            },
            dismissButton = {
                TextButton(onClick = { showVoiceDisabledDialog = false }) { Text("取消") }
            }
        )
    }

    if (showMicPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showMicPermissionDialog = false },
            title = { Text("需要麦克风权限") },
            text = { Text("语音输入需要使用麦克风。请授予权限后重试，或在系统设置中为 CellClaw 开启麦克风权限。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMicPermissionDialog = false
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                ) { Text("去授权") }
            },
            dismissButton = {
                TextButton(onClick = { showMicPermissionDialog = false }) { Text("取消") }
            }
        )
    }

    if (showOverlayPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showOverlayPermissionDialog = false
                overlayPermissionPending = false
            },
            title = { Text("开启悬浮球需要系统授权") },
            text = { Text("不离开当前应用，点悬浮球就能直接问。\n\n请在系统设置里允许「显示在其他应用的上层」，返回 CellClaw 后会自动开启悬浮球。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOverlayPermissionDialog = false
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                ) { Text("去授权") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showOverlayPermissionDialog = false
                        overlayPermissionPending = false
                    }
                ) { Text("稍后") }
            }
        )
    }

    screenDialogMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { screenDialogMessage = null },
            title = { Text("识屏提问") },
            text = { Text(message) },
            confirmButton = {
                val needAccessibility = !accessibilityConnected &&
                    (message.contains("无障碍") || message.contains("识屏失败"))
                TextButton(
                    onClick = {
                        screenDialogMessage = null
                        if (needAccessibility) openAccessibilitySettings(context)
                    }
                ) { Text(if (needAccessibility) "去开启无障碍" else "知道了") }
            },
            dismissButton = if (!overlayActive) {
                {
                    TextButton(
                        onClick = {
                            screenDialogMessage = null
                            startOverlayFromUi()
                        }
                    ) { Text("开启悬浮球") }
                }
            } else null
        )
    }

    if (showClearConversationDialog) {
        AlertDialog(
            onDismissRequest = { showClearConversationDialog = false },
            title = { Text("清空当前对话？") },
            text = { Text("将删除当前会话的全部消息，此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConversationDialog = false
                        viewModel.clearCurrentConversation()
                    }
                ) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConversationDialog = false }) { Text("取消") }
            }
        )
    }

    if (showNameDialog) {
        var nameInput by remember { mutableStateOf(userName) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text("设置称呼") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("你的名字") },
                    placeholder = { Text("怎么称呼你（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        settingsViewModel.setUserName(nameInput.trim())
                        showNameDialog = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) { Text("取消") }
            }
        )
    }

    // 高风险技能运行前确认
    pendingSkillConfirm?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelPendingSkill() },
            icon = {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("运行高风险技能？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "「${pending.skill.name}」${pending.skill.description}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "此技能声明需批准",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                "即使全局权限是「全自动」，运行中的发送消息、截屏、执行脚本等高危操作也会逐项停下来征求你的同意。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (pending.skill.riskTools.isNotEmpty()) {
                                Text(
                                    "会用到：${pending.skill.riskTools.joinToString("、") { it.title }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmPendingSkill() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text("仍要运行") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPendingSkill() }) { Text("取消") }
            }
        )
    }

    // “+” 面板：只放高频对话动作（文件 / 图片 / 技能快捷触发），工具权限与悬浮球在设置页
    if (showPlusSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPlusSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showPlusSkills) {
                        IconButton(
                            onClick = { showPlusSkills = false },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.ArrowBack,
                                contentDescription = "返回",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        if (showPlusSkills) "选择技能" else "添加到对话",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    if (showPlusSkills) "点一下立即发送示例指令；高风险技能会先确认"
                    else "把资料或技能带进当前对话",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))

                if (!showPlusSkills) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickAddTile(
                            icon = Icons.Default.AttachFile,
                            label = "文件",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                filePicker.launch(arrayOf("text/*", "application/json", "application/xml"))
                            }
                        )
                        QuickAddTile(
                            icon = Icons.Default.Image,
                            label = "图片",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                imagePicker.launch("image/*")
                            }
                        )
                        QuickAddTile(
                            icon = Icons.Default.AutoAwesome,
                            label = "技能",
                            modifier = Modifier.weight(1f),
                            onClick = { showPlusSkills = true }
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "文件按文本附在问题后；图片需支持视觉的模型，单张 ≤ 4MB。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (enabledSkills.isEmpty()) {
                        Text(
                            "还没有启用的技能。去技能页开启，或新建一个技能。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        TextButton(
                            onClick = {
                                showPlusSheet = false
                                onNavigateToSkills()
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp)
                        ) { Text("去技能页") }
                    } else {
                        for (skill in enabledSkills) {
                            SkillQuickRow(
                                skill = skill,
                                onClick = {
                                    showPlusSheet = false
                                    viewModel.requestSend(skillExamplePrompt(skill))
                                }
                            )
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                        TextButton(
                            onClick = {
                                showPlusSheet = false
                                onNavigateToSkills()
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp)
                        ) { Text("管理技能") }
                    }
                }
            }
        }
    }

    // 模型快速切换面板
    if (showModelPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showModelPicker = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "切换模型",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "选择当前对话使用的模型",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))

                if (models.isNotEmpty()) {
                    for (model in models) {
                        val selected = model.id == activeModelId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.selectModel(model.id)
                                    showModelPicker = false
                                }
                                .padding(vertical = 9.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ModelAvatar(
                                providerType = model.providerType,
                                fallbackText = model.modelId,
                                size = 30.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    model.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    "${ProviderPresets.byType(model.providerType)?.shortName ?: model.providerType} · ${model.modelId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selected) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "当前模型",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                } else {
                    modelStatus?.let { status ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ModelAvatar(
                                providerType = status.providerType,
                                fallbackText = status.modelId,
                                size = 30.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(status.modelId, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${status.providerName} · 当前模型",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "当前模型",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        "还没有保存的模型配置，去「管理模型」添加后可快速切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SheetActionRow(
                    icon = Icons.Default.Tune,
                    title = "管理模型",
                    subtitle = "添加、编辑、测试连接或删除模型",
                    onClick = {
                        showModelPicker = false
                        onNavigateToModels()
                    }
                )
            }
        }
    }
}

// ── 小组件 ─────────────────────────────────────────────────────────────

private fun modelDotColor(status: ChatViewModel.ModelStatus?): Color = when {
    status == null -> Color(0xFF94A3B8)
    status.needsConfig -> Color(0xFFEF4444)
    !status.tested -> Color(0xFFF59E0B)
    else -> Color(0xFF22C55E)
}

@Composable
private fun ToolbarIcon(
    icon: ImageVector,
    label: String = "",
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val tint = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = if (label.isBlank()) 6.dp else 4.dp)
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        if (label.isNotBlank()) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = tint,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DrawerItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AttachmentChip(
    icon: ImageVector,
    label: String,
    onRemove: () -> Unit
) {    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 9.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(24.dp)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "移除$label",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(14.dp)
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
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun QuickAddTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(21.dp)
            )
            Spacer(Modifier.height(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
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
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                skill.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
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
            Spacer(Modifier.width(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    "需确认",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyChatState(
    modelStatus: ChatViewModel.ModelStatus?,
    overlayActive: Boolean,
    onOpenModels: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            if (overlayActive) "直接输入，或在任意应用点悬浮球唤起我。"
            else "直接输入，问 CellClaw 任何问题。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (modelStatus != null && modelStatus.needsConfig) {
            Surface(
                onClick = onOpenModels,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "当前模型${modelStatus.stateLabel} · 去修复",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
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
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp),
        border = if (meta.risk == ToolRisk.HIGH) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
        } else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "允许执行「${meta.title}」？",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        meta.risk.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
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
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onRespond(ApprovalResult.DENIED) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("拒绝", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onRespond(ApprovalResult.APPROVED) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("允许", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = { onRespond(ApprovalResult.ALWAYS_ALLOW) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text("总是允许", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun ChatBubble(message: ChatMessage) {
    val isUser = message.role == "user"
    val isError = message.role == "error"
    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    val bgColor = when {
        isUser -> MaterialTheme.colorScheme.primary
        isError -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = when {
        isUser -> MaterialTheme.colorScheme.onPrimary
        isError -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val toolMeta = message.toolName?.let { ToolCatalog.meta(it) }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(bgColor)
                .padding(12.dp)
        ) {
            if (message.toolName != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = textColor.copy(alpha = 0.75f)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = toolMeta?.title ?: "工具",
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.85f)
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = message.content,
                color = textColor,
                style = MaterialTheme.typography.bodyMedium
            )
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
