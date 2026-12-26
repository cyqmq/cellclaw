package com.cellclaw.skills

import com.cellclaw.tools.ToolResult
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillReplayCoreTest {

    @Test
    fun `parser reads deterministic skill sections`() {
        val md = """
            # 电量速查
            category: 效率
            enabled: true
            mode: deterministic
            fallback: hard
            device_id: device-1
            deny_packages: com.android.settings,com.example.pay

            ## Description
            读取电量。

            ## Triggers
            电量速查
            查电量

            ## Steps
            1. 读取电量
            2. 校验结果

            ## Params
            ```json
            [{"name":"times","description":"次数","required":false,"default":"1"}]
            ```

            ## Actions
            ```json
            [
              {"type":"tool","tool":"settings.get","params":{"info":"battery"}},
              {"type":"gate","tool":"captcha","key":"code","prompt":"输入验证码"}
            ]
            ```

            ## EndState
            ```json
            {"type":"json_path_exists","step":0,"path":"battery.percentage"}
            ```

            ## Response
            当前电量 {{steps.0.data.battery.percentage}}%
        """.trimIndent()
        val parser = SkillParser()
        val skill = parser.parse(md)
        assertNotNull(skill)
        skill!!
        assertEquals(SkillMode.DETERMINISTIC, skill.mode)
        assertEquals(SkillFallback.HARD, skill.fallback)
        assertEquals("device-1", skill.deviceId)
        assertEquals(listOf("com.android.settings", "com.example.pay"), skill.denyPackages)
        assertEquals(1, skill.params.size)
        assertEquals("times", skill.params[0].name)
        assertEquals(2, skill.actions.size)
        assertEquals("settings.get", skill.actions[0].tool)
        assertEquals("captcha", skill.actions[1].tool)
        assertEquals("json_path_exists", skill.endValidator?.type)
        assertEquals("当前电量 {{steps.0.data.battery.percentage}}%", skill.responseTemplate)
        assertTrue(skill.isDeterministic)
    }

    @Test
    fun `validator proves end state instead of trusting tool success`() {
        val good = listOf(
            ToolResult.success(buildJsonObject {
                putJsonObject("battery") { put("percentage", 85) }
            })
        )
        val failed = listOf(ToolResult.error("boom"))
        val pathValidator = EndStateValidator(type = "json_path_exists", step = 0, path = "battery.percentage")
        assertTrue(SkillValidator.validate(pathValidator, good).passed)
        assertFalse(SkillValidator.validate(pathValidator, failed).passed)
        assertFalse(SkillValidator.validate(pathValidator, emptyList()).passed)

        val eq = EndStateValidator(type = "field_equals", step = 0, path = "battery.percentage", value = "85")
        assertTrue(SkillValidator.validate(eq, good).passed)
        assertFalse(SkillValidator.validate(eq.copy(value = "80"), good).passed)

        val contains = EndStateValidator(type = "result_contains", step = 0, text = "85")
        assertTrue(SkillValidator.validate(contains, good).passed)

        val all = EndStateValidator(type = "all_success")
        assertTrue(SkillValidator.validate(all, good).passed)
        assertFalse(SkillValidator.validate(all, failed).passed)

        // 缺少 validator 或未知 validator 均 fail-closed
        assertFalse(SkillValidator.validate(null, good).passed)
        assertFalse(SkillValidator.validate(EndStateValidator(type = "mystery"), good).passed)
    }

    @Test
    fun `execution policy enforces device binding and package blacklist fail closed`() {
        assertNull(SkillExecutionPolicy.checkDevice(null, "dev-a"))
        assertNull(SkillExecutionPolicy.checkDevice("dev-a", "dev-a"))
        assertNotNull(SkillExecutionPolicy.checkDevice("dev-a", "dev-b"))
        assertNotNull(SkillExecutionPolicy.checkDevice("dev-a", null))

        assertNull(SkillExecutionPolicy.checkPackages(emptyList(), emptyList(), null))
        assertNotNull(SkillExecutionPolicy.checkPackages(emptyList(), listOf("com.pay"), null))
        assertNotNull(SkillExecutionPolicy.checkPackages(emptyList(), listOf("com.pay"), "com.pay"))
        assertNull(SkillExecutionPolicy.checkPackages(emptyList(), listOf("com.pay"), "com.chat"))
        assertNotNull(SkillExecutionPolicy.checkPackages(listOf("com.chat"), emptyList(), "com.other"))
        assertNull(SkillExecutionPolicy.checkPackages(listOf("com.chat"), emptyList(), "com.chat"))
    }
}
