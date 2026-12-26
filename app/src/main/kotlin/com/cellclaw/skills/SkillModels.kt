package com.cellclaw.skills

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class SkillMode { AGENT, DETERMINISTIC }

enum class SkillFallback { SOFT, HARD }

@Serializable
data class SkillParam(
    val name: String,
    val description: String = "",
    val required: Boolean = false,
    val default: String = ""
)

@Serializable
data class SkillAction(
    /** tool / gate / param_gate */
    val type: String = "tool",
    /** 工具名（type=tool）或 gate 类型（captcha / needs_input / otp） */
    val tool: String = "",
    val params: JsonObject = JsonObject(emptyMap()),
    /** gate 结果写入的输入键，可用 {{gate.<key>}} 引用 */
    val key: String = "",
    val prompt: String = "",
    /** 该动作失败时是否允许 soft 回退覆盖（hard 技能永远不回退） */
    val required: Boolean = true
)

@Serializable
data class EndStateValidator(
    /** all_success / json_path_exists / field_equals / result_contains / non_empty */
    val type: String = "all_success",
    val step: Int? = null,
    val path: String? = null,
    val text: String? = null,
    val value: String? = null
)

@Serializable
data class PendingSkillGate(
    val token: String,
    val conversationId: String,
    val skillId: String,
    val actionIndex: Int,
    val gateType: String,
    val key: String,
    val prompt: String,
    /** JSON 编码的参数、已收到 gate 输入与已完成步骤结果 */
    val paramsJson: String = "{}",
    val gateInputsJson: String = "{}",
    val resultsJson: String = "[]"
)
