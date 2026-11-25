package com.supernova.brain

import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.Provider
import com.supernova.brain.ai.ProviderPool
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryTest {
    private fun nova(memory: Memory = InMemoryMemory(), ai: LlmBrain? = null) =
        Assistant(contacts = { listOf(Contact("Ammu", "111")) }, ai = ai, memory = memory)

    @Test
    fun remembersWhatYouTellHer() = runTest {
        val memory = InMemoryMemory()
        val nova = nova(memory)
        assertEquals("Got it, I'll remember that.", nova.handle("remember that my office is in Gulshan").speech)
        assertEquals(listOf("My office is in Gulshan"), memory.facts())
        assertTrue("Your office is in Gulshan." in nova.handle("what do you know about me").speech)
    }

    @Test
    fun learnsYourName() = runTest {
        val memory = InMemoryMemory()
        assertEquals("Nice to meet you, Rafi! I'll remember that.", nova(memory).handle("my name is rafi").speech)
        assertEquals("Rafi", Facts.name(memory))
    }

    @Test
    fun callMeIsANameNotACall() = runTest {
        val reply = nova().handle("call me Rafi")
        assertTrue(reply.actions.isEmpty(), reply.toString())
    }

    @Test
    fun aNewerFactReplacesTheOldOne() {
        val memory = InMemoryMemory()
        Facts.remember(memory, "My office is in Gulshan")
        Facts.remember(memory, "my office is in Banani")
        assertEquals(listOf("My office is in Banani"), memory.facts())
    }

    @Test
    fun forgets() = runTest {
        val memory = InMemoryMemory(listOf("My office is in Gulshan", "I ride a Yamaha R15"))
        val nova = nova(memory)
        assertEquals("OK, I've forgotten that.", nova.handle("forget about my office").speech)
        assertEquals(listOf("I ride a Yamaha R15"), memory.facts())
        nova.handle("forget that")
        assertTrue(memory.facts().isEmpty())
    }

    @Test
    fun learnsHowToSayYourName() = runTest {
        val memory = InMemoryMemory(listOf("My name is Rafi"))
        nova(memory).handle("say my name as Raafee")
        assertEquals("Hi Raafee!", Facts.forSpeech(memory, "Hi Rafi!"))
    }

    /** The AI saves facts it notices, while still answering normally. */
    @Test
    fun theAiSavesFactsItNotices() = runTest {
        var prompt = ""
        val transport = object : HttpTransport {
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                prompt = body
                return HttpResponse(200, aiAnswer)
            }
        }
        val memory = InMemoryMemory(listOf("My name is Rafi"))
        val ai = LlmBrain(ProviderPool(listOf(Provider("Groq", "https://groq.test/v1", "m", "k"))), transport)
        val reply = nova(memory, ai).handle("I just got my Yamaha R15 serviced, it rides so smooth")
        assertEquals("Nice, the R15 is a great bike!", reply.speech)
        assertEquals(listOf("My name is Rafi", "I ride a Yamaha R15"), memory.facts())
        assertTrue("My name is Rafi" in prompt, "the AI should be told what Nova knows")
    }

    private val aiAnswer = """{"choices":[{"message":{"role":"assistant","content":"Nice, the R15 is a great bike!",
        "tool_calls":[{"id":"1","type":"function","function":{"name":"remember_fact","arguments":"{\"fact\":\"I ride a Yamaha R15\"}"}}]}}]}"""
}
