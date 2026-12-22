package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelCompatibility
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.ModelAvatar
import com.cellclaw.ui.viewmodel.ModelViewModel
import kotlinx.coroutines.launch

/**
 * 三级页：模型详情。
 * 展示完整配置；可修改备注名、测试连接、设为当前、删除。
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("模型详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 头部
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModelAvatar(
                        providerType = model.providerType,
                        fallbackText = model.title,
                        size = 52.dp
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            model.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        Text(
                            if (model.displayName.isNotBlank() && model.modelId.isNotBlank()) {
                                model.modelId
                            } else {
                                providerName
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (isActive) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                "当前",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (mismatch != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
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

            // 字段
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    InfoRow("服务商", providerName)
                    InfoRow("模型 ID", model.modelId)
                    InfoRow("接口格式", model.apiFormat)
                    InfoRow("API 地址", model.baseUrl)
                    InfoRow("上下文长度", if (model.contextLength > 0) "${model.contextLength}" else "未知")
                    InfoRow("输出长度", if (model.outputLength > 0) "${model.outputLength}" else "未知")
                    InfoRow("支持思考", if (model.supportsThinking) "是" else "否")
                    InfoRow("支持视觉", if (model.supportsVision) "是" else "否")
                    if (model.customHeaders.isNotBlank()) InfoRow("自定义请求头", model.customHeaders)
                    InfoRow("测试状态", if (model.tested) "已通过" else "未测试")
                }
            }

            // 连接测试
            OutlinedButton(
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
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("测试中...")
                } else {
                    Text("测试连接")
                }
            }
            testMessage?.let { message ->
                Surface(
                    color = if (testFailed) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testFailed) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // 备注名编辑
            Text("备注名", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("备注名（展示用）") },
                placeholder = { Text("不填则显示模型 ID") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (displayName != model.displayName) {
                TextButton(
                    onClick = {
                        viewModel.updateModel(model.copy(displayName = displayName.trim()))
                    }
                ) {
                    Text("保存备注")
                }
            }

            // 设为当前
            if (!isActive) {
                Button(
                    onClick = {
                        viewModel.setActive(model.id)
                        testMessage = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("设为当前模型")
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "当前使用中",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 删除
            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("删除模型")
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除模型") },
            text = { Text("确定删除「${model.title}」？此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.removeModel(model.id)
                        onBack()
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}
