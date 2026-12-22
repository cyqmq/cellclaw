package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.agent.ToolApprovalPolicy
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolCategory
import com.cellclaw.agent.ToolMeta
import com.cellclaw.agent.ToolRisk
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 二级页：高级权限与工具审批。
 * 权限模式（切换前确认+自动备份微调）+ 按类别分组的中文工具清单（搜索/风险筛选/批量/风险标识）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalSettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val policies by viewModel.policies.collectAsState()
    val customizedCount by viewModel.customizedCount.collectAsState()
    val snapshot by viewModel.snapshot.collectAsState()

    var query by remember { mutableStateOf("") }
    var riskFilter by remember { mutableStateOf<ToolRisk?>(null) }
    var expandedGroups by remember { mutableStateOf(setOf<ToolCategory>()) }
    var menuFor by remember { mutableStateOf<ToolCategory?>(null) }
    var pendingProfile by remember { mutableStateOf<PermissionProfile?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val baseline = remember(permissionProfile) { AutonomyPolicy.baseline(permissionProfile) }

    val filtered = remember(query, riskFilter) {
        val q = query.trim()
        ToolCatalog.all.filter { meta ->
            (riskFilter == null || meta.risk == riskFilter) &&
                (q.isEmpty() ||
                    meta.title.contains(q, true) ||
                    meta.name.contains(q, true) ||
                    meta.description.contains(q, true) ||
                    meta.category.displayName.contains(q, true))
        }
    }
    val searching = query.isNotBlank() || riskFilter != null

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("高级权限与工具审批") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- 权限模式 ----
            item {
                Text("权限模式", style = MaterialTheme.typography.titleMedium)
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        for (profile in PermissionProfile.entries) {
                            val isActive = permissionProfile == profile
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isActive) {
                                        if (customizedCount > 0) {
                                            pendingProfile = profile
                                        } else {
                                            viewModel.setPermissionProfile(profile)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        profile.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    Text(
                                        profile.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                RadioButton(
                                    selected = isActive,
                                    onClick = {
                                        if (!isActive) {
                                            if (customizedCount > 0) pendingProfile = profile
                                            else viewModel.setPermissionProfile(profile)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 上次微调备份
            snapshot?.let { snap ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "已备份上次的微调（${snap.count} 项）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "来自「${snap.profile.displayName}」模式，可随时恢复",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { viewModel.restoreSnapshot() }) { Text("恢复微调") }
                                TextButton(onClick = { viewModel.discardSnapshot() }) { Text("丢弃") }
                            }
                        }
                    }
                }
            }

            // ---- 工具审批策略 ----
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("工具审批策略", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "当前基于「${permissionProfile.displayName}」模式 · " +
                                if (customizedCount > 0) "已手动调整 $customizedCount 项"
                                else "未做手动调整",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (customizedCount > 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (customizedCount > 0) {
                        TextButton(onClick = { showResetConfirm = true }) { Text("恢复默认") }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("搜索工具，如 短信、文件、script.exec") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = riskFilter == null,
                        onClick = { riskFilter = null },
                        label = { Text("全部") }
                    )
                    for (risk in listOf(ToolRisk.HIGH, ToolRisk.MEDIUM, ToolRisk.LOW)) {
                        FilterChip(
                            selected = riskFilter == risk,
                            onClick = { riskFilter = if (riskFilter == risk) null else risk },
                            label = { Text(risk.label) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Text(
                        "没有匹配的工具",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            }

            // 分组
            for (category in ToolCategory.entries) {
                val group = filtered.filter { it.category == category }
                if (group.isEmpty()) continue
                val isExpanded = searching || category in expandedGroups
                val modifiedInGroup = group.count { meta ->
                    policies[meta.name] != baseline[meta.name]
                }

                item(key = "header_${category.name}") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expandedGroups = if (category in expandedGroups)
                                        expandedGroups - category else expandedGroups + category
                                }
                                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    category.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val high = group.count { it.risk == ToolRisk.HIGH }
                                Text(
                                    buildString {
                                        append("${group.size} 项")
                                        if (high > 0) append(" · 高危 $high")
                                        if (modifiedInGroup > 0) append(" · 已调整 $modifiedInGroup")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Box {
                                IconButton(onClick = {
                                    menuFor = if (menuFor == category) null else category
                                }) {
                                    Icon(Icons.Default.MoreVert, "本组批量设置")
                                }
                                DropdownMenu(
                                    expanded = menuFor == category,
                                    onDismissRequest = { menuFor = null }
                                ) {
                                    for (p in ToolApprovalPolicy.entries) {
                                        DropdownMenuItem(
                                            text = { Text("本组全部设为「${policyLabel(p)}」") },
                                            onClick = {
                                                viewModel.bulkSetPolicy(group.map { it.name }, p)
                                                menuFor = null
                                            }
                                        )
                                    }
                                }
                            }
                            Icon(
                                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isExpanded) "收起" else "展开"
                            )
                        }
                    }
                }

                if (isExpanded) {
                    items(group, key = { it.name }) { meta ->
                        val policy = policies[meta.name] ?: ToolApprovalPolicy.ASK
                        val modified = policies[meta.name] != baseline[meta.name]
                        ToolPolicyRow(
                            meta = meta,
                            policy = policy,
                            modified = modified,
                            onSelect = { viewModel.setPolicy(meta.name, it) }
                        )
                    }
                }
            }
        }
    }

    // 切换权限模式确认
    pendingProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingProfile = null },
            title = { Text("切换权限模式？") },
            text = {
                Text(
                    "当前有 $customizedCount 项手动调整。切换到「${target.displayName}」会重置这些调整；" +
                        "可以先把它们备份下来，之后一键恢复。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setPermissionProfile(target, backupCurrent = true)
                    pendingProfile = null
                }) { Text("备份并切换") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingProfile = null }) { Text("取消") }
                    TextButton(onClick = {
                        viewModel.setPermissionProfile(target, backupCurrent = false)
                        pendingProfile = null
                    }) { Text("直接切换") }
                }
            }
        )
    }

    // 恢复默认确认
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("恢复默认策略？") },
            text = { Text("将丢弃 $customizedCount 项手动调整，恢复为「${permissionProfile.displayName}」模式的默认值。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetPolicies()
                    showResetConfirm = false
                }) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("取消") }
            }
        )
    }
}

/** 每个权限模式下各工具的默认策略，供界面标记"已手动调整" */
@Composable
private fun ToolPolicyRow(
    meta: ToolMeta,
    policy: ToolApprovalPolicy,
    modified: Boolean,
    onSelect: (ToolApprovalPolicy) -> Unit
) {
    val container = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.30f)
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.outlineVariant
        ToolRisk.LOW -> MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        color = container,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                if (modified) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            "已调整",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                RiskBadge(meta.risk)
            }
            Text(
                meta.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                meta.name,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.outline
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ToolApprovalPolicy.entries.forEachIndexed { index, p ->
                    val activeContainer = when (p) {
                        ToolApprovalPolicy.AUTO -> MaterialTheme.colorScheme.primaryContainer
                        ToolApprovalPolicy.ASK -> MaterialTheme.colorScheme.tertiaryContainer
                        ToolApprovalPolicy.DENY -> MaterialTheme.colorScheme.errorContainer
                    }
                    val activeContent = when (p) {
                        ToolApprovalPolicy.AUTO -> MaterialTheme.colorScheme.onPrimaryContainer
                        ToolApprovalPolicy.ASK -> MaterialTheme.colorScheme.onTertiaryContainer
                        ToolApprovalPolicy.DENY -> MaterialTheme.colorScheme.onErrorContainer
                    }
                    SegmentedButton(
                        selected = policy == p,
                        onClick = { onSelect(p) },
                        shape = SegmentedButtonDefaults.itemShape(index, ToolApprovalPolicy.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = activeContainer,
                            activeContentColor = activeContent
                        ),
                        icon = {},
                        label = { Text(policyLabel(p), style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RiskBadge(risk: ToolRisk) {
    val (bg, fg) = when (risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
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

private fun policyLabel(policy: ToolApprovalPolicy): String = when (policy) {
    ToolApprovalPolicy.AUTO -> "自动"
    ToolApprovalPolicy.ASK -> "询问"
    ToolApprovalPolicy.DENY -> "拒绝"
}
