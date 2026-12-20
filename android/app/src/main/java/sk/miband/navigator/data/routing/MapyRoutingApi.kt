package sk.miband.navigator.data.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import sk.miband.navigator.core.geo.LatLon
import sk.miband.navigator.core.nav.Route

/** Profily Mapy.com Routing API (hodnoty routeType – over aktuálny zoznam v dokumentácii API). */
enum class RouteProfile(val routeType: String) {
    HIKING("foot_hiking"),
    FOOT("foot_fast"),
    BIKE_MTB("bike_mountain"),
    BIKE_ROAD("bike_road"),
    CAR("car_fast"),
}

/**
 * GET https://api.mapy.com/v1/routing/route?start=lon,lat&end=lon,lat&waypoints=lon,lat;...
 *     &routeType=foot_hiking&format=geojson&lang=sk&apikey=...
 *
 * Z odpovede použijeme geometry (GeoJSON LineString, [lon,lat]) + length/duration.
 * Manévre: ak API v danej verzii vráti inštrukcie, mapuj ich na Maneuver; inak ich Route odvodí z geometrie.
 */
class MapyRoutingApi(private val http: OkHttpClient, private val apiKey: String) {

    data class Result(val route: Route, val lengthM: Double, val durationS: Long)

    suspend fun route(points: List<LatLon>, profile: RouteProfile): Result = withContext(Dispatchers.IO) {
        require(points.size >= 2)
        val url = "https://api.mapy.com/v1/routing/route".toHttpUrl().newBuilder()
            .addQueryParameter("start", points.first().wire())
            .addQueryParameter("end", points.last().wire())
            .apply {
                if (points.size > 2) addQueryParameter("waypoints", points.subList(1, points.size - 1).joinToString(";") { it.wire() })
            }
            .addQueryParameter("routeType", profile.routeType)
            .addQueryParameter("format", "geojson")
            .addQueryParameter("lang", "sk")
            .addQueryParameter("apikey", apiKey)
            .build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "Mapy.com routing HTTP ${r.code}" }
            val o = JSONObject(r.body!!.string())
            val coords = o.getJSONObject("geometry").getJSONObject("geometry").getJSONArray("coordinates")
            val pts = List(coords.length()) { i ->
                val c = coords.getJSONArray(i); LatLon(c.getDouble(1), c.getDouble(0))
            }
            Result(Route(pts), o.optDouble("length", 0.0), o.optLong("duration", 0))
        }
    }

    private fun LatLon.wire() = "$lon,$lat"
}
