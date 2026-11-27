package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The real answers from the helmet tests on 25 Nov 2026. */
class LanguageGuardTest {
    @Test
    fun englishAndBanglaAreAllowed() {
        listOf(
            "I'm doing great, thanks for asking! How are you doing today?",
            "Sorry, say that again?",
            "The time right now is nine fifty-six PM.",
            "Got it, I'll remember that Ammu means mom in Bengali.",
            "হ্যাঁ, আমি বাংলা বলতে পারি! বলুন আপনাকে কীভাবে সাহায্য করতে পারি?",
            "Starting directions to Gulshan 1 in Google Maps.",
            "Que sera, sera is a famous song.", // one foreign word inside English is fine
            // 26 Nov 2026: Bangla's full stop "।" is in the Devanagari block; this answer was wrongly stopped.
            "একদম। আর কিছু",
            "প্রমোশনাল এসমএস না চাইলে *৭# ডায়াল করে চালু করুন ডু নট ডিসটার্ব সেবা।",
        ).forEach { assertTrue(LanguageGuard.allowed(it), it) }
    }

    @Test
    fun otherLanguagesAreStopped() {
        listOf(
            "¡Hola! Es un gusto",
            "Un destino es el lugar al que te diriges o el punto final de tu viaje.",
            "Perdona, no te he entendido bien. ¿Podrías repetirlo?",
            "Ja, manche Tage ziehen sich wirklich, aber vielleicht passiert ja noch etwas Spannendes heute.",
            "तुम ही अमर, हमको कॉल दो।",
            "Hola",
        ).forEach { assertFalse(LanguageGuard.allowed(it), it) }
    }
}
