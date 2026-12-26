package com.cellclaw.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointStoreTest {

    @Test
    fun `round trip keeps pending and completed results`() {
        val checkpoint = AgentCheckpoint(
            phase = AgentCheckpoint.PHASE_AWAITING_TOOLS,
            step = 3,
            lastMessageId = 42,
            model = "openai:gpt",
            pending = listOf(CheckpointToolCall("call1", "sms.read", "{\"limit\":5}")),
            completedResults = listOf(CheckpointToolResult("call0", "ok", false))
        )
        val encoded = CheckpointJson.encode(checkpoint)
        val decoded = CheckpointJson.decodeLenient(encoded)
        assertEquals(checkpoint.phase, decoded?.phase)
        assertEquals(3, decoded?.step)
        assertEquals(1, decoded?.pending?.size)
        assertEquals(1, decoded?.completedResults?.size)
        assertEquals("sms.read", decoded?.pending?.first()?.name)
    }

    @Test
    fun `lenient decode tolerates unknown fields and falls back to step only`() {
        val oldVersion = """{"step":7,"phase":"thinking","futureField":{"a":1}}"""
        val decoded = CheckpointJson.decodeLenient(oldVersion)
        assertEquals(7, decoded?.step)
        assertEquals(AgentCheckpoint.PHASE_THINKING, decoded?.phase)

        val brokenWithStep = """{"step":4,"pending":[{"id":"x"  BROKEN"""
        val fallback = CheckpointJson.decodeLenient(brokenWithStep)
        assertNotNull(fallback)
        assertEquals(4, fallback?.step)
        assertTrue(fallback?.pending?.isEmpty() == true)

        assertNull(CheckpointJson.decodeLenient("not json at all"))
        assertNull(CheckpointJson.decodeLenient(""))
    }

    @Test
    fun `only recent results are retained`() {
        val results = (1..50).map { CheckpointToolResult("id$it", "r$it", false) }
        val saved = AgentCheckpoint(completedResults = results).sanitized()
        assertEquals(AgentCheckpoint.MAX_KEPT_RESULTS, saved.completedResults.size)
        assertEquals("id31", saved.completedResults.first().toolUseId)
        assertEquals("id50", saved.completedResults.last().toolUseId)
    }
}
