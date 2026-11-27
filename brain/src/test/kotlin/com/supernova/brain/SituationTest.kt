package com.supernova.brain

import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.Provider
import com.supernova.brain.ai.ProviderPool
import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Nova's answers fit where you are: short on the road, a little more at the phone, fuller when you type. */
class SituationTest {
    private val now = LocalDateTime.of(2026, 11, 28, 10, 0)

    @Test
    fun onTheGoSheKeepsItToOneSentence() {
        val p = Nova.systemPrompt(now, situation = Situation.ON_THE_GO)
        assertTrue("ONE short sentence" in p && "safety first" in p, p)
        assertTrue("hmm, let me see" in p)
    }

    @Test
    fun atThePhoneSheCanSayALittleMore() {
        val p = Nova.systemPrompt(now, situation = Situation.AT_THE_PHONE)
        assertTrue("One to three sentences" in p && "spoken aloud" in p, p)
        assertFalse("ONE short sentence" in p)
    }

    @Test
    fun typingGetsAWrittenAnswer() {
        val p = Nova.systemPrompt(now, situation = Situation.TYPED)
        assertTrue("answer in writing" in p, p)
        assertFalse("hmm, let me see" in p, "nothing was said aloud first")
    }

    @Test
    fun theSameCharacterEverywhere() {
        for (s in Situation.entries) {
            val p = Nova.systemPrompt(now, situation = s)
            assertTrue("Think JARVIS, but" in p && "Never stiff or robotic" in p, p)
            // The situation's lines sit flush with the rest (no leftover indentation from the template).
            assertTrue(p.lines().none { it.startsWith("    Right now") || it.startsWith("    - ") }, p)
        }
    }

    /** Remembers the instructions the AI was given. */
    private class Capture : HttpTransport {
        val bodies = mutableListOf<String>()
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResponse {
            bodies += body
            return HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":"Sure thing."}}]}""")
        }
        override suspend fun get(url: String) = error("not used")
    }

    @Test
    fun theAssistantTellsTheAIWhereYouAre() = runTest {
        val web = Capture()
        val ai = LlmBrain(ProviderPool(listOf(Provider("Groq", "https://groq.test/v1", "m", "k"))), web)
        Assistant(contacts = { emptyList() }, ai = ai, clock = { now }, onTheGo = { false }).handle("tell me about black holes", typed = true)
        assertTrue("answer in writing" in web.bodies.last(), "typed")
        Assistant(contacts = { emptyList() }, ai = ai, clock = { now }, onTheGo = { true }).handle("tell me about black holes")
        assertTrue("ONE short sentence" in web.bodies.last(), "on the go")
        Assistant(contacts = { emptyList() }, ai = ai, clock = { now }, onTheGo = { false }).handle("tell me about black holes")
        assertTrue("One to three sentences" in web.bodies.last(), "at the phone")
    }
}
