package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WakePhraseTest {
    @Test
    fun heyNovaWithARequest() = assertEquals(WakePhrase.Result(null, "call mom"), WakePhrase.strip("Hey Nova, call mom"))

    @Test
    fun greetingOnly() = assertEquals(WakePhrase.Result("morning", ""), WakePhrase.strip("Good morning Nova"))

    @Test
    fun fullNameAfterAGreeting() = assertEquals(
        WakePhrase.Result("evening", "what's the time"),
        WakePhrase.strip("good evening, SuperNova what's the time"),
    )

    @Test
    fun nameAtTheStart() = assertEquals(WakePhrase.Result(null, "call dad"), WakePhrase.strip("Nova call dad"))

    @Test
    fun nameAtTheEnd() = assertEquals(WakePhrase.Result(null, "call mom"), WakePhrase.strip("call mom, Nova"))

    @Test
    fun noName() = assertNull(WakePhrase.strip("call mom"))

    @Test
    fun wordsThatOnlyContainNova() = assertNull(WakePhrase.strip("play bossa nova jazz songs"))
}
