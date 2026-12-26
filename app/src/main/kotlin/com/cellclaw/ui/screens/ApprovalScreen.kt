package com.cellclaw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolRisk
import com.cellclaw.approval.ApprovalRequest
import com.cellclaw.approval.ApprovalResult
import com.cellclaw.ui.components.*
import com.cellclaw.ui.theme.ClawAccents
import com.cellclaw.ui.theme.StatusPending
import com.cellclaw.ui.viewmodel.ApprovalViewModel

/**
 * 待审批列表 · Bloom 版
 * 空态优雅、有请求时以风险色卡片呈现工具、参数与三档操作。
 */
@Composable
fun ApprovalScreen(
    onBack: () -> Unit,
    viewModel: ApprovalViewModel = hiltViewModel()
) {
    val requests by viewModel.requests.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ClawAuroraBackdrop(modifier = Modifier.fillMaxWidth().height(360.dp).align(Alignment.TopCenter))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            ClawTopBar(
                title = "待确认",
                subtitle = if (requests.isEmpty()) "安全确认" else "${requests.size} 项操作等待确认",
                onBack = onBack
            )

            if (requests.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center
                ) {
                    ClawEmptyState(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "暂无待确认的操作",
                        message = "当 AI 需要发送消息、执行脚本或其他敏感操作时，会先停在这里等你确认。",
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "hero") {
                        ClawHeroCard(
                            modifier = Modifier.fillMaxWidth(),
                            gradient = ClawAccents.gradientDawn,
                            shape = RoundedCornerShape(30.dp),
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
                                        Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(27.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "有 ${requests.size} 项操作等你决定",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "逐项确认，或选择「总是允许」记住这一类操作。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.9f)
                                    )
                                }
                            }
                        }
                    }

                    items(requests, key = { it.id }) { request ->
                        ApprovalCard(
                            request = request,
                            onApprove = { viewModel.respond(request.id, ApprovalResult.APPROVED) },
                            onDeny = { viewModel.respond(request.id, ApprovalResult.DENIED) },
                            onAlwaysAllow = { viewModel.respond(request.id, ApprovalResult.ALWAYS_ALLOW) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalCard(
    request: ApprovalRequest,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onAlwaysAllow: () -> Unit
) {
    val meta = ToolCatalog.meta(request.toolName)
    val highRisk = meta.risk == ToolRisk.HIGH
    val container = if (highRisk) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    else MaterialTheme.colorScheme.surfaceContainerLow
    val badgeTint = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.error
        ToolRisk.MEDIUM -> StatusPending
        ToolRisk.LOW -> MaterialTheme.colorScheme.primary
    }
    val badgeContainer = when (meta.risk) {
        ToolRisk.HIGH -> MaterialTheme.colorScheme.errorContainer
        ToolRisk.MEDIUM -> StatusPending.copy(alpha = 0.18f)
        ToolRisk.LOW -> MaterialTheme.colorScheme.primaryContainer
    }

    ClawCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = container,
        shape = RoundedCornerShape(30.dp),
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClawIconBadge(
                icon = if (highRisk) Icons.Rounded.GppMaybe else Icons.Rounded.Build,
                tint = badgeTint,
                container = badgeContainer,
                size = 46.dp,
                iconSize = 23.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    meta.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = request.toolName,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            ClawTag(
                text = meta.risk.label,
                containerColor = badgeContainer,
                contentColor = badgeTint
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = request.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        val paramsText = request.parameters.toString()
        if (paramsText.length > 2) {
            Spacer(Modifier.height(10.dp))
            ClawTonalBox(
                modifier = Modifier.fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "参数",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = paramsText.take(200),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClawTonalButton(
                text = "拒绝",
                onClick = onDeny,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            ClawPrimaryButton(
                text = "允许",
                onClick = onApprove,
                icon = Icons.Rounded.Check,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(2.dp))
        ClawTextButton(
            text = "总是允许这类操作",
            onClick = onAlwaysAllow,
            contentColor = badgeTint,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
