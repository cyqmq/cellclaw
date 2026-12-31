package com.cellclaw.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding

/**
 * 聊天气泡内的 Markdown 渲染（GFM：标题 / 列表 / 代码块 / 表格 / 引用 / 链接）。
 * 字号基于 bodyMedium 缩放，避免渲染器默认的 Material display 标题撑爆气泡。
 * 注意：Markdown 默认 modifier 是 fillMaxSize，这里始终显式传入调用方 modifier 以保持按内容测量。
 * 关闭 animateContentSize：流式回复每个 token 都在改高度，动画只会放大每帧开销。
 */
@Composable
fun ClawMarkdown(
    content: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = markdownColor(
        text = scheme.onSurface,
        codeText = scheme.onSurface,
        inlineCodeText = scheme.onSurface,
        linkText = scheme.primary,
        codeBackground = scheme.surfaceContainerHighest,
        inlineCodeBackground = scheme.surfaceContainerHighest,
        dividerColor = scheme.outlineVariant,
        tableText = scheme.onSurface,
        tableBackground = scheme.surfaceContainerLow
    )
    val base = MaterialTheme.typography.bodyMedium
    val typography = markdownTypography(
        h1 = base.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
        h2 = base.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold),
        h3 = base.copy(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        h4 = base.copy(fontSize = 14.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
        h5 = base.copy(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
        h6 = base.copy(fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        text = base,
        paragraph = base,
        ordered = base,
        bullet = base,
        list = base,
        quote = base.copy(fontStyle = FontStyle.Italic),
        code = MaterialTheme.typography.bodySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        ),
        inlineCode = base.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        link = base.copy(
            color = scheme.primary,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.Underline
        )
    )
    Markdown(
        content = content,
        colors = colors,
        typography = typography,
        modifier = modifier,
        padding = markdownPadding(
            block = 3.dp,
            list = 6.dp,
            listItemBottom = 2.dp,
            indentList = 6.dp,
            codeBlock = PaddingValues(8.dp),
            blockQuote = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            blockQuoteText = PaddingValues(vertical = 2.dp),
            blockQuoteBar = PaddingValues.Absolute(left = 2.dp, top = 2.dp, right = 4.dp, bottom = 2.dp)
        ),
        dimens = markdownDimens(
            codeBackgroundCornerSize = 6.dp,
            tableCellPadding = 8.dp,
            tableCornerSize = 6.dp
        ),
        animations = markdownAnimations { this }
    )
}
