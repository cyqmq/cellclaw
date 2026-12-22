package com.cellclaw.provider

import org.junit.Assert.*
import org.junit.Test

class ProviderManagerTest {

    @Test
    fun `all three providers implement Provider`() {
        val anthropic: Provider = AnthropicProvider()
        val openai: Provider = OpenAIProvider()
        val gemini: Provider = GeminiProvider()

        assertEquals("anthropic", anthropic.name)
        assertEquals("openai", openai.name)
        assertEquals("gemini", gemini.name)
    }

    @Test
    fun `anthropic defaults`() {
        assertTrue(AnthropicProvider.DEFAULT_MODEL.isNotBlank())
        assertTrue(AnthropicProvider.API_URL.contains("anthropic.com"))
    }

    @Test
    fun `openai defaults`() {
        assertTrue(OpenAIProvider.DEFAULT_MODEL.isNotBlank())
        assertTrue(OpenAIProvider.DEFAULT_BASE_URL.contains("openai.com"))
    }

    @Test
    fun `gemini defaults`() {
        assertTrue(GeminiProvider.DEFAULT_MODEL.isNotBlank())
        assertTrue(GeminiProvider.API_URL.contains("googleapis.com"))
    }

    @Test
    fun `provider info data class`() {
        val info = ProviderInfo("anthropic", "Anthropic (Claude)", "claude-sonnet-4-20250514", true)
        assertEquals("anthropic", info.type)
        assertEquals("Anthropic (Claude)", info.displayName)
        assertTrue(info.hasKey)
    }

    @Test
    fun `provider info without key`() {
        val info = ProviderInfo("openai", "OpenAI (GPT)", "gpt-4o", false)
        assertFalse(info.hasKey)
    }
}
