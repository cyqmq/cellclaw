package com.cellclaw.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.ui.components.clawPressable
import com.cellclaw.ui.screens.ChatScreen
import com.cellclaw.ui.screens.HubSettingsScreen
import com.cellclaw.ui.screens.OverlayCustomizeScreen
import com.cellclaw.ui.screens.ShadeHomeScreen
import com.cellclaw.ui.viewmodel.ChatViewModel
import com.cellclaw.ui.viewmodel.SettingsViewModel

/** 底部导航的 4 个主标签：通知（主）/ 对话 / 悬浮 / 设置 */
enum class HomeTab(val label: String, val icon: ImageVector) {
    Shade("通知", Icons.Rounded.NotificationsActive),
    Chat("对话", Icons.Rounded.ChatBubble),
    Overlay("悬浮", Icons.Rounded.PictureInPictureAlt),
    Settings("设置", Icons.Rounded.Settings)
}

/**
 * 主外壳：底部悬浮导航栏 + 4 个主标签页。
 * - 通知：通知栏（控制中心 + 常驻通知卡片 + 动态）
 * - 对话：完整聊天页（与通知栏共享同一个 ChatViewModel）
 * - 悬浮：悬浮窗实时预览与自定义
 * - 设置：外观主题与各入口
 */
@Composable
fun HomeShell(
    versionName: String,
    initialMessage: String?,
    onOpenHistory: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenApprovals: () -> Unit,
    onOpenToolApprovals: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenDataSettings: () -> Unit,
    onOpenQuickStart: () -> Unit,
    openSettingsRequest: Boolean = false,
    onOpenSettingsRequestHandled: () -> Unit = {}
) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.Shade) }
    val chatViewModel: ChatViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()

    val pendingPrompt by chatViewModel.pendingPrompt.collectAsState()
    val pendingConversation by chatViewModel.pendingConversation.collectAsState()

    // 从技能页「试着运行」或历史页返回时，自动切到对话标签
    LaunchedEffect(pendingPrompt, pendingConversation) {
        if (pendingPrompt != null || pendingConversation != null) tab = HomeTab.Chat
    }

    // 从快速入门等二级页点「去设置」返回时，直接落到唯一的设置标签页
    LaunchedEffect(openSettingsRequest) {
        if (openSettingsRequest) {
            tab = HomeTab.Settings
            onOpenSettingsRequestHandled()
        }
    }

    val navBottomDp = with(LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }
    val contentInset = 86.dp + navBottomDp

    val saveableStateHolder = rememberSaveableStateHolder()

    Box(modifier = Modifier.fillMaxSize()) {
        saveableStateHolder.SaveableStateProvider(tab.name) {
        when (tab) {
            HomeTab.Shade -> ShadeHomeScreen(
                onOpenChat = { tab = HomeTab.Chat },
                onOpenOverlay = { tab = HomeTab.Overlay },
                onOpenSettingsTab = { tab = HomeTab.Settings },
                onOpenApprovals = onOpenApprovals,
                onOpenModels = onOpenModels,
                bottomInset = contentInset,
                viewModel = settingsViewModel,
                chatViewModel = chatViewModel
            )

            HomeTab.Chat -> ChatScreen(
                onNavigateToSettings = { tab = HomeTab.Settings },
                onNavigateToSkills = onOpenSkills,
                onNavigateToApprovals = onOpenApprovals,
                onNavigateToModels = onOpenModels,
                onNavigateToHistory = onOpenHistory,
                onNavigateToAbout = onOpenAbout,
                onNavigateToToolApprovals = onOpenToolApprovals,
                versionName = versionName,
                initialMessage = initialMessage,
                viewModel = chatViewModel,
                settingsViewModel = settingsViewModel,
                bottomInset = contentInset
            )

            HomeTab.Overlay -> OverlayCustomizeScreen(
                onBack = null,
                bottomInset = contentInset,
                viewModel = settingsViewModel
            )

            HomeTab.Settings -> HubSettingsScreen(
                bottomInset = contentInset,
                onOpenModels = onOpenModels,
                onOpenSkills = onOpenSkills,
                onOpenApprovals = onOpenToolApprovals,
                onOpenVoice = onOpenVoice,
                onOpenProfile = onOpenProfile,
                onOpenDataSettings = onOpenDataSettings,
                onOpenQuickStart = onOpenQuickStart,
                onOpenAbout = onOpenAbout,
                onOpenOverlay = { tab = HomeTab.Overlay },
                viewModel = settingsViewModel
            )
        }
        }

        ShadeBottomBar(
            current = tab,
            onSelect = { tab = it },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/** 悬浮胶囊底部导航：墨灰底 + 主题色胶囊高亮 + 选中项主题色。 */
@Composable
private fun ShadeBottomBar(
    current: HomeTab,
    onSelect: (HomeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (item in HomeTab.entries) {
                val selected = item == current
                val tint = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .clawPressable(onClick = { onSelect(item) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 46.dp, height = 28.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint
                    )
                }
            }
        }
    }
}
