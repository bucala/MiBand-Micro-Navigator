package sk.miband.navigator.spike

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import sk.miband.navigator.bridge.BandBridge
import sk.miband.navigator.core.protocol.FrameChunker
import sk.miband.navigator.core.spike.LatencyStats
import sk.miband.navigator.core.spike.SizeProbe
import sk.miband.navigator.core.spike.SpikeMsg
import sk.miband.navigator.core.spike.SpikeVerdict
import sk.miband.navigator.core.spike.ThroughputResult
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** Výsledky spiku – zbierajú sa postupne, exportujú do CSV (docs/SPIKE.md § Výsledky). */
data class SpikeResults(
    val ping: LatencyStats? = null,
    val maxMsgChars: Int? = null,
    val throughput: ThroughputResult? = null,
    val imageMs: LatencyStats? = null,
    val imageBytes: Int? = null,
    val bgSent: Int? = null,
    val bgGot: Int? = null,
) {
    fun verdict(): List<String> =
        if (ping != null && maxMsgChars != null && throughput != null)
            SpikeVerdict.recommend(maxMsgChars, throughput.kbPerSec, ping.p90)
        else listOf("Spusti ping, veľkosť a priepustnosť – potom sa zobrazí odporúčanie.")

    fun toCsv(device: String): String = buildString {
        appendLine("metric,value")
        appendLine("device,$device")
        ping?.let { appendLine("ping_n,${it.n}"); appendLine("ping_lost,${it.lost}"); appendLine("ping_p50_ms,${it.p50}"); appendLine("ping_p90_ms,${it.p90}"); appendLine("ping_max_ms,${it.max}") }
        maxMsgChars?.let { appendLine("max_msg_chars,$it") }
        throughput?.let { appendLine("tp_kb_s,%.2f".format(it.kbPerSec)); appendLine("tp_loss_pct,%.1f".format(it.lossPct)); appendLine("tp_band_ms,${it.bandMs}") }
        imageMs?.let { appendLine("img_bytes,$imageBytes"); appendLine("img_p50_ms,${it.p50}"); appendLine("img_p90_ms,${it.p90}"); appendLine("img_lost,${it.lost}") }
        bgSent?.let { appendLine("bg_sent,$it"); appendLine("bg_got,${bgGot ?: "?"}") }
    }
}

/**
 * Merania kroku 0 roadmapy. Náramok musí mať otvorenú stránku pages/spike (vela/src/pages/spike/index.ux).
 * Každý test je samostatná suspend funkcia – UI ich spúšťa jednotlivo alebo všetky po sebe.
 */
class SpikeRunner(private val bridge: BandBridge) {
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log
    private val _results = MutableStateFlow(SpikeResults())
    val results: StateFlow<SpikeResults> = _results
    private var nextId = 1

    private fun log(s: String) { _log.value = (_log.value + s).takeLast(300) }

    /** Pošle správu a počká na odpoveď typu [replyType] s rovnakým id. Odber sa spustí pred odoslaním. */
    private suspend fun request(msg: String, replyType: String, id: Int, timeoutMs: Long): JSONObject? = coroutineScope {
        val reply = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(timeoutMs) {
                bridge.raw.first { r -> runCatching { JSONObject(r) }.getOrNull()?.let { it.optString("t") == replyType && it.optInt("id") == id } == true }
            }
        }
        if (!bridge.send(msg)) { reply.cancel(); return@coroutineScope null }
        reply.await()?.let { JSONObject(it) }
    }

    suspend fun ping(count: Int = 20, intervalMs: Long = 300) {
        log("▶ Ping ×$count")
        val rtts = ArrayList<Long>()
        repeat(count) {
            val id = nextId++
            val t0 = System.currentTimeMillis()
            if (request(SpikeMsg.ping(id, t0), "sp_pong", id, 5000) != null) rtts += System.currentTimeMillis() - t0
            delay(intervalMs)
        }
        val st = LatencyStats.of(rtts, count)
        _results.value = _results.value.copy(ping = st)
        log("  RTT p50 ${st.p50} ms · p90 ${st.p90} ms · max ${st.max} ms · stratené ${st.lost}/$count")
    }

    suspend fun maxMessageSize() {
        log("▶ Max. veľkosť správy")
        val probe = SizeProbe()
        while (true) {
            val size = probe.next() ?: break
            val id = nextId++
            val ack = request(SpikeMsg.echo(id, size), "sp_echo_ack", id, 8000)
            val ok = ack != null && ack.optInt("len") == size
            log("  $size znakov → ${if (ok) "OK" else if (ack != null) "skrátené na ${ack.optInt("len")}" else "bez odpovede"}")
            probe.report(size, ok)
        }
        _results.value = _results.value.copy(maxMsgChars = probe.okMax)
        log("  max ≈ ${probe.okMax} znakov")
    }

    suspend fun throughput(totalKb: Int = 64) {
        val msgChars = (_results.value.maxMsgChars ?: 4096).coerceAtMost(16 * 1024) * 3 / 4
        val n = (totalKb * 1024 / msgChars).coerceAtLeast(4)
        log("▶ Priepustnosť: $n × $msgChars znakov")
        val id = nextId++
        val t0 = System.currentTimeMillis()
        var sent = 0; var sentBytes = 0L
        repeat(n) { i ->
            val m = SpikeMsg.block(id, i, msgChars)
            if (bridge.send(m)) { sent++; sentBytes += m.length }
        }
        val ack = request(SpikeMsg.end(id, sent, sentBytes), "sp_end_ack", id, 60_000)
        val ms = System.currentTimeMillis() - t0
        val r = ThroughputResult(sentBytes, ack?.optLong("bytes") ?: 0, n, ack?.optInt("got") ?: 0, ms, ack?.optLong("ms"))
        _results.value = _results.value.copy(throughput = r)
        log("  %.1f KB/s · doručené %d/%d · %d ms".format(r.kbPerSec, r.receivedMsgs, n, ms))
    }

    /** Skutočný prenos obrázka cez produkčný FrameChunker + zobrazenie na náramku + ACK. */
    suspend fun image(repeats: Int = 5, targetBytes: Int = 12 * 1024) {
        log("▶ Obrázok ~${targetBytes / 1024} KB ×$repeats")
        val jpeg = testJpeg(targetBytes)
        val chunk = ((_results.value.maxMsgChars ?: 4096) * 3 / 4 - 200).coerceIn(512, 12 * 1024)
        val chunker = FrameChunker(chunk)
        val times = ArrayList<Long>()
        repeat(repeats) {
            val id = nextId++
            val msgs = chunker.split(id, 0, jpeg, 192, 318, "jpg", 90)
            val t0 = System.currentTimeMillis()
            for (m in msgs.dropLast(1)) bridge.send(m)
            val ack = request(msgs.last(), "ack", id, 20_000)
            if (ack?.optBoolean("ok") == true) times += System.currentTimeMillis() - t0
            log("  #${it + 1}: ${if (ack == null) "bez ACK" else if (ack.optBoolean("ok")) "${System.currentTimeMillis() - t0} ms" else "chyba, miss=${ack.optJSONArray("miss")}"}")
            delay(500)
        }
        val st = LatencyStats.of(times, repeats)
        _results.value = _results.value.copy(imageMs = st, imageBytes = jpeg.size)
        log("  ${jpeg.size} B: p50 ${st.p50} ms · p90 ${st.p90} ms · stratené ${st.lost}")
    }

    /**
     * Správanie na pozadí: počas [minutes] min posiela každých 5 s správu. Používateľ nechá displej náramku zhasnúť
     * (prípadne odíde z appky). Na konci náramok ukáže/vráti, koľko správ dostal.
     */
    suspend fun background(minutes: Int = 2) {
        val id = nextId++
        val n = minutes * 12
        log("▶ Pozadie: $n správ po 5 s – nechaj displej náramku zhasnúť")
        repeat(n) { i -> bridge.send(SpikeMsg.bg(id, i)); delay(5000) }
        log("  Hotovo. Zobuď náramok – čakám na hlásenie (60 s)…")
        val rep = request(JSONObject().put("v", 1).put("t", "sp_bg_q").put("id", id).toString(), "sp_bg_rep", id, 60_000)
        _results.value = _results.value.copy(bgSent = n, bgGot = rep?.optInt("got"))
        log("  náramok dostal ${rep?.optInt("got") ?: "?"}/$n, max. medzera ${rep?.optLong("gap") ?: "?"} ms")
    }

    suspend fun runAll() { ping(); maxMessageSize(); throughput(); image() }

    /** Syntetický JPEG podobný mape (šum + čiary) s veľkosťou blízko [target]. */
    private fun testJpeg(target: Int): ByteArray {
        val b = Bitmap.createBitmap(318, 192, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); val r = Random(1)
        c.drawColor(Color.rgb(235, 235, 225))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(400) {
            p.color = Color.rgb(r.nextInt(120, 240), r.nextInt(150, 240), r.nextInt(100, 220)); p.strokeWidth = r.nextInt(1, 4).toFloat()
            c.drawLine(r.nextFloat() * 318, r.nextFloat() * 192, r.nextFloat() * 318, r.nextFloat() * 192, p)
        }
        val out = ByteArrayOutputStream()
        var q = 90
        while (q > 10) { out.reset(); b.compress(Bitmap.CompressFormat.JPEG, q, out); if (out.size() <= target) break; q -= 5 }
        return out.toByteArray()
    }
}
