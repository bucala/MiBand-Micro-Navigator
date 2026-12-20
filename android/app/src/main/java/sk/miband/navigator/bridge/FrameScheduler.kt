package sk.miband.navigator.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import sk.miband.navigator.core.protocol.BandCommand
import sk.miband.navigator.core.protocol.FrameChunker
import sk.miband.navigator.core.protocol.NavPacket
import sk.miband.navigator.imaging.FrameResult

/**
 * Riadenie toku na BLE:
 *  - max. 1 snímok "vo vzduchu"; nový snímok nahradí čakajúci (latest-wins, žiadna fronta),
 *  - NAV pakety (malé) majú prednosť a posielajú sa vždy hneď,
 *  - po FE čakáme na ACK (timeout 6 s od začiatku prenosu) – pri chýbajúcich kúskoch dopošleme len tie,
 *  - min. interval medzi snímkami (adaptívne 1–2 s, pri geste hneď),
 *  - rovnaký hash obrázka → neposielať vôbec.
 */
class FrameScheduler(
    private val scope: CoroutineScope,
    private val bridge: BandBridge,
    private val chunker: FrameChunker = FrameChunker(),
    var minIntervalMs: Long = 1500,
) {
    private var seq = 0
    private var frameId = 0
    private var pending: FrameResult? = null
    private var pendingUrgent = false
    private var lastHash: String? = null
    private var lastSentAt = 0L
    private var worker: Job? = null
    var bandVisible = true

    private var lastNav: NavPacket? = null

    /** NAV sa posiela len pri zmene obsahu (alebo s vibráciou); data class equals = porovnanie polí. */
    suspend fun sendNav(p: NavPacket, force: Boolean = false) {
        if (!force && !p.vib && p == lastNav) return
        lastNav = p
        bridge.send(p.encode(++seq))
    }

    /** urgent = odpoveď na gesto (pan/recenter) → ignoruje minIntervalMs. */
    fun offerFrame(f: FrameResult, urgent: Boolean = false) {
        if (!bandVisible || f.hash == lastHash) return
        pending = f
        pendingUrgent = pendingUrgent || urgent
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (true) {
                val next = pending ?: break
                pending = null
                val urgentNow = pendingUrgent.also { pendingUrgent = false }
                if (!urgentNow) {
                    val wait = minIntervalMs - (System.currentTimeMillis() - lastSentAt)
                    if (wait > 0) delay(wait)
                    // počas čakania mohol prísť novší snímok
                    if (pending != null) continue
                }
                transmit(next)
            }
        }
    }

    private suspend fun transmit(f: FrameResult) {
        val id = ++frameId
        val msgs = chunker.split(id, seq + 1, f.bytes, f.width, f.height, f.format.wire, f.rotation)
        seq += msgs.size
        // Odber ACK spustíme PRED odoslaním (SharedFlow nemá replay → inak by sme rýchly ACK prepásli).
        val ackWait = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(6000) {
                bridge.commands.filterIsInstance<BandCommand.Ack>().first { it.frameId == id }
            }
        }
        for (m in msgs) if (!bridge.send(m)) { ackWait.cancel(); return }
        lastSentAt = System.currentTimeMillis()
        val ack = ackWait.await()
        when {
            ack == null -> Unit // náramok nestihol / spí – ďalší snímok to opraví
            ack.ok -> lastHash = f.hash
            ack.missing.isNotEmpty() && pending == null -> {
                // FC správy majú index i → pošli znovu len chýbajúce + FE
                val fc = msgs.subList(1, msgs.size - 1)
                ack.missing.mapNotNull { fc.getOrNull(it) }.forEach { bridge.send(it) }
                bridge.send(msgs.last())
            }
        }
    }
}
