package com.cellclaw.ui.screens

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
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
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.R
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillRisk
import com.cellclaw.skills.skillExamplePrompt
import com.cellclaw.ui.components.ModelAvatar
import com.cellclaw.ui.viewmodel.ChatViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ChatExample(
    val title: String,
    val prompt: String,
    val description: String,
    val risk: SkillRisk,
    val icon: ImageVector
)

private data class MissingPermissionItem(
    val title: String,
    val action: String,
    val onClick: () -> Unit
)

/**
 * 聊天主页：
 * - 顶栏：历史 / 技能（魔法棒图标+文字）/ 设置，全部带文字标签
 * - 状态行：新对话 + 当前模型与配置状态（点击进入模型管理）
 * - 空态：欢迎语、能力提示、3 个可点击示例（优先展示已启用技能）
 * - 输入栏：高对比输入框与主色发送按钮
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToSkills: () -> Unit,
    onNavigateToApprovals: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToHistory: () -> Unit,
    initialMessage: String? = null,
    viewModel: ChatViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val agentState by viewModel.agentState.collectAsState()
    val pendingApprovals by viewModel.pendingApprovals.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()
    val enabledSkills by viewModel.enabledSkills.collectAsState()
    val pendingSkillConfirm by viewModel.pendingSkillConfirm.collectAsState()
    val pendingPrompt by viewModel.pendingPrompt.collectAsState()
    val pendingConversation by viewModel.pendingConversation.collectAsState()
    val thinkingText by viewModel.thinkingText.collectAsState()
    val isListening by viewModel.isListening.collectAsState()

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }

    // 回到聊天页时刷新模型/技能/权限状态
    LaunchedEffect(Unit) {
        viewModel.refreshStatus()
    }

    // 从 adb 或外部 Intent 传入的消息只自动发送一次
    var initialHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialMessage) {
        if (!initialMessage.isNullOrBlank() && !initialHandled) {
            initialHandled = true
            viewModel.requestSend(initialMessage)
        }
    }

    // 从技能页点击「试着运行」返回聊天页
    LaunchedEffect(pendingPrompt) {
        val prompt = pendingPrompt
        if (!prompt.isNullOrBlank()) {
            viewModel.consumePendingPrompt()
            viewModel.requestSend(prompt)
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

    // 权限状态轮询
    var accessibilityConnected by remember { mutableStateOf(false) }
    var notifListenerEnabled by remember { mutableStateOf(false) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LaunchedEffect(Unit) {
        val am = context.getSystemService(AccessibilityManager::class.java)
        val listenerComponent = ComponentName(
            context,
            "com.cellclaw.service.CellClawNotificationListener"
        ).flattenToString()
        while (true) {
            accessibilityConnected = am.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            ).any { it.id?.contains(context.packageName) == true }
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: ""
            notifListenerEnabled = flat.contains(listenerComponent)
            overlayGranted = Settings.canDrawOverlays(context)
            delay(2_000)
        }
    }

    val missingPermissions = buildList {
        if (!notifListenerEnabled) {
            add(
                MissingPermissionItem(
                    title = "通知读取服务未开启（早报、智能回复会用到）",
                    action = "去开启"
                ) {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
        }
        if (!overlayGranted) {
            add(
                MissingPermissionItem(
                    title = "悬浮窗权限未开启",
                    action = "去授权"
                ) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
        }
        if (!accessibilityConnected) {
            add(
                MissingPermissionItem(
                    title = "无障碍服务未开启（自动操作应用会用到）",
                    action = "去启用"
                ) {
                    openAccessibilitySettings(context)
                }
            )
        }
    }

    val examples = remember(enabledSkills) { buildChatExamples(enabledSkills) }
    val isAgentRunning = agentState != "idle"

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "CellClaw",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    TextButton(
                        onClick = onNavigateToHistory,
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("历史", style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(2.dp))
                    FilledTonalButton(
                        onClick = onNavigateToSkills,
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 9.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("技能", style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(2.dp))
                    TextButton(
                        onClick = onNavigateToSettings,
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("设置", style = MaterialTheme.typography.labelLarge)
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
            // 新对话 + 当前模型状态
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        inputText = ""
                        viewModel.newConversation()
                    },
                    modifier = Modifier.height(42.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        Icons.Default.AddComment,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("新对话", style = MaterialTheme.typography.labelLarge)
                }
                ModelStatusChip(
                    status = modelStatus,
                    modifier = Modifier.weight(1f),
                    onClick = onNavigateToModels
                )
            }

            if (missingPermissions.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                    )
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        missingPermissions.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = item.onClick,
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text(
                                        item.action,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }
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
                            examples = examples,
                            onExampleClick = { prompt -> viewModel.requestSend(prompt) },
                            onOpenModels = onNavigateToModels,
                            onOpenSkills = onNavigateToSkills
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

            // 输入栏
            val voiceEnabled = viewModel.voiceEnabled
            val micPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) viewModel.startVoiceInput()
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                if (isAgentRunning) "输入指令..." else "给 CellClaw 发消息…",
                                maxLines = 1
                            )
                        },
                        shape = RoundedCornerShape(26.dp),
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            cursorColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    if (voiceEnabled) {
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                if (isListening) viewModel.stopVoiceInput()
                                else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = if (isListening) "停止录音" else "开始语音输入",
                                tint = if (isListening) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                viewModel.requestSend(inputText.trim())
                                inputText = ""
                                scope.launch {
                                    if (messages.isNotEmpty()) {
                                        listState.animateScrollToItem(messages.size - 1)
                                    }
                                }
                            }
                        },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
                }
            }
        }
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
}

private fun buildChatExamples(enabledSkills: List<Skill>): List<ChatExample> {
    val result = mutableListOf<ChatExample>()
    val byId = enabledSkills.associateBy { it.id }
    val builtinOrder = listOf("daily_briefing", "quick_reply", "smart_reply")
    for (id in builtinOrder) {
        val skill = byId[id] ?: continue
        result.add(
            ChatExample(
                title = skill.name,
                prompt = skillExamplePrompt(skill),
                description = skill.description,
                risk = skill.risk,
                icon = Icons.Default.AutoAwesome
            )
        )
    }
    for (skill in enabledSkills) {
        if (result.size >= 3) break
        if (skill.id in builtinOrder) continue
        result.add(
            ChatExample(
                title = skill.name,
                prompt = skillExamplePrompt(skill),
                description = skill.description,
                risk = skill.risk,
                icon = Icons.Default.AutoAwesome
            )
        )
    }
    val fallbacks = listOf(
        ChatExample(
            title = "看看日程",
            prompt = "帮我看看今天有什么日程安排",
            description = "读取今天的日历，按时间列出。",
            risk = SkillRisk.LOW,
            icon = Icons.Default.CalendarMonth
        ),
        ChatExample(
            title = "整理通知",
            prompt = "帮我总结今天的重要通知",
            description = "筛选并总结最近的通知内容。",
            risk = SkillRisk.MEDIUM,
            icon = Icons.Default.Notifications
        ),
        ChatExample(
            title = "手机状态",
            prompt = "检查一下现在的电量和网络状态",
            description = "查看电量、Wi-Fi 与网络连接。",
            risk = SkillRisk.LOW,
            icon = Icons.Default.PhoneAndroid
        )
    )
    for (fallback in fallbacks) {
        if (result.size >= 3) break
        result.add(fallback)
    }
    return result.take(3)
}

@Composable
private fun ModelStatusChip(
    status: ChatViewModel.ModelStatus?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val dotColor = when {
        status == null -> MaterialTheme.colorScheme.onSurfaceVariant
        !status.hasKey || !status.baseUrlPresent -> MaterialTheme.colorScheme.error
        !status.tested && !status.legacy -> Color(0xFFF59E0B)
        else -> Color(0xFF22C55E)
    }
    Surface(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (status != null && !status.isReady) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (status != null) {
                ModelAvatar(
                    providerType = status.providerType,
                    fallbackText = status.modelId,
                    size = 26.dp
                )
                Spacer(Modifier.width(7.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    status?.modelId ?: "未选择模型",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (status != null) "${status.providerName} · ${status.stateLabel}"
                        else "点击设置模型",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = "切换模型",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EmptyChatState(
    modelStatus: ChatViewModel.ModelStatus?,
    examples: List<ChatExample>,
    onExampleClick: (String) -> Unit,
    onOpenModels: () -> Unit,
    onOpenSkills: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF0F1326), Color(0xFF1E1B4B), Color(0xFF3B2E7E))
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
            Spacer(Modifier.height(12.dp))
            Text(
                "你好，我是 CellClaw",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "直接说想做什么，我会调用手机上的能力帮你完成——查日程、回消息、整理通知、操作应用都可以。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (capability in listOf("日程", "短信", "通知", "应用操作", "文件", "网页")) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            capability,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (modelStatus != null && !modelStatus.isReady) {
            Surface(
                onClick = onOpenModels,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "当前模型还没有配置好（${modelStatus.stateLabel}）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "点击去设置模型，否则消息可能发送失败",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "试试这样说",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                "点一下直接发送",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        for (example in examples) {
            ExampleCard(example = example, onClick = { onExampleClick(example.prompt) })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "以上技能可在「技能」页启用、编辑或新建",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onOpenSkills) {
                Text("管理技能")
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ExampleCard(example: ChatExample, onClick: () -> Unit) {
    val isHigh = example.risk == SkillRisk.HIGH
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (isHigh) MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isHigh) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        example.icon,
                        contentDescription = null,
                        tint = if (isHigh) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        example.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    ExampleRiskBadge(example.risk)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    example.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "“${example.prompt}”",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "发送示例",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ExampleRiskBadge(risk: SkillRisk) {
    val (bg, fg) = when (risk) {
        SkillRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        SkillRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        SkillRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            risk.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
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
        border = if (meta.risk == com.cellclaw.agent.ToolRisk.HIGH) {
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
