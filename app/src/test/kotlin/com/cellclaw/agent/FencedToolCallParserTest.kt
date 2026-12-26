package com.cellclaw.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FencedToolCallParserTest {

    private val known = setOf("settings.get", "sms.read")

    @Test
    fun `parses a single fenced tool call`() {
        val text = """
            ```tool
            {"name":"settings.get","arguments":{"info":"battery"}}
            ```
        """.trimIndent()
        val parsed = FencedToolCallParser.parse(text, known)
        assertEquals("settings.get", parsed?.name)
        assertEquals("battery", parsed?.input?.get("info")?.toString()?.trim('"'))
    }

    @Test
    fun `accepts tool key and stringified args`() {
        val text = "```json\n{\"tool\":\"sms.read\",\"args\":\"{\\\"limit\\\":3}\"}\n```"
        val parsed = FencedToolCallParser.parse(text, known)
        assertEquals("sms.read", parsed?.name)
        assertEquals("3", parsed?.input?.get("limit")?.toString())
    }

    @Test
    fun `rejects prose around fence multiple fences unknown tools and invalid json`() {
        assertNull(FencedToolCallParser.parse("我先查一下\n```tool\n{\"name\":\"settings.get\"}\n```", known))
        assertNull(FencedToolCallParser.parse("```tool\n{\"name\":\"settings.get\"}\n```\n完成", known))
        assertNull(FencedToolCallParser.parse("```tool\n{\"name\":\"settings.get\"}\n```\n```tool\n{\"name\":\"sms.read\"}\n```", known))
        assertNull(FencedToolCallParser.parse("```tool\n{\"name\":\"unknown.tool\"}\n```", known))
        assertNull(FencedToolCallParser.parse("```tool\nnot json\n```", known))
        assertNull(FencedToolCallParser.parse("普通回答", known))
    }
}
