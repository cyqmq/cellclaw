package com.cellclaw.skills

import com.cellclaw.agent.ToolCatalog
import com.cellclaw.agent.ToolRisk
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
    val overridden: Boolean = false
) {
    val primaryTrigger: String get() = triggers.firstOrNull().orEmpty()

    /** 按所调用工具的风险等级推导技能风险：高危 > 敏感 > 只读 */
    val risk: SkillRisk
        get() {
            val risks = tools.map { ToolCatalog.meta(it).risk }
            return when {
                risks.any { it == ToolRisk.HIGH } -> SkillRisk.HIGH
                risks.any { it == ToolRisk.MEDIUM } -> SkillRisk.MEDIUM
                else -> SkillRisk.LOW
            }
        }

    val riskTools get() = tools.map { ToolCatalog.meta(it) }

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

    fun parse(content: String): Skill? {
        val lines = content.lines()
        if (lines.isEmpty()) return null

        var name = ""
        var category = SkillCategories.EFFICIENCY
        var enabled = true
        val description = StringBuilder()
        val triggers = mutableListOf<String>()
        val steps = mutableListOf<String>()
        val tools = mutableListOf<String>()

        var section = "header"

        for (line in lines) {
            val trimmed = line.trim()

            when {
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
                trimmed.equals("## Trigger", true) ||
                    trimmed.equals("## Triggers", true) ||
                    trimmed == "## 触发词" ||
                    trimmed == "## 触发方式" -> section = "trigger"
                trimmed.equals("## Steps", true) || trimmed == "## 步骤" -> section = "steps"
                trimmed.equals("## Tools", true) || trimmed == "## 工具" -> section = "tools"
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

        return Skill(
            name = name,
            description = description.toString().trim(),
            triggers = triggers.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            steps = steps,
            tools = tools.distinct(),
            category = category,
            enabled = enabled
        )
    }

    fun splitTriggers(text: String): List<String> =
        text.split(Regex("[/、,，;；]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
