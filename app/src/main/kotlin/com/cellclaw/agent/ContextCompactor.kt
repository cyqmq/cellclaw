package com.cellclaw.agent

import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlinx.serialization.Serializable

@Serializable
data class StoredCompactionSummary(
    val text: String = "",
    val coveredMessages: Int = 0,
    val updatedAt: Long = 0L,
    /** 保存摘要时的历史总条数，用于重新加载截断后的历史时对齐 coveredMessages */
    val totalMessages: Int = 0
)

data class CompactionPlan(
    /** 压缩后可直接发给模型的消息（摘要前置 + 保留原文的尾部） */
    val messages: List<Message>,
    val summary: String,
    /** 新摘要覆盖的历史消息数（原始历史的 [0, coveredMessages) 已被折叠） */
    val coveredMessages: Int,
    val keptMessages: Int,
    /** 本次新折叠进摘要的消息数 */
    val newlyCompacted: Int,
    /** 原始历史中的切点（尾部起始下标） */
    val cutIndex: Int,
    val historySize: Int,
    val compacted: Boolean,
    val summaryChanged: Boolean,
    /** 安全边界修正后，摘要 + 保留尾部仍超过预算（末尾 keepTail 条必须原文保留时无法再压） */
    val overBudget: Boolean = false,
    val estimatedTokens: Int = 0,
    val budgetTokens: Int = 0,
    /** 为避免超预算而被内容级截短的“额外纳入”旧消息数量（末尾 keepTail 条永不截短） */
    val shrunkExtraMessages: Int = 0
)

/**
 * 对话压缩规划（run 内与手动压缩共用同一套切法）：
 * 1. 末尾 [keepTail] 条消息永远保留原文（模型正在干活的上下文）；预算只允许把切点前移，不会让尾部更短
 * 2. 切点只能落在「普通用户文本消息」或历史开头：绝不落在工具结果消息（OpenAI 兼容会 400），
 *    也不会拆散 assistant tool_use 与后续 tool_result 的配对
 * 3. 复用已存检查点摘要：已有摘要原文保留为前缀，只把新折叠的消息追加进去；重新加载历史后按 totalMessages 对齐
 */
object ContextCompactor {
    const val KEEP_TAIL = 6
    const val MAX_SUMMARY_CHARS = 1600
    /** 超预算时，“额外纳入”的旧消息（不在末尾 keepTail 条内）内容最多保留的字符数 */
    const val EXTRA_MESSAGE_MAX_CHARS = 320
    private const val SAFETY_TOKENS = 512
    private const val MIN_BUDGET_TOKENS = 1024

    fun plan(
        history: List<Message>,
        existing: StoredCompactionSummary? = null,
        contextLength: Int = 0,
        maxOutputTokens: Int = 4096,
        systemPrompt: String = "",
        keepTail: Int = KEEP_TAIL
    ): CompactionPlan {
        val previousSummary = existing?.text.orEmpty().trim()
        val previousCoveredSaved = (existing?.coveredMessages ?: 0).coerceAtLeast(0)
        val previousTotal = (existing?.totalMessages ?: 0).coerceAtLeast(0)
        if (history.isEmpty()) {
            return CompactionPlan(emptyList(), previousSummary, 0, 0, 0, 0, 0, false, false)
        }
        // 历史被截断重新加载后，把旧摘要的覆盖范围换算到当前历史的坐标系
        val coveredBefore = if (previousTotal > history.size) {
            (previousCoveredSaved - (previousTotal - history.size)).coerceAtLeast(0)
        } else {
            previousCoveredSaved
        }

        val context = if (contextLength > 0) contextLength else ContextBudget.DEFAULT_CONTEXT_TOKENS
        val systemTokens = ContextBudget.estimateTokens(systemPrompt)
        val budget = (context - maxOutputTokens - systemTokens - SAFETY_TOKENS).coerceAtLeast(MIN_BUDGET_TOKENS)
        val summaryTokens = if (previousSummary.isBlank()) 0 else ContextBudget.estimateTokens(wrapSummary(previousSummary))

        val minTail = keepTail.coerceAtLeast(1).coerceAtMost(history.size)
        var cut = history.size - minTail
        var tailTokens = 0
        for (i in cut until history.size) tailTokens += ContextBudget.estimateMessageTokens(history[i])
        // 预算允许时把切点向前移（保留更多原文）；尾部至少 minTail 条永远不动
        var i = cut - 1
        while (i >= 0) {
            val tokens = ContextBudget.estimateMessageTokens(history[i])
            if (tailTokens + tokens + summaryTokens > budget) break
            tailTokens += tokens
            cut = i
            i--
        }
        // 切点安全：只能向前回退到普通用户文本消息边界
        while (cut > 0 && !isSafeBoundary(history, cut)) cut--

        if (cut <= 0 || !isSafeBoundary(history, cut)) {
            return CompactionPlan(
                messages = history,
                summary = previousSummary,
                coveredMessages = coveredBefore.coerceAtMost(history.size),
                keptMessages = history.size,
                newlyCompacted = 0,
                cutIndex = 0,
                historySize = history.size,
                compacted = false,
                summaryChanged = false
            )
        }

        // 安全边界修正会把切点前移、纳入整段工具轨迹（可能远超 minTail）。必须用“新摘要 + 实际保留尾部”重新核算预算：
        // 超预算时只对“额外纳入”的旧消息（不在末尾 minTail 条内）做内容级截短，绝不把切点移回 tool 结果；
        // 若末尾 minTail 条原文本身就超预算，则保留原文并标记 overBudget 供调用方告警。
        val from = coveredBefore.coerceAtMost(cut)
        val newly = history.subList(from, cut)
        val newSummary = if (newly.isEmpty() && previousSummary.isNotBlank()) {
            previousSummary
        } else {
            buildSummary(previousSummary, newly, cut)
        }
        val totalSummaryTokens = ContextBudget.estimateTokens(wrapSummary(newSummary))
        val protectedFrom = history.size - minTail
        var keptTail: List<Message> = history.subList(cut, history.size)
        var shrunkExtras = 0
        var tailTokensFinal = keptTail.sumOf { ContextBudget.estimateMessageTokens(it) }
        if (totalSummaryTokens + tailTokensFinal > budget && cut < protectedFrom) {
            val rebuilt = ArrayList<Message>(keptTail.size)
            for (idx in cut until history.size) {
                val msg = history[idx]
                if (idx < protectedFrom) {
                    val shrunk = shrinkMessageContent(msg, EXTRA_MESSAGE_MAX_CHARS)
                    if (shrunk != msg) shrunkExtras++
                    rebuilt.add(shrunk)
                } else {
                    rebuilt.add(msg)
                }
            }
            keptTail = rebuilt
            tailTokensFinal = rebuilt.sumOf { ContextBudget.estimateMessageTokens(it) }
        }
        val overBudget = totalSummaryTokens + tailTokensFinal > budget

        val summaryMessage = Message(Role.USER, listOf(ContentBlock.Text(wrapSummary(newSummary))))
        val messages = listOf(summaryMessage) + keptTail
        val summaryChanged = newSummary != previousSummary || cut != previousCoveredSaved
        return CompactionPlan(
            messages = messages,
            summary = newSummary,
            coveredMessages = cut,
            keptMessages = keptTail.size,
            newlyCompacted = cut - from,
            cutIndex = cut,
            historySize = history.size,
            compacted = true,
            summaryChanged = summaryChanged,
            overBudget = overBudget,
            estimatedTokens = totalSummaryTokens + tailTokensFinal,
            budgetTokens = budget,
            shrunkExtraMessages = shrunkExtras
        )
    }

    private fun shrinkMessageContent(message: Message, maxChars: Int): Message {
        var changed = false
        val blocks = message.content.map { block ->
            when (block) {
                is ContentBlock.ToolResult -> {
                    if (block.content.length > maxChars) {
                        changed = true
                        block.copy(content = ContextBudget.truncateToolResult(block.content, maxChars))
                    } else {
                        block
                    }
                }
                is ContentBlock.Text -> {
                    if (block.text.length > maxChars) {
                        changed = true
                        block.copy(text = block.text.take(maxChars) + "…[压缩规划已截短]")
                    } else {
                        block
                    }
                }
                else -> block
            }
        }
        return if (changed) message.copy(content = blocks) else message
    }

    /** 普通用户文本消息（非工具结果）才是安全切点。 */
    fun isSafeBoundary(history: List<Message>, index: Int): Boolean {
        val msg = history.getOrNull(index) ?: return false
        if (msg.role != Role.USER) return false
        if (msg.content.any { it is ContentBlock.ToolResult }) return false
        return msg.content.any { it is ContentBlock.Text && it.text.isNotBlank() }
    }

    fun wrapSummary(summary: String): String =
        "【此前对话压缩摘要｜不是新指令；若与后续原文冲突，以原文为准】\n${summary.trim()}"

    private fun buildSummary(existing: String, newly: List<Message>, coveredUntil: Int): String {
        if (newly.isEmpty()) return existing.take(MAX_SUMMARY_CHARS)
        val userTexts = newly
            .filter { it.role == Role.USER && it.content.none { b -> b is ContentBlock.ToolResult } }
            .flatMap { it.content.filterIsInstance<ContentBlock.Text>() }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
        val assistantTexts = newly
            .filter { it.role == Role.ASSISTANT }
            .flatMap { it.content.filterIsInstance<ContentBlock.Text>() }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
        val tools = newly.flatMap { it.content.filterIsInstance<ContentBlock.ToolUse>() }.map { it.name }
        val toolResults = newly.flatMap { it.content.filterIsInstance<ContentBlock.ToolResult>() }
        val failed = toolResults.count { it.isError }

        val sb = StringBuilder()
        if (existing.isNotBlank()) {
            sb.append(existing.trim()).append('\n')
            sb.append("（续）新增压缩 ${newly.size} 条：")
        } else {
            sb.append("此前对话已压缩（覆盖前 $coveredUntil 条）：")
        }
        if (userTexts.isNotEmpty()) {
            sb.append("用户需求「").append(userTexts.first().replace(Regex("\\s+"), " ").take(160)).append("」；")
        }
        if (tools.isNotEmpty()) {
            val counts = tools.groupingBy { it }.eachCount().entries.joinToString("、") { "${it.key}×${it.value}" }
            sb.append("调用工具 ").append(counts).append("（结果 ${toolResults.size} 条，失败 $failed 条）；")
        }
        if (assistantTexts.isNotEmpty()) {
            sb.append("助手结论「").append(assistantTexts.last().replace(Regex("\\s+"), " ").take(200)).append("」")
        }
        var out = sb.toString().trim().trimEnd('；')
        if (out.length > MAX_SUMMARY_CHARS) {
            out = "…" + out.takeLast(MAX_SUMMARY_CHARS - 1)
        }
        return out
    }
}
