package sk.miband.navigator.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import sk.miband.navigator.bridge.BandBridge
import sk.miband.navigator.bridge.FrameScheduler
import sk.miband.navigator.core.geo.LatLon
import sk.miband.navigator.core.nav.DistanceFormat
import sk.miband.navigator.core.nav.NavState
import sk.miband.navigator.core.nav.NavigationEngine
import sk.miband.navigator.core.protocol.BandCommand
import sk.miband.navigator.core.protocol.DisplayMode
import sk.miband.navigator.core.protocol.NavPacket
import sk.miband.navigator.imaging.FrameRequest
import sk.miband.navigator.imaging.MapTilePipeline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Srdce aplikácie počas túry. Beží ako Foreground Service typu "location"
 * (Android 14+: FOREGROUND_SERVICE_LOCATION + ACCESS_FINE_LOCATION udelené ešte pred štartom).
 *
 * Závislosti (engine, bridge, pipeline) dodáva DI (Hilt) – tu pre prehľadnosť cez [NavGraph].
 */
class NavigationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var engine: NavigationEngine
    private lateinit var bridge: BandBridge
    private lateinit var pipeline: MapTilePipeline
    private lateinit var scheduler: FrameScheduler
    private var wakeLock: PowerManager.WakeLock? = null

    // UI stav náramku
    private var mode = DisplayMode.ARROW
    private var panX = 0.0
    private var panY = 0.0
    private var zoom = 16
    private var lastFix: Location? = null
    private var lastState: NavState? = null
    private var currentIntervalMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val g = NavGraph.get(this)
        engine = g.engine; bridge = g.bridge; pipeline = g.pipeline
        scheduler = FrameScheduler(scope, bridge)
        fused = LocationServices.getFusedLocationProviderClient(this)

        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification("Navigácia beží"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        // Partial wakelock NIE je potrebný pre GPS (FLP doručuje aj pri zhasnutom displeji),
        // ale krátko ho držíme počas renderu+odoslania, aby CPU nezaspalo uprostred prenosu.
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mbn:frame")

        scope.launch { bridge.connect() }
        scope.launch { bridge.commands.collect(::onBandCommand) }
        requestLocation(2000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    // ---------- poloha ----------

    @SuppressLint("MissingPermission") // povolenia overené v UI pred štartom služby
    private fun requestLocation(intervalMs: Long) {
        if (intervalMs == currentIntervalMs) return
        currentIntervalMs = intervalMs
        fused.removeLocationUpdates(locationCallback)
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .setMinUpdateDistanceMeters(if (intervalMs >= 5000) 8f else 0f)
            .setWaitForAccurateLocation(false)
            .build()
        fused.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(r: LocationResult) {
            val loc = r.lastLocation ?: return
            if (loc.hasAccuracy() && loc.accuracy > 60f) return // odfiltruj zlé fixy v lese/kaňone
            lastFix = loc
            scope.launch { onFix(loc) }
        }
    }

    private suspend fun onFix(loc: Location) {
        val s = engine.update(LatLon(loc.latitude, loc.longitude), loc.speed, loc.accuracy)
        lastState = s
        sendNav(s)
        if (mode == DisplayMode.MAP) renderFrame(urgent = false)
        adaptGpsInterval(s, loc.speed)
    }

    /** Adaptívna frekvencia GPS: blízko manévru / off-route 1 s, na dlhom úseku 5 s, pri státí 10 s. */
    private fun adaptGpsInterval(s: NavState, speed: Float) {
        val ms = when {
            s.offRoute || s.distanceToManeuverM < 150 -> 1000L
            speed < 0.3f -> 10_000L
            s.distanceToManeuverM > 800 -> 5000L
            else -> 2000L
        }
        scope.launch(Dispatchers.Main) { requestLocation(ms) }
    }

    // ---------- náramok ----------

    private suspend fun sendNav(s: NavState, force: Boolean = false) {
        val man = s.nextManeuver
        scheduler.sendNav(
            NavPacket(
                mode = mode,
                dir = if (s.offRoute) "off" else man?.dir?.wire ?: "straight",
                dist = DistanceFormat.short(s.distanceToManeuverM),
                street = man?.name,
                remaining = DistanceFormat.short(s.remainingM),
                eta = s.etaSeconds?.let { clock(System.currentTimeMillis() + it * 1000) },
                offRoute = s.offRoute,
                vib = s.announce || s.offRouteChanged,
            ),
            force,
        )
    }

    private suspend fun renderFrame(urgent: Boolean) {
        val loc = lastFix ?: return
        wakeLock?.acquire(3000)
        try {
            val frame = pipeline.render(
                FrameRequest(
                    position = LatLon(loc.latitude, loc.longitude),
                    bearingDeg = if (loc.hasBearing()) loc.bearing else null,
                    route = NavGraph.get(this).routePoints,
                    zoom = zoom,
                    panOffsetX = panX, panOffsetY = panY,
                    clockText = clock(System.currentTimeMillis()),
                ),
            )
            scheduler.offerFrame(frame, urgent)
        } finally {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private suspend fun onBandCommand(c: BandCommand) {
        when (c) {
            is BandCommand.Pan -> {
                // Prst ťahá mapu → obsah ide s prstom → stred sa posúva opačne.
                panX -= c.dx; panY -= c.dy
                val lim = 1024.0
                panX = panX.coerceIn(-lim, lim); panY = panY.coerceIn(-lim, lim)
                renderFrame(urgent = true)
            }
            BandCommand.Recenter -> { panX = 0.0; panY = 0.0; renderFrame(urgent = true) }
            is BandCommand.Zoom -> {
                val nz = (zoom + c.delta).coerceIn(12, 18)
                val f = Math.pow(2.0, (nz - zoom).toDouble()); panX *= f; panY *= f; zoom = nz
                renderFrame(urgent = true)
            }
            is BandCommand.Mode -> {
                mode = c.mode
                lastState?.let { sendNav(it, force = true) }
                if (mode == DisplayMode.MAP) renderFrame(urgent = true)
            }
            is BandCommand.Visibility -> {
                scheduler.bandVisible = c.visible
                if (c.visible && mode == DisplayMode.MAP) renderFrame(urgent = true)
            }
            is BandCommand.Hello -> { lastState?.let { sendNav(it, force = true) } }
            is BandCommand.Ack -> Unit // rieši FrameScheduler
        }
    }

    // ---------- pomocné ----------

    private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms))

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Navigácia", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("MiBand Micro Navigator")
            .setContentText(text)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()
    }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); NavGraph.get(this).tiles.trimMemory() }

    override fun onDestroy() {
        fused.removeLocationUpdates(locationCallback)
        bridge.close()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CH = "nav"
        private const val NOTIF_ID = 42
    }
}
