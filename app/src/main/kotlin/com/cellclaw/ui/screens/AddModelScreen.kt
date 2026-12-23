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
import androidx.compose.material.icons.filled.Refresh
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
import com.cellclaw.model.ModelCompatibility
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ProviderPreset
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.viewmodel.ModelViewModel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * 三级页：添加模型。
 * 流程：服务商预设（自动填接口格式与 API 地址）→ API Token → 模型 ID（可拉取列表）
 * → 备注名 → 高级配置（默认折叠：接口格式/API 地址/请求预览/长度/能力/请求头）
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
    var headersError by remember { mutableStateOf<String?>(null) }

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
        // 普通预设保持折叠；只有「自定义」需要马上填 API 地址，自动展开
        advancedExpanded = p.type == "custom"
    }

    val mismatchReason = remember(preset.type, modelId) {
        ModelCompatibility.mismatchReason(preset.type, modelId)
    }
    val suggestedPreset = remember(preset.type, modelId) {
        ModelCompatibility.suggestedPreset(preset.type, modelId)
    }

    fun switchToSuggestedPreset(target: ProviderPreset) {
        // 换服务商后旧 Token 属于上一家，必须清空并重新填写
        preset = target
        apiFormat = target.apiFormat
        baseUrl = target.baseUrl
        apiKey = ""
        fetchedModels = emptyList()
        fetchError = null
        testError = null
        allowOnlySave = false
        advancedExpanded = target.type == "custom"
    }

    fun validateHeaders(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return try {
            JSONObject(text)
            null
        } catch (e: Exception) {
            "JSON 格式有误：${e.message ?: "请使用标准双引号"}"
        }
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
        if (mismatchReason != null) {
            testError = mismatchReason
            return
        }
        val headerCheck = validateHeaders(customHeaders)
        if (headerCheck != null) {
            headersError = headerCheck
            testError = headerCheck
            advancedExpanded = true
            return
        }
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
        if (apiKey.isBlank()) { testError = "请填写 API Token"; return }
        if (modelId.isBlank()) { testError = "请先选择或填写模型 ID"; return }
        if (baseUrl.isBlank()) { testError = "请填写 API 地址"; return }
        if (mismatchReason != null) { testError = mismatchReason; return }
        val headerCheck = validateHeaders(customHeaders)
        if (headerCheck != null) {
            headersError = headerCheck
            testError = headerCheck
            advancedExpanded = true
            return
        }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 服务商预设
            ExposedDropdownMenuBox(
                expanded = presetExpanded,
                onExpandedChange = { presetExpanded = it }
            ) {
                OutlinedTextField(
                    value = preset.displayName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("服务商") },
                    supportingText = { Text("选好后会按预设自动填好接口格式与 API 地址") },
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

            // 2. API Token
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Token *") },
                placeholder = { Text(keyPlaceholder(preset.type)) },
                supportingText = { Text("必填 · 仅保存在本机，使用 Android Keystore 加密") },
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

            // 3. 模型
            OutlinedTextField(
                value = modelId,
                onValueChange = {
                    modelId = it
                    testError = null
                    allowOnlySave = false
                },
                label = { Text("模型 ID *") },
                placeholder = { Text(modelExample(preset.type)) },
                isError = mismatchReason != null,
                supportingText = {
                    Text(
                        mismatchReason
                            ?: "必填 · 不确定时点下方「拉取模型列表」自动获取"
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (mismatchReason != null && suggestedPreset != null) {
                OutlinedButton(
                    onClick = { switchToSuggestedPreset(suggestedPreset) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("改用「${suggestedPreset.displayName}」并重新填写 Token")
                }
            }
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (fetching) "拉取中..." else "从服务商拉取模型列表")
            }
            if (fetchError != null) {
                Text(
                    fetchError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // 4. 备注名
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("备注名（选填）") },
                placeholder = { Text("如：主力模型、便宜快速") },
                supportingText = { Text("仅用于本机区分模型，不发送给服务商") },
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
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("高级配置", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${apiFormatLabel(apiFormat)} · ${baseUrl.ifBlank { "未填写 API 地址" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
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

                            OutlinedTextField(
                                value = baseUrl,
                                onValueChange = { baseUrl = it },
                                label = { Text("API 地址") },
                                placeholder = { Text("https://api.example.com/v1") },
                                supportingText = { Text("需包含 /v1 等版本前缀；以服务商文档为准") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            Text("实际请求预览", style = MaterialTheme.typography.labelLarge)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    if (baseUrl.isBlank()) "填写 API 地址后显示完整 URL"
                                    else "POST $requestUrl",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (baseUrl.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }

                            OutlinedTextField(
                                value = contextLength,
                                onValueChange = { contextLength = it.filter { c -> c.isDigit() } },
                                label = { Text("上下文长度（tokens）") },
                                placeholder = { Text("自动") },
                                supportingText = { Text("留空使用默认；拉取模型后自动填充，或参考服务商文档填写") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            OutlinedTextField(
                                value = outputLength,
                                onValueChange = { outputLength = it.filter { c -> c.isDigit() } },
                                label = { Text("输出长度（tokens）") },
                                placeholder = { Text("自动") },
                                supportingText = { Text("留空使用默认；参考服务商文档填写单次回复上限") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            // 能力开关：纵向两行，标签+说明+开关
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    CapabilitySwitchRow(
                                        title = "支持思考",
                                        description = "模型支持推理链（如 deepseek-reasoner、o 系列）",
                                        checked = supportsThinking,
                                        onCheckedChange = { supportsThinking = it }
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    CapabilitySwitchRow(
                                        title = "支持视觉",
                                        description = "模型可以识别图片内容",
                                        checked = supportsVision,
                                        onCheckedChange = { supportsVision = it }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = customHeaders,
                                onValueChange = { raw ->
                                    customHeaders = raw
                                    headersError = validateHeaders(raw)
                                },
                                label = { Text("自定义请求头（JSON，选填）") },
                                placeholder = { Text("{\"X-Custom\": \"value\"}") },
                                isError = headersError != null,
                                supportingText = {
                                    Text(
                                        headersError
                                            ?: "标准 JSON 对象，键和值都用英文双引号；留空表示不添加"
                                    )
                                },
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
                    Text("仅保存（待验证）", style = MaterialTheme.typography.titleMedium)
                }
            }
            Button(
                onClick = { doTestAndSave() },
                enabled = !testing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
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
private fun CapabilitySwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        CellClawSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun FormatChip(value: String, selected: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected == value,
        onClick = onClick,
        label = { Text(apiFormatLabel(value)) }
    )
}

private fun apiFormatLabel(format: String): String = when (format) {
    "openai" -> "OpenAI Chat"
    "anthropic" -> "Anthropic"
    "gemini" -> "Gemini"
    else -> format
}

private fun keyPlaceholder(providerType: String): String = when (providerType) {
    "deepseek" -> "sk-...（在 platform.deepseek.com 创建）"
    "kimi" -> "sk-...（在 platform.moonshot.cn 创建）"
    "glm" -> "在 open.bigmodel.cn 创建"
    "qwen" -> "sk-...（在 bailian.console.aliyun.com 创建）"
    "doubao" -> "在 console.volcengine.com/ark 创建"
    "minimax" -> "在 platform.minimaxi.com 创建"
    "stepfun" -> "在 platform.stepfun.com 创建"
    "ernie" -> "在 console.bce.baidu.com/qianfan 创建"
    "anthropic" -> "sk-ant-...（在 console.anthropic.com 创建）"
    "openai" -> "sk-...（在 platform.openai.com 创建）"
    "gemini" -> "在 aistudio.google.com 创建"
    "openrouter" -> "sk-or-...（在 openrouter.ai 创建）"
    else -> "粘贴你的 API Key"
}

private fun modelExample(providerType: String): String = when (providerType) {
    "deepseek" -> "如 deepseek-chat、deepseek-reasoner"
    "kimi" -> "如 moonshot-v1-8k"
    "glm" -> "如 glm-4-flash"
    "qwen" -> "如 qwen-plus"
    "doubao" -> "如 doubao-pro-32k"
    "minimax" -> "如 MiniMax-Text-01"
    "stepfun" -> "如 step-2-16k"
    "ernie" -> "如 ernie-4.0-8k"
    "anthropic" -> "如 claude-sonnet-4-6"
    "openai" -> "如 gpt-5.2"
    "gemini" -> "如 gemini-2.5-flash"
    "openrouter" -> "如 google/gemini-2.5-flash"
    else -> "模型 ID（以服务商文档为准）"
}
