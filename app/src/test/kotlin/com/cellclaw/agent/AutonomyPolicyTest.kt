package com.cellclaw.agent

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AutonomyPolicyTest {

    private lateinit var policy: AutonomyPolicy

    @Before
    fun setup() {
        policy = AutonomyPolicy()
    }

    @Test
    fun `basic read operations default to AUTO`() {
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("contacts.search"))
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("calendar.query"))
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("file.read"))
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("settings.get"))
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("browser.search"))
    }

    @Test
    fun `sensitive reads and automation ask under balanced profile`() {
        for (tool in listOf(
            "sms.read", "phone.log", "notification.listen", "messaging.read",
            "clipboard.read", "location.get", "screen.capture",
            "app.automate", "messaging.open"
        )) {
            assertEquals("$tool 在平衡模式下应询问", ToolApprovalPolicy.ASK, policy.getPolicy(tool))
        }
    }

    @Test
    fun `default profile is balanced not full auto`() {
        // 首次启动 / 恢复失败时不得默认全自动：写操作与敏感读取必须询问
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("sms.send"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("script.exec"))
        policy.restore(emptyMap())
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("sms.send"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("sms.read"))
    }

    @Test
    fun `write operations ask under balanced profile`() {
        policy.applyProfile(PermissionProfile.BALANCED)
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("sms.send"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("phone.call"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("script.exec"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("file.write"))
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("sms.read"))
    }

    @Test
    fun `full auto profile allows everything by default`() {
        policy.applyProfile(PermissionProfile.FULL_AUTO)
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("sms.send"))
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("file.write"))
    }

    @Test
    fun `unknown tools default to ASK`() {
        assertEquals(ToolApprovalPolicy.ASK, policy.getPolicy("unknown.tool"))
    }

    @Test
    fun `can override policy`() {
        policy.setPolicy("sms.send", ToolApprovalPolicy.AUTO)
        assertEquals(ToolApprovalPolicy.AUTO, policy.getPolicy("sms.send"))
    }

    @Test
    fun `can set to DENY`() {
        policy.setPolicy("script.exec", ToolApprovalPolicy.DENY)
        assertEquals(ToolApprovalPolicy.DENY, policy.getPolicy("script.exec"))
    }

    @Test
    fun `allPolicies returns snapshot`() {
        val all = policy.allPolicies()
        assertTrue(all.isNotEmpty())
        assertTrue(all.containsKey("sms.read"))
        assertTrue(all.containsKey("sms.send"))
    }
}
