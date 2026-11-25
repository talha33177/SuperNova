package com.supernova.brain.ai

import com.supernova.brain.Command
import com.supernova.brain.MediaAction
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LlmBrainTest {
    private val groq = Provider("Groq", "https://groq.test/v1", "model-a", "key-a")
    private val gemini = Provider("Gemini", "https://gemini.test/v1", "model-b", "key-b")
    private val question = listOf(ChatMessage("user", "call mom and play some music"))

    /** Answers each request with the next canned response (or throws it, for network errors). */
    private class FakeTransport(vararg responses: Any) : HttpTransport {
        private val queue = ArrayDeque(responses.toList())
        val urls = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
            urls += url
            bodies += body
            return when (val next = queue.removeFirst()) {
                is HttpResponse -> next
                is IOException -> throw next
                else -> error("unexpected fake response")
            }
        }
    }

    private val toolCalls = HttpResponse(
        200,
        """
        {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[
          {"id":"1","type":"function","function":{"name":"call_contact","arguments":"{\"name\":\"mom\"}"}},
          {"id":"2","type":"function","function":{"name":"media_control","arguments":"{\"action\":\"play\"}"}}
        ]}}]}
        """.trimIndent(),
    )

    private val textAnswer = HttpResponse(
        200,
        """{"choices":[{"message":{"role":"assistant","content":"**Tokyo** is the capital of Japan."}}]}""",
    )

    @Test
    fun turnsToolCallsIntoPhoneCommands() = runTest {
        val transport = FakeTransport(toolCalls)
        val answer = LlmBrain(ProviderPool(listOf(groq)), transport).ask(question, "system")
        assertEquals(listOf(Command.Call("mom"), Command.Media(MediaAction.PLAY)), answer.commands)
        assertTrue("\"call_contact\"" in transport.bodies.single(), "the request should list Nova's tools")
        assertEquals("https://groq.test/v1/chat/completions", transport.urls.single())
    }

    @Test
    fun dropsARefusalTackedOntoARealAnswer() = runTest {
        val mixed = HttpResponse(
            200,
            """{"choices":[{"message":{"role":"assistant","content":"Find the valve stem and remove the wheel.Sorry, I can’t help with that."}}]}""",
        )
        val answer = LlmBrain(ProviderPool(listOf(groq)), FakeTransport(mixed)).ask(question, "system")
        assertEquals("Find the valve stem and remove the wheel.", answer.speech)
    }

    @Test
    fun keepsARefusalOnItsOwn() = runTest {
        val refusal = HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":"Sorry, I can't help with that."}}]}""")
        val answer = LlmBrain(ProviderPool(listOf(groq)), FakeTransport(refusal)).ask(question, "system")
        assertEquals("Sorry, I can't help with that.", answer.speech)
    }

    @Test
    fun plainAnswerBecomesSpeechWithoutMarkdown() = runTest {
        val answer = LlmBrain(ProviderPool(listOf(groq)), FakeTransport(textAnswer)).ask(question, "system")
        assertEquals("Tokyo is the capital of Japan.", answer.speech)
        assertTrue(answer.commands.isEmpty())
    }

    @Test
    fun switchesServiceWhenTheFreeLimitIsReached() = runTest {
        val transport = FakeTransport(HttpResponse(429, "rate limited"), textAnswer, textAnswer)
        val brain = LlmBrain(ProviderPool(listOf(groq, gemini)), transport)
        assertEquals(gemini, brain.ask(question, "system").provider)
        assertEquals(gemini, brain.takeAnsweredBy())
        assertTrue(brain.takeProblems().single().contains("free limit"))
        // Groq is now resting, so the next question goes straight to Gemini.
        brain.ask(question, "system")
        assertEquals(listOf("groq", "gemini", "gemini"), transport.urls.map { it.substringAfter("//").substringBefore(".") })
    }

    @Test
    fun skipsAKeyThatIsNotAccepted() = runTest {
        val brain = LlmBrain(ProviderPool(listOf(groq, gemini)), FakeTransport(HttpResponse(401, "bad key"), textAnswer))
        assertEquals(gemini, brain.ask(question, "system").provider)
        assertTrue(brain.takeProblems().single().contains("key not accepted"))
    }

    @Test
    fun movesOnAfterANetworkProblem() = runTest {
        val brain = LlmBrain(ProviderPool(listOf(groq, gemini)), FakeTransport(IOException("no signal"), textAnswer))
        assertEquals(gemini, brain.ask(question, "system").provider)
    }

    @Test
    fun givesUpWhenEveryServiceFails() = runTest {
        val brain = LlmBrain(
            ProviderPool(listOf(groq, gemini)),
            FakeTransport(HttpResponse(429, "limit"), HttpResponse(503, "down")),
        )
        assertIs<NoAiAvailable>(runCatching { brain.ask(question, "system") }.exceptionOrNull())
    }
}
