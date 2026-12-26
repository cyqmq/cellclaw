package com.cellclaw.memory

import com.cellclaw.provider.ContentBlock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageBlocksSerializationTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `tool use and tool result blocks survive round trip`() {
        val blocks = listOf(
            ContentBlock.Text("我来查一下"),
            ContentBlock.ToolUse("call_1", "sms.read", buildJsonObject { put("limit", 5) }),
            ContentBlock.ToolResult("call_1", "{\"count\":2}", isError = false)
        )
        val raw = json.encodeToString(ListSerializer(ContentBlock.serializer()), blocks)
        val decoded = json.decodeFromString(ListSerializer(ContentBlock.serializer()), raw)
        assertEquals(blocks, decoded)
        assertTrue(decoded.any { it is ContentBlock.ToolUse && it.name == "sms.read" })
        assertTrue(decoded.any { it is ContentBlock.ToolResult && it.toolUseId == "call_1" })
    }
}
