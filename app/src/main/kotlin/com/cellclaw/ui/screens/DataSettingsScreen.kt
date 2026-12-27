package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.viewmodel.DataSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 数据设置 · Bloom 版
 * Hero 说明备份边界（不导出 API Key）→ 导出/恢复入口 → 存储统计卡 → 清理缓存与清空聊天记录。
 */
@Composable
fun DataSettingsScreen(
    onBack: () -> Unit,
    viewModel: DataSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val stats by viewModel.stats.collectAsState()
    val message by viewModel.message.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { viewModel.refreshStats() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val payload = viewModel.buildBackup()
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: error("无法写入所选位置")
                    }.onSuccess {
                        viewModel.notifyMessage("备份已导出到所选文件")
                    }.onFailure {
                        viewModel.notifyMessage("导出失败：${it.message ?: "无法写入文件"}")
                    }
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()?.toString(Charsets.UTF_8)
                }
                if (text == null) {
                    viewModel.notifyMessage("读取备份文件失败")
                } else {
                    val error = viewModel.restoreBackup(text)
                    viewModel.notifyMessage(error ?: "备份已恢复：个人资料、主题与新增模型已生效")
                    if (error == null) viewModel.refreshStats()
                }
            }
        }
    }

    val knowledgeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes == null) {
                    viewModel.notifyMessage("读取文件失败")
                    return@launch
                }
                if (bytes.size > 300_000) {
                    viewModel.notifyMessage("文件过大：本地资料目前仅支持约 300KB 以内的纯文本")
                    return@launch
                }
                viewModel.importKnowledge(
                    uri.lastPathSegment?.substringAfterLast('/') ?: "导入资料.txt",
                    bytes.toString(Charsets.UTF_8)
                )
            }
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
            ClawTopBar(title = "数据设置", subtitle = "备份 · 恢复 · 存储", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── Hero ────────────────────────────────────────────────
                ClawHeroCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    gradient = ClawAccents.gradientLagoon,
                    shape = RoundedCornerShape(32.dp),
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.CloudSync,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "数据备份与恢复",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "把模型配置与个人资料打包成 JSON 文件，并在本机维护可引用的资料库；换机或重装后一键恢复配置。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.FileUpload,
                        title = "导出备份",
                        subtitle = "生成 CellClaw-backup.json 备份文件",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        onClick = { exportLauncher.launch("CellClaw-backup.json") }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.FileDownload,
                        title = "从备份恢复",
                        subtitle = "选择之前导出的 JSON 备份文件",
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = { importLauncher.launch("application/json") },
                        showDivider = false
                    )
                }

                ClawSectionHeader(
                    title = "本地资料库",
                    subtitle = "证据问答：检索本地文本并按编号引用",
                    modifier = Modifier.padding(top = 4.dp)
                )
                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.LibraryBooks,
                        title = "导入文本资料",
                        subtitle = "支持 .txt / .md；片段加密存储，可用资料检索带 [编号] 引用",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { knowledgeLauncher.launch("*/*") }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = "清空本地资料",
                        subtitle = "仅删除本地资料库，不影响聊天记录与长期记忆",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { viewModel.clearKnowledge() },
                        showDivider = false
                    )
                }

                ClawTonalBox(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        ClawIconBadge(
                            icon = Icons.Rounded.Key,
                            tint = MaterialTheme.colorScheme.tertiary,
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            size = 34.dp,
                            iconSize = 17.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "备份包含聊天模型配置（不含 API Key）、个人资料与主题；不包含 API Key、长期记忆与本地资料库。API Key 走系统 Keystore 加密，不会明文导出；恢复后需重新填写。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }

                // ── 存储管理 ────────────────────────────────────────────
                ClawSectionHeader(
                    title = "存储管理",
                    subtitle = "本机占用与聊天记录",
                    modifier = Modifier.padding(top = 4.dp)
                )
                ClawGroupCard {
                    StorageStatRow(
                        icon = Icons.Rounded.CleaningServices,
                        label = "缓存占用",
                        value = DataSettingsViewModel.formatSize(stats.cacheBytes),
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer
                    )
                    StorageStatRow(
                        icon = Icons.Rounded.Folder,
                        label = "数据占用",
                        value = DataSettingsViewModel.formatSize(stats.filesBytes),
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer
                    )
                    StorageStatRow(
                        icon = Icons.Rounded.Forum,
                        label = "会话数",
                        value = "${stats.conversationCount}",
                        tint = MaterialTheme.colorScheme.tertiary,
                        container = MaterialTheme.colorScheme.tertiaryContainer
                    )
                    StorageStatRow(
                        icon = Icons.Rounded.Chat,
                        label = "消息数",
                        value = "${stats.messageCount}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    StorageStatRow(
                        icon = Icons.Rounded.LibraryBooks,
                        label = "本地资料",
                        value = "${stats.knowledgeDocuments} 篇 · ${stats.knowledgeChunks} 片段",
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer,
                        showDivider = false
                    )
                }

                message?.let {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                it,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                ClawTonalButton(
                    text = "清理缓存",
                    onClick = { viewModel.clearCache() },
                    icon = Icons.Rounded.CleaningServices,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                ClawOutlinedButton(
                    text = "清空聊天记录",
                    onClick = { viewModel.clearChatHistory() },
                    icon = Icons.Rounded.DeleteSweep,
                    contentColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun StorageStatRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    tint: Color,
    container: Color,
    showDivider: Boolean = true
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClawIconBadge(icon = icon, tint = tint, container = container, size = 42.dp, iconSize = 21.dp)
            Spacer(Modifier.width(14.dp))
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        }
    }
}
