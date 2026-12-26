package com.cellclaw.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactionTest {

    @Test
    fun `redacts otp card phone api key and pin`() {
        val raw = "验证码 123456，银行卡 4111 1111 1111 1111，手机号 13800138000，api_key=sk-abcdefghijklmnop，密码是 889900，PIN:4321"
        val redacted = Redaction.redact(raw)
        assertFalse(redacted.contains("123456"))
        assertFalse(redacted.contains("4111"))
        assertFalse(redacted.contains("13800138000"))
        assertFalse(redacted.contains("sk-abcdefghijklmnop"))
        assertFalse(redacted.contains("889900"))
        assertFalse(redacted.contains("4321"))
        assertTrue(redacted.contains("OTP已脱敏"))
        assertTrue(redacted.contains("卡号已脱敏"))
        assertTrue(redacted.contains("手机号已脱敏"))
        assertTrue(redacted.contains("密钥已脱敏"))
        assertTrue(redacted.contains("密码已脱敏"))
        assertTrue(redacted.contains("PIN已脱敏"))
    }

    @Test
    fun `normal text and non luhn number stay unchanged`() {
        val raw = "明天下午三点开会，订单号 123456789012345678"
        assertEquals(raw, Redaction.redact(raw))
        assertTrue(Redaction.redact("Bearer abcdefghijklmnop").contains("密钥已脱敏"))
        assertTrue(Redaction.redact("token: xyz12345678").contains("密钥已脱敏"))
    }

    @Test
    fun `empty string stays empty`() {
        assertEquals("", Redaction.redact(""))
    }
}
