package com.cellclaw.skills

import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolRisk
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

enum class SkillRisk(val label: String) {
    HIGH("高风险"),
    MEDIUM("敏感权限"),
    LOW("只读")
}

object SkillCategories {
    const val INFO = "资讯"
    const val COMMUNICATION = "沟通"
    const val EFFICIENCY = "效率"
    const val OTHER = "其他"

    val builtIn = listOf(INFO, COMMUNICATION, EFFICIENCY)
    val all = builtIn + OTHER
}

data class Skill(
    val id: String = "",
    val name: String,
    val description: String,
    val triggers: List<String>,
    val steps: List<String>,
    val tools: List<String> = emptyList(),
    val category: String = SkillCategories.EFFICIENCY,
    val enabled: Boolean = true,
    val builtin: Boolean = false,
    val overridden: Boolean = false,
    val mode: SkillMode = SkillMode.AGENT,
    val params: List<SkillParam> = emptyList(),
    val actions: List<SkillAction> = emptyList(),
    val endValidator: EndStateValidator? = null,
    val fallback: SkillFallback = SkillFallback.SOFT,
    val responseTemplate: String = "",
    val allowPackages: List<String> = emptyList(),
    val denyPackages: List<String> = emptyList(),
    val deviceId: String? = null,
    val sourceHash: String = "",
    val source: String = "local",
    val hashVerified: Boolean = false
) {
    val primaryTrigger: String get() = triggers.firstOrNull().orEmpty()

    /** 按所调用工具的风险等级推导技能风险：高危 > 敏感 > 只读 */
    val risk: SkillRisk
        get() {
            val actionTools = actions.filter { it.type == "tool" && it.tool.isNotBlank() }.map { it.tool }
            val risks = (tools + actionTools).map { ToolCatalog.meta(it).risk }
            return when {
                risks.any { it == ToolRisk.HIGH } -> SkillRisk.HIGH
                risks.any { it == ToolRisk.MEDIUM } -> SkillRisk.MEDIUM
                else -> SkillRisk.LOW
            }
        }

    val riskTools get() = (tools + actions.filter { it.type == "tool" && it.tool.isNotBlank() }.map { it.tool })
        .distinct()
        .map { ToolCatalog.meta(it) }

    val isDeterministic: Boolean get() = mode == SkillMode.DETERMINISTIC && actions.isNotEmpty()

    fun matches(input: String): Boolean {
        val text = input.trim()
        if (text.isEmpty()) return false
        return triggers.any { it.isNotBlank() && text.contains(it, ignoreCase = true) }
    }

    fun runPrompt(): String = "帮我运行「$name」技能：$primaryTrigger"
}

/** 聊天页推荐示例用的自然说法（同时确保包含对应触发词） */
fun skillExamplePrompt(skill: Skill): String = when (skill.id) {
    "daily_briefing" -> "生成今日早报"
    "quick_reply" -> "帮我快速回复最近一条短信"
    "smart_reply" -> "帮我智能回复最近的聊天消息"
    else -> skill.runPrompt()
}

@Singleton
class SkillParser @Inject constructor() {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun parse(content: String): Skill? {
        val lines = content.lines()
        if (lines.isEmpty()) return null

        var name = ""
        var category = SkillCategories.EFFICIENCY
        var enabled = true
        var mode = SkillMode.AGENT
        var fallback = SkillFallback.SOFT
        var deviceId: String? = null
        var source = "local"
        var sourceHash = ""
        var allowPackages: List<String> = emptyList()
        var denyPackages: List<String> = emptyList()
        val description = StringBuilder()
        val triggers = mutableListOf<String>()
        val steps = mutableListOf<String>()
        val tools = mutableListOf<String>()
        val actionsRaw = StringBuilder()
        val paramsRaw = StringBuilder()
        val validatorRaw = StringBuilder()
        val responseRaw = StringBuilder()

        var section = "header"

        for (line in lines) {
            val trimmed = line.trim()

            when {
                section in setOf("actions", "params", "endstate", "response") &&
                    !trimmed.startsWith("## ") -> {
                    when (section) {
                        "actions" -> actionsRaw.appendLine(line)
                        "params" -> paramsRaw.appendLine(line)
                        "endstate" -> validatorRaw.appendLine(line)
                        "response" -> responseRaw.appendLine(trimmed)
                    }
                }
                trimmed.startsWith("# ") && !trimmed.startsWith("## ") -> {
                    name = trimmed.removePrefix("# ").trim()
                    section = "description"
                }
                trimmed.startsWith("category:") -> {
                    category = trimmed.removePrefix("category:").trim().ifBlank { SkillCategories.OTHER }
                }
                trimmed.startsWith("enabled:") -> {
                    enabled = !trimmed.removePrefix("enabled:").trim().equals("false", ignoreCase = true)
                }
                trimmed.startsWith("mode:") -> {
                    val value = trimmed.removePrefix("mode:").trim().lowercase()
                    mode = if (value == "deterministic" || value == "replay") SkillMode.DETERMINISTIC else SkillMode.AGENT
                }
                trimmed.startsWith("fallback:") -> {
                    val value = trimmed.removePrefix("fallback:").trim().lowercase()
                    fallback = if (value == "hard") SkillFallback.HARD else SkillFallback.SOFT
                }
                trimmed.startsWith("device_id:") -> {
                    deviceId = trimmed.removePrefix("device_id:").trim().ifBlank { null }
                }
                trimmed.startsWith("source_hash:") -> {
                    sourceHash = trimmed.removePrefix("source_hash:").trim()
                }
                trimmed.startsWith("source:") -> {
                    source = trimmed.removePrefix("source:").trim().ifBlank { "local" }
                }
                trimmed.startsWith("allow_packages:") -> {
                    allowPackages = splitList(trimmed.removePrefix("allow_packages:"))
                }
                trimmed.startsWith("deny_packages:") -> {
                    denyPackages = splitList(trimmed.removePrefix("deny_packages:"))
                }
                trimmed.equals("## Trigger", true) ||
                    trimmed.equals("## Triggers", true) ||
                    trimmed == "## 触发词" ||
                    trimmed == "## 触发方式" -> section = "trigger"
                trimmed.equals("## Steps", true) || trimmed == "## 步骤" -> section = "steps"
                trimmed.equals("## Tools", true) || trimmed == "## 工具" -> section = "tools"
                trimmed.equals("## Actions", true) || trimmed == "## 动作" -> section = "actions"
                trimmed.equals("## Params", true) || trimmed == "## 参数" -> section = "params"
                trimmed.equals("## EndState", true) || trimmed == "## EndStateValidator" ||
                    trimmed == "## 终态校验" -> section = "endstate"
                trimmed.equals("## Response", true) || trimmed == "## 回复模板" -> section = "response"
                trimmed.equals("## Description", true) ||
                    trimmed == "## 说明" ||
                    trimmed == "## 描述" -> section = "description"
                trimmed.startsWith("## ") -> section = "other"
                trimmed.isNotEmpty() -> when (section) {
                    "description" -> description.appendLine(trimmed)
                    "trigger" -> triggers.addAll(splitTriggers(trimmed))
                    "steps" -> {
                        val step = trimmed.removePrefix("- ").let {
                            if (it.matches(Regex("^\\d+\\.\\s.*"))) {
                                it.replaceFirst(Regex("^\\d+\\.\\s"), "")
                            } else {
                                it
                            }
                        }
                        if (step.isNotBlank()) steps.add(step)
                    }
                    "tools" -> {
                        val tool = trimmed.removePrefix("- ").removePrefix("* ").trim()
                        if (tool.isNotBlank()) tools.add(tool)
                    }
                }
            }
        }

        if (name.isBlank()) return null

        val actions = parseList<SkillAction>(actionsRaw.toString())
        val params = parseList<SkillParam>(paramsRaw.toString())
        val validator = parseValidator(validatorRaw.toString())
        val responseTemplate = responseRaw.lines()
            .filterNot { it.trim().startsWith("```") }
            .joinToString("\n")
            .trim()

        return Skill(
            name = name,
            description = description.toString().trim(),
            triggers = triggers.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            steps = steps,
            tools = tools.distinct(),
            category = category,
            enabled = enabled,
            mode = mode,
            params = params,
            actions = actions,
            endValidator = validator,
            fallback = fallback,
            responseTemplate = responseTemplate,
            allowPackages = allowPackages,
            denyPackages = denyPackages,
            deviceId = deviceId,
            sourceHash = sourceHash,
            source = source
        )
    }

    private inline fun <reified T> parseList(raw: String): List<T> {
        val cleaned = stripCodeFence(raw)
        if (cleaned.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<T>>(cleaned) }.getOrDefault(emptyList())
    }

    private fun parseValidator(raw: String): EndStateValidator? {
        val cleaned = stripCodeFence(raw)
        if (cleaned.isBlank()) return null
        return runCatching { json.decodeFromString<EndStateValidator>(cleaned) }.getOrNull()
    }

    private fun stripCodeFence(raw: String): String =
        raw.lines()
            .filterNot { it.trim().startsWith("```") }
            .joinToString("\n")
            .trim()

    fun splitTriggers(text: String): List<String> =
        text.split(Regex("[/、,，;；]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun splitList(text: String): List<String> =
        text.split(Regex("[,，]")).map { it.trim() }.filter { it.isNotEmpty() }
}
