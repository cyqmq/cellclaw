package com.cellclaw.agent

import com.cellclaw.skills.Skill

/**
 * 技能运行期的工具审批护栏（纯逻辑，便于单测）：
 * - 全局设为 DENY 的工具始终拒绝（即使正在运行技能、即使是只读工具）
 * - 运行技能期间，HIGH 工具即使全局为 AUTO 也强制转为 ASK，逐项征求同意
 * - 只读 / MEDIUM 工具不额外加码，按用户当前策略执行，避免误拦正常的读取类技能
 * - 非技能运行期间按用户策略原样执行
 */
object SkillToolGuard {

    enum class Decision { ALLOW, ASK, DENY }

    fun decide(
        configured: ToolApprovalPolicy,
        toolName: String,
        activeSkill: Skill?
    ): Decision {
        if (configured == ToolApprovalPolicy.DENY) return Decision.DENY
        val risk = ToolCatalog.meta(toolName).risk
        if (activeSkill != null && risk == ToolRisk.HIGH) {
            return Decision.ASK
        }
        return when (configured) {
            ToolApprovalPolicy.AUTO -> Decision.ALLOW
            ToolApprovalPolicy.ASK -> Decision.ASK
            ToolApprovalPolicy.DENY -> Decision.DENY
        }
    }

    /** 是否属于「即使全自动也被技能护栏强制询问」的情况（用于向用户解释原因） */
    fun forcedAskBySkill(
        configured: ToolApprovalPolicy,
        toolName: String,
        activeSkill: Skill?
    ): Boolean = activeSkill != null &&
        configured == ToolApprovalPolicy.AUTO &&
        ToolCatalog.meta(toolName).risk == ToolRisk.HIGH
}
