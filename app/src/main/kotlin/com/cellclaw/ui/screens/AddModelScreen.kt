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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.model.ModelCompatibility
import com.cellclaw.model.ModelConfig
import com.cellclaw.model.ProviderPreset
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.*
import com.cellclaw.ui.viewmodel.ModelViewModel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * 添加模型 · Bloom 版
 * 服务商预设面板 → API Token → 模型 ID（可拉取列表）→ 备注名 → 折叠的高级配置
 * → 底部「测试并保存」；失败时可「仅保存（待验证）」或修正后重试。逻辑与旧版一致。
 */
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
        com.cellclaw.model.BaseUrlPolicy.validate(preset.type, baseUrl)?.let {
            testError = it
            advancedExpanded = true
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
        // 自定义 / 中转站（含本机 Ollama、LM Studio）允许不填 Key
        if (apiKey.isBlank() && preset.type != "custom") { testError = "请填写 API Key"; return }
        if (modelId.isBlank()) { testError = "请先选择或填写模型 ID"; return }
        if (baseUrl.isBlank()) { testError = "请填写 API 地址"; return }
        com.cellclaw.model.BaseUrlPolicy.validate(preset.type, baseUrl)?.let {
            testError = it
            advancedExpanded = true
            return
        }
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
            ClawTopBar(title = "添加模型", subtitle = "连接 AI 服务商", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── 1. 服务商预设 ────────────────────────────────────────
                ClawSectionHeader(
                    title = "服务商",
                    subtitle = "选好后会按预设自动填好接口格式与 API 地址",
                    modifier = Modifier.padding(top = 2.dp)
                )
                Surface(
                    onClick = { presetExpanded = true },
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelAvatar(
                            providerType = preset.type,
                            fallbackText = preset.displayName,
                            size = 44.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                preset.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${apiFormatLabel(apiFormat)} · ${baseUrl.ifBlank { "未填写 API 地址" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        ClawTag(
                            text = "更换",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            icon = Icons.Rounded.ExpandMore
                        )
                    }
                }

                // ── 2. API Key ───────────────────────────────────────────
                val keyOptional = preset.type == "custom"
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(if (keyOptional) "API Key（选填）" else "API Key *") },
                    placeholder = { Text(keyPlaceholder(preset.type)) },
                    supportingText = {
                        Text(
                            if (keyOptional) "本机模型可不填 · Key 只保存在这台手机上"
                            else "必填 · 只保存在这台手机上，不上传服务器"
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKey) "隐藏 Key" else "显示 Key"
                            )
                        }
                    },
                    visualTransformation = if (showKey) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = addModelFieldColors()
                )

                // ── 3. 模型 ID ───────────────────────────────────────────
                OutlinedTextField(
                    value = modelId,
                    onValueChange = {
                        modelId = it
                        testError = null
                        allowOnlySave = false
                    },
                    label = { Text("模型 ID *") },
                    placeholder = { Text(modelExample(preset.type)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    isError = mismatchReason != null,
                    supportingText = {
                        Text(
                            mismatchReason
                                ?: if (preset.type == "custom") "必填 · 填接口里的模型名，如 deepseek-chat"
                                else "必填 · 不确定时点下方「拉取模型列表」自动获取"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = addModelFieldColors()
                )
                if (mismatchReason != null && suggestedPreset != null) {
                    ClawTonalButton(
                        text = "改用「${suggestedPreset.displayName}」并重新填写 Key",
                        onClick = { switchToSuggestedPreset(suggestedPreset) },
                        icon = Icons.Rounded.SwapHoriz,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ClawTonalButton(
                    text = if (fetching) "拉取中..." else "从服务商拉取模型列表",
                    onClick = {
                        if (baseUrl.isBlank()) { fetchError = "请先填写 API 地址"; return@ClawTonalButton }
                        com.cellclaw.model.BaseUrlPolicy.validate(preset.type, baseUrl)?.let {
                            fetchError = it
                            advancedExpanded = true
                            return@ClawTonalButton
                        }
                        if (apiKey.isBlank() && preset.type != "custom") { fetchError = "请先填写 API Key"; return@ClawTonalButton }
                        fetching = true
                        fetchError = null
                        scope.launch {
                            val result = viewModel.fetchModels(baseUrl, apiKey, apiFormat)
                            fetching = false
                            result.fold(
                                onSuccess = { list ->
                                    if (list.isEmpty()) {
                                        fetchError = "没拉到模型，请检查 API 地址与 Key，或直接手动填写模型 ID"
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
                    icon = if (!fetching) Icons.Rounded.CloudDownload else null,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                fetchError?.let { error ->
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // ── 4. 备注名 ────────────────────────────────────────────
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("备注名（选填）") },
                    placeholder = { Text("如：主力模型、便宜快速") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Label, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    supportingText = { Text("仅用于本机区分模型，不发送给服务商") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = addModelFieldColors()
                )

                // ── 5. 高级配置（默认折叠）───────────────────────────────
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(26.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clawPressable(onClick = { advancedExpanded = !advancedExpanded })
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ClawIconBadge(
                            icon = Icons.Rounded.Tune,
                            tint = MaterialTheme.colorScheme.tertiary,
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "高级配置",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "${apiFormatLabel(apiFormat)} · ${baseUrl.ifBlank { "未填写 API 地址" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (advancedExpanded) "收起" else "展开",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = advancedExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // 接口格式
                                Text(
                                    "接口格式",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (format in listOf("openai", "anthropic", "gemini")) {
                                        ClawPill(
                                            text = apiFormatLabel(format),
                                            selected = apiFormat == format,
                                            onClick = { apiFormat = format },
                                            modifier = Modifier.weight(1f),
                                            fillWidth = true
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = baseUrl,
                                    onValueChange = { baseUrl = it },
                                    label = { Text("API 地址") },
                                    placeholder = { Text("https://api.example.com/v1") },
                                    supportingText = { Text("需包含 /v1 等版本前缀；以服务商文档为准") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(20.dp),
                                    colors = addModelFieldColors()
                                )

                                Text(
                                    "实际请求预览",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                ClawTonalBox(
                                    modifier = Modifier.fillMaxWidth(),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        if (baseUrl.isBlank()) "填写 API 地址后显示完整 URL"
                                        else "POST $requestUrl",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (baseUrl.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                OutlinedTextField(
                                    value = contextLength,
                                    onValueChange = { contextLength = it.filter { c -> c.isDigit() } },
                                    label = { Text("上下文长度（tokens）") },
                                    placeholder = { Text("自动") },
                                    supportingText = { Text("留空使用默认；拉取模型后自动填充，或参考服务商文档填写") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(20.dp),
                                    colors = addModelFieldColors()
                                )

                                OutlinedTextField(
                                    value = outputLength,
                                    onValueChange = { outputLength = it.filter { c -> c.isDigit() } },
                                    label = { Text("输出长度（tokens）") },
                                    placeholder = { Text("自动") },
                                    supportingText = { Text("留空使用默认；参考服务商文档填写单次回复上限") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(20.dp),
                                    colors = addModelFieldColors()
                                )

                                // 能力开关
                                ClawTonalBox(
                                    modifier = Modifier.fillMaxWidth(),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(20.dp),
                                    contentPadding = PaddingValues(12.dp)
                                ) {
                                    CapabilitySwitchRow(
                                        title = "支持思考",
                                        description = "模型支持推理链（如 deepseek-reasoner、o 系列）",
                                        checked = supportsThinking,
                                        onCheckedChange = { supportsThinking = it }
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                    CapabilitySwitchRow(
                                        title = "支持视觉",
                                        description = "模型可以识别图片内容",
                                        checked = supportsVision,
                                        onCheckedChange = { supportsVision = it }
                                    )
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
                                    minLines = 2,
                                    shape = RoundedCornerShape(20.dp),
                                    colors = addModelFieldColors()
                                )
                            }
                        }
                    }
                }

                // ── 错误提示 ─────────────────────────────────────────────
                testError?.let { error ->
                    ClawTonalBox(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // ── 底部主按钮：测试并保存 / 仅保存 ──────────────────────
                if (allowOnlySave) {
                    ClawOutlinedButton(
                        text = "仅保存（待验证）",
                        onClick = { doSave(tested = false) },
                        icon = Icons.Rounded.Save,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ClawPrimaryButton(
                    text = when {
                        testing -> "测试中..."
                        allowOnlySave -> "修正后重试"
                        else -> "测试并保存"
                    },
                    onClick = { doTestAndSave() },
                    enabled = !testing,
                    icon = if (!testing) Icons.Rounded.NetworkCheck else null,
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
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // 服务商选择面板
    if (presetExpanded) {
        ClawSheet(
            onDismissRequest = { presetExpanded = false },
            scrollable = true
        ) {
            ClawSheetTitle(
                title = "选择服务商",
                subtitle = "会按预设自动填好接口格式与 API 地址"
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (p in ProviderPresets.all) {
                    val isSelected = p.type == preset.type
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else Color.Transparent
                            )
                            .clawPressable(onClick = {
                                selectPreset(p)
                                presetExpanded = false
                            })
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelAvatar(
                            providerType = p.type,
                            fallbackText = p.displayName,
                            size = 38.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                p.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${apiFormatLabel(p.apiFormat)} · ${p.baseUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 拉取模型列表的底部弹层
    if (showModelPicker) {
        ClawSheet(onDismissRequest = { showModelPicker = false }) {
            ClawSheetTitle(
                title = "选择模型",
                subtitle = "已从服务商拉取 ${fetchedModels.size} 个模型"
            )
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(fetchedModels) { m ->
                    val selected = m == modelId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                else Color.Transparent
                            )
                            .clawPressable(onClick = {
                                modelId = m
                                showModelPicker = false
                            })
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.SmartToy,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            m,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "已选择",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun addModelFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
    cursorColor = MaterialTheme.colorScheme.primary
)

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
            .clawPressable(onClick = { onCheckedChange(!checked) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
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
    "siliconflow" -> "sk-...（在 cloud.siliconflow.cn 创建）"
    "custom" -> "中转站或服务商给的 Key；本机模型可留空"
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
    "siliconflow" -> "如 deepseek-ai/DeepSeek-V3"
    "custom" -> "如 deepseek-chat、gpt-4o-mini、qwen2.5"
    else -> "模型 ID（以服务商文档为准）"
}
