package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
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
 * 个人资料 / 助手个性 · Bloom 版
 * 顶部渐变 Hero → 称呼输入 → 风格预设胶囊 → 个性文本域 → 实时效果预览 → 底部保存坞。
 */
@OptIn(ExperimentalLayoutApi::class)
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
                title = "个人资料",
                subtitle = "称呼与助手个性",
                onBack = onBack
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ── Hero 概览 ────────────────────────────────────────────
                ClawHeroCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    gradient = ClawAccents.gradientHero,
                    shape = RoundedCornerShape(32.dp),
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.24f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = nameInput.trim().ifBlank { "C" }.take(1).uppercase(),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = nameInput.trim().ifBlank { "未设置称呼" },
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(2.dp))
                            val styleLabel = personalityPresets
                                .firstOrNull { it.prompt.trim() == promptInput.trim() }
                                ?.label ?: "自定义"
                            Text(
                                text = "说话风格 · $styleLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.22f),
                            contentColor = Color.White
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(20.dp)
                            )
                        }
                    }
                }

                // ── 称呼 ────────────────────────────────────────────────
                ClawSectionHeader(title = "称呼", subtitle = "让 CellClaw 知道怎么叫你")
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        savedNotice = false
                    },
                    label = { Text("你的名字（可选）") },
                    placeholder = { Text("如：小林、阿明") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    supportingText = { Text("留空也可以，助手会用默认称呼") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = roundedFieldColors()
                )

                // ── 说话风格 ────────────────────────────────────────────
                ClawSectionHeader(title = "说话风格", subtitle = "选一个预设，或自己写")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    personalityPresets.forEach { preset ->
                        val selected = promptInput.trim() == preset.prompt.trim() &&
                            (preset.prompt.isNotBlank() || promptInput.isBlank())
                        ClawPill(
                            text = preset.label,
                            selected = selected,
                            onClick = {
                                promptInput = preset.prompt
                                savedNotice = false
                            }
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
                    minLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = roundedFieldColors()
                )

                // ── 效果预览 ────────────────────────────────────────────
                val styleLabel = personalityPresets
                    .firstOrNull { it.prompt.trim() == promptInput.trim() }
                    ?.label ?: "自定义"
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(26.dp),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ClawIconBadge(
                            icon = Icons.Rounded.Visibility,
                            tint = MaterialTheme.colorScheme.primary,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            size = 34.dp,
                            iconSize = 17.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "效果预览",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        ClawTag(
                            text = styleLabel,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "称呼：${nameInput.trim().ifBlank { "未设置" }}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    // 模拟一条助手回复气泡
                    Surface(
                        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (promptInput.isNotBlank()) {
                                promptInput.trim()
                            } else {
                                "未填写个性时，CellClaw 使用默认风格。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (promptInput.isNotBlank()) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // ── 底部保存坞 ──────────────────────────────────────────────
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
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
                    ClawPrimaryButton(
                        text = if (savedNotice && !dirty) "已保存" else "保存修改",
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
                        icon = if (savedNotice && !dirty) Icons.Rounded.CheckCircle else Icons.Rounded.Save,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun roundedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
    cursorColor = MaterialTheme.colorScheme.primary
)
