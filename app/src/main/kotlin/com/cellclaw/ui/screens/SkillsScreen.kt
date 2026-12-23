package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.cellclaw.skills.SkillRisk
import com.cellclaw.ui.components.CellClawSwitch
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
 * 技能页：
 * - 中文名称、分类、触发词示例与风险说明
 * - 搜索、分类筛选、启用/停用、步骤折叠
 * - 试着运行、编辑、复制、恢复默认、删除（二次确认）
 * - 新建技能支持模板与可视化选择工具，不需要手写提示词
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("技能") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { creatingNew = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "说一句话，让 CellClaw 替你完成",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            "已启用 $enabledCount / ${skills.size} · 当前权限：${profile.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { safetyExpanded = !safetyExpanded }
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "安全规则：高危工具始终逐项询问，「拒绝」始终生效",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (safetyExpanded) "收起" else "细则",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (safetyExpanded) {
                            Column(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    "· 运行技能前：高风险技能会先请你确认再开始。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "· 运行中：技能用到高危工具（发送消息、截屏、执行脚本等）时，即使全局为「全自动」也会逐项停下来问你。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "· 你设为「拒绝」的工具始终拒绝；敏感读取（短信、通知、剪贴板等）按当前权限策略执行。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    placeholder = { Text("搜索技能、触发词或能力") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("全部") }
                    )
                    for (category in categories) {
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = {
                                selectedCategory = if (selectedCategory == category) null else category
                            },
                            label = { Text(category) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (skills.isEmpty()) "还没有技能，点击右上角「新建」创建一个" else "没有匹配的技能，换个关键词或分类试试",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
            title = { Text("删除技能？") },
            text = { Text("「${target.name}」及其步骤将被永久删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeSkill(target.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }

    restoreTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text("恢复默认技能？") },
            text = { Text("会丢弃你对「${target.name}」的修改和启用状态，恢复为内置版本。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.restoreDefault(target.id)
                    restoreTarget = null
                }) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { restoreTarget = null }) { Text("取消") }
            }
        )
    }

    // 试着运行前先说明会真实读取哪些数据，并给出取消路径
    runTarget?.let { target ->
        val realTools = target.riskTools
        val hasRealAccess = realTools.isNotEmpty()
        AlertDialog(
            onDismissRequest = { runTarget = null },
            icon = {
                Icon(
                    if (target.risk == SkillRisk.HIGH) Icons.Default.Shield else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = if (target.risk == SkillRisk.HIGH) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("运行「${target.name}」？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasRealAccess) {
                        Text(
                            "这不是预演：会真实读取设备上的内容。",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "会用到：${realTools.joinToString("、") { it.title }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "会把技能步骤作为指令发给当前模型，由模型生成回复；不会自动修改数据。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        if (target.risk == SkillRisk.HIGH) {
                            "此技能包含发送、截屏或脚本类操作：现在可取消；开始后遇到高危操作仍会逐项停下来征求你的同意，也可以随时在聊天页点停止。"
                        } else {
                            "开始后可以随时在聊天页点停止；如果执行中碰到高危操作，仍会先停下来征求你的同意。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val skill = target
                        runTarget = null
                        onRunSkill(skill)
                    },
                    colors = if (target.risk == SkillRisk.HIGH) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else ButtonDefaults.buttonColors()
                ) {
                    Text(if (hasRealAccess) "真实读取并运行" else "发送给模型")
                }
            },
            dismissButton = {
                TextButton(onClick = { runTarget = null }) { Text("取消") }
            }
        )
    }
}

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

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (skill.enabled) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
        ),
        border = BorderStroke(
            1.dp,
            if (risk == SkillRisk.HIGH) MaterialTheme.colorScheme.error.copy(alpha = 0.40f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(skill.category)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            skill.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(6.dp))
                        SkillRiskBadge(risk)
                        if (!skill.enabled) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "已停用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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

            if (skill.triggers.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val shown = skill.triggers.take(2)
                    shown.forEach { trigger -> TriggerChip("说「$trigger」") }
                    val extra = skill.triggers.size - shown.size
                    if (extra > 0) {
                        TriggerChip("+$extra 个")
                    }
                }
            }

            SkillSafetyStrip(skill)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onRun,
                    enabled = skill.enabled,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("试着运行", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(2.dp))
                TextButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("编辑", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(if (expanded) "收起流程" else "查看执行流程", style = MaterialTheme.typography.labelMedium)
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("复制一份") },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onDuplicate()
                            }
                        )
                        if (skill.builtin && skill.overridden) {
                            DropdownMenuItem(
                                text = { Text("恢复默认") },
                                leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null) },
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
                                        Icons.Default.DeleteOutline,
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

            if (expanded) {
                HorizontalDivider()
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
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.size(22.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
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
                    for (meta in skill.riskTools) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(meta.title, style = MaterialTheme.typography.bodyMedium)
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

                if (!skill.enabled) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "该技能已停用，不会出现在聊天页推荐中，也不会被触发词匹配。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBadge(category: String) {
    val icon = when (category) {
        SkillCategories.INFO -> Icons.Default.Article
        SkillCategories.COMMUNICATION -> Icons.Default.Chat
        SkillCategories.EFFICIENCY -> Icons.Default.Bolt
        else -> Icons.Default.AutoAwesome
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SkillRiskBadge(risk: SkillRisk) {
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
private fun ToolRiskBadge(risk: ToolRisk) {
    val (bg, fg) = when (risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            risk.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TriggerChip(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
            bg = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
            fg = MaterialTheme.colorScheme.onErrorContainer
        }
        SkillRisk.MEDIUM -> {
            bg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
            fg = MaterialTheme.colorScheme.onTertiaryContainer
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
        SkillRisk.HIGH -> Icons.Default.Shield
        SkillRisk.MEDIUM -> Icons.Default.Info
        SkillRisk.LOW -> Icons.Default.Lock
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(10.dp),
        border = if (risk == SkillRisk.HIGH) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
        } else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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

/** 单个能力的彩色权限/风险徽章：读短信=橙，截屏/发送=红 */
@Composable
private fun CapabilityBadge(meta: ToolMeta) {
    val (bg, fg) = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        border = if (meta.risk == ToolRisk.HIGH) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
        } else null
    ) {
        Text(
            "${meta.title} · ${meta.risk.label}",
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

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
                overridden = initial?.overridden ?: false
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
                .padding(16.dp)
                .fillMaxHeight(0.92f),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (initial == null) "新建技能" else "编辑技能",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "用日常中文描述即可，不需要写提示词",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (initial == null) {
                        Text("从模板开始（可选）", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (template in skillTemplates) {
                                AssistChip(
                                    onClick = { applyTemplate(template) },
                                    label = { Text(template.chipTitle) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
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
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("分类", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val categories = (SkillCategories.all + category).distinct()
                        for (item in categories) {
                            FilterChip(
                                selected = category == item,
                                onClick = { category = item },
                                label = { Text(item) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("一句话说明") },
                        placeholder = { Text("如：把今天的通知和日程整理成待办清单") },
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
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("可调用的能力", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "决定技能能做什么，也决定风险等级如何标注",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { showToolPicker = true },
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加")
                        }
                    }

                    if (tools.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "尚未选择能力。不调用工具也可以，技能会只按步骤给出文字建议。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                for (toolId in tools) {
                                    val meta = ToolCatalog.meta(toolId)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(meta.title, style = MaterialTheme.typography.bodyMedium)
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
                                                Icons.Default.Close,
                                                contentDescription = "移除 ${meta.title}",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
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
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4
                    )

                    validationError?.let { error ->
                        Text(
                            error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { save() },
                        modifier = Modifier.height(44.dp)
                    ) { Text("保存技能") }
                }
            }
        }
    }

    if (showToolPicker) {
        ToolPickerDialog(
            selected = tools.toSet(),
            onToggle = { id ->
                tools = if (id in tools) tools - id else tools + id
            },
            onDismiss = { showToolPicker = false }
        )
    }
}

@Composable
private fun ToolPickerDialog(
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("选择能力")
                Text(
                    "勾选后，技能运行时可以调用这些能力",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("搜索能力，如 短信、日程、截屏") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(
                        "没有匹配的能力",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun ToolPickerRow(
    meta: ToolMeta,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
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
    }
}
