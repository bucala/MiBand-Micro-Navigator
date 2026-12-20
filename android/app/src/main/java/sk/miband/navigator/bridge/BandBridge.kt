package sk.miband.navigator.bridge

import android.content.Context
import android.util.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import sk.miband.navigator.core.protocol.BandCommand
import sk.miband.navigator.core.protocol.DisplayMode
import sk.miband.navigator.core.protocol.Proto
import kotlin.coroutines.resume

enum class LinkState { DISCONNECTED, NO_PERMISSION, APP_NOT_INSTALLED, CONNECTED }

/** Abstrakcia transportu → Xiaomi Wear SDK v produkcii, fake/loopback v testoch a emulátore. */
interface BandBridge {
    val state: StateFlow<LinkState>
    val commands: SharedFlow<BandCommand>
    /** Surové správy z náramku (spike, ladenie). */
    val raw: SharedFlow<String>
    suspend fun connect()
    suspend fun send(json: String): Boolean
    fun close()
}

/** Parsovanie správ z náramku (JSON → BandCommand). */
object BandMessageParser {
    fun parse(raw: String): BandCommand? = runCatching {
        val o = JSONObject(raw)
        when (o.getString("t")) {
            Proto.T_HELLO -> BandCommand.Hello(
                o.optString("ver"), o.optInt("w", 192), o.optInt("h", 490),
                o.optJSONArray("caps")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            )
            Proto.T_PAN -> BandCommand.Pan(o.optInt("dx"), o.optInt("dy"))
            Proto.T_RECENTER -> BandCommand.Recenter
            Proto.T_ZOOM -> BandCommand.Zoom(o.optInt("d"))
            Proto.T_MODE -> BandCommand.Mode(if (o.optString("m") == "arrow") DisplayMode.ARROW else DisplayMode.MAP)
            Proto.T_ACK -> BandCommand.Ack(
                o.getInt("id"), o.optBoolean("ok", true),
                o.optJSONArray("miss")?.let { a -> List(a.length()) { a.getInt(it) } } ?: emptyList(),
            )
            Proto.T_VIS -> BandCommand.Visibility(o.optBoolean("on", true))
            else -> null
        }
    }.getOrNull()
}

/**
 * Implementácia nad Xiaomi Wear Third-Party App SDK (com.xiaomi.xms.wearable, .aar z Xiaomi developer portálu).
 *
 * Predpoklady (podľa dokumentácie SDK – overiť voči verzii, ktorú stiahneš):
 *  - Android package name == package name v manifest.json Vela aplikácie, rovnaký podpisový fingerprint
 *    zaregistrovaný v Xiaomi developer konzole.
 *  - Mi Fitness (Xiaomi Wear) je nainštalovaný a náramok spárovaný.
 *  - Používateľ udelí povolenie DEVICE_MANAGER (AuthApi.requestPermission).
 *
 * Volania SDK sú zabalené v reflexii-free adaptéri [WearSdk], aby sa dal modul skompilovať aj bez .aar
 * (stub v debug flavore) – reálnu implementáciu doplň po pridaní knižnice.
 */
class XiaomiWearBridge(
    private val ctx: Context,
    private val sdk: WearSdk,
    /** Stránka Vela appky, ktorá sa otvorí na náramku po pripojení (spike: "/pages/spike"). */
    private val launchPage: String = "/pages/index",
) : BandBridge {
    override val state = MutableStateFlow(LinkState.DISCONNECTED)
    override val commands = MutableSharedFlow<BandCommand>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val raw = MutableSharedFlow<String>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var nodeId: String? = null

    override suspend fun connect() {
        val node = sdk.firstConnectedNode() ?: run { state.value = LinkState.DISCONNECTED; return }
        if (!sdk.hasPermission(node)) {
            if (!sdk.requestPermission(node)) { state.value = LinkState.NO_PERMISSION; return }
        }
        if (!sdk.isWearAppInstalled(node)) { state.value = LinkState.APP_NOT_INSTALLED; return }
        nodeId = node
        sdk.launchWearApp(node, launchPage) // otvorí appku na náramku (ak to SDK/FW dovolí)
        sdk.addMessageListener(node) { bytes ->
            val text = bytes.decodeToString()
            raw.tryEmit(text)
            BandMessageParser.parse(text)?.let { commands.tryEmit(it) }
        }
        sdk.onConnectionChanged(node) { connected ->
            state.value = if (connected) LinkState.CONNECTED else LinkState.DISCONNECTED
        }
        state.value = LinkState.CONNECTED
    }

    override suspend fun send(json: String): Boolean {
        val n = nodeId ?: return false
        return sdk.sendMessage(n, json.encodeToByteArray()).also { ok ->
            if (!ok) Log.w("MBN", "send failed (${json.length} B)")
        }
    }

    override fun close() { nodeId?.let { sdk.removeMessageListener(it) }; nodeId = null }
}

/**
 * Tenký adaptér nad Xiaomi Wear SDK. Implementácia (zjednodušene, mená tried podľa SDK dokumentácie):
 *
 * ```
 * val nodeApi = Wearable.getNodeApi(ctx)
 * nodeApi.connectedNodes.addOnSuccessListener { nodes -> ... nodes[0].id }
 * Wearable.getAuthApi(ctx).checkPermission(nodeId, Permission.DEVICE_MANAGER)
 * Wearable.getAuthApi(ctx).requestPermission(nodeId, Permission.DEVICE_MANAGER)
 * nodeApi.isWearAppInstalled(nodeId)
 * Wearable.getMessageApi(ctx).sendMessage(nodeId, bytes)
 * Wearable.getMessageApi(ctx).addListener(nodeId) { _, data -> ... }
 * nodeApi.launchWearApp(nodeId, "/pages/index")   // otvorí Vela app na náramku
 * ```
 */
interface WearSdk {
    suspend fun firstConnectedNode(): String?
    suspend fun hasPermission(node: String): Boolean
    suspend fun requestPermission(node: String): Boolean
    suspend fun isWearAppInstalled(node: String): Boolean
    suspend fun launchWearApp(node: String, uri: String): Boolean
    suspend fun sendMessage(node: String, data: ByteArray): Boolean
    fun addMessageListener(node: String, cb: (ByteArray) -> Unit)
    fun removeMessageListener(node: String)
    fun onConnectionChanged(node: String, cb: (Boolean) -> Unit)
}

/** Pomocník: Task-like API → suspend (ak SDK vracia Task s addOnSuccess/FailureListener). */
suspend fun <T> awaitCallback(block: (onOk: (T) -> Unit, onErr: (Throwable) -> Unit) -> Unit): T? =
    suspendCancellableCoroutine { cont ->
        block({ if (cont.isActive) cont.resume(it) }, { if (cont.isActive) cont.resume(null) })
    }
