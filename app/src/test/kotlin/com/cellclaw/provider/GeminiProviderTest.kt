package com.cellclaw.provider

import org.junit.Assert.*
import org.junit.Test

class GeminiProviderTest {

    @Test
    fun `name is gemini`() {
        val provider = GeminiProvider()
        assertEquals("gemini", provider.name)
    }

    @Test
    fun `default model is set`() {
        assertTrue(GeminiProvider.DEFAULT_MODEL.contains("gemini"))
    }

    @Test
    fun `api url is correct`() {
        assertTrue(GeminiProvider.API_URL.contains("generativelanguage.googleapis.com"))
    }

    @Test
    fun `implements Provider interface`() {
        val provider: Provider = GeminiProvider()
        assertEquals("gemini", provider.name)
    }
}
