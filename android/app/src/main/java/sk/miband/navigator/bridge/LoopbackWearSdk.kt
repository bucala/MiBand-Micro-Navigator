package sk.miband.navigator.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Simulovaný náramok bez hardvéru – na vyskúšanie spike obrazovky a FrameSchedulera v emulátore.
 * Odpovedá na sp_* správy rovnako ako vela/src/pages/spike/index.ux.
 * Výsledky z neho NIE SÚ merania – len kontrola, že meracia logika funguje.
 */
class LoopbackWearSdk(
    private val latencyMs: Long = 120,
    private val bytesPerSec: Int = 8 * 1024,
    private val maxMessageChars: Int = 6000,
) : WearSdk {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val link = Mutex() // sériová linka: správy idú za sebou ako cez BLE
    private var listener: ((ByteArray) -> Unit)? = null
    private var blkGot = 0; private var blkBytes = 0L; private var blkStart = 0L
    private var bgGot = 0

    override suspend fun firstConnectedNode() = "loopback"
    override suspend fun hasPermission(node: String) = true
    override suspend fun requestPermission(node: String) = true
    override suspend fun isWearAppInstalled(node: String) = true
    override suspend fun launchWearApp(node: String, uri: String) = true
    override fun addMessageListener(node: String, cb: (ByteArray) -> Unit) { listener = cb }
    override fun removeMessageListener(node: String) { listener = null }
    override fun onConnectionChanged(node: String, cb: (Boolean) -> Unit) = cb(true)

    override suspend fun sendMessage(node: String, data: ByteArray): Boolean {
        if (data.size > maxMessageChars) return false
        link.withLock { delay(data.size * 1000L / bytesPerSec) } // prenosový čas
        scope.launch { delay(latencyMs / 2); respond(data.decodeToString()) }
        return true
    }

    private suspend fun respond(text: String) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
        val id = m.optInt("id")
        val reply: JSONObject? = when (m.optString("t")) {
            "sp_ping" -> JSONObject().put("t", "sp_pong").put("id", id).put("t0", m.optLong("t0"))
            "sp_echo" -> JSONObject().put("t", "sp_echo_ack").put("id", id).put("len", text.length)
            "sp_blk" -> {
                if (blkGot == 0) blkStart = System.currentTimeMillis()
                blkGot++; blkBytes += text.length; null
            }
            "sp_end" -> JSONObject().put("t", "sp_end_ack").put("id", id).put("got", blkGot).put("bytes", blkBytes)
                .put("ms", System.currentTimeMillis() - blkStart).also { blkGot = 0; blkBytes = 0 }
            "sp_bg" -> { bgGot++; null }
            "sp_bg_q" -> JSONObject().put("t", "sp_bg_rep").put("id", id).put("got", bgGot).put("gap", 5000).also { bgGot = 0 }
            "fe" -> JSONObject().put("t", "ack").put("id", id).put("ok", true)
            else -> null
        }
        if (reply != null) { delay(latencyMs / 2); listener?.invoke(reply.put("v", 1).toString().encodeToByteArray()) }
    }
}
