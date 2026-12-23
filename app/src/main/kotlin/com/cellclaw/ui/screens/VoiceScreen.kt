package com.cellclaw.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.viewmodel.SettingsViewModel
import com.cellclaw.wakeword.WakeWordService

/**
 * 唤醒词与语音：语音输入、自动朗读、唤醒词。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val autoSpeakResponses by viewModel.autoSpeakResponses.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("唤醒词与语音") },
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
            VoiceSwitchRow(
                label = "语音输入",
                subtitle = "在聊天输入栏直接用语音提问",
                checked = voiceEnabled,
                onCheckedChange = { viewModel.setVoiceEnabled(it) }
            )
            VoiceSwitchRow(
                label = "自动朗读回复",
                subtitle = "收到回复后自动用语音读出来",
                checked = autoSpeakResponses,
                onCheckedChange = { viewModel.setAutoSpeakResponses(it) }
            )
            VoiceSwitchRow(
                label = "唤醒词",
                subtitle = "说出唤醒词来激活语音指令（默认 CellClaw）",
                checked = wakeWordEnabled,
                onCheckedChange = { enabled ->
                    viewModel.setWakeWordEnabled(enabled)
                    if (enabled) {
                        context.startForegroundService(
                            Intent(context, WakeWordService::class.java).apply {
                                action = WakeWordService.ACTION_START
                            }
                        )
                    } else {
                        context.startService(
                            Intent(context, WakeWordService::class.java).apply {
                                action = WakeWordService.ACTION_STOP
                            }
                        )
                    }
                },
                warning = "唤醒词检测会持续使用麦克风，可能增加耗电。"
            )
        }
    }
}

@Composable
private fun VoiceSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    warning: String? = null
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.padding(start = 8.dp))
                CellClawSwitch(checked = checked, onCheckedChange = onCheckedChange)
            }
            if (checked && warning != null) {
                Text(
                    warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
        }
    }
}
