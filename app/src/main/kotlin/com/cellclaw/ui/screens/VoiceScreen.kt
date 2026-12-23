package com.cellclaw.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.SettingsViewModel
import com.cellclaw.wakeword.WakeWordService
import java.util.Locale

/**
 * 唤醒词与语音：
 * - 语音输入（含麦克风权限状态与授权引导）
 * - 自动朗读（TTS 语速、音调、试听）
 * - 唤醒词（固定为 CellClaw，诚实说明依赖与耗电）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val voiceEnabled by viewModel.voiceEnabled.collectAsState()
    val autoSpeakResponses by viewModel.autoSpeakResponses.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val ttsSpeechRate by viewModel.ttsSpeechRate.collectAsState()
    val ttsPitch by viewModel.ttsPitch.collectAsState()
    val ttsReady by viewModel.ttsReady.collectAsState()
    val isSpeaking by viewModel.isSpeaking.collectAsState()

    var micGranted by remember { mutableStateOf(voiceHasMicPermission(context)) }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        if (!granted) permissionDeniedOnce = true
    }

    LaunchedEffect(Unit) { viewModel.prepareTts() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                micGranted = voiceHasMicPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestMic: () -> Unit = {
        val activity = context.voiceFindActivity()
        val canAsk = activity == null ||
            activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) ||
            !permissionDeniedOnce
        if (canAsk) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            openMicSettings(context)
        }
    }

    // 麦克风已授权且唤醒词开启时，确保监听服务在运行
    LaunchedEffect(micGranted, wakeWordEnabled) {
        if (wakeWordEnabled && micGranted) {
            runCatching {
                context.startForegroundService(
                    Intent(context, WakeWordService::class.java).apply {
                        action = WakeWordService.ACTION_START
                    }
                )
            }
        }
    }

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ── 语音输入 ────────────────────────────────────────────
            VoiceCard {
                VoiceSwitchRow(
                    label = "语音输入",
                    subtitle = "在聊天输入栏用语音提问",
                    checked = voiceEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setVoiceEnabled(enabled)
                        if (enabled && !micGranted) requestMic()
                    }
                )
                MicPermissionNotice(
                    granted = micGranted,
                    deniedOnce = permissionDeniedOnce,
                    onRequest = requestMic
                )
            }

            // ── 自动朗读（TTS）──────────────────────────────────────
            VoiceCard {
                VoiceSwitchRow(
                    label = "自动朗读回复",
                    subtitle = "收到回复后用系统朗读引擎读出来",
                    checked = autoSpeakResponses,
                    onCheckedChange = { viewModel.setAutoSpeakResponses(it) }
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!ttsReady) {
                        Text(
                            "正在准备系统朗读引擎；若一直不可用，请检查系统是否安装了文字转语音引擎。",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusPending
                        )
                    }
                    Text(
                        "语速  ${formatTtsValue(ttsSpeechRate)}x",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = ttsSpeechRate,
                        onValueChange = { viewModel.setTtsSpeechRate(it) },
                        valueRange = 0.5f..2.0f
                    )
                    Text(
                        "音调  ${formatTtsValue(ttsPitch)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = ttsPitch,
                        onValueChange = { viewModel.setTtsPitch(it) },
                        valueRange = 0.5f..2.0f
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.previewSpeech() },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(36.dp)
                        ) { Text("试听当前音色") }
                        if (isSpeaking) {
                            TextButton(
                                onClick = { viewModel.stopSpeech() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(36.dp)
                            ) { Text("停止") }
                        }
                    }
                }
            }

            // ── 唤醒词 ──────────────────────────────────────────────
            VoiceCard {
                VoiceSwitchRow(
                    label = "唤醒词",
                    subtitle = "固定唤醒词：CellClaw（英文，暂不支持自定义）",
                    checked = wakeWordEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setWakeWordEnabled(enabled)
                        if (!enabled) {
                            runCatching {
                                context.startService(
                                    Intent(context, WakeWordService::class.java).apply {
                                        action = WakeWordService.ACTION_STOP
                                    }
                                )
                            }
                        } else if (!micGranted) {
                            requestMic()
                        }
                    }
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        "需要麦克风权限；开启后会持续监听，可能增加耗电。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "唤醒词检测独立于「语音输入」开关，关闭语音输入也能使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "测试方法：对着手机说「CellClaw」，识别成功会震动并点亮屏幕。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (wakeWordEnabled && !micGranted) {
                        Text(
                            "麦克风未授权，唤醒词不会生效。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceCard(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

@Composable
private fun VoiceSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        CellClawSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MicPermissionNotice(
    granted: Boolean,
    deniedOnce: Boolean,
    onRequest: () -> Unit
) {
    if (granted) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(StatusConnected)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "麦克风已授权",
                style = MaterialTheme.typography.labelSmall,
                color = StatusConnected
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp)
        ) {
            Text(
                if (deniedOnce) "麦克风未授权，语音功能无法使用。请到系统设置允许麦克风权限。"
                else "麦克风未授权，语音功能无法使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onRequest,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(if (deniedOnce) "去系统设置授权" else "授权麦克风")
            }
        }
    }
}

private fun formatTtsValue(value: Float): String = String.format(Locale.US, "%.1f", value)

private fun voiceHasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private tailrec fun Context.voiceFindActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.voiceFindActivity()
    else -> null
}

private fun openMicSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
