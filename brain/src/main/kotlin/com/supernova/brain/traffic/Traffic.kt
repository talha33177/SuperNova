package com.supernova.brain.traffic

import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.OkHttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

data class Destination(val name: String, val latitude: Double, val longitude: Double)

/** One way to get there: total time and traffic delay in seconds, and the main road it uses. */
data class Route(val seconds: Int, val delaySeconds: Int, val meters: Int, val mainRoad: String?)

/**
 * Live traffic from TomTom (free daily allowance with a free key from developer.tomtom.com).
 * Finds the place, then up to 3 motorbike routes with today's traffic.
 */
class TrafficClient(private val key: String, private val http: HttpTransport = OkHttpTransport()) {
    /** Why the last request gave nothing (for the log), or null. */
    var lastProblem: String? = null
        private set

    /**
     * Finds [place], preferring results near where you are. Areas and addresses first ("Gulshan 1"
     * is an area, not a shop called "Hostel 1"), then any place, like a shopping mall.
     */
    suspend fun find(place: String, nearLat: Double, nearLon: Double): Destination? {
        val q = URLEncoder.encode(place, "UTF-8").replace("+", "%20")
        val near = "lat=$nearLat&lon=$nearLon&radius=100000"
        val first = firstResult("https://api.tomtom.com/search/2/geocode/$q.json?key=$key&limit=1&$near")
            ?: firstResult("https://api.tomtom.com/search/2/search/$q.json?key=$key&limit=1&$near")
            ?: return null.also { if (lastProblem == null) lastProblem = "TomTom found no place called \"$place\" near you" }
        val position = first["position"] as? JsonObject ?: return null
        val lat = position.number("lat") ?: return null
        val lon = position.number("lon") ?: return null
        val poi = (first["poi"] as? JsonObject)?.text("name")
        val address = (first["address"] as? JsonObject)?.let { it.text("municipalitySubdivision") ?: it.text("freeformAddress") }
        return Destination(poi ?: address ?: place, lat, lon)
    }

    private suspend fun firstResult(url: String): JsonObject? =
        (getJson(url)?.get("results") as? JsonArray)?.firstOrNull() as? JsonObject

    /** Routes from (fromLat, fromLon) to [to], fastest first: by motorbike, or by car where TomTom has no motorbike routes. */
    suspend fun routes(fromLat: Double, fromLon: Double, to: Destination): List<Route> =
        routesBy("motorcycle", fromLat, fromLon, to).ifEmpty { routesBy("car", fromLat, fromLon, to) }

    private suspend fun routesBy(mode: String, fromLat: Double, fromLon: Double, to: Destination): List<Route> {
        val points = String.format(Locale.US, "%.6f,%.6f:%.6f,%.6f", fromLat, fromLon, to.latitude, to.longitude)
        val url = "https://api.tomtom.com/routing/1/calculateRoute/$points/json?key=$key" +
            "&traffic=true&travelMode=$mode&routeType=fastest&maxAlternatives=2&departAt=now&instructionsType=text"
        val routes = getJson(url)?.get("routes") as? JsonArray
            ?: return emptyList<Route>().also { lastProblem = "No $mode route: ${lastProblem ?: "TomTom gave no routes"}" }
        return routes.mapNotNull { element ->
            val route = element as? JsonObject ?: return@mapNotNull null
            val summary = route["summary"] as? JsonObject ?: return@mapNotNull null
            Route(
                seconds = summary.int("travelTimeInSeconds") ?: return@mapNotNull null,
                delaySeconds = summary.int("trafficDelayInSeconds") ?: 0,
                meters = summary.int("lengthInMeters") ?: 0,
                mainRoad = mainRoad(route, summary.int("lengthInMeters") ?: 0),
            )
        }.sortedBy { it.seconds }
    }

    /** The street a route uses for the longest stretch, to tell routes apart ("via Airport Road"). */
    private fun mainRoad(route: JsonObject, length: Int): String? {
        val instructions = ((route["guidance"] as? JsonObject)?.get("instructions") as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
        val distanceByStreet = mutableMapOf<String, Int>()
        instructions.forEachIndexed { i, step ->
            val street = step.text("street")?.takeIf { it.isNotBlank() }
                ?: (step["roadNumbers"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?: return@forEachIndexed
            val start = step.int("routeOffsetInMeters") ?: return@forEachIndexed
            val end = instructions.getOrNull(i + 1)?.int("routeOffsetInMeters") ?: length
            distanceByStreet[street] = (distanceByStreet[street] ?: 0) + (end - start).coerceAtLeast(0)
        }
        return distanceByStreet.maxByOrNull { it.value }?.key
    }

    private suspend fun getJson(url: String): JsonObject? {
        val response = http.get(url)
        if (response.code == 403 || response.code == 401) throw BadTrafficKey()
        if (response.code !in 200..299) {
            lastProblem = "TomTom answered ${response.code}: ${response.body.take(200)}"
            return null
        }
        lastProblem = null
        return runCatching { Json.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
    }

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

class BadTrafficKey : Exception("The TomTom key wasn't accepted")

/** Turns routes into a short spoken comparison. */
object TrafficWords {
    fun describe(place: String, routes: List<Route>): String {
        if (routes.isEmpty()) return "I couldn't find a route to $place."
        val best = routes.first()
        val bestText = "about ${minutes(best.seconds)} minutes${via(best)}, ${level(best)}"
        if (routes.size == 1) return "To $place: $bestText."
        val other = routes[1]
        val extra = minutes(other.seconds) - minutes(best.seconds)
        val otherText = if (extra <= 1) {
            "The route${via(other)} takes about the same."
        } else {
            "The route${via(other)} takes $extra minutes longer, ${level(other)}."
        }
        return "Best way to $place: $bestText. $otherText"
    }

    private fun minutes(seconds: Int) = (seconds / 60.0).roundToInt().coerceAtLeast(1)

    private fun via(route: Route) = route.mainRoad?.let { " via $it" } ?: ""

    private fun level(route: Route): String {
        val share = route.delaySeconds.toDouble() / route.seconds.coerceAtLeast(1)
        return when {
            route.delaySeconds < 120 || share < 0.1 -> "with light traffic"
            share < 0.25 -> "with some traffic, about ${minutes(route.delaySeconds)} minutes of delay"
            else -> "with heavy traffic, about ${minutes(route.delaySeconds)} minutes of delay"
        }
    }
}
