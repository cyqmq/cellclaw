package com.cellclaw.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/** 助手个性预设：点一下填入，仍可自由修改。 */
private data class PersonalityPreset(val label: String, val prompt: String)

private val personalityPresets = listOf(
    PersonalityPreset("默认助手", ""),
    PersonalityPreset("干练效率", "回答简洁直接，先给结论，少客套话，不绕弯子。"),
    PersonalityPreset("温柔陪伴", "语气温柔耐心，像朋友一样倾听和回应，适当给予鼓励。"),
    PersonalityPreset("毒舌吐槽", "说话幽默犀利，带点吐槽，但保持善意和真正有用。")
)

/**
 * 个人资料 / 助手个性：称呼助手怎么叫你 + 说话风格。
 * 底部固定保存栏，明确「未保存 / 已保存」状态；人设提供预设模板并实时预览。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val userName by viewModel.userName.collectAsState()
    val personality by viewModel.personality.collectAsState()

    var nameInput by remember(userName) { mutableStateOf(userName) }
    var promptInput by remember(personality) { mutableStateOf(personality) }
    var savedNotice by remember { mutableStateOf(false) }

    val dirty = nameInput.trim() != userName || promptInput.trim() != personality

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("个人资料 / 助手个性") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    when {
                        dirty -> Text(
                            "有未保存的修改",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        savedNotice -> Text(
                            "已保存，返回后也会保留",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (dirty || savedNotice) Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            val name = nameInput.trim()
                            val prompt = promptInput.trim()
                            viewModel.setUserName(name)
                            viewModel.setPersonality(prompt)
                            nameInput = name
                            promptInput = prompt
                            savedNotice = true
                        },
                        enabled = dirty,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text(if (savedNotice && !dirty) "已保存" else "保存修改")
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = {
                    nameInput = it
                    savedNotice = false
                },
                label = { Text("你的名字（可选）") },
                placeholder = { Text("如：小林、阿明") },
                supportingText = { Text("让 CellClaw 知道怎么称呼你") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text(
                "说话风格",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                personalityPresets.forEach { preset ->
                    val selected = promptInput.trim() == preset.prompt.trim() &&
                        (preset.prompt.isNotBlank() || promptInput.isBlank())
                    FilterChip(
                        selected = selected,
                        onClick = {
                            promptInput = preset.prompt
                            savedNotice = false
                        },
                        label = { Text(preset.label) }
                    )
                }
            }
            OutlinedTextField(
                value = promptInput,
                onValueChange = {
                    promptInput = it
                    savedNotice = false
                },
                label = { Text("助手个性（可选）") },
                placeholder = { Text("例如：说话简洁直接，不绕弯子") },
                supportingText = { Text("定义助手的说话风格和性格") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4
            )

            // 效果预览：填完不用想象它长什么样
            val styleLabel = personalityPresets
                .firstOrNull { it.prompt.trim() == promptInput.trim() }
                ?.label ?: "自定义"
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "效果预览",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            styleLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "称呼：${nameInput.trim().ifBlank { "未设置" }}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (promptInput.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            promptInput.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "未填写个性时，CellClaw 使用默认风格。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
