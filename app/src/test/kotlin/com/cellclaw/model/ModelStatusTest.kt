package com.cellclaw.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelStatusTest {

    private fun status(
        providerType: String = "deepseek",
        hasKey: Boolean = true,
        baseUrlPresent: Boolean = true,
        tested: Boolean = false,
        mismatch: String? = null
    ) = ModelStatus(
        modelId = "test-model",
        providerName = "测试服务商",
        providerShortName = "测试",
        providerType = providerType,
        hasKey = hasKey,
        baseUrlPresent = baseUrlPresent,
        tested = tested,
        legacy = false,
        mismatch = mismatch
    )

    @Test
    fun `preset provider without key is not ready and needs config`() {
        val s = status(hasKey = false)
        assertFalse(s.isReady)
        assertTrue(s.needsConfig)
        assertEquals("未配置密钥", s.stateLabel)
    }

    @Test
    fun `preset provider with key untested is ready for chat but pending`() {
        val s = status(tested = false)
        assertTrue(s.isReady)
        assertFalse(s.needsConfig)
        assertEquals("待验证", s.stateLabel)
    }

    @Test
    fun `tested provider is connected`() {
        val s = status(tested = true)
        assertTrue(s.isReady)
        assertEquals("已连接", s.stateLabel)
    }

    @Test
    fun `custom relay or local model can run without key`() {
        val s = status(providerType = "custom", hasKey = false, tested = false)
        assertTrue(s.isReady)
        assertFalse(s.needsConfig)
        assertEquals("待验证", s.stateLabel)
    }

    @Test
    fun `custom model without base url still needs config`() {
        val s = status(providerType = "custom", hasKey = false, baseUrlPresent = false)
        assertFalse(s.isReady)
        assertTrue(s.needsConfig)
        assertEquals("缺少地址", s.stateLabel)
    }

    @Test
    fun `mismatch is always an error`() {
        val s = status(providerType = "deepseek", mismatch = "模型与服务商不匹配")
        assertFalse(s.isReady)
        assertTrue(s.needsConfig)
        assertEquals("配置不匹配", s.stateLabel)
    }
}
