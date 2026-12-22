package com.cellclaw.skills

import org.junit.Assert.*
import org.junit.Test

class SkillSafetyTest {

    @Test
    fun `risk is derived from declared tools`() {
        val sender = Skill(
            name = "回复",
            description = "",
            triggers = listOf("回复"),
            steps = listOf("发送"),
            tools = listOf("sms.read", "sms.send")
        )
        assertEquals(SkillRisk.HIGH, sender.risk)

        val reader = Skill(
            name = "早报",
            description = "",
            triggers = listOf("早报"),
            steps = listOf("读短信"),
            tools = listOf("calendar.query", "sms.read")
        )
        assertEquals(SkillRisk.MEDIUM, reader.risk)

        val readonly = Skill(
            name = "查日程",
            description = "",
            triggers = listOf("查日程"),
            steps = listOf("读日程"),
            tools = listOf("calendar.query")
        )
        assertEquals(SkillRisk.LOW, readonly.risk)
    }

    @Test
    fun `screen capture counts as high risk`() {
        val skill = Skill(
            name = "智能回复",
            description = "",
            triggers = listOf("智能回复"),
            steps = listOf("截屏"),
            tools = listOf("notification.listen", "screen.capture", "vision.analyze")
        )
        assertEquals(SkillRisk.HIGH, skill.risk)
    }

    @Test
    fun `chinese trigger aliases match natural sentences`() {
        val skill = Skill(
            id = "daily_briefing",
            name = "今日早报",
            description = "",
            triggers = listOf("早报", "今日早报", "今日简报", "每日简报"),
            steps = listOf("汇总")
        )
        assertTrue(skill.matches("生成今日早报"))
        assertTrue(skill.matches("来一份今日简报"))
        assertFalse(skill.matches("帮我定个闹钟"))
        assertEquals("生成今日早报", skillExamplePrompt(skill))
    }

    @Test
    fun `parser reads chinese seed format`() {
        val md = """
            # 快速回复
            category: 沟通
            enabled: false

            ## Description
            读取最近一条未读短信，起草回复并交给你确认。

            ## Triggers
            快速回复
            短信回复
            回复短信

            ## Steps
            1. 读取最近一条未读短信
            2. 给出回复建议

            ## Tools
            - sms.read
            - sms.send
        """.trimIndent()
        val skill = SkillParser().parse(md)
        assertNotNull(skill)
        skill!!
        assertEquals("快速回复", skill.name)
        assertEquals("沟通", skill.category)
        assertFalse(skill.enabled)
        assertEquals(listOf("快速回复", "短信回复", "回复短信"), skill.triggers)
        assertEquals(2, skill.steps.size)
        assertEquals(listOf("sms.read", "sms.send"), skill.tools)
    }
}
