package com.cellclaw.agent

import com.cellclaw.skills.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillToolGuardTest {

    private val skill = Skill(
        id = "daily_briefing",
        name = "今日早报",
        description = "",
        triggers = listOf("早报"),
        steps = listOf("汇总通知与日程"),
        tools = listOf("notification.listen", "calendar.query", "sms.send")
    )

    @Test
    fun `full auto plus skill plus high risk tool is forced to ask`() {
        assertEquals(
            SkillToolGuard.Decision.ASK,
            SkillToolGuard.decide(ToolApprovalPolicy.AUTO, "sms.send", skill)
        )
        assertEquals(
            SkillToolGuard.Decision.ASK,
            SkillToolGuard.decide(ToolApprovalPolicy.AUTO, "screen.capture", skill)
        )
        assertEquals(
            SkillToolGuard.Decision.ASK,
            SkillToolGuard.decide(ToolApprovalPolicy.AUTO, "script.exec", skill)
        )
        assertTrue(SkillToolGuard.forcedAskBySkill(ToolApprovalPolicy.AUTO, "sms.send", skill))
    }

    @Test
    fun `read only medium tools are not blocked while running a skill`() {
        for (tool in listOf("sms.read", "notification.listen", "calendar.query", "clipboard.read", "file.read")) {
            assertEquals(
                "只读工具 $tool 不应被技能护栏误拦",
                SkillToolGuard.Decision.ALLOW,
                SkillToolGuard.decide(ToolApprovalPolicy.AUTO, tool, skill)
            )
            assertFalse(SkillToolGuard.forcedAskBySkill(ToolApprovalPolicy.AUTO, tool, skill))
        }
    }

    @Test
    fun `deny always wins even inside a skill and even for read only tools`() {
        for (tool in listOf("sms.send", "screen.capture", "calendar.query", "clipboard.read")) {
            assertEquals(
                "DENY 工具 $tool 必须始终拒绝",
                SkillToolGuard.Decision.DENY,
                SkillToolGuard.decide(ToolApprovalPolicy.DENY, tool, skill)
            )
        }
        assertEquals(
            SkillToolGuard.Decision.DENY,
            SkillToolGuard.decide(ToolApprovalPolicy.DENY, "calendar.query", null)
        )
    }

    @Test
    fun `ask policy always asks when running a skill`() {
        assertEquals(
            SkillToolGuard.Decision.ASK,
            SkillToolGuard.decide(ToolApprovalPolicy.ASK, "calendar.query", skill)
        )
        assertFalse(SkillToolGuard.forcedAskBySkill(ToolApprovalPolicy.ASK, "calendar.query", skill))
    }

    @Test
    fun `outside a skill run user policy is applied as is`() {
        assertEquals(
            SkillToolGuard.Decision.ALLOW,
            SkillToolGuard.decide(ToolApprovalPolicy.AUTO, "sms.send", null)
        )
        assertEquals(
            SkillToolGuard.Decision.ASK,
            SkillToolGuard.decide(ToolApprovalPolicy.ASK, "screen.capture", null)
        )
        assertEquals(
            SkillToolGuard.Decision.DENY,
            SkillToolGuard.decide(ToolApprovalPolicy.DENY, "sms.send", null)
        )
    }
}
