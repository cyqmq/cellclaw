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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelCompatibility
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.viewmodel.ModelViewModel
import kotlinx.coroutines.launch

/**
 * 模型详情 · Bloom 版
 * 彩色 Hero 概要 → 不匹配提示 → 配置信息分组卡 → 测试连接 → 备注名编辑 → 设为当前 / 删除。
 */
@Composable
fun ModelEditScreen(
    modelId: String,
    onBack: () -> Unit,
    viewModel: ModelViewModel = hiltViewModel()
) {
    val models by viewModel.models.collectAsState()
    val activeId by viewModel.activeId.collectAsState()
    val model = models.find { it.id == modelId }

    if (model == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var displayName by remember(model.id) { mutableStateOf(model.displayName) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember(model.id) { mutableStateOf<String?>(null) }
    var testFailed by remember(model.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isActive = activeId == model.id
    val mismatch = ModelCompatibility.mismatchReason(model.providerType, model.modelId)
    val providerName = ProviderPresets.byType(model.providerType)?.displayName ?: model.providerType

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
            ClawTopBar(title = "模型详情", subtitle = providerName, onBack = onBack)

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
                    gradient = ClawAccents.gradientHero,
                    shape = RoundedCornerShape(32.dp),
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White.copy(alpha = 0.94f)
                        ) {
                            Box(Modifier.padding(5.dp)) {
                                ModelAvatar(
                                    providerType = model.providerType,
                                    fallbackText = model.title,
                                    size = 46.dp
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                model.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (model.displayName.isNotBlank() && model.modelId.isNotBlank()) {
                                    model.modelId
                                } else {
                                    providerName
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (isActive) {
                                    ClawTag(
                                        text = "当前",
                                        containerColor = Color.White.copy(alpha = 0.24f),
                                        contentColor = Color.White,
                                        icon = Icons.Rounded.Bolt
                                    )
                                }
                                ClawTag(
                                    text = if (model.tested) "已连接" else "待验证",
                                    containerColor = Color.White.copy(alpha = 0.24f),
                                    contentColor = Color.White,
                                    icon = if (model.tested) Icons.Rounded.CheckCircle else Icons.Rounded.Schedule
                                )
                            }
                        }
                    }
                }

                if (mismatch != null) {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                mismatch,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // ── 配置字段 ────────────────────────────────────────────
                ClawSectionHeader(title = "基础配置", modifier = Modifier.padding(top = 2.dp))
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(26.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    DetailLine("服务商", providerName)
                    DetailLine("模型 ID", model.modelId, mono = true)
                    DetailLine("接口格式", model.apiFormat)
                    DetailLine("API 地址", model.baseUrl, mono = true)
                    if (model.customHeaders.isNotBlank()) {
                        DetailLine("自定义请求头", model.customHeaders, mono = true)
                    }
                    DetailLine("连接状态", if (model.tested) "已连接" else "待验证", last = true)
                }

                ClawSectionHeader(title = "能力与长度")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(26.dp),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CapabilityStat(
                            icon = Icons.Rounded.DataUsage,
                            label = "上下文长度",
                            value = if (model.contextLength > 0) "${model.contextLength}" else "未知",
                            modifier = Modifier.weight(1f)
                        )
                        CapabilityStat(
                            icon = Icons.Rounded.Output,
                            label = "输出长度",
                            value = if (model.outputLength > 0) "${model.outputLength}" else "未知",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClawTag(
                            text = if (model.supportsThinking) "支持思考" else "不支持思考",
                            containerColor = if (model.supportsThinking) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (model.supportsThinking) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            icon = Icons.Rounded.Psychology
                        )
                        ClawTag(
                            text = if (model.supportsVision) "支持视觉" else "不支持视觉",
                            containerColor = if (model.supportsVision) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (model.supportsVision) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            icon = Icons.Rounded.Image
                        )
                    }
                }

                // ── 连接测试 ────────────────────────────────────────────
                ClawTonalButton(
                    text = if (testing) "测试中..." else "测试连接",
                    onClick = {
                        testing = true
                        testMessage = null
                        scope.launch {
                            val result = viewModel.testSavedModel(model)
                            testing = false
                            testFailed = result.isFailure
                            testMessage = result.fold(
                                onSuccess = { "连接成功，当前模型可用" },
                                onFailure = { it.message ?: "测试失败" }
                            )
                        }
                    },
                    enabled = !testing,
                    icon = if (!testing) Icons.Rounded.NetworkCheck else null,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                if (testing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
                testMessage?.let { message ->
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = if (testFailed) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (testFailed) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (testFailed) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (testFailed) MaterialTheme.colorScheme.onErrorContainer
                                else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                // ── 备注名编辑 ───────────────────────────────────────────
                ClawSectionHeader(title = "备注名", subtitle = "仅用于本机展示，不发送给服务商")
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("备注名（展示用）") },
                    placeholder = { Text("不填则显示模型 ID") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
                    )
                )
                if (displayName != model.displayName) {
                    ClawTonalButton(
                        text = "保存备注",
                        onClick = { viewModel.updateModel(model.copy(displayName = displayName.trim())) },
                        icon = Icons.Rounded.Save,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ── 设为当前 / 当前状态 ──────────────────────────────────
                if (!isActive) {
                    ClawPrimaryButton(
                        text = "设为当前模型",
                        onClick = {
                            viewModel.setActive(model.id)
                            testMessage = null
                        },
                        icon = Icons.Rounded.Bolt,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "当前使用中",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // ── 删除 ────────────────────────────────────────────────
                ClawOutlinedButton(
                    text = "删除模型",
                    onClick = { showDeleteConfirm = true },
                    icon = Icons.Rounded.Delete,
                    contentColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showDeleteConfirm) {
        ClawDialog(
            onDismissRequest = { showDeleteConfirm = false },
            icon = Icons.Rounded.DeleteOutline,
            iconTint = MaterialTheme.colorScheme.error,
            title = "删除模型",
            confirmLabel = "删除",
            onConfirm = {
                showDeleteConfirm = false
                viewModel.removeModel(model.id)
                onBack()
            },
            confirmContainerColor = MaterialTheme.colorScheme.error,
            confirmContentColor = MaterialTheme.colorScheme.onError,
            dismissLabel = "取消",
            text = {
                Text(
                    "确定删除「${model.title}」？此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String, mono: Boolean = false, last: Boolean = false) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 7.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(92.dp)
            )
            Text(
                value.ifBlank { "—" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (mono) FontFamily.Monospace else null,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        if (!last) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

@Composable
private fun CapabilityStat(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    ClawTonalBox(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
