package com.supernova.brain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LooseParserTest {
    private fun check(input: String, expected: Command?) = assertEquals(expected, LooseParser.parse(input), "\"$input\"")

    @Test
    fun music() {
        check("play music from the top of the track", Command.Media(MediaAction.RESTART))
        check("start this song again", Command.Media(MediaAction.RESTART))
        check("can you play it from the beginning", Command.Media(MediaAction.RESTART))
        check("restart the song", Command.Media(MediaAction.RESTART))
        check("I don't like this song, put another song", Command.Media(MediaAction.NEXT))
        check("can you skip to the next one please", Command.Media(MediaAction.NEXT))
        check("go back to the last song", Command.Media(MediaAction.PREVIOUS))
        check("stop the song for a second", Command.Media(MediaAction.PAUSE))
        check("hold on, pause it", Command.Media(MediaAction.PAUSE))
        check("put on some music for me", Command.Media(MediaAction.PLAY))
        check("I want to listen to some songs", Command.Media(MediaAction.PLAY))
        check("can you continue the music", Command.Media(MediaAction.PLAY))
        check("which song is this", Command.Media(MediaAction.WHAT_IS_PLAYING))
        check("who is singing this song", Command.Media(MediaAction.WHAT_IS_PLAYING))
    }

    @Test
    fun volume() {
        check("make the song a bit louder", Command.Volume(up = true))
        check("I can't hear anything", Command.Volume(up = true))
        check("increase the sound please", Command.Volume(up = true))
        check("it's too loud", Command.Volume(up = false))
        check("bring the volume down a little", Command.Volume(up = false))
    }

    @Test
    fun information() {
        check("hey tell me what's the time now", Command.TellTime)
        check("how much charge do I have", Command.TellBattery)
        check("is it going to rain later", Command.Weather())
        check("what's the weather again", Command.Weather())
        check("how is the weather looking in sylhet today", Command.Weather("Sylhet"))
        check("tell me which day it is", Command.TellDate)
        check("did I get any new messages", Command.ReadMessages)
    }

    @Test
    fun calls() {
        check("I want to call my mom right now", Command.Call("Mom"))
        check("can you quickly ring Rahim Khan for me", Command.Call("Rahim Khan"))
        check("please call him", null)
    }

    @Test
    fun leavesTheRestAlone() {
        check("what's the capital of Japan", null)
        check("tell me a joke", null)
    }

    @Test
    fun novaUsesItWithoutTheAi() = runTest {
        val nova = Assistant(contacts = { listOf(Contact("Mom", "111")) })
        assertEquals(listOf<Command>(Command.Media(MediaAction.RESTART)), nova.handle("play music from the top of the track").actions)
        assertEquals(listOf<Command>(Command.Call("Mom", number = "111")), nova.handle("I want to call my mom right now").actions)
    }
}
