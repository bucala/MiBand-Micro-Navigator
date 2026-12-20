package sk.miband.navigator.service

import android.content.Context
import okhttp3.OkHttpClient
import sk.miband.navigator.BuildConfig
import sk.miband.navigator.bridge.BandBridge
import sk.miband.navigator.bridge.WearSdk
import sk.miband.navigator.bridge.XiaomiWearBridge
import sk.miband.navigator.core.geo.LatLon
import sk.miband.navigator.core.nav.NavigationEngine
import sk.miband.navigator.core.nav.Route
import sk.miband.navigator.data.routing.MapyRoutingApi
import sk.miband.navigator.data.tiles.TileRepository
import sk.miband.navigator.imaging.MapTilePipeline

/**
 * Jednoduchý service locator pre MVP. Vo v1.0 nahradiť Hiltom (@Singleton moduly).
 * API kľúč ide z local.properties → BuildConfig.MAPY_API_KEY (nikdy nie do gitu).
 */
class NavGraph private constructor(ctx: Context) {
    val http = OkHttpClient()
    val tiles = TileRepository(ctx, BuildConfig.MAPY_API_KEY, http)
    val routing = MapyRoutingApi(http, BuildConfig.MAPY_API_KEY)
    val pipeline = MapTilePipeline(tiles)
    val bridge: BandBridge = XiaomiWearBridge(ctx, wearSdkFactory(ctx))

    @Volatile var route: Route = Route(emptyList())
        private set
    val routePoints: List<LatLon> get() = route.points
    lateinit var engine: NavigationEngine
        private set

    fun setRoute(r: Route) { route = r; engine = NavigationEngine(r) }

    companion object {
        @Volatile private var inst: NavGraph? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: NavGraph(ctx.applicationContext).also { inst = it } }

        /** Nastaví sa v Application.onCreate na reálnu implementáciu nad Xiaomi Wear SDK (.aar). */
        var wearSdkFactory: (Context) -> WearSdk = { error("WearSdk implementation not provided – pridaj Xiaomi Wear SDK") }
    }
}
