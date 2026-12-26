package com.cellclaw.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents

/**
 * 快速入门 · Bloom 版：Hero 标题 + 四步编号卡 + 两个直达按钮。
 */
@Composable
fun QuickStartScreen(
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit
) {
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
            ClawTopBar(title = "快速入门", subtitle = "4 步开始对话", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ClawHeroCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    gradient = ClawAccents.gradientLagoon,
                    shape = RoundedCornerShape(32.dp),
                    contentPadding = PaddingValues(22.dp)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.RocketLaunch,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "四步配好 CellClaw",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "从连接模型到开始对话，几分钟即可完成。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                StepCard(
                    index = "1",
                    icon = Icons.Rounded.Key,
                    title = "连接服务商",
                    body = "在「设置 → 模型与服务 → 模型管理」添加一个模型，填入 API Token 并测试连接。",
                    gradient = ClawAccents.gradientHero
                )
                StepCard(
                    index = "2",
                    icon = Icons.Rounded.CheckCircle,
                    title = "设为默认",
                    body = "把测好的模型设为当前，聊天页顶部会显示当前模型与状态。",
                    gradient = ClawAccents.gradientLagoon
                )
                StepCard(
                    index = "3",
                    icon = Icons.Rounded.Tune,
                    title = "选择使用方式",
                    body = "仅应用内使用即可基础聊天；想要悬浮球 / 通知栏 / 识屏，去「设备能力与权限」开启。",
                    gradient = ClawAccents.gradientDawn
                )
                StepCard(
                    index = "4",
                    icon = Icons.Rounded.AutoAwesome,
                    title = "开始对话",
                    body = "回到聊天页直接输入；也可点「+」添加文件 / 图片 / 技能。",
                    gradient = ClawAccents.gradientSunset
                )

                Spacer(Modifier.height(4.dp))
                ClawPrimaryButton(
                    text = "去添加模型",
                    onClick = onOpenModels,
                    icon = Icons.Rounded.AddCircle,
                    modifier = Modifier.fillMaxWidth()
                )
                ClawTonalButton(
                    text = "去设备能力与权限",
                    onClick = onOpenSettings,
                    icon = Icons.Rounded.VerifiedUser,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun StepCard(
    index: String,
    icon: ImageVector,
    title: String,
    body: String,
    gradient: List<Color>
) {
    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(26.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    index,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
