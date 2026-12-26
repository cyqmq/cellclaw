package com.cellclaw.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BaseUrlPolicyTest {

    @Test
    fun `preset providers require https`() {
        assertNotNull(BaseUrlPolicy.validate("deepseek", "http://api.deepseek.com/v1"))
        assertNull(BaseUrlPolicy.validate("deepseek", "https://api.deepseek.com/v1"))
    }

    @Test
    fun `custom provider may use local http for ollama`() {
        assertNull(BaseUrlPolicy.validate("custom", "http://127.0.0.1:11434/v1"))
        assertNull(BaseUrlPolicy.validate("custom", "https://relay.example.com/v1"))
    }

    @Test
    fun `non http schemes are rejected even for custom`() {
        for (url in listOf(
            "file:///etc/passwd",
            "javascript:alert(1)",
            "content://secret",
            "ftp://example.com/x",
            "not a url"
        )) {
            assertNotNull("$url 应被拒绝", BaseUrlPolicy.validate("custom", url))
        }
    }

    @Test
    fun `blank url is rejected`() {
        assertEquals("请填写 API 地址", BaseUrlPolicy.validate("custom", "  "))
    }
}
