package com.cellclaw.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SerpApiSearcherTest {

    @Test
    fun `parses organic results and skips non http links`() {
        val body = """
            {
              "search_metadata": {"status": "Success"},
              "organic_results": [
                {"title": "官方活动页", "link": "https://www.example.com/promo", "snippet": "限时特惠 全场五折"},
                {"title": "无链接", "snippet": "ignored"},
                {"title": "非 http", "link": "javascript:alert(1)", "snippet": "ignored"},
                {"title": "新闻", "link": "http://news.example.org/a", "snippet": "库存仅剩"}
              ]
            }
        """.trimIndent()
        val results = SerpApiParser.parse(body)
        assertEquals(2, results.size)
        assertEquals("官方活动页", results[0].title)
        assertEquals("https://www.example.com/promo", results[0].url)
        assertEquals("限时特惠 全场五折", results[0].snippet)
        assertEquals("http://news.example.org/a", results[1].url)
    }

    @Test
    fun `missing organic results yields empty list`() {
        assertTrue(SerpApiParser.parse("""{"search_metadata": {"status": "Success"}}""").isEmpty())
    }

    @Test
    fun `api error and invalid json throw so caller keeps original notification`() {
        val error = runCatching { SerpApiParser.parse("""{"error": "Invalid API key"}""") }
        assertTrue(error.exceptionOrNull() is IOException)
        assertTrue(error.exceptionOrNull()!!.message!!.contains("serpapi_error"))

        val invalid = runCatching { SerpApiParser.parse("<html>not json</html>") }
        assertTrue(invalid.exceptionOrNull() is IOException)
        assertFalse(invalid.isSuccess)
    }
}
