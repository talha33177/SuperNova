package com.supernova.brain

import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.Provider
import com.supernova.brain.ai.ProviderPool
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Updating Nova's memory by chatting with her, and her remembering earlier conversations. */
class ChatMemoryTest {
    private var prompt = ""

    private fun ai(answer: String) = LlmBrain(
        ProviderPool(listOf(Provider("Groq", "https://groq.test/v1", "m", "k"))),
        object : HttpTransport {
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                prompt = body
                return HttpResponse(200, answer)
            }
        },
    )

    private fun answer(speech: String, vararg tools: Pair<String, String>): String {
        val calls = tools.mapIndexed { i, (name, fact) ->
            """{"id":"$i","type":"function","function":{"name":"$name","arguments":"{\"fact\":\"$fact\"}"}}"""
        }
        return """{"choices":[{"message":{"role":"assistant","content":"$speech","tool_calls":[${calls.joinToString(",")}]}}]}"""
    }

    @Test
    fun aCorrectionReplacesTheOldFactAndKeepsTheRest() = runTest {
        val memory = InMemoryMemory(listOf("My name is Talha", "My office usually ends at 6 PM", "My office is in Gulshan"))
        val ai = ai(
            answer(
                "Got it, 6:30 from now on!",
                "forget_fact" to "My office usually ends at 6 PM.",
                "remember_fact" to "My office usually ends at 6:30 PM",
            ),
        )
        val nova = Assistant(contacts = { emptyList() }, ai = ai, memory = memory)
        val reply = nova.handle("my office ends at 6:30 now, not 6")
        assertEquals("Got it, 6:30 from now on!", reply.speech)
        assertEquals(listOf("My name is Talha", "My office is in Gulshan", "My office usually ends at 6:30 PM"), memory.facts())
    }

    @Test
    fun forgetsOnlyTheFactItMeans() {
        val memory = InMemoryMemory(listOf("My office is in Gulshan", "My office usually ends at 6 PM"))
        assertEquals("My office usually ends at 6 PM", Facts.forgetOne(memory, "office ends at 6"))
        assertEquals(listOf("My office is in Gulshan"), memory.facts())
        assertNull(Facts.forgetOne(memory, "My bike is a Pulsar"), "nothing like it is saved")
        assertEquals(listOf("My office is in Gulshan"), memory.facts())
    }

    @Test
    fun theAiIsToldAboutEarlierConversations() = runTest {
        val earlier = listOf(
            "[Wed 26 Nov 18:28] User: What? How can that be possible?",
            "[Wed 26 Nov 18:28] Nova: Honey has very low moisture and is highly acidic.",
        )
        val nova = Assistant(contacts = { emptyList() }, ai = ai(answer("We talked about honey!")), earlierConversation = { earlier })
        assertEquals("We talked about honey!", nova.handle("what did we talk about yesterday?").speech)
        assertTrue("Your earlier conversations with the user" in prompt, "the AI should get the earlier conversation")
        assertTrue("Honey has very low moisture" in prompt)
    }

    @Test
    fun noEarlierConversationNoExtraText() {
        val text = Nova.systemPrompt(java.time.LocalDateTime.of(2026, 11, 27, 9, 0), listOf("My name is Talha"))
        assertTrue("earlier conversations" !in text)
    }
}
