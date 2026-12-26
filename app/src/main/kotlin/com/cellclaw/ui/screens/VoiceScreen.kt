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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.SettingsViewModel
import com.cellclaw.wakeword.WakeWordService
import java.util.Locale

/**
 * 唤醒词与语音 · Bloom 版
 * 三段大圆角卡片：语音输入（含麦克风权限状态）/ 自动朗读（TTS 语速、音调、试听）/ 唤醒词。
 * 行为与旧版一致：权限请求、WakeWordService 启停、TTS 准备与试听。
 */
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
            ClawTopBar(title = "唤醒词与语音", subtitle = "语音输入 · 朗读 · 唤醒", onBack = onBack)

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
                    gradient = ClawAccents.gradientDawn,
                    shape = RoundedCornerShape(32.dp),
                    contentPadding = PaddingValues(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "动口不动手",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "语音提问、自动朗读回复，说一声「CellClaw」即可唤醒。",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                    }
                }

                // ── 语音输入 ────────────────────────────────────────────
                ClawSectionHeader(title = "语音输入", subtitle = "在聊天输入栏用语音提问")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    ClawToggleRow(
                        icon = Icons.Rounded.Mic,
                        title = "语音输入",
                        subtitle = "在聊天输入栏用语音提问",
                        checked = voiceEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.setVoiceEnabled(enabled)
                            if (enabled && !micGranted) requestMic()
                        },
                        showDivider = false
                    )
                    MicPermissionNotice(
                        granted = micGranted,
                        deniedOnce = permissionDeniedOnce,
                        onRequest = requestMic
                    )
                }

                // ── 自动朗读（TTS）──────────────────────────────────────
                ClawSectionHeader(title = "自动朗读", subtitle = "收到回复后用系统朗读引擎读出来")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    ClawToggleRow(
                        icon = Icons.Rounded.VolumeUp,
                        title = "自动朗读回复",
                        subtitle = "收到回复后用系统朗读引擎读出来",
                        checked = autoSpeakResponses,
                        onCheckedChange = { viewModel.setAutoSpeakResponses(it) },
                        showDivider = false
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(top = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!ttsReady) {
                            ClawTonalBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                                containerColor = StatusPending.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    "正在准备系统朗读引擎；若一直不可用，请检查系统是否安装了文字转语音引擎。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusPending
                                )
                            }
                        }

                        SliderLabel(
                            icon = Icons.Rounded.Speed,
                            label = "语速",
                            value = "${formatTtsValue(ttsSpeechRate)}x"
                        )
                        Slider(
                            value = ttsSpeechRate,
                            onValueChange = { viewModel.setTtsSpeechRate(it) },
                            valueRange = 0.5f..2.0f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SliderLabel(
                            icon = Icons.Rounded.MusicNote,
                            label = "音调",
                            value = formatTtsValue(ttsPitch)
                        )
                        Slider(
                            value = ttsPitch,
                            onValueChange = { viewModel.setTtsPitch(it) },
                            valueRange = 0.5f..2.0f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ClawTonalButton(
                                text = "试听当前音色",
                                onClick = { viewModel.previewSpeech() },
                                icon = Icons.Rounded.PlayArrow,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSpeaking) {
                                ClawTonalButton(
                                    text = "停止",
                                    onClick = { viewModel.stopSpeech() },
                                    icon = Icons.Rounded.Stop,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                // ── 唤醒词 ──────────────────────────────────────────────
                ClawSectionHeader(title = "唤醒词", subtitle = "固定唤醒词：CellClaw")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    ClawToggleRow(
                        icon = Icons.Rounded.RecordVoiceOver,
                        title = "唤醒词",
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
                        },
                        showDivider = false
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(top = 4.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WakeInfoLine(
                            icon = Icons.Rounded.MicNone,
                            text = "需要麦克风权限；开启后会持续监听，可能增加耗电。"
                        )
                        WakeInfoLine(
                            icon = Icons.Rounded.Tune,
                            text = "唤醒词检测独立于「语音输入」开关，关闭语音输入也能使用。"
                        )
                        WakeInfoLine(
                            icon = Icons.Rounded.Vibration,
                            text = "测试方法：对着手机说「CellClaw」，识别成功会震动并点亮屏幕。"
                        )
                        if (wakeWordEnabled && !micGranted) {
                            ClawTonalBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "麦克风未授权，唤醒词不会生效。",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun SliderLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        ClawTag(
            text = value,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun WakeInfoLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(15.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
                .padding(start = 18.dp, end = 18.dp, bottom = 10.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(StatusConnected)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "麦克风已授权",
                style = MaterialTheme.typography.labelMedium,
                color = StatusConnected
            )
        }
    } else {
        ClawTonalBox(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 12.dp, top = 2.dp),
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(18.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                if (deniedOnce) "麦克风未授权，语音功能无法使用。请到系统设置允许麦克风权限。"
                else "麦克风未授权，语音功能无法使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(8.dp))
            ClawTonalButton(
                text = if (deniedOnce) "去系统设置授权" else "授权麦克风",
                onClick = onRequest,
                icon = Icons.Rounded.Mic,
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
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
