package sk.miband.navigator.core.spike

import sk.miband.navigator.core.protocol.Json
import kotlin.math.ceil

/**
 * Spike (krok 0 roadmapy): merací protokol telefón ⇄ náramok. Pozri docs/SPIKE.md.
 *
 * Správy majú prefix "sp_", aby sa nemiešali s produkčným protokolom.
 *  phone → band: sp_ping{id,t0} · sp_echo{id,pad} · sp_blk{id,i,pad} · sp_end{id,n,bytes} · sp_bg{id,i}
 *  band → phone: sp_pong{id,t0} · sp_echo_ack{id,len} · sp_end_ack{id,got,bytes,ms} · sp_bg_rep{id,got,gaps}
 */
object SpikeMsg {
    private var seq = 0
    private fun base(t: String) = Json.obj(t, ++seq)

    fun ping(id: Int, t0: Long) = base("sp_ping").put("id", id).put("t0", t0).build()

    /** Správa s výplňou presne na [totalLen] znakov (výplň = 'x'), na hľadanie max. veľkosti. */
    fun echo(id: Int, totalLen: Int): String = padded(base("sp_echo").put("id", id), totalLen)

    fun block(id: Int, i: Int, totalLen: Int): String = padded(base("sp_blk").put("id", id).put("i", i), totalLen)

    fun end(id: Int, n: Int, bytes: Long) = base("sp_end").put("id", id).put("n", n).put("bytes", bytes).build()

    fun bg(id: Int, i: Int) = base("sp_bg").put("id", id).put("i", i).build()

    private fun padded(j: Json, totalLen: Int): String {
        val head = j.put("pad", "").build() // ...,"pad":""}
        val fill = (totalLen - head.length).coerceAtLeast(0)
        return head.dropLast(2) + "x".repeat(fill) + "\"}"
    }
}

/** Štatistika latencie v ms. */
data class LatencyStats(val n: Int, val lost: Int, val min: Long, val p50: Long, val p90: Long, val max: Long, val mean: Double) {
    companion object {
        fun of(samples: List<Long>, sent: Int): LatencyStats {
            if (samples.isEmpty()) return LatencyStats(0, sent, 0, 0, 0, 0, 0.0)
            val s = samples.sorted()
            fun pct(p: Double) = s[(ceil(p * s.size).toInt() - 1).coerceIn(0, s.lastIndex)]
            return LatencyStats(s.size, sent - s.size, s.first(), pct(0.5), pct(0.9), s.last(), s.average())
        }
    }
}

data class ThroughputResult(
    val sentBytes: Long, val receivedBytes: Long, val sentMsgs: Int, val receivedMsgs: Int,
    val phoneMs: Long, val bandMs: Long?,
) {
    /** KB/s z pohľadu telefónu (od prvej odoslanej správy po potvrdenie sp_end_ack). */
    val kbPerSec: Double get() = if (phoneMs <= 0) 0.0 else receivedBytes / 1024.0 / (phoneMs / 1000.0)
    val lossPct: Double get() = if (sentMsgs == 0) 0.0 else 100.0 * (sentMsgs - receivedMsgs) / sentMsgs
}

/**
 * Hľadanie max. veľkosti správy: zdvojnásobuje, kým správa prechádza, potom binárne hľadá hranicu.
 * Krok: next() → veľkosť na otestovanie (null = hotovo), report(ok) → výsledok testu.
 */
class SizeProbe(private val start: Int = 256, private val hardMax: Int = 256 * 1024, private val precision: Int = 256) {
    var okMax = 0; private set
    private var failMin = Int.MAX_VALUE
    private var current = start

    fun next(): Int? {
        if (failMin == Int.MAX_VALUE) return current.takeIf { it <= hardMax }
        return if (failMin - okMax <= precision) null else (okMax + failMin) / 2
    }

    fun report(size: Int, ok: Boolean) {
        if (ok) okMax = maxOf(okMax, size) else failMin = minOf(failMin, size)
        if (failMin == Int.MAX_VALUE) current = size * 2
    }
}

/** Odporúčanie pre produkčný protokol z nameraných hodnôt (docs/SPIKE.md § Rozhodnutie). */
object SpikeVerdict {
    fun recommend(maxMsgChars: Int, kbPerSec: Double, pingP90: Long): List<String> = buildList {
        val chunk = ((maxMsgChars * 0.75 - 200) * 3 / 4).toInt().coerceIn(512, 16 * 1024)
        add("FrameChunker(chunkBytes = ${chunk / 256 * 256})")
        val frameSec = if (kbPerSec > 0) 16.0 / kbPerSec else Double.POSITIVE_INFINITY // 12 KB JPEG ≈ 16 KB Base64
        add(
            when {
                frameSec <= 1.5 -> "Mapový režim OK: 12 KB snímka ≈ %.1f s".format(frameSec)
                frameSec <= 4.0 -> "Mapový režim s obmedzením: znížiť targetBytes na ~6 KB alebo interval na 3–4 s (%.1f s/snímka)".format(frameSec)
                else -> "Mapový režim cez obrázky nepoužiteľný (%.1f s/snímka) → vektorový režim (body trasy + <canvas>)".format(frameSec)
            },
        )
        if (pingP90 > 800) add("Vysoká latencia (p90 $pingP90 ms): gestá posielať zoskupene, nie každý ťah")
    }
}
