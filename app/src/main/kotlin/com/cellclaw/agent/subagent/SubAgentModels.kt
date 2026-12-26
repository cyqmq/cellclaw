package com.cellclaw.agent.subagent

import com.cellclaw.provider.CompletionResponse
import com.cellclaw.provider.Message
import com.cellclaw.tools.ToolApiDefinition

enum class SubAgentStatus(val wire: String) {
    RUNNING("running"),
    COMPLETED("completed"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    TIMED_OUT("timed_out")
}

enum class SubAgentApprovalPolicy(val wire: String) {
    /** 只执行全局审批策略为 AUTO 的白名单工具；ASK / DENY 一律视为不可用（后台子代理默认，绝不静默提权） */
    SAFE_ONLY("safe_only"),

    /** 白名单内工具直接执行（仅当模板显式声明时使用） */
    AUTO("auto")
}

data class SubAgentTemplate(
    val id: String,
    val name: String,
    val description: String,
    val systemPrompt: String,
    /** null = 跟随当前默认模型；也可填模型配置 id / modelId */
    val model: String? = null,
    val toolWhitelist: List<String>,
    val approvalPolicy: SubAgentApprovalPolicy = SubAgentApprovalPolicy.SAFE_ONLY,
    val maxIterations: Int = 6,
    val timeoutSeconds: Int = 120
)

/** 内置子代理模板：助手、模型、工具白名单、审批策略、最大轮次、超时。 */
object SubAgentTemplates {
    val assistant = SubAgentTemplate(
        id = "assistant",
        name = "通用助手",
        description = "只读工具 + 资料检索的通用子代理，适合查资料、整理信息等长活",
        systemPrompt = "你是一个后台子代理（通用助手）。只完成分配给自己的子任务，不闲聊、不追问。最后用简洁中文给出结论（不超过 300 字）。",
        toolWhitelist = listOf(
            "knowledge.search", "browser.search", "file.read", "file.list",
            "settings.get", "calendar.query", "contacts.search"
        ),
        approvalPolicy = SubAgentApprovalPolicy.SAFE_ONLY,
        maxIterations = 6,
        timeoutSeconds = 120
    )

    val researcher = SubAgentTemplate(
        id = "researcher",
        name = "调研员",
        description = "先查本地资料库再补充网页搜索，并汇总来源",
        systemPrompt = "你是一个后台调研子代理。先查本地资料库，再视需要用网页搜索补充。输出：3-5 条要点 + 关键来源（标题/链接），不超过 400 字。",
        toolWhitelist = listOf("knowledge.search", "browser.search", "file.read"),
        approvalPolicy = SubAgentApprovalPolicy.SAFE_ONLY,
        maxIterations = 8,
        timeoutSeconds = 180
    )

    val organizer = SubAgentTemplate(
        id = "organizer",
        name = "日程整理",
        description = "只读查询日历、联系人与资料库，输出结构化清单",
        systemPrompt = "你是一个后台日程整理子代理。只读查询日历、联系人与资料库，输出简洁的结构化中文清单。",
        toolWhitelist = listOf("calendar.query", "contacts.search", "knowledge.search"),
        approvalPolicy = SubAgentApprovalPolicy.SAFE_ONLY,
        maxIterations = 5,
        timeoutSeconds = 90
    )

    val all: List<SubAgentTemplate> = listOf(assistant, researcher, organizer)

    fun find(id: String?): SubAgentTemplate? = all.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }

    fun ids(): List<String> = all.map { it.id }
}

data class SubAgentInfo(
    val id: String,
    val templateId: String,
    val templateName: String,
    val task: String,
    val status: SubAgentStatus,
    val createdAt: Long,
    val finishedAt: Long? = null,
    val result: String? = null,
    val error: String? = null,
    val steps: Int = 0,
    val toolsUsed: List<String> = emptyList(),
    val approvalPolicy: SubAgentApprovalPolicy,
    val modelLabel: String? = null
) {
    val running: Boolean get() = status == SubAgentStatus.RUNNING
}

data class SubAgentWaitResult(val info: SubAgentInfo, val timedOut: Boolean)

data class SubAgentLlmResult(val response: CompletionResponse, val modelLabel: String? = null)

fun interface SubAgentLlm {
    suspend fun complete(
        model: String?,
        systemPrompt: String,
        messages: List<Message>,
        tools: List<ToolApiDefinition>
    ): SubAgentLlmResult
}

fun interface SubAgentResultNotifier {
    fun onFinished(info: SubAgentInfo)

    companion object {
        val NONE: SubAgentResultNotifier = SubAgentResultNotifier { }
    }
}
