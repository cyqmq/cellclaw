package com.cellclaw.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.agent.AutonomyPolicy
import com.cellclaw.agent.PermissionProfile
import com.cellclaw.agent.ToolApprovalPolicy
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolCategory
import com.cellclaw.agent.ToolMeta
import com.cellclaw.agent.ToolRisk
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 高级权限与工具审批 · Bloom 版
 * 权限模式大卡 → 微调备份 / 恢复 → 搜索与风险筛选 → 折叠分类分组与批量菜单 → 单个工具策略三档胶囊。
 * 保留全部策略读写与切换前备份确认逻辑。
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
    var confirmHighRisk by remember { mutableStateOf(false) }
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
                title = "权限与操作确认",
                subtitle = if (customizedCount > 0) "已微调 $customizedCount 项" else "权限模式 · 确认规则",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ── 当前模式 Hero ────────────────────────────────────────
                item(key = "hero") {
                    ClawHeroCard(
                        modifier = Modifier.fillMaxWidth(),
                        gradient = when (permissionProfile) {
                            PermissionProfile.FULL_AUTO -> ClawAccents.gradientDawn
                            PermissionProfile.BALANCED -> ClawAccents.gradientHero
                            PermissionProfile.CAUTIOUS -> ClawAccents.gradientLagoon
                        },
                        shape = RoundedCornerShape(30.dp),
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(27.dp)
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "当前权限模式",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.84f)
                                )
                                Text(
                                    permissionProfile.displayName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                                Text(
                                    permissionProfile.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                }

                // ── 全自动风险提示 + 一键撤回 ─────────────────────────────
                if (permissionProfile == PermissionProfile.FULL_AUTO) {
                    item(key = "full_auto_warning") {
                        ClawCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(26.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                            ),
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Top) {
                                ClawIconBadge(
                                    icon = Icons.Rounded.WarningAmber,
                                    tint = MaterialTheme.colorScheme.error,
                                    container = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                    size = 40.dp,
                                    iconSize = 20.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "当前是「全自动」，所有操作都会直接执行",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        "包括读取通知、读取屏幕、发送消息和修改设置，都不会先问你。不放心可以马上改回平衡。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            ClawTonalButton(
                                text = "改回「平衡」（推荐）",
                                onClick = { viewModel.setPermissionProfile(PermissionProfile.BALANCED, backupCurrent = true) },
                                icon = Icons.Rounded.Shield,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ── 权限模式选择 ─────────────────────────────────────────
                item(key = "mode_header") {
                    ClawSectionHeader(
                        title = "权限模式",
                        subtitle = "选择整体自主程度，可再逐个操作微调"
                    )
                }
                items(PermissionProfile.entries, key = { "profile_${it.name}" }) { profile ->
                    val isActive = permissionProfile == profile
                    ProfileModeCard(
                        profile = profile,
                        active = isActive,
                        onClick = {
                            if (!isActive) {
                                when {
                                    profile == PermissionProfile.FULL_AUTO -> confirmHighRisk = true
                                    customizedCount > 0 -> pendingProfile = profile
                                    else -> viewModel.setPermissionProfile(profile)
                                }
                            }
                        }
                    )
                }

                // ── 上次微调备份 ─────────────────────────────────────────
                snapshot?.let { snap ->
                    item(key = "snapshot") {
                        ClawCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(26.dp),
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ClawIconBadge(
                                    icon = Icons.Rounded.History,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    container = MaterialTheme.colorScheme.secondaryContainer,
                                    size = 42.dp,
                                    iconSize = 21.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "已备份上次的微调（${snap.count} 项）",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        "来自「${snap.profile.displayName}」模式，可随时恢复",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ClawTonalButton(
                                    text = "丢弃",
                                    onClick = { viewModel.discardSnapshot() },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                ClawPrimaryButton(
                                    text = "恢复微调",
                                    onClick = { viewModel.restoreSnapshot() },
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // ── 工具审批策略标题 ─────────────────────────────────────
                item(key = "policy_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, start = 6.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "操作确认策略",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                "基于「${permissionProfile.displayName}」 · " +
                                    if (customizedCount > 0) "已手动调整 $customizedCount 项"
                                    else "未做手动调整",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (customizedCount > 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (customizedCount > 0) {
                            ClawTonalButton(
                                text = "恢复默认",
                                onClick = { showResetConfirm = true },
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                // ── 搜索 + 风险筛选 ──────────────────────────────────────
                item(key = "search") {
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
                        placeholder = { Text("搜索工具，如 短信、文件、script.exec") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item(key = "risk_filter") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ClawPill(
                            text = "全部",
                            selected = riskFilter == null,
                            onClick = { riskFilter = null }
                        )
                        for (risk in listOf(ToolRisk.HIGH, ToolRisk.MEDIUM, ToolRisk.LOW)) {
                            ClawPill(
                                text = risk.label,
                                selected = riskFilter == risk,
                                onClick = { riskFilter = if (riskFilter == risk) null else risk }
                            )
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    item(key = "empty_filter") {
                        ClawEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = "没有匹配的工具",
                            message = "换个关键词，或清除风险筛选再试试。",
                            actionLabel = "清除筛选",
                            onAction = {
                                query = ""
                                riskFilter = null
                            }
                        )
                    }
                }

                // ── 工具分类分组 ─────────────────────────────────────────
                for (category in ToolCategory.entries) {
                    val group = filtered.filter { it.category == category }
                    if (group.isEmpty()) continue
                    val isExpanded = searching || category in expandedGroups
                    val modifiedInGroup = group.count { meta -> policies[meta.name] != baseline[meta.name] }
                    val high = group.count { it.risk == ToolRisk.HIGH }

                    item(key = "header_${category.name}") {
                        CategoryHeader(
                            title = category.displayName,
                            summary = buildString {
                                append("${group.size} 项")
                                if (high > 0) append(" · 高危 $high")
                                if (modifiedInGroup > 0) append(" · 已调整 $modifiedInGroup")
                            },
                            expanded = isExpanded,
                            menuExpanded = menuFor == category,
                            onToggle = {
                                expandedGroups = if (category in expandedGroups) {
                                    expandedGroups - category
                                } else {
                                    expandedGroups + category
                                }
                            },
                            onMenuClick = {
                                menuFor = if (menuFor == category) null else category
                            },
                            onDismissMenu = { menuFor = null },
                            onBulkPolicy = { p ->
                                viewModel.bulkSetPolicy(group.map { it.name }, p)
                                menuFor = null
                            }
                        )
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
    }

    // ── 开启全自动前的二次确认 ────────────────────────────────────────
    if (confirmHighRisk) {
        ClawDialog(
            onDismissRequest = { confirmHighRisk = false },
            icon = Icons.Rounded.WarningAmber,
            iconTint = MaterialTheme.colorScheme.error,
            title = "开启「全自动」？",
            confirmLabel = "我了解风险，开启",
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            onConfirm = {
                confirmHighRisk = false
                if (customizedCount > 0) pendingProfile = PermissionProfile.FULL_AUTO
                else viewModel.setPermissionProfile(PermissionProfile.FULL_AUTO)
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "全自动会跳过所有操作确认：读取通知、读取屏幕、发送消息、修改设置等都可能直接执行，不会先问你。\n\n开启后可以随时在这里一键改回「平衡」。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }

    // ── 切换权限模式确认（备份 / 直接切换 / 取消）──────────────────────
    pendingProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingProfile = null },
            shape = RoundedCornerShape(32.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                ClawIconBadge(
                    icon = Icons.Rounded.SwapHoriz,
                    tint = MaterialTheme.colorScheme.primary,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    size = 52.dp,
                    iconSize = 26.dp
                )
            },
            title = {
                Text(
                    "切换权限模式？",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "当前有 $customizedCount 项手动调整。切换到「${target.displayName}」会重置这些调整；" +
                            "可以先把它们备份下来，之后一键恢复。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        target.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ClawPrimaryButton(
                        text = "备份并切换",
                        onClick = {
                            viewModel.setPermissionProfile(target, backupCurrent = true)
                            pendingProfile = null
                        },
                        icon = Icons.Rounded.Backup,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ClawTonalButton(
                        text = "直接切换",
                        onClick = {
                            viewModel.setPermissionProfile(target, backupCurrent = false)
                            pendingProfile = null
                        },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ClawTextButton(
                        text = "取消",
                        onClick = { pendingProfile = null },
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    // ── 恢复默认确认 ─────────────────────────────────────────────────
    if (showResetConfirm) {
        ClawDialog(
            onDismissRequest = { showResetConfirm = false },
            icon = Icons.Rounded.RestartAlt,
            iconTint = MaterialTheme.colorScheme.tertiary,
            title = "恢复默认策略？",
            confirmLabel = "恢复默认",
            onConfirm = {
                viewModel.resetPolicies()
                showResetConfirm = false
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "将丢弃 $customizedCount 项手动调整，恢复为「${permissionProfile.displayName}」模式的默认值。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }
}

@Composable
private fun ProfileModeCard(
    profile: PermissionProfile,
    active: Boolean,
    onClick: () -> Unit
) {
    val (icon, tint, container) = when (profile) {
        PermissionProfile.FULL_AUTO -> Triple(
            Icons.Rounded.WarningAmber,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer
        )
        PermissionProfile.BALANCED -> Triple(
            Icons.Rounded.Balance,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer
        )
        PermissionProfile.CAUTIOUS -> Triple(
            Icons.Rounded.Lock,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer
        )
    }
    Surface(
        onClick = onClick,
        enabled = !active,
        shape = RoundedCornerShape(26.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (active) 2.dp else 1.dp,
            color = if (active) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClawIconBadge(icon = icon, tint = tint, container = container, size = 44.dp, iconSize = 22.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
                    )
                    when (profile) {
                        PermissionProfile.FULL_AUTO -> {
                            Spacer(Modifier.width(8.dp))
                            ClawTag(
                                text = "高风险",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        PermissionProfile.BALANCED -> {
                            Spacer(Modifier.width(8.dp))
                            ClawTag(
                                text = "推荐",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        else -> Unit
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    profile.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            if (active) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "当前模式",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                )
            }
        }
    }
}

@Composable
private fun CategoryHeader(
    title: String,
    summary: String,
    expanded: Boolean,
    menuExpanded: Boolean,
    onToggle: () -> Unit,
    onMenuClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onBulkPolicy: (ToolApprovalPolicy) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clawPressable(onClick = onToggle)
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = onMenuClick) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "本组批量设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = onDismissMenu,
                    shape = RoundedCornerShape(22.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    for (p in ToolApprovalPolicy.entries) {
                        DropdownMenuItem(
                            text = { Text("本组全部设为「${policyLabel(p)}」", style = MaterialTheme.typography.titleSmall) },
                            leadingIcon = {
                                Icon(
                                    policyIcon(p),
                                    contentDescription = null,
                                    tint = policyContainerColor(p)
                                )
                            },
                            onClick = { onBulkPolicy(p) }
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ToolPolicyRow(
    meta: ToolMeta,
    policy: ToolApprovalPolicy,
    modified: Boolean,
    onSelect: (ToolApprovalPolicy) -> Unit
) {
    val container = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.32f)
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.26f)
        ToolRisk.LOW -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.error.copy(alpha = 0.36f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }
    val accentTint = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.error
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiary
        ToolRisk.LOW -> MaterialTheme.colorScheme.secondary
    }
    val accentContainer = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer
        ToolRisk.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
        ToolRisk.LOW -> MaterialTheme.colorScheme.secondaryContainer
    }

    ClawCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp),
        containerColor = container,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, border),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClawIconBadge(
                icon = if (meta.risk == ToolRisk.HIGH) Icons.Rounded.WarningAmber else Icons.Rounded.Build,
                tint = accentTint,
                container = accentContainer,
                size = 36.dp,
                iconSize = 18.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (modified) {
                        Spacer(Modifier.width(6.dp))
                        ClawTag(
                            text = "已调整",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Text(
                    meta.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            ClawTag(
                text = meta.risk.label,
                containerColor = accentContainer,
                contentColor = accentTint
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            meta.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (p in ToolApprovalPolicy.entries) {
                PolicyChip(
                    policy = p,
                    selected = policy == p,
                    onClick = { onSelect(p) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PolicyChip(
    policy: ToolApprovalPolicy,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeContainer = when (policy) {
        ToolApprovalPolicy.AUTO -> MaterialTheme.colorScheme.primary
        ToolApprovalPolicy.ASK -> MaterialTheme.colorScheme.tertiary
        ToolApprovalPolicy.DENY -> MaterialTheme.colorScheme.error
    }
    val activeContent = when (policy) {
        ToolApprovalPolicy.AUTO -> MaterialTheme.colorScheme.onPrimary
        ToolApprovalPolicy.ASK -> MaterialTheme.colorScheme.onTertiary
        ToolApprovalPolicy.DENY -> MaterialTheme.colorScheme.onError
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) activeContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (selected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(policyIcon(policy), contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                policyLabel(policy),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

private fun policyIcon(policy: ToolApprovalPolicy) = when (policy) {
    ToolApprovalPolicy.AUTO -> Icons.Rounded.Bolt
    ToolApprovalPolicy.ASK -> Icons.Rounded.HelpOutline
    ToolApprovalPolicy.DENY -> Icons.Rounded.Block
}

@Composable
private fun policyContainerColor(policy: ToolApprovalPolicy) = when (policy) {
    ToolApprovalPolicy.AUTO -> MaterialTheme.colorScheme.primary
    ToolApprovalPolicy.ASK -> MaterialTheme.colorScheme.tertiary
    ToolApprovalPolicy.DENY -> MaterialTheme.colorScheme.error
}

private fun policyLabel(policy: ToolApprovalPolicy): String = when (policy) {
    ToolApprovalPolicy.AUTO -> "自动"
    ToolApprovalPolicy.ASK -> "询问"
    ToolApprovalPolicy.DENY -> "拒绝"
}
