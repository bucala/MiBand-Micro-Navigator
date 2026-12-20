package sk.miband.navigator.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import sk.miband.navigator.core.geo.LatLon
import sk.miband.navigator.core.geo.WebMercator
import sk.miband.navigator.core.geo.WorldPx
import sk.miband.navigator.data.tiles.MapSet
import sk.miband.navigator.data.tiles.TileRepository
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** Vstup pre jeden snímok. Rozmery sú v orientácii, ako ich vidí používateľ (landscape). */
data class FrameRequest(
    val position: LatLon,
    val bearingDeg: Float?,           // smer pohybu (šípka polohy)
    val route: List<LatLon>,          // celá trasa; pipeline si kreslí len viditeľnú časť
    val zoom: Int = 16,
    val viewW: Int = 318,             // ~65 % z 490 px (Mi Band 9 v landscape)
    val viewH: Int = 192,
    val panOffsetX: Double = 0.0,     // posun stredu mapy vo view px (od používateľa)
    val panOffsetY: Double = 0.0,
    val mapSet: MapSet = MapSet.OUTDOOR,
    val rotateForBand: Int = 90,      // náramok je fyzicky portrait → obraz otočíme už v telefóne
    val clockText: String? = null,
    val targetBytes: Int = 12 * 1024,
    val format: Format = Format.JPEG, // WEBP len ak ho Vela <image> na danom modeli preukázateľne zobrazí
    val allowNetwork: Boolean = true,
)

enum class Format(val wire: String) { JPEG("jpg"), WEBP("webp"), PNG("png") }

class FrameResult(val bytes: ByteArray, val width: Int, val height: Int, val format: Format, val rotation: Int, val hash: String)

/**
 * GPS → Web Mercator → dlaždice (Mapy.com) → kompozícia + trasa + poloha → otočenie → kompresia do ~10–15 KB.
 *
 * Všetko beží na Dispatchers.Default (volajúci FrameScheduler); sieť len v TileRepository.
 */
class MapTilePipeline(private val tiles: TileRepository) {

    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 122, 255); style = Paint.Style.STROKE
        strokeWidth = 5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val routeCasing = Paint(routePaint).apply { color = Color.WHITE; strokeWidth = 8f }
    private val arrowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 59, 48) }
    private val arrowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2.5f }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(3f, 0f, 0f, Color.BLACK)
    }
    private val attribPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 9f }

    // Znovupoužitie bitmap – žiadna alokácia na snímok (GC = batéria).
    private var canvasBmp: Bitmap? = null

    suspend fun render(req: FrameRequest): FrameResult {
        val z = req.zoom
        val me = WebMercator.toWorldPx(req.position, z)
        // Stred pohľadu = poloha + pan. Pan je v pixeloch pohľadu = world px pri danom zoome (north-up).
        val center = WorldPx(me.x + req.panOffsetX, me.y + req.panOffsetY)
        val left = center.x - req.viewW / 2.0
        val top = center.y - req.viewH / 2.0
        val origin = WorldPx(left, top)

        // 1) dlaždice – paralelne
        val needed = WebMercator.tilesCovering(left, top, left + req.viewW, top + req.viewH, z)
        val bitmaps = coroutineScope {
            needed.map { t -> async { t to tiles.get(req.mapSet, t, req.allowNetwork) } }.map { it.await() }
        }

        val bmp = canvasBmp?.takeIf { it.width == req.viewW && it.height == req.viewH }
            ?: Bitmap.createBitmap(req.viewW, req.viewH, Bitmap.Config.ARGB_8888).also { canvasBmp = it }
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(235, 235, 225))

        // 2) kompozícia dlaždíc (pozor na wrap okolo 180° – x dlaždice počítame relatívne k origin)
        val worldTiles = 1 shl z
        val firstTx = Math.floorDiv(left.toLong(), WebMercator.TILE_SIZE.toLong()).toInt()
        for ((t, b) in bitmaps) {
            if (b == null) continue
            var tx = t.x
            while (tx < firstTx) tx += worldTiles
            val dx = (tx * WebMercator.TILE_SIZE - origin.x).toFloat()
            val dy = (t.y * WebMercator.TILE_SIZE - origin.y).toFloat()
            c.drawBitmap(b, dx, dy, null)
        }

        // 3) trasa – len body v rozšírenom výreze, s jednoduchým decimovaním (< 1.5 px sa preskočí)
        drawRoute(c, req.route, z, origin, req.viewW, req.viewH)

        // 4) poloha + šípka smeru (ak je mapa odpanovaná, môže byť mimo výrezu → indikátor na okraji)
        val px = (me.x - origin.x).toFloat()
        val py = (me.y - origin.y).toFloat()
        drawPositionArrow(c, px.coerceIn(8f, req.viewW - 8f), py.coerceIn(8f, req.viewH - 8f), req.bearingDeg ?: 0f)

        // 5) čas + povinná atribúcia
        req.clockText?.let { c.drawText(it, req.viewW - textPaint.measureText(it) - 6f, 20f, textPaint) }
        c.drawText("© Mapy.com", 4f, req.viewH - 4f, attribPaint) // TODO: oficiálne logo podľa podmienok API

        // 6) otočenie pre portrait displej náramku
        val out = if (req.rotateForBand % 360 != 0) {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(req.rotateForBand.toFloat()) }, true)
        } else bmp

        // 7) kompresia s binárnym hľadaním kvality pod cieľovú veľkosť
        val bytes = compress(out, req.format, req.targetBytes)
        val hash = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val result = FrameResult(bytes, out.width, out.height, req.format, req.rotateForBand, hash)
        if (out !== bmp) out.recycle()
        return result
    }

    private fun drawRoute(c: Canvas, route: List<LatLon>, z: Int, origin: WorldPx, w: Int, h: Int) {
        if (route.size < 2) return
        val margin = 64.0
        val path = Path()
        var started = false
        var lastX = Float.NaN; var lastY = Float.NaN
        for (p in route) {
            val wp = WebMercator.toWorldPx(p, z)
            val x = (wp.x - origin.x); val y = (wp.y - origin.y)
            val inside = x > -margin && x < w + margin && y > -margin && y < h + margin
            if (!inside) { started = false; continue } // pretrhnutie čiary mimo výrezu
            val fx = x.toFloat(); val fy = y.toFloat()
            if (!started) { path.moveTo(fx, fy); started = true }
            else if (kotlin.math.abs(fx - lastX) + kotlin.math.abs(fy - lastY) >= 1.5f) path.lineTo(fx, fy) else continue
            lastX = fx; lastY = fy
        }
        c.drawPath(path, routeCasing)
        c.drawPath(path, routePaint)
    }

    private fun drawPositionArrow(c: Canvas, x: Float, y: Float, bearing: Float) {
        val p = Path().apply {
            moveTo(0f, -11f); lineTo(8f, 9f); lineTo(0f, 4f); lineTo(-8f, 9f); close()
        }
        c.save(); c.translate(x, y); c.rotate(bearing)
        c.drawPath(p, arrowFill); c.drawPath(p, arrowStroke)
        c.restore()
    }

    private fun compress(b: Bitmap, f: Format, target: Int): ByteArray {
        val cf = when (f) {
            Format.JPEG -> Bitmap.CompressFormat.JPEG
            Format.PNG -> Bitmap.CompressFormat.PNG
            Format.WEBP -> if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                           else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        val bos = ByteArrayOutputStream(target)
        fun enc(q: Int): ByteArray { bos.reset(); b.compress(cf, q, bos); return bos.toByteArray() }
        if (f == Format.PNG) return enc(100)
        var lo = 20; var hi = 85
        var best = enc(lo)
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val r = enc(mid)
            if (r.size <= target) { best = r; lo = mid + 1 } else hi = mid - 1
        }
        return best
    }
}
