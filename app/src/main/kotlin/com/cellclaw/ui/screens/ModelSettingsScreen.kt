package com.cellclaw.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.viewmodel.ModelViewModel

/**
 * 二级页：我的模型。
 * 顶部标明当前默认模型；列表行固定结构（色块 + 备注名 + 模型 ID + 标签 + 当前徽章 + 箭头）；
 * 底部固定绿色「+ 添加模型」主按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val filtered = remember(models, query) {
        if (query.isBlank()) models
        else models.filter {
            it.title.contains(query, true) ||
                it.modelId.contains(query, true) ||
                (ProviderPresets.byType(it.providerType)?.displayName ?: "").contains(query, true)
        }
    }
    val active = models.find { it.id == activeId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的模型") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Button(
                    onClick = onAddModel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2E7D32)
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("添加模型", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // 当前默认模型
            if (active != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelAvatar(active, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "当前默认模型",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                active.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                active.modelId,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "当前使用",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 搜索（模型多时显示）
            if (models.size >= 4) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("搜索模型") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                )
            }

            if (models.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有模型，点击下方「添加模型」开始",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(filtered, key = { it.id }) { model ->
                        ModelRow(
                            model = model,
                            isActive = model.id == activeId,
                            onClick = { onOpenModel(model.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    model: ModelConfig,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val providerName = ProviderPresets.byType(model.providerType)?.displayName ?: model.providerType
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModelAvatar(model, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    model.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${model.modelId} · $providerName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ModelTag(if (isActive) "当前使用" else "", highlight = true)
                    if (model.supportsVision) ModelTag("支持视觉")
                    if (model.supportsThinking) ModelTag("支持思考")
                    if (!model.tested) ModelTag("未测试", warn = true)
                }
            }
            if (isActive) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "当前使用",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "查看",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModelAvatar(model: ModelConfig, size: androidx.compose.ui.unit.Dp) {
    val color = avatarColor(model.providerType)
    Box(
        modifier = Modifier
            .size(size)
            .background(color, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            (model.title.firstOrNull() ?: '?').uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun avatarColor(type: String): Color {
    val palette = listOf(
        Color(0xFF3949AB), Color(0xFF00897B), Color(0xFF8E24AA),
        Color(0xFFE53935), Color(0xFFF4511E), Color(0xFF6D4C41),
        Color(0xFF039BE5), Color(0xFF7CB342), Color(0xFF5E35B1),
        Color(0xFFFB8C00), Color(0xFF00ACC1), Color(0xFFD81B60)
    )
    return palette[(type.hashCode() and 0x7FFFFFFF) % palette.size]
}

@Composable
private fun ModelTag(text: String, highlight: Boolean = false, warn: Boolean = false) {
    if (text.isBlank()) return
    Surface(
        color = when {
            warn -> MaterialTheme.colorScheme.errorContainer
            highlight -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                warn -> MaterialTheme.colorScheme.error
                highlight -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
