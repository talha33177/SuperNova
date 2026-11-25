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

/** Problems found on the first real helmet ride. */
class RideFixesTest {
    private fun nova(memory: Memory = InMemoryMemory(), ai: LlmBrain? = null) =
        Assistant(contacts = { emptyList() }, memory = memory, ai = ai)

    @Test
    fun learnsTheNameFromIAmTalha() = runTest {
        val memory = InMemoryMemory()
        val nova = nova(memory)
        assertEquals("Nice to meet you, Talha! I'll remember that.", nova.handle("I am Talha").speech)
        assertEquals("You're Talha!", nova.handle("what is my name").speech)
        assertEquals("You're Talha!", nova.handle("can you tell me my name").speech)
    }

    @Test
    fun aSpelledNameWorks() = runTest {
        val memory = InMemoryMemory()
        nova(memory).handle("I'm Talha t a l h a")
        assertEquals("Talha", Facts.name(memory))
    }

    @Test
    fun asksForTheNameWhenItDoesNotKnowIt() = runTest {
        val memory = InMemoryMemory()
        val nova = nova(memory)
        val question = nova.handle("what's my name")
        assertTrue(question.expectsAnswer, question.speech)
        nova.handle("Talha t a l h a")
        assertEquals("Talha", Facts.name(memory))
    }

    @Test
    fun feelingsAreNotNames() = runTest {
        val memory = InMemoryMemory()
        nova(memory).handle("I am tired")
        assertEquals(null, Facts.name(memory))
    }

    @Test
    fun misheardHeyNovaIsStillHerName() {
        assertEquals("what's up", WakePhrase.strip("Lenovo what's up")?.rest)
        assertEquals("how are you", WakePhrase.strip("Renuka how are you")?.rest)
        assertEquals("play music", WakePhrase.strip("Hey Innova play music")?.rest)
    }

    /** On the ride, the AI only saved a fact and said nothing, so Nova kept saying "I'll remember that". */
    @Test
    fun whenTheAiOnlySavesAFactNovaStillAnswers() = runTest {
        val answers = ArrayDeque(
            listOf(
                """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"1","type":"function",
                    "function":{"name":"remember_fact","arguments":"{\"fact\":\"I ride a Yamaha R15\"}"}}]}}]}""",
                """{"choices":[{"message":{"role":"assistant","content":"Nice, the R15 is a great bike!"}}]}""",
            ),
        )
        val bodies = mutableListOf<String>()
        val transport = object : HttpTransport {
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
                bodies += body
                return HttpResponse(200, answers.removeFirst())
            }
        }
        val ai = LlmBrain(ProviderPool(listOf(Provider("Groq", "https://groq.test/v1", "m", "k"))), transport)
        val memory = InMemoryMemory()
        val reply = nova(memory, ai).handle("I just got my Yamaha R15 serviced")
        assertEquals("Nice, the R15 is a great bike!", reply.speech)
        assertEquals(listOf("I ride a Yamaha R15"), memory.facts())
        assertTrue("\"tools\"" !in bodies[1], "the second request asks for words only")
    }
}
