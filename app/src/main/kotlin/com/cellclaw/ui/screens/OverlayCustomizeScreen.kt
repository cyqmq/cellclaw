package com.cellclaw.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cellclaw.R
import com.cellclaw.service.overlay.OverlayService
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 悬浮窗 · Shade 版
 *
 * 附带能力页面：实时预览（模拟其他应用 + 迷你工作台 + 收起态悬浮球）→ 启用开关与授权
 * → 胶囊滑块调透明度 / 小窗宽度 → 默认展开 / 拖动贴边开关 → 重置位置。
 * 调整即时刷新运行中的 OverlayService，行为与旧版一致。
 */
@Composable
fun OverlayCustomizeScreen(
    onBack: (() -> Unit)? = null,
    bottomInset: Dp = 0.dp,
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
    val overlayOn = overlayEnabled && overlayGranted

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

    fun requestOverlayPermission() {
        awaitingGrant = true
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(340.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            ClawTopBar(
                title = "悬浮窗",
                subtitle = "悬浮球 · 小窗",
                onBack = onBack,
                actions = {
                    ClawIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "刷新悬浮球状态",
                        onClick = {
                            overlayGranted = Settings.canDrawOverlays(context)
                            viewModel.refreshOverlayConfig()
                        }
                    )
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── 效果示意 ─────────────────────────────────────────────
                OverlayPreview(
                    opacity = opacity,
                    panelWidthDp = panelWidthDp,
                    startExpanded = startExpanded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
                Text(
                    "示意图：收起是贴边悬浮球，点开是小窗。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                // ── 启用开关（唯一主动作：点开关 → 按需触发系统授权）──────
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    ClawToggleRow(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        title = "启用悬浮球",
                        subtitle = when {
                            overlayOn -> "已开启：在其他应用上层显示悬浮球与小窗"
                            overlayEnabled && !overlayGranted -> "还需要系统授权「显示在其他应用的上层」，点开关去授权"
                            overlayGranted -> "点开关启用；在其他应用里也能随时提问"
                            else -> "点开关会先跳转系统授权，允许「显示在其他应用的上层」即可"
                        },
                        checked = overlayOn,
                        onCheckedChange = { checked ->
                            if (checked) {
                                if (Settings.canDrawOverlays(context)) {
                                    enableOverlay()
                                } else {
                                    requestOverlayPermission()
                                }
                            } else {
                                viewModel.setOverlayEnabled(false)
                                context.stopService(Intent(context, OverlayService::class.java))
                            }
                        },
                        tint = if (overlayEnabled && !overlayGranted) StatusPending
                        else MaterialTheme.colorScheme.primary,
                        showDivider = false
                    )
                }

                // ── 不透明度 & 小窗大小（启用后可调）──────────────────────
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    if (!overlayOn) {
                        Text(
                            "先打开上方「启用悬浮球」，再调大小和不透明度。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    SliderHeader(
                        icon = Icons.Rounded.Opacity,
                        title = "不透明度",
                        valueLabel = "${(opacity * 100).toInt()}%"
                    )
                    ClawSlider(
                        value = opacity,
                        onValueChange = { viewModel.setOverlayOpacity(it) },
                        valueRange = 0.55f..1f,
                        onValueChangeFinished = { applyToRunningOverlay() },
                        enabled = overlayOn,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        "数值越低越透明、越不挡屏幕；越高越清晰。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )

                    val widthLabel = when {
                        panelWidthDp < 290 -> "小"
                        panelWidthDp < 340 -> "中"
                        else -> "大"
                    }
                    SliderHeader(
                        icon = Icons.Rounded.AspectRatio,
                        title = "小窗大小",
                        valueLabel = widthLabel
                    )
                    ClawSlider(
                        value = panelWidthDp.toFloat(),
                        onValueChange = { viewModel.setOverlayPanelWidthDp(it.toInt()) },
                        valueRange = 248f..380f,
                        onValueChangeFinished = { applyToRunningOverlay() },
                        enabled = overlayOn,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        "小窗展开后的宽度；也可以在小窗右下角拖拽调整。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // ── 行为开关 ────────────────────────────────────────────
                ClawGroupCard {
                    ClawToggleRow(
                        icon = Icons.Rounded.Fullscreen,
                        title = "启动时直接展开小窗",
                        subtitle = "开启后一启动就显示小窗；关闭则先显示悬浮球，点一下再展开",
                        checked = startExpanded,
                        onCheckedChange = {
                            viewModel.setOverlayStartExpanded(it)
                            applyToRunningOverlay()
                        },
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    ClawToggleRow(
                        icon = Icons.Rounded.SwapHoriz,
                        title = "松手自动贴边",
                        subtitle = "拖到松手时吸附到屏幕左右边缘；关闭则停在松手位置",
                        checked = edgeSnap,
                        onCheckedChange = {
                            viewModel.setOverlayEdgeSnap(it)
                            applyToRunningOverlay()
                        },
                        tint = MaterialTheme.colorScheme.tertiary,
                        showDivider = false
                    )
                }

                ClawTonalButton(
                    text = "重置悬浮球与小窗位置",
                    onClick = {
                        viewModel.resetOverlayPositions()
                        applyToRunningOverlay()
                    },
                    icon = Icons.Rounded.RestartAlt,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(bottomInset + 16.dp))
            }
        }
    }
}

@Composable
private fun SliderHeader(icon: ImageVector, title: String, valueLabel: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        ClawTag(
            text = valueLabel,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/**
 * 悬浮窗实时预览：模拟另一款应用作为背景，上面叠加迷你工作台与收起态悬浮球。
 * 配色与 OverlayService 的深墨 + 主题色保持一致。
 */
@Composable
private fun OverlayPreview(
    opacity: Float,
    panelWidthDp: Int,
    startExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = Color(0xFF0D1217),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(286.dp)
                .padding(12.dp)
        ) {
            // 模拟「其他应用」的底层界面
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF141E25), Color(0xFF0F161C))))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x33FFFFFF))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "其他应用",
                        color = Color(0xFF8FA0AB),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "12:30",
                        color = Color(0xFF6F808B),
                        fontSize = 9.sp
                    )
                }
                Spacer(Modifier.height(14.dp))
                repeat(4) { index ->
                    Row(
                        modifier = Modifier.padding(bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (index == 0) primary.copy(alpha = 0.35f) else Color(0x1FFFFFFF))
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (index % 2 == 0) 0.72f else 0.5f)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x2BFFFFFF))
                            )
                            Spacer(Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (index % 2 == 0) 0.46f else 0.62f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x16FFFFFF))
                            )
                        }
                    }
                }
            }

            // 迷你工作台预览
            val panelFraction = (panelWidthDp / 380f).coerceIn(0.6f, 0.94f)
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(panelFraction)
                    .alpha(opacity.coerceIn(0.55f, 1f))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF151D25).copy(alpha = 0.97f))
                    .padding(11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = onPrimary,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "CellClaw",
                        color = Color(0xFFF0F4F6),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Text("—", color = primary, fontSize = 12.sp)
                    Spacer(Modifier.width(9.dp))
                    Text("×", color = primary, fontSize = 12.sp)
                }
                Text(
                    when {
                        startExpanded -> "启动时直接展开 · 待命"
                        else -> "待命 · 随时可问"
                    },
                    color = Color(0xFF8395A1),
                    fontSize = 8.sp,
                    modifier = Modifier.padding(top = 1.dp, bottom = 7.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        "帮我总结这一页",
                        color = onPrimary,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(primary)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, end = 4.dp)
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = onPrimary,
                            modifier = Modifier.size(6.dp)
                        )
                    }
                    Text(
                        "好的，我先看当前屏幕…",
                        color = Color(0xFFD9E4EA),
                        fontSize = 8.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF202B35))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("输入消息…", color = Color(0xFF7E8E99), fontSize = 8.sp)
                    Spacer(Modifier.weight(1f))
                    Text("✦ 技能", color = primary, fontSize = 8.sp)
                    Spacer(Modifier.width(5.dp))
                    Text("识屏", color = primary, fontSize = 8.sp)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "发送",
                        color = onPrimary,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(primary)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // 收起态悬浮球预览
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 6.dp)
                    .size(46.dp)
                    .alpha(opacity.coerceIn(0.55f, 1f))
                    .clip(CircleShape)
                    .background(primary),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_notification),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(onPrimary),
                    modifier = Modifier.size(22.dp)
                )
            }

            // 示意预览角标
            Surface(
                shape = CircleShape,
                color = Color(0xCC0B1015),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(primary)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "示意预览",
                        color = Color(0xFFDCE6EC),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
