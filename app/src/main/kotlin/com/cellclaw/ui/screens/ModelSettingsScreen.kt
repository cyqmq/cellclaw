package com.cellclaw.ui.screens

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ModelStatus
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.modelStatusColor
import com.cellclaw.ui.theme.modelStatusLabel
import com.cellclaw.ui.viewmodel.ModelViewModel

/**
 * 我的模型 · Bloom 版
 * 顶部渐变概览 + 卡片列表：当前模型高亮、状态色圆点、能力标签、不匹配提示，
 * 操作保持：点卡片看详情 / 设为当前 / 编辑 / 删除（二次确认并提示自动切换的模型）。
 */
@Composable
fun ModelSettingsScreen(
    onBack: () -> Unit,
    onAddModel: () -> Unit,
    onOpenModel: (String) -> Unit,
    viewModel: ModelViewModel = hiltViewModel()
) {
    val models by viewModel.models.collectAsState()
    val activeId by viewModel.activeId.collectAsState()

    var query by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ModelConfig?>(null) }

    LaunchedEffect(Unit) { viewModel.refresh() }

    val filtered = remember(models, query) {
        val q = query.trim()
        if (q.isEmpty()) models
        else models.filter {
            it.title.contains(q, true) ||
                it.modelId.contains(q, true) ||
                (ProviderPresets.byType(it.providerType)?.displayName ?: "").contains(q, true)
        }
    }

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
                title = "我的模型",
                subtitle = if (models.isEmpty()) "连接 AI 服务" else "共 ${models.size} 个模型",
                onBack = onBack,
                actions = {
                    ClawIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "添加模型",
                        onClick = onAddModel,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                }
            )

            if (models.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center
                ) {
                    ClawEmptyState(
                        icon = Icons.Rounded.Memory,
                        title = "还没有连接模型",
                        message = "连接一个 AI 模型后就能开始聊天。Key 只保存在这台手机上，费用直接付给服务商。",
                        actionLabel = "连接模型",
                        onAction = onAddModel
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    // 概览 Hero
                    ClawHeroCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        gradient = ClawAccents.gradientHero,
                        shape = RoundedCornerShape(30.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)
                    ) {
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
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "共 ${models.size} 个模型",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    "点卡片查看详情，「设为当前」切换全局默认模型",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }

                    if (models.size >= 4) {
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
                            placeholder = { Text("搜索模型、服务商") },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        )
                    }

                    if (filtered.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            ClawEmptyState(
                                icon = Icons.Rounded.SearchOff,
                                title = "没有匹配的模型",
                                message = "换个关键词试试，或清空搜索查看全部模型。",
                                actionLabel = "清空搜索",
                                onAction = { query = "" }
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
                        ) {
                            items(filtered, key = { it.id }) { model ->
                                ModelCard(
                                    model = model,
                                    status = viewModel.statusOf(model),
                                    isActive = model.id == activeId,
                                    onOpen = { onOpenModel(model.id) },
                                    onSetActive = { viewModel.setActive(model.id) },
                                    onDelete = { deleteTarget = model }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 删除二次确认（当前模型会说明自动切换到哪个模型）
    deleteTarget?.let { target ->
        val removingActive = target.id == activeId
        val fallback = models.firstOrNull { it.id != target.id }
        ClawDialog(
            onDismissRequest = { deleteTarget = null },
            icon = Icons.Rounded.DeleteOutline,
            iconTint = MaterialTheme.colorScheme.error,
            title = "删除模型「${target.title}」？",
            confirmLabel = "删除",
            onConfirm = {
                viewModel.removeModel(target.id)
                deleteTarget = null
            },
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            dismissLabel = "取消",
            text = {
                Text(
                    when {
                        removingActive && fallback != null ->
                            "这是当前正在使用的模型。删除后会自动切换到「${fallback.title}」。"
                        removingActive && fallback == null ->
                            "这是当前唯一的模型。删除后将没有可用模型，需要重新添加后才能继续对话。"
                        else ->
                            "删除后需要重新添加并填写 API Key 才能再次使用。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }
}

@Composable
private fun ModelCard(
    model: ModelConfig,
    status: ModelStatus,
    isActive: Boolean,
    onOpen: () -> Unit,
    onSetActive: () -> Unit,
    onDelete: () -> Unit
) {
    val providerName = ProviderPresets.byType(model.providerType)?.displayName ?: model.providerType
    val subtitle = buildList {
        add(providerName)
        if (model.displayName.isNotBlank() &&
            model.modelId.isNotBlank() &&
            model.modelId != model.displayName
        ) {
            add(model.modelId)
        }
    }.joinToString(" · ")
    val statusColor = modelStatusColor(status)

    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
        containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            width = if (isActive) 1.6.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        contentPadding = PaddingValues(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ModelAvatar(
                providerType = model.providerType,
                fallbackText = model.title,
                size = 46.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        model.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isActive) {
                        Spacer(Modifier.width(6.dp))
                        ClawTag(
                            text = "当前",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            icon = Icons.Rounded.Bolt
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        modelStatusLabel(status),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
                if (model.supportsVision || model.supportsThinking) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (model.supportsVision) {
                            ClawTag(
                                text = "支持视觉",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                icon = Icons.Rounded.Image
                            )
                        }
                        if (model.supportsThinking) {
                            ClawTag(
                                text = "支持思考",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                icon = Icons.Rounded.Psychology
                            )
                        }
                    }
                }
            }
        }

        if (status.mismatch != null) {
            Spacer(Modifier.height(10.dp))
            ClawTonalBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp),
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status.mismatch,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            if (!isActive) {
                ClawTonalButton(
                    text = "设为当前",
                    onClick = onSetActive,
                    icon = Icons.Rounded.CheckCircle,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(2.dp))
            }
            ModelActionButton(
                icon = Icons.Rounded.Edit,
                label = "编辑",
                onClick = onOpen
            )
            ModelActionButton(
                icon = Icons.Rounded.DeleteOutline,
                label = "删除",
                contentColor = MaterialTheme.colorScheme.error,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun ModelActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    TextButton(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor
        )
    }
}
