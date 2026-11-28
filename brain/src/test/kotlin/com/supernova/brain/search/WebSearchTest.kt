package com.supernova.brain.search

import com.supernova.brain.Command
import com.supernova.brain.LocalParser
import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.Tools
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Search the web for …", and any question only the web can answer (asked for on 28 Nov 2026). */
class WebSearchTest {
    private val today = LocalDate.of(2026, 11, 28)

    private class FakeGroq(private val code: Int, private val reply: String) : HttpTransport {
        var url = ""
        var headers = emptyMap<String, String>()
        var body = ""
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
            this.url = url
            this.headers = headers
            this.body = body
            return HttpResponse(code, reply)
        }
    }

    private fun groqReply(content: String) =
        """{"choices":[{"index":0,"message":{"role":"assistant","content":${JsonPrimitive(content)}},"finish_reason":"stop"}]}"""

    @Test
    fun asksGroqsBrowserSearchAndReadsTheAnswerAloud() = runTest {
        val groq = FakeGroq(
            200,
            groqReply("**Argentina** won the 2022 World Cup【1†L3-L5】, beating France on penalties (https://www.fifa.com/en).\n\n- Final: 18 December 2022"),
        )
        val result = WebSearch(groq).answer("who won the last world cup", "gsk_test", today, "Bangladesh")
        assertEquals(WebSearch.Result.Found("Argentina won the 2022 World Cup, beating France on penalties. Final: 18 December 2022"), result)
        assertEquals("https://api.groq.com/openai/v1/chat/completions", groq.url)
        assertEquals("Bearer gsk_test", groq.headers["Authorization"])
        val sent = Json.parseToJsonElement(groq.body).jsonObject
        assertEquals("openai/gpt-oss-120b", sent["model"]?.jsonPrimitive?.content)
        assertEquals("browser_search", sent["tools"]!!.jsonArray.single().jsonObject["type"]?.jsonPrimitive?.content)
        val system = sent["messages"]!!.jsonArray.first().jsonObject["content"]!!.jsonPrimitive.content
        assertTrue("Saturday 28 November 2026" in system && "Bangladesh" in system, system)
        assertEquals("who won the last world cup", sent["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun saysPlainlyWhatWentWrong() = runTest {
        assertEquals(WebSearch.Result.Failed(WebSearch.NO_KEY, "no Groq key"), WebSearch(FakeGroq(200, "")).answer("x", null, today))
        val busy = WebSearch(FakeGroq(429, "rate limit")).answer("x", "k", today) as WebSearch.Result.Failed
        assertTrue("busy" in busy.say, busy.say)
        val badKey = WebSearch(FakeGroq(401, "invalid")).answer("x", "k", today) as WebSearch.Result.Failed
        assertTrue("Groq key" in badKey.say, badKey.say)
        val empty = WebSearch(FakeGroq(200, groqReply("   "))).answer("x", "k", today)
        assertTrue(empty is WebSearch.Result.Failed, "$empty")
    }

    @Test
    fun aLongAnswerIsCutAtASentence() {
        val long = "This is one sentence about the news. ".repeat(30)
        val spoken = WebSearch.forSpeech(long)
        assertTrue(spoken.length <= 600 && spoken.endsWith("news."), spoken)
    }

    @Test
    fun understandsSearchRequests() {
        fun check(said: String, expected: Command) = assertEquals(expected, LocalParser.parse(said), said)
        check("search for the latest cricket score", Command.WebSearch("the latest cricket score"))
        check("Google who won the match yesterday", Command.WebSearch("who won the match yesterday"))
        check("look up the opening hours of Bashundhara City", Command.WebSearch("the opening hours of Bashundhara City"))
        check("search the web for petrol price in Bangladesh", Command.WebSearch("petrol price in Bangladesh"))
        check("can you search online for the BPL schedule", Command.WebSearch("the BPL schedule"))
        // Something Nova can answer herself stays hers.
        check("look up the weather in Dhaka", Command.Weather("Dhaka"))
        // The AI can search for any question it can't answer.
        assertEquals(
            Command.WebSearch("Dhaka metro timings"),
            Tools.toCommand("web_search", buildJsonObject { put("query", JsonPrimitive("Dhaka metro timings")) }),
        )
    }
}
