package sk.miband.navigator.data.tiles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import sk.miband.navigator.core.geo.TileId
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Mapové vrstvy Mapy.com Map Tiles API. */
enum class MapSet(val path: String) { OUTDOOR("outdoor"), BASIC("basic"), WINTER("winter"), AERIAL("aerial") }

/**
 * Dvojúrovňová cache dlaždíc:
 *  L1 – LruCache<Bitmap> v RAM (~ 64 dlaždíc ≈ 16 MB ARGB_8888, stačí pre okolie + pan),
 *  L2 – súbory v filesDir/tiles/{mapset}/{z}/{x}/{y}.png (offline v horách, prefetch koridoru trasy).
 *
 * POZOR: pred zapnutím dlhodobého offline ukladania si over podmienky použitia Mapy.com API
 * (limity cachovania a povinné zobrazenie loga/atribúcie).
 */
class TileRepository(
    context: Context,
    private val apiKey: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val maxAgeMs: Long = TimeUnit.DAYS.toMillis(30),
) {
    private val root = File(context.filesDir, "tiles")
    private val mem = object : LruCache<String, Bitmap>(64 * 256 * 256 * 4) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val inFlight = ConcurrentHashMap<String, Mutex>()

    private fun key(set: MapSet, t: TileId) = "${set.path}/${t.z}/${t.x}/${t.y}"

    fun url(set: MapSet, t: TileId) =
        "https://api.mapy.com/v1/maptiles/${set.path}/256/${t.z}/${t.x}/${t.y}?apikey=$apiKey"

    /** Vráti bitmapu dlaždice alebo null (offline a nie je v cache) – pipeline vtedy kreslí prázdne pozadie. */
    suspend fun get(set: MapSet, t: TileId, allowNetwork: Boolean = true): Bitmap? {
        val k = key(set, t)
        mem.get(k)?.let { return it }
        val lock = inFlight.getOrPut(k) { Mutex() }
        return lock.withLock {
            mem.get(k) ?: withContext(Dispatchers.IO) {
                val file = File(root, "$k.png")
                val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < maxAgeMs
                val bytes = when {
                    fresh -> file.readBytes()
                    allowNetwork -> download(set, t)?.also { file.parentFile?.mkdirs(); file.writeBytes(it) }
                        ?: file.takeIf { it.exists() }?.readBytes() // expirovaná, ale lepšia než nič
                    file.exists() -> file.readBytes()
                    else -> null
                }
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.also { mem.put(k, it) }
            }
        }.also { inFlight.remove(k) }
    }

    private fun download(set: MapSet, t: TileId): ByteArray? = runCatching {
        http.newCall(Request.Builder().url(url(set, t)).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.bytes() else null
        }
    }.getOrNull()

    /** Prefetch koridoru trasy (volá WorkManager na Wi-Fi pred túrou). */
    suspend fun prefetch(set: MapSet, tiles: Collection<TileId>, onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        tiles.forEachIndexed { i, t -> get(set, t); onProgress(i + 1, tiles.size) }
    }

    fun trimMemory() = mem.evictAll()
}
