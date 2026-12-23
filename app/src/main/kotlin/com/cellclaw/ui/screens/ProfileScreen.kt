package com.cellclaw.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 个人资料 / 助手个性：用户名、人设（personalityPrompt）。
 * 用户名人设注入系统提示，见 Identity.buildSystemPrompt。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val userName by viewModel.userName.collectAsState()
    val personality by viewModel.personality.collectAsState()

    var nameInput by remember { mutableStateOf(userName) }
    var promptInput by remember { mutableStateOf(personality) }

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
            Text("你的名字", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("怎么称呼你（可选）") },
                placeholder = { Text("如：小林、阿明") },
                supportingText = { Text("用于系统提示，让 CellClaw 知道怎么称呼你") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (nameInput != userName) {
                TextButton(onClick = { viewModel.setUserName(nameInput.trim()) }) {
                    Text("保存名字")
                }
            }

            Spacer(Modifier.height(4.dp))
            Text("人设 / 助手个性", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = promptInput,
                onValueChange = { promptInput = it },
                label = { Text("人设提示词（可选）") },
                placeholder = { Text("如：你是一位严谨的中文技术助手，回答尽量简洁") },
                supportingText = { Text("作为系统提示的一部分，定义 CellClaw 的语气与风格") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4
            )
            if (promptInput != personality) {
                TextButton(onClick = { viewModel.setPersonality(promptInput.trim()) }) {
                    Text("保存人设")
                }
            }
        }
    }
}
