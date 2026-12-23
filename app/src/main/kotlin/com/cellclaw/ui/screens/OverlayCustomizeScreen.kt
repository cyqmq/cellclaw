package com.cellclaw.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.R
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.CellClawSwitch
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 悬浮球外观与自定义：可视化预览 + 开关 / 透明度 / 小窗宽度 / 默认形态 / 贴边隐藏 / 重置位置。
 * 调整后即时刷新正在运行的 OverlayService（无需重启应用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlayCustomizeScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val opacity by viewModel.overlayOpacity.collectAsState()
    val panelWidthDp by viewModel.overlayPanelWidthDp.collectAsState()
    val startExpanded by viewModel.overlayStartExpanded.collectAsState()
    val edgeSnap by viewModel.overlayEdgeSnap.collectAsState()

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var awaitingGrant by rememberSaveable { mutableStateOf(false) }

    fun applyToRunningOverlay() {
        if (viewModel.overlayEnabled.value && Settings.canDrawOverlays(context)) {
            OverlayService.refreshAppearance(context)
        }
    }

    fun enableOverlay() {
        viewModel.setOverlayEnabled(true)
        val intent = Intent(context, OverlayService::class.java)
        if (viewModel.overlayStartExpanded.value && Settings.canDrawOverlays(context)) {
            OverlayService.showPanel(context)
        } else {
            ContextCompat.startForegroundService(context, intent)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                viewModel.refreshOverlayConfig()
                if (awaitingGrant && overlayGranted) {
                    awaitingGrant = false
                    enableOverlay()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("悬浮球外观") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ── 可视化预览 ────────────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0B1020),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .padding(12.dp)
                ) {
                    // 模拟“其他应用”的底层界面
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF10162B), Color(0xFF1A2035))
                                )
                            )
                            .padding(14.dp)
                    ) {
                        Text(
                            "其他应用",
                            color = Color(0xFF8B93A7),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        repeat(4) { index ->
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 8.dp)
                                    .fillMaxWidth(if (index % 2 == 0) 0.72f else 0.52f)
                                    .height(9.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0x22FFFFFF))
                            )
                        }
                    }

                    // 迷你工作台预览：与 OverlayService 的头部 / 气泡 / 输入栏保持一致
                    val panelFraction = (panelWidthDp / 380f).coerceIn(0.58f, 0.92f)
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(panelFraction)
                            .alpha(opacity)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF151827).copy(alpha = 0.96f))
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_notification),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(Color(0xFFC7D2FE)),
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "CellClaw",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text("—", color = Color(0xFFC7D2FE), fontSize = 11.sp)
                            Spacer(Modifier.width(8.dp))
                            Text("×", color = Color(0xFFC7D2FE), fontSize = 11.sp)
                        }
                        Text(
                            if (startExpanded) "启动时直接展开 · 空闲 · 随时可问" else "空闲 · 随时可问",
                            color = Color(0xFFA5B4FC),
                            fontSize = 8.sp,
                            modifier = Modifier.padding(top = 1.dp, bottom = 6.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                "帮我总结这一页",
                                color = Color.White,
                                fontSize = 8.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFF4E57B0))
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Image(
                                painter = painterResource(R.drawable.ic_notification),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(Color(0xFFA5B4FC)),
                                modifier = Modifier
                                    .padding(top = 2.dp, end = 3.dp)
                                    .size(9.dp)
                            )
                            Text(
                                "好的，我先看当前屏幕…",
                                color = Color(0xFFE5E7EB),
                                fontSize = 8.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFF23283A))
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("输入消息…", color = Color(0xFF8B93A7), fontSize = 8.sp)
                            Spacer(Modifier.weight(1f))
                            Text("✦ 技能", color = Color(0xFFC7D2FE), fontSize = 8.sp)
                            Spacer(Modifier.width(4.dp))
                            Text("识屏", color = Color(0xFFC7D2FE), fontSize = 8.sp)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "发送",
                                color = Color(0xFF6B7280),
                                fontSize = 8.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF242838))
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // 收起态悬浮球预览：与启动图标 / 小窗头部同一品牌标识
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .offset(x = 10.dp)
                            .size(40.dp)
                            .alpha(opacity)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF5A63C0), Color(0xFF4E57B0))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_notification),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            Text(
                "预览：收起时是屏幕边缘的半透明悬浮球，点开是迷你工作台；展开后悬浮球自动隐藏，避免和窗口抢位置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ── 启用开关 ──────────────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (overlayEnabled && !overlayGranted) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "启用悬浮球",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                when {
                                    overlayEnabled && overlayGranted -> "已开启：在其他应用上层显示悬浮球与迷你工作台"
                                    overlayEnabled && !overlayGranted -> "缺少悬浮球所需权限，点击下方去授权"
                                    else -> "不离开当前应用，点悬浮球直接问；可拖动、贴边隐藏。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (overlayEnabled && !overlayGranted)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        CellClawSwitch(
                            checked = overlayEnabled && overlayGranted,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (Settings.canDrawOverlays(context)) {
                                        enableOverlay()
                                    } else {
                                        awaitingGrant = true
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }
                                } else {
                                    viewModel.setOverlayEnabled(false)
                                    context.stopService(Intent(context, OverlayService::class.java))
                                }
                            }
                        )
                    }
                    if (!overlayGranted) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = {
                                awaitingGrant = true
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                Icons.Default.PictureInPictureAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("去系统设置为 CellClaw 开启「显示在其他应用的上层」")
                        }
                    }
                }
            }

            // ── 透明度 ────────────────────────────────────────────────────
            SettingSliderCard(
                title = "透明度",
                valueLabel = "${(opacity * 100).toInt()}%",
                description = "越低越不挡屏幕内容；悬浮球与工作台同时生效。"
            ) {
                Slider(
                    value = opacity,
                    onValueChange = { viewModel.setOverlayOpacity(it) },
                    onValueChangeFinished = { applyToRunningOverlay() },
                    valueRange = 0.55f..1f
                )
            }

            // ── 小窗宽度 ──────────────────────────────────────────────────
            SettingSliderCard(
                title = "小窗宽度",
                valueLabel = "$panelWidthDp dp",
                description = "展开后的迷你工作台宽度；也可以直接在小窗右下角拖拽调整。"
            ) {
                Slider(
                    value = panelWidthDp.toFloat(),
                    onValueChange = { viewModel.setOverlayPanelWidthDp(it.toInt()) },
                    onValueChangeFinished = { applyToRunningOverlay() },
                    valueRange = 248f..380f
                )
            }

            // ── 行为开关 ──────────────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    OverlaySwitchRow(
                        title = "默认展开迷你工作台",
                        subtitle = "开启后启动即展开小窗；关闭则先显示悬浮球，点一下再展开",
                        checked = startExpanded,
                        onCheckedChange = {
                            viewModel.setOverlayStartExpanded(it)
                            applyToRunningOverlay()
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    OverlaySwitchRow(
                        title = "拖动后自动贴边",
                        subtitle = "松手时吸附到左右屏幕边缘，不挡内容；关闭则记住任意拖动位置",
                        checked = edgeSnap,
                        onCheckedChange = {
                            viewModel.setOverlayEdgeSnap(it)
                            applyToRunningOverlay()
                        }
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    viewModel.resetOverlayPositions()
                    applyToRunningOverlay()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("重置悬浮球与小窗位置")
            }
            Text(
                "直接拖悬浮球可移动；展开小窗后可拖顶栏移动、拖右下角隐形势能调整宽度，位置与大小都会记住。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingSliderCard(
    title: String,
    valueLabel: String,
    description: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    valueLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            content()
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OverlaySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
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
