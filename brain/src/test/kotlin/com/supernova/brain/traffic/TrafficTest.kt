package com.supernova.brain.traffic

import com.supernova.brain.Assistant
import com.supernova.brain.Command
import com.supernova.brain.InMemoryMemory
import com.supernova.brain.LocalParser
import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TrafficTest {
    private class FakeWeb(private val answers: Map<String, String>, private val code: Int = 200) : HttpTransport {
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = error("not used")
        override suspend fun get(url: String): HttpResponse =
            HttpResponse(code, answers.entries.first { url.contains(it.key) }.value)
    }

    private val routesJson = """
        {"routes":[
          {"summary":{"lengthInMeters":14000,"travelTimeInSeconds":2100,"trafficDelayInSeconds":600},
           "guidance":{"instructions":[
             {"routeOffsetInMeters":0,"street":"Road 11"},
             {"routeOffsetInMeters":1000,"street":"Airport Road"},
             {"routeOffsetInMeters":12000,"street":"Sector 7 Road"}]}},
          {"summary":{"lengthInMeters":15000,"travelTimeInSeconds":1680,"trafficDelayInSeconds":60},
           "guidance":{"instructions":[
             {"routeOffsetInMeters":0,"street":"Road 11"},
             {"routeOffsetInMeters":800,"street":"Progoti Sarani"},
             {"routeOffsetInMeters":14000,"street":"Sector 7 Road"}]}}
        ]}
    """.trimIndent()

    @Test
    fun comparesRoutesWithTraffic() = runTest {
        val web = FakeWeb(mapOf("calculateRoute" to routesJson))
        val routes = TrafficClient("key", web).routes(23.79, 90.40, Destination("Uttara", 23.87, 90.39))
        assertEquals(listOf("Progoti Sarani", "Airport Road"), routes.map { it.mainRoad })
        assertEquals(
            "Best way to Uttara: about 28 minutes via Progoti Sarani, with light traffic. " +
                "The route via Airport Road takes 7 minutes longer, with heavy traffic, about 10 minutes of delay.",
            TrafficWords.describe("Uttara", routes),
        )
    }

    @Test
    fun findsAPlace() = runTest {
        val web = FakeWeb(mapOf("search/2/" to """{"results":[{"poi":{"name":"Jamuna Future Park"},"position":{"lat":23.81,"lon":90.42}}]}"""))
        assertEquals(Destination("Jamuna Future Park", 23.81, 90.42), TrafficClient("key", web).find("jamuna future park", 23.7, 90.4))
    }

    @Test
    fun aBadKeyIsReported() = runTest {
        assertFailsWith<BadTrafficKey> { TrafficClient("bad", FakeWeb(mapOf("" to "{}"), code = 403)).find("x", 0.0, 0.0) }
    }

    @Test
    fun understandsDirectionsAndTraffic() {
        assertEquals(Command.Navigate("Gulshan 2"), LocalParser.parse("take me to Gulshan 2"))
        assertEquals(Command.Navigate("office"), LocalParser.parse("navigate to the office"))
        assertEquals(Command.Navigate("home"), LocalParser.parse("take me home"))
        assertEquals(Command.Traffic("Uttara"), LocalParser.parse("how's the traffic to Uttara"))
        assertEquals(Command.Traffic("Uttara"), LocalParser.parse("which route is better to Uttara"))
        assertEquals(Command.Traffic("office"), LocalParser.parse("how long will it take to get to the office"))
    }

    @Test
    fun usesWhatNovaKnowsForHomeAndOffice() = runTest {
        val memory = InMemoryMemory(listOf("My office is in Gulshan 2", "I live in Mirpur 10"))
        val nova = Assistant(contacts = { emptyList() }, memory = memory)
        assertEquals(listOf<Command>(Command.Navigate("Gulshan 2")), nova.handle("take me to the office").actions)
        assertEquals(listOf<Command>(Command.Navigate("Mirpur 10")), nova.handle("take me home").actions)
        assertEquals(listOf<Command>(Command.Traffic("Gulshan 2")), nova.handle("how's the traffic to the office").actions)
    }

    @Test
    fun offersDirectionsAfterATrafficReport() = runTest {
        val nova = Assistant(contacts = { emptyList() })
        nova.offerToNavigate("Uttara")
        val reply = nova.handle("yes")
        assertEquals(listOf<Command>(Command.Navigate("Uttara")), reply.actions)
        assertTrue(reply.endsConversation)
    }
}
