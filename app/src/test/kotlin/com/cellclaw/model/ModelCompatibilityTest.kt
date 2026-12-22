package com.cellclaw.model

import org.junit.Assert.*
import org.junit.Test

class ModelCompatibilityTest {

    @Test
    fun `claude model under deepseek provider is a mismatch`() {
        val reason = ModelCompatibility.mismatchReason("deepseek", "claude-sonnet-4-6")
        assertNotNull(reason)
        assertTrue(reason!!.contains("Anthropic"))
        assertTrue(reason.contains("DeepSeek"))
    }

    @Test
    fun `matching provider and model is allowed`() {
        assertNull(ModelCompatibility.mismatchReason("deepseek", "deepseek-chat"))
        assertNull(ModelCompatibility.mismatchReason("anthropic", "claude-sonnet-4-6"))
        assertNull(ModelCompatibility.mismatchReason("openai", "gpt-5.2"))
        assertNull(ModelCompatibility.mismatchReason("gemini", "gemini-2.5-flash"))
        assertNull(ModelCompatibility.mismatchReason("qwen", "qwen-plus"))
        assertNull(ModelCompatibility.mismatchReason("kimi", "kimi-k2-0711-preview"))
    }

    @Test
    fun `openrouter and custom allow any model id`() {
        assertNull(ModelCompatibility.mismatchReason("openrouter", "anthropic/claude-sonnet-4.6"))
        assertNull(ModelCompatibility.mismatchReason("openrouter", "gpt-5.2"))
        assertNull(ModelCompatibility.mismatchReason("custom", "claude-sonnet-4-6"))
    }

    @Test
    fun `suggested preset points at the model vendor`() {
        val preset = ModelCompatibility.suggestedPreset("deepseek", "claude-sonnet-4-6")
        assertEquals("anthropic", preset?.type)
        assertNull(ModelCompatibility.suggestedPreset("anthropic", "claude-sonnet-4-6"))
    }

    @Test
    fun `repair replaces mismatched model with provider default and resets test state`() {
        val broken = ModelConfig(
            id = "m1",
            displayName = "主力",
            providerType = "deepseek",
            modelId = "claude-sonnet-4-6",
            baseUrl = "https://api.deepseek.com/v1",
            apiFormat = "openai",
            supportsVision = true,
            tested = true
        )
        val fixed = ModelCompatibility.repair(broken)
        assertEquals("deepseek-chat", fixed.modelId)
        assertEquals("主力", fixed.displayName)
        assertEquals("deepseek", fixed.providerType)
        assertFalse(fixed.tested)
        assertFalse(fixed.supportsVision)
    }

    @Test
    fun `repair leaves compatible model untouched`() {
        val ok = ModelConfig(
            id = "m2",
            providerType = "anthropic",
            modelId = "claude-sonnet-4-6",
            baseUrl = "https://api.anthropic.com/v1",
            apiFormat = "anthropic",
            tested = true
        )
        assertEquals(ok, ModelCompatibility.repair(ok))
    }

    @Test
    fun `resolved model id falls back to provider default`() {
        assertEquals("deepseek-chat", ModelCompatibility.resolvedModelId("deepseek", "claude-sonnet-4-6"))
        assertEquals("deepseek-chat", ModelCompatibility.resolvedModelId("deepseek", ""))
        assertEquals("deepseek-reasoner", ModelCompatibility.resolvedModelId("deepseek", "deepseek-reasoner"))
        assertEquals("my-custom-model", ModelCompatibility.resolvedModelId("custom", "my-custom-model"))
    }
}
