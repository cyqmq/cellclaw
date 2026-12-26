package com.cellclaw.ui.screens

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.BuildConfig
import com.cellclaw.model.ProviderPresets
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccent
import com.cellclaw.ui.theme.ThemeModeHolder
import com.cellclaw.ui.viewmodel.ModelViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/**
 * 设置 · Shade 版（底部导航「设置」标签页）
 *
 * 大标题「设置」→ 粉色分组标签 → 墨灰卡片：外观与主题（颜色模式三选一 + 4 枚内置主题色圆形色板）
 * → 助手与通知 → 数据与关于。所有条目跳转到已有完整页面。
 */
@Composable
fun HubSettingsScreen(
    bottomInset: Dp = 0.dp,
    onOpenFullSettings: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onOpenApprovals: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenDataSettings: () -> Unit = {},
    onOpenQuickStart: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenOverlay: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    modelViewModel: ModelViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val themeMode by viewModel.themeMode.collectAsState()
    val accentId by ThemeModeHolder.accent.collectAsState()
    val notificationReplyEnabled by viewModel.notificationReplyEnabled.collectAsState()
    val overlayEnabled by viewModel.overlayEnabled.collectAsState()
    val permissionProfile by viewModel.permissionProfile.collectAsState()
    val modelList by modelViewModel.models.collectAsState()
    val activeModelId by modelViewModel.activeId.collectAsState()
    val activeModel = modelList.find { it.id == activeModelId }
    val overlayGranted = remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    LaunchedEffect(Unit) {
        modelViewModel.refresh()
        overlayGranted.value = Settings.canDrawOverlays(context)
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
            // 大标题
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "设置",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                ClawIconButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "完整设置",
                    onClick = onOpenFullSettings
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                // ── 外观与主题 ──────────────────────────────────────────
                ShadeSectionLabel("外观与主题")
                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    // 颜色模式
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "颜色模式",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "跟随系统 / 浅色 / 深色",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("system", "跟随系统", Icons.Rounded.BrightnessAuto),
                                Triple("light", "浅色", Icons.Rounded.LightMode),
                                Triple("dark", "深色", Icons.Rounded.DarkMode)
                            ).forEach { (value, label, icon) ->
                                ClawPill(
                                    text = label,
                                    selected = themeMode == value,
                                    onClick = { viewModel.setThemeMode(value) },
                                    leadingIcon = icon,
                                    modifier = Modifier.weight(1f),
                                    fillWidth = true
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )

                    // 内置主题色
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.ColorLens,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "内置主题色",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "点按色板立即切换整套配色",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            for (accent in ClawAccent.entries) {
                                AccentSwatch(
                                    accent = accent,
                                    selected = accent.id == accentId,
                                    onClick = { ThemeModeHolder.setAccent(accent.id) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // ── 助手与通知 ──────────────────────────────────────────
                ShadeSectionLabel("助手与通知")
                ClawGroupCard {
                    ClawToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "通知栏提问",
                        subtitle = "通知栏常驻，直接输入问题与看回复",
                        checked = notificationReplyEnabled,
                        onCheckedChange = { viewModel.setNotificationReplyEnabled(it) },
                        tint = MaterialTheme.colorScheme.primary
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        title = "悬浮窗",
                        subtitle = if (overlayEnabled && overlayGranted.value) "已开启 · 悬浮球与迷你工作台"
                        else "悬浮球、迷你工作台与实时预览",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenOverlay,
                        trailing = {
                            ClawTag(
                                text = if (overlayEnabled && overlayGranted.value) "已开启" else "未开启",
                                containerColor = if (overlayEnabled && overlayGranted.value)
                                    MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (overlayEnabled && overlayGranted.value)
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Notifications,
                        title = "通知使用权",
                        subtitle = "允许 CellClaw 读取通知并整理成待办、摘要",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = { openShadeSystemPage(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Mic,
                        title = "唤醒词与语音",
                        subtitle = "语音输入、自动朗读与唤醒词「CellClaw」",
                        onClick = onOpenVoice
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Shield,
                        title = "权限模式与工具审批",
                        subtitle = "当前模式：${permissionProfile.displayName} · ${permissionProfile.description}",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenApprovals
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "技能",
                        subtitle = "用日常中文描述想让助手替你完成的事",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenSkills
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Memory,
                        title = "我的模型",
                        subtitle = activeModel?.let {
                            val provider = ProviderPresets.byType(it.providerType)?.displayName ?: it.providerType
                            "${it.title} · $provider"
                        } ?: "尚未选择模型 · 点此添加",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenModels,
                        showDivider = false
                    )
                }

                // ── 数据与关于 ──────────────────────────────────────────
                ShadeSectionLabel("数据与关于")
                ClawGroupCard {
                    ClawSettingRow(
                        icon = Icons.Rounded.Person,
                        title = "个人资料与人格",
                        subtitle = "用户名、人设与称呼",
                        onClick = onOpenProfile
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Backup,
                        title = "数据备份与恢复",
                        subtitle = "导出 / 导入配置与个人资料（不含 API Key）",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenDataSettings
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Storage,
                        title = "存储管理",
                        subtitle = "缓存、会话与消息占用",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenDataSettings
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.RocketLaunch,
                        title = "快速入门",
                        subtitle = "一步步配服务商与模型",
                        tint = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenQuickStart
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Info,
                        title = "关于 CellClaw",
                        subtitle = "版本、项目主页、开源协议",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenAbout,
                        showDivider = false
                    )
                }

                Spacer(Modifier.height(16.dp))
                ClawOutlinedButton(
                    text = "全部选项与高级设置",
                    onClick = onOpenFullSettings,
                    icon = Icons.Rounded.Tune,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "CellClaw v${BuildConfig.VERSION_NAME} · Shade 设计",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = bottomInset + 8.dp)
                )
            }
        }
    }
}

@Composable
private fun AccentSwatch(
    accent: ClawAccent,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clawPressable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(accent.swatch)
                .then(
                    if (selected) Modifier.border(
                        2.dp,
                        MaterialTheme.colorScheme.background,
                        CircleShape
                    ) else Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        CircleShape
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0E1318)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "已选择",
                        tint = accent.swatch,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = accent.label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun openShadeSystemPage(context: Context, action: String) {
    runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
