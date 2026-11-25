package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ContactMatcherTest {
    private val mom = Contact("Mom", "1")
    private val dad = Contact("Dad", "2")
    private val rahimUddin = Contact("Rahim Uddin", "3")
    private val rahimKhan = Contact("Rahim Khan", "4")
    private val karim = Contact("Karim", "5")
    private val office = Contact("Office", "6")
    private val matcher = ContactMatcher(listOf(mom, dad, rahimUddin, rahimKhan, karim, office))

    @Test
    fun fullName() = assertEquals(ContactMatch.One(rahimKhan), matcher.find("rahim khan"))

    @Test
    fun firstNameSharedByTwoContacts() {
        val match = assertIs<ContactMatch.Several>(matcher.find("Rahim"))
        assertEquals(setOf(rahimUddin, rahimKhan), match.contacts.toSet())
    }

    @Test
    fun spellingVariantFromSpeechRecognition() = assertEquals(ContactMatch.One(karim), matcher.find("Kareem"))

    @Test
    fun spellingVariantOfASharedFirstName() {
        val match = assertIs<ContactMatch.Several>(matcher.find("Raheem"))
        assertEquals(setOf(rahimUddin, rahimKhan), match.contacts.toSet())
    }

    @Test
    fun familyWord() = assertEquals(ContactMatch.One(mom), matcher.find("ammu"))

    @Test
    fun lastNameOnly() = assertEquals(ContactMatch.One(rahimKhan), ContactMatcher(listOf(rahimUddin, rahimKhan)).find("Khan"))

    @Test
    fun unknownName() = assertEquals(ContactMatch.None, matcher.find("John"))

    @Test
    fun exactFirstNameBeatsASimilarLongerOne() {
        val sami = Contact("Sami Office", "7")
        val samir = Contact("Samir Khan", "8")
        assertEquals(ContactMatch.One(sami), ContactMatcher(listOf(sami, samir)).find("Sami"))
    }

    @Test
    fun twoPartsOfALongerName() {
        val full = Contact("Md Rahim Uddin", "9")
        assertEquals(ContactMatch.One(full), ContactMatcher(listOf(full, rahimKhan)).find("Rahim Uddin"))
    }
}
