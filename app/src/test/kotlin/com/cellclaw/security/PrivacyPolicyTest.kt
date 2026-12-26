package com.cellclaw.security

import com.cellclaw.provider.CompletionRequest
import com.cellclaw.provider.ContentBlock
import com.cellclaw.provider.Message
import com.cellclaw.provider.Role
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyPolicyTest {

    @Test
    fun `local endpoint detection covers loopback and private lan`() {
        assertTrue(LocalEndpoint.isLocal("http://127.0.0.1:11434/v1"))
        assertTrue(LocalEndpoint.isLocal("http://localhost:1234/v1"))
        assertTrue(LocalEndpoint.isLocal("http://192.168.1.20:11434/v1"))
        assertTrue(LocalEndpoint.isLocal("http://10.0.2.2:11434/v1"))
        assertTrue(LocalEndpoint.isLocal("http://172.20.0.5:8000/v1"))
        assertFalse(LocalEndpoint.isLocal("https://api.deepseek.com/v1"))
        assertFalse(LocalEndpoint.isLocal("https://example.com/v1"))
    }

    @Test
    fun `cloud sanitizer redacts system and message blocks before request`() {
        val request = CompletionRequest(
            systemPrompt = "system token=abc123456789",
            messages = listOf(
                Message(
                    Role.USER,
                    listOf(
                        ContentBlock.Text("验证码 123456，手机号 13800138000"),
                        ContentBlock.ToolUse(
                            "id1",
                            "sms.send",
                            buildJsonObject {
                                put("to", "13800138000")
                                put("message", "验证码 123456")
                            }
                        )
                    )
                ),
                Message(
                    Role.USER,
                    listOf(ContentBlock.ToolResult("id1", "api_key=sk-abcdefghijklmnop secret"))
                )
            )
        )
        val sanitized = CloudRequestSanitizer.sanitize(request)
        val serialized = sanitized.toString()
        assertFalse(serialized.contains("123456"))
        assertFalse(serialized.contains("13800138000"))
        assertFalse(serialized.contains("sk-abcdefghijklmnop"))
        assertTrue(serialized.contains("OTP已脱敏"))
        assertTrue(serialized.contains("手机号已脱敏"))
    }

    @Test
    fun `latest turn sensitivity ignores old history`() {
        val oldSensitive = Message.user("我以前的手机号 13800138000")
        val current = Message.user("今天天气怎么样")
        assertFalse(CloudRequestSanitizer.latestTurnContainsSensitive(listOf(oldSensitive, Message.assistant("好的"), current)))
        val nowSensitive = Message.user("我的验证码是 123456")
        assertTrue(CloudRequestSanitizer.latestTurnContainsSensitive(listOf(oldSensitive, Message.assistant("好的"), nowSensitive)))
        assertEquals(1, listOf(current).size)
    }
}
