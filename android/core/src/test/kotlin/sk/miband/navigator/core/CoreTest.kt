package sk.miband.navigator.core

import sk.miband.navigator.core.geo.GeoMath
import sk.miband.navigator.core.geo.LatLon
import sk.miband.navigator.core.geo.WebMercator
import sk.miband.navigator.core.nav.DistanceFormat
import sk.miband.navigator.core.nav.NavigationEngine
import sk.miband.navigator.core.nav.Route
import sk.miband.navigator.core.nav.TurnDir
import sk.miband.navigator.core.protocol.FrameChunker
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {
    @Test fun mercatorRoundTripAndKnownTile() {
        val p = LatLon(49.1795, 20.0880) // Štrbské Pleso
        val px = WebMercator.toWorldPx(p, 15)
        val back = WebMercator.toLatLon(px, 15)
        assertTrue(abs(back.lat - p.lat) < 1e-9 && abs(back.lon - p.lon) < 1e-9)
        val t = WebMercator.tileOf(px, 15)
        // očakávané hodnoty nezávisle spočítané štandardným vzorcom OSM slippy map (Python)
        assertEquals(18212, t.x)
        assertEquals(11228, t.y)
    }

    @Test fun tilesCoveringViewport() {
        val c = WebMercator.toWorldPx(LatLon(48.1486, 17.1077), 16)
        val tiles = WebMercator.tilesCovering(c.x - 159, c.y - 96, c.x + 159, c.y + 96, 16)
        assertTrue(tiles.size in 2..6, "318×192 výrez pokryje 2–6 dlaždíc, bolo ${tiles.size}")
    }

    @Test fun derivedManeuverAndOffRoute() {
        // ~500 m na východ, potom ~300 m na sever → odbočka vľavo
        val start = LatLon(48.0, 17.0)
        val corner = LatLon(48.0, 17.0067)
        val end = LatLon(48.0027, 17.0067)
        val pts = buildList {
            for (i in 0..10) add(LatLon(48.0, 17.0 + 0.00067 * i))
            for (i in 1..6) add(LatLon(48.0 + 0.00045 * i, 17.0067))
        }
        val route = Route(pts)
        assertEquals(TurnDir.LEFT, route.maneuvers.first().dir)
        assertEquals(TurnDir.ARRIVE, route.maneuvers.last().dir)
        assertTrue(abs(GeoMath.distanceM(start, corner) - 498) < 5)

        val eng = NavigationEngine(route)
        val s = eng.update(LatLon(48.0, 17.003), 1.3f, 5f)
        assertTrue(!s.offRoute && s.distanceToManeuverM in 250.0..300.0, "dist=${s.distanceToManeuverM}")

        // 100 m mimo trasy 3× po sebe → off-route
        var last = s
        repeat(3) { last = eng.update(LatLon(48.0009, 17.003), 1.3f, 5f) }
        assertTrue(last.offRoute)
        assertTrue(GeoMath.distanceM(corner, end) > 290)
    }

    @Test fun chunkerSplitsAndFormats() {
        val msgs = FrameChunker(1000).split(7, 1, ByteArray(2500) { it.toByte() }, 318, 192, "jpg", 90)
        assertEquals(5, msgs.size) // fb + 3 × fc + fe
        assertTrue(msgs.first().contains("\"t\":\"fb\"") && msgs.first().contains("\"n\":3"))
        assertEquals("150 m", DistanceFormat.short(153.0))
        assertEquals("1,2 km", DistanceFormat.short(1234.0))
    }
}
