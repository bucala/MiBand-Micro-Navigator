package sk.miband.navigator.core.geo

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

data class LatLon(val lat: Double, val lon: Double)

/** Bod vo "svetových pixeloch" pre daný zoom (0..256·2^z). */
data class WorldPx(val x: Double, val y: Double) {
    operator fun plus(o: WorldPx) = WorldPx(x + o.x, y + o.y)
    operator fun minus(o: WorldPx) = WorldPx(x - o.x, y - o.y)
}

data class TileId(val z: Int, val x: Int, val y: Int)

/**
 * Web Mercator (EPSG:3857) – rovnaká schéma XYZ, akú používa Mapy.com Map Tiles API.
 */
object WebMercator {
    const val TILE_SIZE = 256
    private const val MAX_LAT = 85.05112878
    private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

    fun worldSize(zoom: Int): Double = TILE_SIZE * 2.0.pow(zoom)

    fun toWorldPx(p: LatLon, zoom: Int): WorldPx {
        val size = worldSize(zoom)
        val lat = p.lat.coerceIn(-MAX_LAT, MAX_LAT)
        val latRad = lat * PI / 180.0
        val x = (p.lon + 180.0) / 360.0 * size
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * size
        return WorldPx(x, y)
    }

    fun toLatLon(px: WorldPx, zoom: Int): LatLon {
        val size = worldSize(zoom)
        val lon = px.x / size * 360.0 - 180.0
        val n = PI - 2.0 * PI * px.y / size
        val lat = 180.0 / PI * atan(0.5 * (exp(n) - exp(-n)))
        return LatLon(lat, lon)
    }

    fun tileOf(px: WorldPx, zoom: Int): TileId =
        TileId(zoom, floor(px.x / TILE_SIZE).toInt(), floor(px.y / TILE_SIZE).toInt())

    /** Všetky dlaždice pokrývajúce obdĺžnik [left,top]–[right,bottom] vo world px. */
    fun tilesCovering(left: Double, top: Double, right: Double, bottom: Double, zoom: Int): List<TileId> {
        val max = (1 shl zoom) - 1
        val x0 = floor(left / TILE_SIZE).toInt()
        val x1 = floor((right - 1e-9) / TILE_SIZE).toInt()
        val y0 = floor(top / TILE_SIZE).toInt().coerceIn(0, max)
        val y1 = floor((bottom - 1e-9) / TILE_SIZE).toInt().coerceIn(0, max)
        val out = ArrayList<TileId>()
        for (ty in y0..y1) for (tx in x0..x1) {
            // obtočenie okolo 180° poludníka
            val wx = ((tx % (max + 1)) + (max + 1)) % (max + 1)
            out += TileId(zoom, wx, ty)
        }
        return out
    }

    fun metersPerPixel(lat: Double, zoom: Int): Double =
        EARTH_CIRCUMFERENCE_M * cos(lat * PI / 180.0) / worldSize(zoom)
}

object GeoMath {
    private const val R = 6_371_008.8

    fun distanceM(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * kotlin.math.asin(kotlin.math.sqrt(h))
    }

    /** Azimut a→b v stupňoch 0..360 (0 = sever). */
    fun bearingDeg(a: LatLon, b: LatLon): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /** Rozdiel uhlov normalizovaný do -180..180 (kladné = doprava). */
    fun turnAngle(fromBearing: Double, toBearing: Double): Double {
        var d = toBearing - fromBearing
        while (d > 180) d -= 360
        while (d < -180) d += 360
        return d
    }

    /**
     * Projekcia bodu p na úsečku a–b v lokálnej rovinnej aproximácii (stačí pre desiatky–stovky m).
     * Vracia (vzdialenosť v m, parameter t ∈ [0,1]).
     */
    fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val kx = 111_320.0 * cos(Math.toRadians(p.lat))
        val ky = 110_540.0
        val ax = (a.lon - p.lon) * kx; val ay = (a.lat - p.lat) * ky
        val bx = (b.lon - p.lon) * kx; val by = (b.lat - p.lat) * ky
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx; val cy = ay + t * dy
        return kotlin.math.sqrt(cx * cx + cy * cy) to t
    }
}
