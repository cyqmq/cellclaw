package com.cellclaw.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.R
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.StatusConnected
import com.cellclaw.ui.viewmodel.AboutViewModel
import com.cellclaw.update.UpdateState

/**
 * 关于页 · Bloom 版：品牌 Hero + 版本胶囊 + 简介 + 更新/主页/协议入口。
 * 下载与安装进度仍由全局更新对话框统一展示。
 */
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    viewModel: AboutViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val version = viewModel.currentVersion
    val updateState by viewModel.updateState.collectAsState()

    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {}
    }

    val updateSubtitle = when (val s = updateState) {
        is UpdateState.Checking -> "正在检查..."
        is UpdateState.UpToDate -> "已是最新版本"
        is UpdateState.Downloading -> "正在后台下载 v${s.info.version}..."
        is UpdateState.Ready -> "v${s.info.version} 已下载，点击安装"
        is UpdateState.Available -> "发现新版本 v${s.info.version}，点击查看"
        is UpdateState.Failed -> "上次检查失败，点击重试"
        else -> "当前版本 v$version"
    }
    val updateTint = when (updateState) {
        is UpdateState.Ready, is UpdateState.Available -> MaterialTheme.colorScheme.tertiary
        is UpdateState.Failed -> MaterialTheme.colorScheme.error
        is UpdateState.UpToDate -> StatusConnected
        else -> MaterialTheme.colorScheme.primary
    }
    val updateContainer = when (updateState) {
        is UpdateState.Failed -> MaterialTheme.colorScheme.errorContainer
        is UpdateState.Ready, is UpdateState.Available -> MaterialTheme.colorScheme.tertiaryContainer
        is UpdateState.UpToDate -> StatusConnected.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val updateIcon = when (updateState) {
        is UpdateState.Checking, is UpdateState.Downloading -> Icons.Rounded.Sync
        is UpdateState.UpToDate -> Icons.Rounded.Verified
        is UpdateState.Ready -> Icons.Rounded.InstallMobile
        is UpdateState.Available -> Icons.Rounded.NewReleases
        is UpdateState.Failed -> Icons.Rounded.ErrorOutline
        else -> Icons.Rounded.SystemUpdateAlt
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(420.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            ClawTopBar(title = "关于", subtitle = "CellClaw", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(8.dp))

                // 品牌 Hero
                ClawHeroCard(
                    modifier = Modifier.fillMaxWidth(),
                    gradient = ClawAccents.gradientHero,
                    shape = RoundedCornerShape(34.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 26.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(Color.White.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier.size(76.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "CellClaw",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(6.dp))
                        ClawTag(
                            text = "版本 v$version",
                            containerColor = Color.White.copy(alpha = 0.22f),
                            contentColor = Color.White
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                ClawCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Text(
                        "不离开当前应用的 Android AI 助手",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "通知栏、悬浮球、快速回复、屏幕识读，一站直达。" +
                            "支持 DeepSeek、Kimi、通义等预设，以及 Anthropic、OpenAI、Gemini、OpenRouter 与自定义兼容接口。",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(18.dp))
                ClawSectionHeader(
                    title = "更多",
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                ClawGroupCard {
                    ClawSettingRow(
                        icon = updateIcon,
                        title = "检查更新",
                        subtitle = updateSubtitle,
                        tint = updateTint,
                        container = updateContainer,
                        onClick = {
                            if (updateState is UpdateState.Ready) {
                                viewModel.installUpdate()
                            } else {
                                viewModel.checkForUpdates()
                            }
                        },
                        trailing = {
                            if (updateState is UpdateState.Checking || updateState is UpdateState.Downloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.4.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Public,
                        title = "项目主页",
                        subtitle = "github.com/cyqmq/cellclaw",
                        onClick = { open("https://github.com/cyqmq/cellclaw") }
                    )
                    ClawSettingRow(
                        icon = Icons.Rounded.Description,
                        title = "开源协议",
                        subtitle = "MIT License",
                        tint = MaterialTheme.colorScheme.secondary,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = { open("https://github.com/cyqmq/cellclaw/blob/master/LICENSE") },
                        showDivider = false
                    )
                }

                Spacer(Modifier.height(22.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(ClawAccents.gradientHero))
                    )
                    Text(
                        "Made with Material 3 Expressive",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
