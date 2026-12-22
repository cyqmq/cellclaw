package com.cellclaw.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ProviderPreset
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.viewmodel.ModelViewModel
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 三级页：添加模型。
 * 流程：服务商预设（自动填接口格式与 API 地址）→ API Token → 拉取模型列表（底部弹层）
 * → 自动填模型 ID → 备注名 → 高级配置（默认折叠：接口格式/API 地址/请求预览/长度/能力/请求头）
 * → 底部主按钮「测试并保存」；测试失败可「仅保存」或修正后重试。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddModelScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: ModelViewModel = hiltViewModel()
) {
    var preset by remember { mutableStateOf(ProviderPresets.all.first()) }
    var presetExpanded by remember { mutableStateOf(false) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var displayName by remember { mutableStateOf("") }
    var modelId by remember { mutableStateOf("") }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showModelPicker by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }

    // 高级配置
    var advancedExpanded by remember { mutableStateOf(false) }
    var apiFormat by remember { mutableStateOf(preset.apiFormat) }
    var baseUrl by remember { mutableStateOf(preset.baseUrl) }
    var contextLength by remember { mutableStateOf("") }
    var outputLength by remember { mutableStateOf("") }
    var supportsThinking by remember { mutableStateOf(false) }
    var supportsVision by remember { mutableStateOf(false) }
    var customHeaders by remember { mutableStateOf("") }

    // 测试 / 保存状态
    var testing by remember { mutableStateOf(false) }
    var testError by remember { mutableStateOf<String?>(null) }
    var allowOnlySave by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun selectPreset(p: ProviderPreset) {
        preset = p
        apiFormat = p.apiFormat
        baseUrl = p.baseUrl
        modelId = ""
        fetchedModels = emptyList()
        fetchError = null
        testError = null
        allowOnlySave = false
    }

    val requestUrl = remember(baseUrl, apiFormat, modelId) {
        val b = baseUrl.trimEnd('/')
        when (apiFormat) {
            "anthropic" -> "$b/messages"
            "gemini" -> "$b/models/${modelId.ifBlank { "{model}" }}:generateContent"
            else -> "$b/chat/completions"
        }
    }

    fun doSave(tested: Boolean) {
        val model = ModelConfig(
            id = UUID.randomUUID().toString(),
            displayName = displayName.trim(),
            providerType = preset.type,
            modelId = modelId.trim(),
            baseUrl = baseUrl.trimEnd('/'),
            apiFormat = apiFormat,
            contextLength = contextLength.toIntOrNull() ?: 0,
            outputLength = outputLength.toIntOrNull() ?: 0,
            supportsThinking = supportsThinking,
            supportsVision = supportsVision,
            customHeaders = customHeaders.trim(),
            tested = tested
        )
        viewModel.addModel(model, apiKey.trim())
        onSaved()
    }

    fun doTestAndSave() {
        testError = null
        if (modelId.isBlank()) { testError = "请先选择或填写模型 ID"; return }
        if (baseUrl.isBlank()) { testError = "请填写 API 地址"; return }
        if (apiKey.isBlank()) { testError = "请填写 API Token"; return }
        testing = true
        scope.launch {
            val result = viewModel.testConnection(baseUrl, apiKey, apiFormat, modelId)
            testing = false
            result.fold(
                onSuccess = {
                    allowOnlySave = false
                    doSave(tested = true)
                },
                onFailure = { e ->
                    allowOnlySave = true
                    testError = e.message ?: "测试失败"
                }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("添加模型") },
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
            // 1. 服务商预设
            Text("服务商预设", style = MaterialTheme.typography.titleMedium)
            ExposedDropdownMenuBox(
                expanded = presetExpanded,
                onExpandedChange = { presetExpanded = it }
            ) {
                OutlinedTextField(
                    value = preset.displayName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("服务商") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(presetExpanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = presetExpanded,
                    onDismissRequest = { presetExpanded = false }
                ) {
                    ProviderPresets.all.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(p.displayName) },
                            onClick = {
                                selectPreset(p)
                                presetExpanded = false
                            }
                        )
                    }
                }
            }
            Text(
                "接口格式：${apiFormat} · API 地址：${baseUrl.ifBlank { "（自定义）" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 2. API Token
            Text("API Token", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Token") },
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            "切换"
                        )
                    }
                },
                visualTransformation = if (showKey) VisualTransformation.None
                else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // 3. 模型选择
            Text("模型", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = modelId,
                onValueChange = { modelId = it },
                label = { Text("模型 ID") },
                placeholder = { Text("如 deepseek-chat") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        if (baseUrl.isBlank()) { fetchError = "请先填写 API 地址"; return@OutlinedButton }
                        if (apiKey.isBlank()) { fetchError = "请先填写 API Token"; return@OutlinedButton }
                        fetching = true
                        fetchError = null
                        scope.launch {
                            val result = viewModel.fetchModels(baseUrl, apiKey, apiFormat)
                            fetching = false
                            result.fold(
                                onSuccess = { list ->
                                    if (list.isEmpty()) {
                                        fetchError = "未拉取到模型，请检查 API 地址与 Token，或手动填写模型 ID"
                                    } else {
                                        fetchedModels = list
                                        showModelPicker = true
                                    }
                                },
                                onFailure = { e ->
                                    fetchError = e.message ?: "拉取失败"
                                }
                            )
                        }
                    },
                    enabled = !fetching,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (fetching) "拉取中..." else "拉取列表")
                }
            }
            if (fetchError != null) {
                Text(
                    fetchError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // 4. 备注名
            Text("备注名（选填）", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("备注名") },
                placeholder = { Text("不填则显示模型 ID") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // 5. 高级配置（默认折叠）
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("高级配置", style = MaterialTheme.typography.titleMedium)
                        Icon(
                            if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (advancedExpanded) "收起" else "展开"
                        )
                    }
                    if (advancedExpanded) {
                        HorizontalDivider()
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 接口格式
                            Text("接口格式", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FormatChip("openai", apiFormat) { apiFormat = "openai" }
                                FormatChip("anthropic", apiFormat) { apiFormat = "anthropic" }
                                FormatChip("gemini", apiFormat) { apiFormat = "gemini" }
                            }

                            Text("API 地址", style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(
                                value = baseUrl,
                                onValueChange = { baseUrl = it },
                                placeholder = { Text("https://api.example.com/v1") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            Text("实际请求预览", style = MaterialTheme.typography.labelLarge)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    "POST $requestUrl",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            Text("上下文长度", style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(
                                value = contextLength,
                                onValueChange = { contextLength = it.filter { c -> c.isDigit() } },
                                placeholder = { Text("未知") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            Text("输出长度", style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(
                                value = outputLength,
                                onValueChange = { outputLength = it.filter { c -> c.isDigit() } },
                                placeholder = { Text("未知") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("支持思考")
                                    Spacer(Modifier.width(8.dp))
                                    Switch(checked = supportsThinking, onCheckedChange = { supportsThinking = it })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("支持视觉")
                                    Spacer(Modifier.width(8.dp))
                                    Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                                }
                            }

                            Text("自定义请求头（JSON）", style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(
                                value = customHeaders,
                                onValueChange = { customHeaders = it },
                                placeholder = { Text("{\"X-Custom\": \"value\"}") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2
                            )
                        }
                    }
                }
            }

            if (testError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        testError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            // 底部主按钮：测试并保存 / 仅保存
            if (allowOnlySave) {
                OutlinedButton(
                    onClick = { doSave(tested = false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("仅保存（未测试）", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = { doTestAndSave() },
                enabled = !testing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF2E7D32))
            ) {
                Text(
                    when {
                        testing -> "测试中..."
                        allowOnlySave -> "修正后重试"
                        else -> "测试并保存"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    // 拉取模型列表的底部弹层
    if (showModelPicker) {
        ModalBottomSheet(onDismissRequest = { showModelPicker = false }) {
            Text(
                "选择模型",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                items(fetchedModels) { m ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                modelId = m
                                showModelPicker = false
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(m, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (m == modelId) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatChip(value: String, selected: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected == value,
        onClick = onClick,
        label = { Text(value) }
    )
}
