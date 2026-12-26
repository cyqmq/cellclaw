package com.cellclaw.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolMeta
import com.cellclaw.agent.ToolRisk
import com.cellclaw.skills.Skill
import com.cellclaw.skills.SkillCategories
import com.cellclaw.skills.SkillFallback
import com.cellclaw.skills.SkillMode
import com.cellclaw.skills.SkillRisk
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.SkillsViewModel

private data class SkillTemplate(
    val chipTitle: String,
    val name: String,
    val category: String,
    val triggers: String,
    val description: String,
    val steps: String,
    val tools: List<String>
)

private val skillTemplates = listOf(
    SkillTemplate(
        chipTitle = "整理待办",
        name = "整理待办",
        category = SkillCategories.EFFICIENCY,
        triggers = "整理待办，今日待办",
        description = "查看今天的通知和日程，提取需要处理的事项，按优先级列成待办清单。",
        steps = "检查最近的通知，筛出需要处理的事项\n读取今天的日历日程\n合并成一份按优先级排序的待办清单",
        tools = listOf("notification.listen", "calendar.query")
    ),
    SkillTemplate(
        chipTitle = "网页速查",
        name = "网页速查",
        category = SkillCategories.EFFICIENCY,
        triggers = "查一下，网页搜索",
        description = "搜索指定主题，提炼三条关键信息并附上来源。",
        steps = "搜索用户指定的主题\n提炼三条关键信息，注明来源\n如果信息不足，说明还需要补充什么",
        tools = listOf("browser.search")
    ),
    SkillTemplate(
        chipTitle = "回复草稿",
        name = "回复草稿",
        category = SkillCategories.COMMUNICATION,
        triggers = "写回复，回复草稿",
        description = "根据最近一条短信起草回复，只给草稿，不自动发送。",
        steps = "读取最近一条未读短信\n结合内容和语气起草一条回复\n把草稿给用户确认，不直接发送",
        tools = listOf("sms.read")
    )
)

/**
 * 技能 · Bloom 版
 * Hero 概览与可展开安全规则 → 搜索 → 分类胶囊 → 技能卡片（启用开关、触发词、安全提示、操作与更多菜单、折叠流程）。
 * 弹窗：删除 / 恢复默认 / 运行前确认（ClawDialog），新建与编辑（全屏大圆角 Dialog），能力选择（ClawSheet）。
 * 行为与旧版完全一致。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillsScreen(
    onBack: () -> Unit,
    onRunSkill: (Skill) -> Unit,
    viewModel: SkillsViewModel = hiltViewModel()
) {
    val skills by viewModel.skills.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var editingSkill by remember { mutableStateOf<Skill?>(null) }
    var deleteTarget by remember { mutableStateOf<Skill?>(null) }
    var restoreTarget by remember { mutableStateOf<Skill?>(null) }
    var runTarget by remember { mutableStateOf<Skill?>(null) }
    var safetyExpanded by rememberSaveable { mutableStateOf(false) }

    val categories = remember(skills) {
        (SkillCategories.builtIn + skills.map { it.category })
            .distinct()
            .filter { category -> skills.any { it.category == category } }
    }

    val filtered = remember(skills, query, selectedCategory) {
        val q = query.trim()
        skills.filter { skill ->
            (selectedCategory == null || skill.category == selectedCategory) &&
                (q.isEmpty() ||
                    skill.name.contains(q, true) ||
                    skill.description.contains(q, true) ||
                    skill.triggers.any { it.contains(q, true) } ||
                    skill.category.contains(q, true) ||
                    skill.tools.any { ToolCatalog.meta(it).title.contains(q, true) })
        }
    }
    val enabledCount = skills.count { it.enabled }
    val profile = viewModel.permissionProfile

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
                title = "技能",
                subtitle = "已启用 $enabledCount / ${skills.size} · ${profile.displayName}",
                onBack = onBack,
                actions = {
                    ClawIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "新建技能",
                        onClick = { creatingNew = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── Hero：概览 + 安全规则 ────────────────────────────────
                item {
                    ClawHeroCard(
                        modifier = Modifier.fillMaxWidth(),
                        gradient = ClawAccents.gradientHero,
                        shape = RoundedCornerShape(32.dp),
                        contentPadding = PaddingValues(18.dp)
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.White.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "说一句话，让 CellClaw 替你完成",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "已启用 $enabledCount / ${skills.size} · 当前权限：${profile.displayName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.88f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                onClick = { safetyExpanded = !safetyExpanded },
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "安全规则：高危工具始终逐项询问，「拒绝」始终生效",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            if (safetyExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (safetyExpanded) "收起细则" else "展开细则",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    AnimatedVisibility(
                                        visible = safetyExpanded,
                                        enter = expandVertically() + fadeIn(),
                                        exit = shrinkVertically() + fadeOut()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(top = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            SafetyRuleLine("运行技能前：高风险技能会先请你确认再开始。")
                                            SafetyRuleLine("运行中：技能用到高危工具（发送消息、截屏、执行脚本等）时，即使全局为「全自动」也会逐项停下来问你。")
                                            SafetyRuleLine("你设为「拒绝」的工具始终拒绝；敏感读取（短信、通知、剪贴板等）按当前权限策略执行。")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── 搜索 ────────────────────────────────────────────────
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                                }
                            }
                        } else null,
                        placeholder = { Text("搜索技能、触发词或能力") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = skillFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ── 分类筛选 ────────────────────────────────────────────
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ClawPill(
                            text = "全部",
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            leadingIcon = Icons.Rounded.Apps
                        )
                        for (category in categories) {
                            ClawPill(
                                text = category,
                                selected = selectedCategory == category,
                                onClick = {
                                    selectedCategory = if (selectedCategory == category) null else category
                                },
                                leadingIcon = categoryIcon(category)
                            )
                        }
                    }
                }

                // ── 列表 / 空态 ─────────────────────────────────────────
                if (filtered.isEmpty()) {
                    item {
                        ClawEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = if (skills.isEmpty()) "还没有技能" else "没有匹配的技能",
                            message = if (skills.isEmpty()) "点击右上角「新建」，从模板开始或自己描述一个技能。"
                            else "换个关键词或分类试试，也可以清空筛选查看全部。",
                            actionLabel = if (skills.isEmpty()) "新建技能" else "清空筛选",
                            onAction = {
                                if (skills.isEmpty()) creatingNew = true
                                else {
                                    query = ""
                                    selectedCategory = null
                                }
                            },
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                }

                items(filtered, key = { it.id }) { skill ->
                    SkillCard(
                        skill = skill,
                        onToggle = { viewModel.setEnabled(skill.id, it) },
                        onRun = { runTarget = skill },
                        onEdit = { editingSkill = skill },
                        onDuplicate = { viewModel.duplicateSkill(skill.id) },
                        onRestore = { restoreTarget = skill },
                        onDelete = { deleteTarget = skill }
                    )
                }
            }
        }
    }

    if (creatingNew) {
        SkillEditorDialog(
            initial = null,
            onDismiss = { creatingNew = false },
            onSave = { skill ->
                viewModel.saveSkill(skill)
                creatingNew = false
            }
        )
    }

    editingSkill?.let { skill ->
        SkillEditorDialog(
            initial = skill,
            onDismiss = { editingSkill = null },
            onSave = { updated ->
                viewModel.saveSkill(updated)
                editingSkill = null
            }
        )
    }

    deleteTarget?.let { target ->
        ClawDialog(
            onDismissRequest = { deleteTarget = null },
            icon = Icons.Rounded.DeleteOutline,
            iconTint = MaterialTheme.colorScheme.error,
            title = "删除技能？",
            confirmLabel = "删除",
            onConfirm = {
                viewModel.removeSkill(target.id)
                deleteTarget = null
            },
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            dismissLabel = "取消",
            text = {
                Text(
                    "「${target.name}」及其步骤将被永久删除，无法恢复。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    restoreTarget?.let { target ->
        ClawDialog(
            onDismissRequest = { restoreTarget = null },
            icon = Icons.Rounded.Restore,
            title = "恢复默认技能？",
            confirmLabel = "恢复默认",
            onConfirm = {
                viewModel.restoreDefault(target.id)
                restoreTarget = null
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "会丢弃你对「${target.name}」的修改和启用状态，恢复为内置版本。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    // 试着运行前先说明会真实读取哪些数据，并给出取消路径
    runTarget?.let { target ->
        val realTools = target.riskTools
        val hasRealAccess = realTools.isNotEmpty()
        val isHigh = target.risk == SkillRisk.HIGH
        ClawDialog(
            onDismissRequest = { runTarget = null },
            icon = if (isHigh) Icons.Rounded.Shield else Icons.Rounded.PlayArrow,
            iconTint = if (isHigh) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            title = "运行「${target.name}」？",
            confirmLabel = if (hasRealAccess) "真实读取并运行" else "发送给模型",
            onConfirm = {
                val skill = target
                runTarget = null
                onRunSkill(skill)
            },
            confirmContainerColor = if (isHigh) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            confirmContentColor = if (isHigh) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            dismissLabel = "取消",
            text = {
                if (target.isDeterministic && hasRealAccess) {
                    Text(
                        "确定性技能：不调用模型，按固定动作执行，最后由终态校验判断是否成功。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (hasRealAccess) {
                    Text(
                        "这不是预演：会真实读取设备上的内容。",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = if (isHigh) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Rounded.Build,
                                contentDescription = null,
                                tint = if (isHigh) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(15.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "会用到：${realTools.joinToString("、") { it.title }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isHigh) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                } else {
                    Text(
                        "会把技能步骤作为指令发给当前模型，由模型生成回复；不会自动修改数据。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    if (isHigh) {
                        "此技能包含发送、截屏或脚本类操作：现在可取消；开始后遇到高危操作仍会逐项停下来征求你的同意，也可以随时在聊天页点停止。"
                    } else {
                        "开始后可以随时在聊天页点停止；如果执行中碰到高危操作，仍会先停下来征求你的同意。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
    }
}

@Composable
private fun SafetyRuleLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            "·",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.8f)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.9f)
        )
    }
}

/* ─────────────────────────── 技能卡片 ─────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkillCard(
    skill: Skill,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by rememberSaveable(skill.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val risk = skill.risk
    val accent = categoryAccent(skill.category)

    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (skill.enabled) MaterialTheme.colorScheme.surfaceContainerLow
        else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            width = if (risk == SkillRisk.HIGH) 1.3.dp else 1.dp,
            color = when {
                risk == SkillRisk.HIGH -> MaterialTheme.colorScheme.error.copy(alpha = 0.42f)
                skill.enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
        ),
        contentPadding = PaddingValues(14.dp)
    ) {
        // 头部：分类徽章 + 名称/风险/说明 + 开关
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClawIconBadge(
                icon = categoryIcon(skill.category),
                tint = accent.first,
                container = accent.second,
                size = 44.dp,
                iconSize = 22.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        skill.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    SkillRiskBadge(risk)
                    if (skill.isDeterministic) {
                        ClawTag(
                            text = "确定性",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (!skill.hashVerified && !skill.builtin) {
                        ClawTag(
                            text = "未校验",
                            containerColor = StatusPending.copy(alpha = 0.16f),
                            contentColor = StatusPending
                        )
                    }
                    if (!skill.enabled) {
                        ClawTag(
                            text = "已停用",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    skill.description.ifBlank { "暂无说明" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            CellClawSwitch(checked = skill.enabled, onCheckedChange = onToggle)
        }

        // 触发词
        if (skill.triggers.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val shown = skill.triggers.take(2)
                shown.forEach { trigger ->
                    ClawTag(
                        text = "说「$trigger」",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        icon = Icons.Rounded.RecordVoiceOver
                    )
                }
                val extra = skill.triggers.size - shown.size
                if (extra > 0) {
                    ClawTag(
                        text = "+$extra 个",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 安全提示条
        Spacer(Modifier.height(10.dp))
        SkillSafetyStrip(skill)

        // 操作行
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClawTonalButton(
                text = "试着运行",
                onClick = onRun,
                enabled = skill.enabled,
                icon = Icons.Rounded.PlayArrow,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.height(40.dp)
            )
            Spacer(Modifier.width(2.dp))
            ClawTextButton(
                text = "编辑",
                onClick = onEdit,
                modifier = Modifier.height(40.dp)
            )
            ClawTextButton(
                text = if (expanded) "收起流程" else "执行流程",
                onClick = { expanded = !expanded },
                modifier = Modifier.height(40.dp)
            )
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    DropdownMenuItem(
                        text = { Text("复制一份") },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onDuplicate()
                        }
                    )
                    if (skill.builtin && skill.overridden) {
                        DropdownMenuItem(
                            text = { Text("恢复默认") },
                            leadingIcon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onRestore()
                            }
                        )
                    }
                    if (!skill.builtin) {
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }

        // 展开：执行步骤与能力
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ClawSoftDivider()
                Text(
                    "执行步骤",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (skill.steps.isEmpty()) {
                    Text(
                        "还没有填写步骤",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    skill.steps.forEachIndexed { index, step ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                step,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(
                    "会用到的能力",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (skill.tools.isEmpty()) {
                    Text(
                        "不需要额外能力，只按步骤给出文字建议",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        for (meta in skill.riskTools) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        meta.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        meta.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                ToolRiskBadge(meta.risk)
                            }
                        }
                    }
                }

                if (!skill.enabled) {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            "该技能已停用，不会出现在聊天页推荐中，也不会被触发词匹配。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun categoryAccent(category: String): Pair<Color, Color> = when (category) {
    SkillCategories.INFO -> MaterialTheme.colorScheme.secondary to MaterialTheme.colorScheme.secondaryContainer
    SkillCategories.COMMUNICATION -> MaterialTheme.colorScheme.tertiary to MaterialTheme.colorScheme.tertiaryContainer
    SkillCategories.EFFICIENCY -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer
    else -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHigh
}

private fun categoryIcon(category: String) = when (category) {
    SkillCategories.INFO -> Icons.Rounded.Article
    SkillCategories.COMMUNICATION -> Icons.Rounded.Chat
    SkillCategories.EFFICIENCY -> Icons.Rounded.Bolt
    else -> Icons.Rounded.AutoAwesome
}

@Composable
private fun SkillRiskBadge(risk: SkillRisk) {
    val (bg, fg) = when (risk) {
        SkillRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        SkillRisk.MEDIUM -> StatusPending.copy(alpha = 0.18f) to StatusPending
        SkillRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = CircleShape) {
        Text(
            risk.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ToolRiskBadge(risk: ToolRisk) {
    val (bg, fg) = when (risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        ToolRisk.MEDIUM -> StatusPending.copy(alpha = 0.18f) to StatusPending
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = CircleShape) {
        Text(
            risk.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun SkillSafetyStrip(skill: Skill) {
    val risk = skill.risk
    val fg: Color
    val bg: Color
    when (risk) {
        SkillRisk.HIGH -> {
            bg = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
            fg = MaterialTheme.colorScheme.onErrorContainer
        }
        SkillRisk.MEDIUM -> {
            bg = StatusPending.copy(alpha = 0.14f)
            fg = StatusPending
        }
        SkillRisk.LOW -> {
            bg = MaterialTheme.colorScheme.surfaceContainerHigh
            fg = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    val summary = when (risk) {
        SkillRisk.HIGH -> "运行前需确认 · 高危工具执行时逐项询问（全自动也一样）"
        SkillRisk.MEDIUM -> "会读取敏感信息 · 按权限策略执行，不直接替你发送"
        SkillRisk.LOW -> "只读 / 基础能力 · 按权限策略执行"
    }
    val icon = when (risk) {
        SkillRisk.HIGH -> Icons.Rounded.Shield
        SkillRisk.MEDIUM -> Icons.Rounded.Info
        SkillRisk.LOW -> Icons.Rounded.Lock
    }
    ClawTonalBox(
        modifier = Modifier.fillMaxWidth(),
        containerColor = bg,
        border = if (risk == SkillRisk.HIGH) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.32f))
        } else null,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                summary,
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}

/* ─────────────────────────── 技能编辑弹窗 ─────────────────────────── */

@Composable
private fun SkillEditorDialog(
    initial: Skill?,
    onDismiss: () -> Unit,
    onSave: (Skill) -> Unit
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var category by remember(initial?.id) { mutableStateOf(initial?.category ?: SkillCategories.EFFICIENCY) }
    var description by remember(initial?.id) { mutableStateOf(initial?.description ?: "") }
    var triggersText by remember(initial?.id) {
        mutableStateOf(initial?.triggers?.joinToString("，") ?: "")
    }
    var stepsText by remember(initial?.id) {
        mutableStateOf(initial?.steps?.joinToString("\n") ?: "")
    }
    var tools by remember(initial?.id) { mutableStateOf(initial?.tools ?: emptyList()) }
    var showToolPicker by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun applyTemplate(template: SkillTemplate) {
        name = template.name
        category = template.category
        triggersText = template.triggers
        description = template.description
        stepsText = template.steps
        tools = template.tools
        validationError = null
    }

    fun save() {
        val parsedTriggers = triggersText
            .split(Regex("[/、,，;；\\n]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val parsedSteps = stepsText.lines()
            .map { line ->
                line.trim()
                    .removePrefix("- ")
                    .replaceFirst(Regex("^\\d+\\.\\s*"), "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
        when {
            name.isBlank() -> {
                validationError = "请填写技能名称"
                return
            }
            parsedTriggers.isEmpty() -> {
                validationError = "至少填写一个触发词"
                return
            }
            parsedSteps.isEmpty() -> {
                validationError = "至少填写一个执行步骤"
                return
            }
        }
        onSave(
            Skill(
                id = initial?.id ?: "",
                name = name.trim(),
                description = description.trim(),
                triggers = parsedTriggers,
                steps = parsedSteps,
                tools = tools,
                category = category,
                enabled = initial?.enabled ?: true,
                builtin = initial?.builtin ?: false,
                overridden = initial?.overridden ?: false,
                mode = initial?.mode ?: SkillMode.AGENT,
                params = initial?.params ?: emptyList(),
                actions = initial?.actions ?: emptyList(),
                endValidator = initial?.endValidator,
                fallback = initial?.fallback ?: SkillFallback.SOFT,
                responseTemplate = initial?.responseTemplate.orEmpty(),
                allowPackages = initial?.allowPackages ?: emptyList(),
                denyPackages = initial?.denyPackages ?: emptyList(),
                deviceId = initial?.deviceId,
                sourceHash = initial?.sourceHash.orEmpty(),
                source = initial?.source ?: "local"
            )
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .fillMaxHeight(0.93f),
            shape = RoundedCornerShape(34.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 头部
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 10.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ClawIconBadge(
                        icon = if (initial == null) Icons.Rounded.AutoAwesome else Icons.Rounded.Edit,
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        size = 42.dp,
                        iconSize = 21.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (initial == null) "新建技能" else "编辑技能",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "用日常中文描述即可，不需要写提示词",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (initial == null) {
                        Text(
                            "从模板开始（可选）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (template in skillTemplates) {
                                ClawPill(
                                    text = template.chipTitle,
                                    selected = false,
                                    onClick = { applyTemplate(template) },
                                    leadingIcon = Icons.Rounded.AutoAwesome
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            validationError = null
                        },
                        label = { Text("技能名称 *") },
                        placeholder = { Text("如：整理待办") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Label, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(22.dp),
                        colors = skillFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        "分类",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val categories = (SkillCategories.all + category).distinct()
                        for (item in categories) {
                            ClawPill(
                                text = item,
                                selected = category == item,
                                onClick = { category = item },
                                leadingIcon = categoryIcon(item)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("一句话说明") },
                        placeholder = { Text("如：把今天的通知和日程整理成待办清单") },
                        shape = RoundedCornerShape(22.dp),
                        colors = skillFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 3
                    )

                    OutlinedTextField(
                        value = triggersText,
                        onValueChange = {
                            triggersText = it
                            validationError = null
                        },
                        label = { Text("触发词 *") },
                        placeholder = { Text("如：整理待办，今日待办") },
                        supportingText = {
                            Text("用逗号、顿号或斜杠分隔；用户说中任意一个就会触发，建议同时写上中英文说法")
                        },
                        shape = RoundedCornerShape(22.dp),
                        colors = skillFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )

                    // 可调用能力
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "可调用的能力",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "决定技能能做什么，也决定风险等级如何标注",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        ClawTonalButton(
                            text = "添加",
                            onClick = { showToolPicker = true },
                            icon = Icons.Rounded.Add,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.height(40.dp)
                        )
                    }

                    if (tools.isEmpty()) {
                        ClawTonalBox(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                "尚未选择能力。不调用工具也可以，技能会只按步骤给出文字建议。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        ClawTonalBox(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            for (toolId in tools) {
                                val meta = ToolCatalog.meta(toolId)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            meta.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            meta.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    ToolRiskBadge(meta.risk)
                                    IconButton(
                                        onClick = { tools = tools - toolId },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "移除 ${meta.title}",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = stepsText,
                        onValueChange = {
                            stepsText = it
                            validationError = null
                        },
                        label = { Text("执行步骤 *") },
                        placeholder = { Text("每行一步，例如：\n读取今天的日历日程\n整理成三条要点") },
                        supportingText = { Text("每行一步，用日常中文描述即可，CellClaw 会自动理解并调用上面选择的能力") },
                        shape = RoundedCornerShape(22.dp),
                        colors = skillFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4
                    )

                    validationError?.let { error ->
                        ClawTonalBox(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    error,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ClawTextButton(
                        text = "取消",
                        onClick = onDismiss,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    ClawPrimaryButton(
                        text = "保存技能",
                        onClick = { save() },
                        icon = Icons.Rounded.Check,
                        modifier = Modifier.weight(1.4f)
                    )
                }
            }
        }
    }

    if (showToolPicker) {
        ToolPickerSheet(
            selected = tools.toSet(),
            onToggle = { id ->
                tools = if (id in tools) tools - id else tools + id
            },
            onDismiss = { showToolPicker = false }
        )
    }
}

/* ─────────────────────────── 能力选择面板 ─────────────────────────── */

@Composable
private fun ToolPickerSheet(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) ToolCatalog.all
        else ToolCatalog.all.filter { meta ->
            meta.title.contains(q, true) ||
                meta.description.contains(q, true) ||
                meta.category.displayName.contains(q, true) ||
                meta.name.contains(q, true)
        }
    }
    ClawSheet(onDismissRequest = onDismiss) {
        ClawSheetTitle(
            title = "选择能力",
            subtitle = "勾选后，技能运行时可以调用这些能力 · 已选 ${selected.size} 项"
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                    }
                }
            } else null,
            placeholder = { Text("搜索能力，如 短信、日程、截屏") },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            colors = skillFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "没有匹配的能力",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(filtered, key = { it.name }) { meta ->
                    ToolPickerRow(
                        meta = meta,
                        checked = meta.name in selected,
                        onToggle = { onToggle(meta.name) }
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        ClawPrimaryButton(
            text = "完成",
            onClick = onDismiss,
            icon = Icons.Rounded.Check,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ToolPickerRow(
    meta: ToolMeta,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val accent = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.errorContainer
        ToolRisk.MEDIUM -> StatusPending to StatusPending.copy(alpha = 0.18f)
        ToolRisk.LOW -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer
    }
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(20.dp),
        color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else Color.Transparent,
        border = if (checked) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(6.dp))
                    ToolRiskBadge(meta.risk)
                }
                Text(
                    meta.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(accent.second.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    categoryToolIcon(meta),
                    contentDescription = null,
                    tint = accent.first,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

private fun categoryToolIcon(meta: ToolMeta) = when (meta.category) {
    com.cellclaw.agent.ToolCategory.FILES -> Icons.Rounded.Folder
    com.cellclaw.agent.ToolCategory.COMMUNICATE -> Icons.Rounded.Chat
    com.cellclaw.agent.ToolCategory.DEVICE -> Icons.Rounded.PhoneAndroid
    com.cellclaw.agent.ToolCategory.READ -> Icons.Rounded.Search
    com.cellclaw.agent.ToolCategory.OTHER -> Icons.Rounded.Build
}

@Composable
private fun skillFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
    cursorColor = MaterialTheme.colorScheme.primary
)
