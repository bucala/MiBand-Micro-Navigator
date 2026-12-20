package sk.miband.navigator.core.nav

import sk.miband.navigator.core.geo.GeoMath
import sk.miband.navigator.core.geo.LatLon
import kotlin.math.abs

enum class TurnDir(val wire: String) {
    STRAIGHT("straight"),
    SLIGHT_LEFT("slight_left"), LEFT("left"), SHARP_LEFT("sharp_left"),
    SLIGHT_RIGHT("slight_right"), RIGHT("right"), SHARP_RIGHT("sharp_right"),
    UTURN("uturn"), ARRIVE("arrive"), ROUNDABOUT("roundabout");

    companion object {
        /** Klasifikácia zmeny azimutu na typ odbočky (kladné = doprava). */
        fun fromAngle(a: Double): TurnDir = when {
            abs(a) < 20 -> STRAIGHT
            a >= 160 || a <= -160 -> UTURN
            a in 20.0..<55.0 -> SLIGHT_RIGHT
            a in 55.0..<120.0 -> RIGHT
            a >= 120 -> SHARP_RIGHT
            a in -55.0..-20.0 -> SLIGHT_LEFT
            a in -120.0..-55.0 -> LEFT
            else -> SHARP_LEFT
        }
    }
}

data class Maneuver(
    val pointIndex: Int,
    val distanceFromStartM: Double,
    val dir: TurnDir,
    val name: String? = null,
)

/** Trasa = polyline + kumulatívne vzdialenosti + manévre (z API alebo odvodené z geometrie). */
class Route(val points: List<LatLon>, maneuvers: List<Maneuver>? = null) {
    val cumDist: DoubleArray = DoubleArray(points.size).also { d ->
        for (i in 1 until points.size) d[i] = d[i - 1] + GeoMath.distanceM(points[i - 1], points[i])
    }
    val lengthM: Double get() = cumDist.lastOrNull() ?: 0.0
    val maneuvers: List<Maneuver> = maneuvers ?: deriveManeuvers()

    /**
     * Odvodenie manévrov z geometrie: porovnáva azimut ~[lookM] pred a za vrcholom.
     * Záloha pre prípad, že Routing API nevracia textové inštrukcie.
     */
    private fun deriveManeuvers(lookM: Double = 25.0, minGapM: Double = 30.0): List<Maneuver> {
        val out = ArrayList<Maneuver>()
        var lastAt = -1e9
        for (i in 1 until points.size - 1) {
            val back = indexAtDistance(cumDist[i] - lookM)
            val fwd = firstIndexAtOrAfter(cumDist[i] + lookM)
            if (back == i || fwd == i) continue
            val a = GeoMath.turnAngle(
                GeoMath.bearingDeg(points[back], points[i]),
                GeoMath.bearingDeg(points[i], points[fwd]),
            )
            val dir = TurnDir.fromAngle(a)
            if (dir != TurnDir.STRAIGHT && cumDist[i] - lastAt > minGapM) {
                out += Maneuver(i, cumDist[i], dir)
                lastAt = cumDist[i]
            }
        }
        if (points.size >= 2) out += Maneuver(points.lastIndex, lengthM, TurnDir.ARRIVE)
        return out
    }

    /** Prvý bod, ktorého kumulatívna vzdialenosť je ≥ d (pre pohľad dopredu cez riedke body). */
    fun firstIndexAtOrAfter(d: Double): Int {
        val i = indexAtDistance(d)
        return if (cumDist[i] < d && i < cumDist.lastIndex) i + 1 else i
    }

    /** Posledný bod, ktorého kumulatívna vzdialenosť je ≤ d. */
    fun indexAtDistance(d: Double): Int {
        val target = d.coerceIn(0.0, lengthM)
        var lo = 0; var hi = cumDist.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (cumDist[mid] <= target) lo = mid else hi = mid - 1
        }
        return lo
    }
}

data class NavState(
    val distanceAlongM: Double,
    val distanceToRouteM: Double,
    val offRoute: Boolean,
    val nextManeuver: Maneuver?,
    val distanceToManeuverM: Double,
    val remainingM: Double,
    val etaSeconds: Long?,
    /** true práve raz, keď sa prvýkrát priblížime k manévru (vibrácia). */
    val announce: Boolean,
    /** true práve raz pri prechode do stavu off-route. */
    val offRouteChanged: Boolean,
)

/**
 * Bezstavový voči Androidu (čisté Kotlin/JVM) → jednoduché unit testy.
 * Volá sa z NavigationService pri každom GPS fixe.
 */
class NavigationEngine(
    private val route: Route,
    private val offRouteThresholdM: Double = 30.0,
    private val offRouteConsecutiveFixes: Int = 3,
    private val announceDistancesM: List<Double> = listOf(200.0, 50.0),
) {
    private var segIndex = 0
    private var offCount = 0
    private var offRoute = false
    private var lastAnnounceKey: Pair<Int, Double>? = null
    private var avgSpeedMps = 1.2 // štart: chôdza; priebežne EMA

    fun update(pos: LatLon, speedMps: Float?, accuracyM: Float?): NavState {
        speedMps?.takeIf { it > 0.3f }?.let { avgSpeedMps = 0.9 * avgSpeedMps + 0.1 * it }

        // Hľadáme najbližší segment v okne pred/za posledným (rýchle a odolné voči slučkám trasy).
        val from = (segIndex - 5).coerceAtLeast(0)
        val to = (segIndex + 60).coerceAtMost(route.points.size - 2)
        var best = Double.MAX_VALUE; var bestI = segIndex; var bestT = 0.0
        for (i in from..to) {
            val (d, t) = GeoMath.projectOnSegment(pos, route.points[i], route.points[i + 1])
            if (d < best) { best = d; bestI = i; bestT = t }
        }
        // Ak sme ďaleko, skúsime celú trasu (návrat na trasu inde).
        if (best > offRouteThresholdM * 2) {
            for (i in 0 until route.points.size - 1) {
                val (d, t) = GeoMath.projectOnSegment(pos, route.points[i], route.points[i + 1])
                if (d < best) { best = d; bestI = i; bestT = t }
            }
        }
        segIndex = bestI
        val along = route.cumDist[bestI] + bestT * (route.cumDist[bestI + 1] - route.cumDist[bestI])

        // Off-route s hysteréziou a toleranciou presnosti GPS.
        val threshold = offRouteThresholdM + (accuracyM ?: 0f).coerceAtMost(30f)
        offCount = if (best > threshold) offCount + 1 else 0
        val wasOff = offRoute
        offRoute = when {
            offCount >= offRouteConsecutiveFixes -> true
            best < offRouteThresholdM * 0.6 -> false
            else -> offRoute
        }

        val next = route.maneuvers.firstOrNull { it.distanceFromStartM > along + 3.0 }
        val toMan = next?.let { it.distanceFromStartM - along } ?: 0.0
        val remaining = (route.lengthM - along).coerceAtLeast(0.0)

        var announce = false
        if (next != null) {
            val bucket = announceDistancesM.firstOrNull { toMan <= it }
            if (bucket != null) {
                val key = next.pointIndex to bucket
                if (key != lastAnnounceKey) { lastAnnounceKey = key; announce = true }
            }
        }

        return NavState(
            distanceAlongM = along,
            distanceToRouteM = best,
            offRoute = offRoute,
            nextManeuver = next,
            distanceToManeuverM = toMan,
            remainingM = remaining,
            etaSeconds = if (avgSpeedMps > 0.2) (remaining / avgSpeedMps).toLong() else null,
            announce = announce,
            offRouteChanged = offRoute && !wasOff,
        )
    }
}

object DistanceFormat {
    /** "50 m", "150 m", "1,2 km", "12 km" – krátke pre malý displej. */
    fun short(m: Double): String = when {
        m < 100 -> "${(m / 5).toInt() * 5} m"
        m < 1000 -> "${(m / 10).toInt() * 10} m"
        m < 10_000 -> String.format(java.util.Locale.ROOT, "%.1f km", m / 1000).replace('.', ',')
        else -> "${(m / 1000).toInt()} km"
    }
}
