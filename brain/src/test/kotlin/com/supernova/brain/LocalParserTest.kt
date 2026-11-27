package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals

class LocalParserTest {
    private fun check(input: String, expected: Command?) = assertEquals(expected, LocalParser.parse(input), "\"$input\"")

    @Test
    fun calls() {
        check("call mom", Command.Call("mom"))
        check("Call Rahim Khan.", Command.Call("Rahim Khan"))
        check("please call dad on sim 2", Command.Call("dad", sim = 2))
        check("give Karim a call", Command.Call("Karim"))
        check("make a call to the office", Command.Call("office"))
        check("call my mom", Command.Call("mom"))
        check("call him back", Command.CallBack) // whoever called last (see CallsTest)
        check("call mom on whatsapp", null)
    }

    @Test
    fun music() {
        check("play", Command.Media(MediaAction.PLAY))
        check("play some music", Command.Media(MediaAction.PLAY))
        check("pause the music", Command.Media(MediaAction.PAUSE))
        check("stop", Command.Media(MediaAction.PAUSE))
        check("next song", Command.Media(MediaAction.NEXT))
        check("skip this song", Command.Media(MediaAction.NEXT))
        check("previous song", Command.Media(MediaAction.PREVIOUS))
        check("what's playing", Command.Media(MediaAction.WHAT_IS_PLAYING))
        check("What song is it", Command.Media(MediaAction.WHAT_IS_PLAYING))
        check("play Arijit Singh on Spotify", Command.PlayMusic("Arijit Singh", "Spotify"))
        check("play some relaxing music", Command.PlayMusic("some relaxing music"))
        check("louder", Command.Volume(up = true))
        check("turn the volume down", Command.Volume(up = false))
    }

    @Test
    fun information() {
        check("what time is it", Command.TellTime)
        check("what's the time now", Command.TellTime)
        check("what's the date today", Command.TellDate)
        check("what day is it", Command.TellDate)
        check("what is today's date", Command.TellDate)
        check("what date is it today", Command.TellDate)
        check("which day is today", Command.TellDate)
        check("how much battery is left", Command.TellBattery)
        check("battery", Command.TellBattery)
        check("what's the weather like", Command.Weather())
        check("what's the weather in Dhaka", Command.Weather("Dhaka"))
        check("will it rain today", Command.Weather())
        check("no I am saying what is the weather today", Command.Weather())
        check("weather in Cox's Bazar", Command.Weather("Cox's Bazar"))
    }

    @Test
    fun messages() {
        check("read my messages", Command.ReadMessages)
        check("any new messages", Command.ReadMessages)
        check("reply I'm on my way", Command.Reply("I'm on my way"))
        check("tell her I'll call back later", Command.Reply("I'll call back later"))
        check("text Karim saying running late", Command.SendText("Karim", "running late"))
    }

    @Test
    fun reminders() {
        check("remind me in 20 minutes to buy milk", Command.SetReminder(ReminderTime.InMinutes(20), "buy milk"))
        check("remind me to check the tyres in an hour", Command.SetReminder(ReminderTime.InMinutes(60), "check the tyres"))
        check("remind me in half an hour to stretch", Command.SetReminder(ReminderTime.InMinutes(30), "stretch"))
        check("remind me at 6 p.m. to call mom", Command.SetReminder(ReminderTime.AtClock(6, 0, pm = true), "call mom"))
        check("remind me to buy fuel at 7:30", Command.SetReminder(ReminderTime.AtClock(7, 30), "buy fuel"))
        check("set a timer for 10 minutes", Command.SetTimer(10))
        check("timer for half an hour", Command.SetTimer(30))
        check("start a 5 minute timer", Command.SetTimer(5))
        check("what are my reminders", Command.ListReminders)
        check("do I have any reminders", Command.ListReminders)
        check("cancel my reminders", Command.CancelReminders)
        check("stop the timer", Command.CancelReminders)
    }

    @Test
    fun otherCommands() {
        check("share my location with Rahim Khan", Command.ShareLocation("Rahim Khan"))
        check("take a note: parked on level 3", Command.SaveNote("parked on level 3"))
        check("never mind", Command.Cancel)
    }

    @Test
    fun everythingElseGoesToTheAi() {
        check("what's the capital of Japan", null)
        check("tell me a joke", null)
        check("how far is Chittagong from here", null)
    }
}
