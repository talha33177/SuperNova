package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real messages from the ride on 26 Nov 2026. */
class BanglaTextTest {
    @Test
    fun spotsBanglish() {
        listOf(
            "Ami oi anarosh khaichilm oikhane achi",
            "Jacchi. Accha",
            "Lewra game e ahis",
            "Bhai ami jam e atke achi, ektu pore ashchi",
            "tumi kothay?",
        ).forEach { assertTrue(BanglaText.looksBanglish(it), it) }
    }

    @Test
    fun englishStaysEnglish() {
        listOf(
            "Okk",
            "I'm on my way to the office",
            "Have you left yet?",
            "Date: 27/11/2026 Name: Ayan Halder Designation: Robotics Intern",
            "Thanks bhai, see you at the office tomorrow",
            "রবিতে সুপার অফার!", // Bangla script isn't Banglish: it goes straight to the Bangla voice
        ).forEach { assertFalse(BanglaText.looksBanglish(it), it) }
    }

    @Test
    fun splitsBanglaFromEnglish() {
        assertEquals(
            listOf(
                BanglaText.Part("Best_Deal on Messages says:", false),
                BanglaText.Part(" রবিতে সুপার অফার! মাত্র ৪৯৯টাকায় ৫০জিবি", true),
                BanglaText.Part(" + 200 minutes.", false),
            ),
            BanglaText.split("Best_Deal on Messages says: রবিতে সুপার অফার! মাত্র ৪৯৯টাকায় ৫০জিবি + 200 minutes."),
        )
        assertEquals(listOf(BanglaText.Part("Plain English.", false)), BanglaText.split("Plain English."))
        assertEquals(listOf(BanglaText.Part("একদম। আর কিছু", true)), BanglaText.split("একদম। আর কিছু"))
    }

    @Test
    fun hearsAYesBeforeSending() {
        listOf("Yes.", "yes send it", "Okay, send", "Yeah go ahead", "haan pathao", "হ্যাঁ", "ঠিক আছে, পাঠাও", "Sure.")
            .forEach { assertTrue(HeardYes.matches(it), it) }
    }

    @Test
    fun noWaitOrAChangeIsNotAYes() {
        listOf(
            "No.", "wait", "yes but change it to I'm stuck in traffic", "no don't send that", "না", "na thak",
            "", "Uh", "Tell her I'm stuck in jam", "What was the message?",
        ).forEach { assertFalse(HeardYes.matches(it), it) }
    }
}
