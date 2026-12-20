package sk.miband.navigator.core.protocol

import java.util.Base64
import java.util.zip.CRC32

/**
 * MBN protokol v1 – pozri docs/PROTOCOL.md.
 *
 * Transport (Xiaomi Wear SDK MessageApi ↔ Vela @system.interconnect) prenáša textové správy,
 * preto je obálka JSON a binárne dáta (obrázok) idú ako Base64 v kúskoch.
 * Kľúče sú zámerne krátke – každý bajt cez BLE sa počíta.
 */
object Proto {
    const val VERSION = 1

    // phone → band
    const val T_NAV = "nav"        // stav navigácie (oba režimy)
    const val T_FB = "fb"          // frame begin
    const val T_FC = "fc"          // frame chunk
    const val T_FE = "fe"          // frame end
    const val T_VIB = "vib"        // vibrácia
    const val T_CFG = "cfg"        // konfigurácia / režim
    const val T_HELLO_ACK = "hi_ack"

    // band → phone
    const val T_HELLO = "hi"
    const val T_PAN = "pan"
    const val T_RECENTER = "recenter"
    const val T_ZOOM = "zoom"
    const val T_MODE = "mode"
    const val T_ACK = "ack"
    const val T_VIS = "vis"        // aplikácia na náramku viditeľná / skrytá
}

enum class DisplayMode(val wire: String) { MAP("map"), ARROW("arrow") }

/** Minimálny JSON writer bez závislostí (core modul je čisté JVM). V app module stačí kotlinx.serialization. */
class Json private constructor(private val sb: StringBuilder) {
    private var first = true
    private fun key(k: String) { if (!first) sb.append(','); first = false; sb.append('"').append(k).append("\":") }
    fun put(k: String, v: String?) = apply { if (v != null) { key(k); sb.append('"').append(escape(v)).append('"') } }
    fun put(k: String, v: Number?) = apply { if (v != null) { key(k); sb.append(v) } }
    fun put(k: String, v: Boolean?) = apply { if (v != null) { key(k); sb.append(v) } }
    fun build(): String = sb.append('}').toString()

    companion object {
        fun obj(type: String, seq: Int) = Json(StringBuilder("{")).put("v", Proto.VERSION).put("t", type).put("s", seq)
        private fun escape(s: String) = buildString {
            for (c in s) when (c) {
                '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n")
                else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
            }
        }
    }
}

/** Paket navigácie – rovnaký pre šípkový aj mapový režim (mapový k nemu pridáva obrázok). */
data class NavPacket(
    val mode: DisplayMode,
    val dir: String,          // TurnDir.wire
    val dist: String,         // naformátované "150 m"
    val street: String?,      // max ~24 znakov
    val remaining: String?,   // "4,2 km"
    val eta: String?,         // "14:35"
    val offRoute: Boolean,
    val vib: Boolean,
    val roundaboutExit: Int? = null,
) {
    fun encode(seq: Int): String = Json.obj(Proto.T_NAV, seq)
        .put("m", mode.wire).put("dir", dir).put("dist", dist)
        .put("st", street?.take(24)).put("rem", remaining).put("eta", eta)
        .put("off", if (offRoute) true else null).put("vib", if (vib) true else null)
        .put("rx", roundaboutExit)
        .build()
}

/**
 * Rozdelenie obrázka na fb / fc* / fe správy.
 * chunkBytes = surové bajty na kúsok (Base64 → ×4/3). Default 3 KB ≈ 4 KB textu – nastaviť podľa merania.
 */
class FrameChunker(private val chunkBytes: Int = 3 * 1024) {
    fun split(frameId: Int, seqStart: Int, data: ByteArray, w: Int, h: Int, fmt: String, rot: Int): List<String> {
        val crc = CRC32().apply { update(data) }.value
        val n = (data.size + chunkBytes - 1) / chunkBytes
        var seq = seqStart
        val out = ArrayList<String>(n + 2)
        out += Json.obj(Proto.T_FB, seq++).put("id", frameId).put("w", w).put("h", h)
            .put("fmt", fmt).put("rot", rot).put("len", data.size).put("n", n).put("crc", crc).build()
        val enc = Base64.getEncoder()
        for (i in 0 until n) {
            val from = i * chunkBytes
            val to = minOf(data.size, from + chunkBytes)
            out += Json.obj(Proto.T_FC, seq++).put("id", frameId).put("i", i)
                .put("d", enc.encodeToString(data.copyOfRange(from, to))).build()
        }
        out += Json.obj(Proto.T_FE, seq).put("id", frameId).build()
        return out
    }
}

/** Príkazy z náramku (dekódované v app module cez kotlinx.serialization / org.json). */
sealed interface BandCommand {
    data class Hello(val appVer: String, val screenW: Int, val screenH: Int, val caps: List<String>) : BandCommand
    /** Posun v pixeloch zobrazeného (už otočeného) pohľadu; kladné dx = prst doprava. */
    data class Pan(val dx: Int, val dy: Int) : BandCommand
    data object Recenter : BandCommand
    data class Zoom(val delta: Int) : BandCommand
    data class Mode(val mode: DisplayMode) : BandCommand
    data class Ack(val frameId: Int, val ok: Boolean, val missing: List<Int>) : BandCommand
    data class Visibility(val visible: Boolean) : BandCommand
}
