package com.cellclaw.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Link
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
import com.cellclaw.ui.viewmodel.AboutViewModel

/**
 * 关于页：应用信息、版本、检查更新、项目主页与许可。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    viewModel: AboutViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val version = viewModel.currentVersion
    val checkState by viewModel.checkState.collectAsState()

    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("关于") },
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
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF0F1326), Color(0xFF1E1B4B), Color(0xFF3B2E7E))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "CellClaw",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "版本 v$version",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            Text(
                "运行在手机本地的 Android AI 助手。通过通知栏、悬浮球直接提问。" +
                    "支持 Anthropic、OpenAI、Gemini、OpenRouter 及任意 OpenAI 兼容接口。",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(24.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    LinkRow(
                        icon = {
                            if (checkState is AboutViewModel.CheckState.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("🔄", style = MaterialTheme.typography.titleMedium)
                            }
                        },
                        title = "检查更新",
                        subtitle = if (checkState is AboutViewModel.CheckState.Checking)
                            "正在检查..." else "当前版本 v$version",
                        onClick = { viewModel.checkForUpdates() }
                    )
                    HorizontalDivider()
                    LinkRow(
                        icon = { Text("🌐", style = MaterialTheme.typography.titleMedium) },
                        title = "项目主页",
                        subtitle = "github.com/cyqmq/cellclaw",
                        onClick = { open("https://github.com/cyqmq/cellclaw") }
                    )
                    HorizontalDivider()
                    LinkRow(
                        icon = { Icon(Icons.Default.Link, null, tint = MaterialTheme.colorScheme.primary) },
                        title = "开源许可",
                        subtitle = "MIT License",
                        onClick = { open("https://github.com/cyqmq/cellclaw/blob/master/LICENSE") }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    when (val state = checkState) {
        is AboutViewModel.CheckState.Checking, null -> Unit
        is AboutViewModel.CheckState.UpToDate -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissResult() },
                title = { Text("已是最新版本") },
                text = { Text("当前版本 v$version 已是最新。") },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissResult() }) { Text("好的") }
                }
            )
        }
        is AboutViewModel.CheckState.Failed -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissResult() },
                title = { Text("检查更新失败") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissResult() }) { Text("知道了") }
                }
            )
        }
        is AboutViewModel.CheckState.UpdateAvailable -> {
            val url = state.info.apkUrl ?: state.info.releaseUrl
            AlertDialog(
                onDismissRequest = { viewModel.dismissResult() },
                title = { Text("发现新版本 v${state.info.version}") },
                text = { Text("新版本已发布，前往下载安装。") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.dismissResult()
                        open(url)
                    }) { Text("前往下载") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissResult() }) { Text("稍后") }
                }
            )
        }
    }
}

@Composable
private fun LinkRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
