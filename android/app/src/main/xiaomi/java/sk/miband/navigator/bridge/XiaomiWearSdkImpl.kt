package sk.miband.navigator.bridge

import android.content.Context
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.Node
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener
import sk.miband.navigator.BuildConfig
import com.xiaomi.xms.wearable.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Reálna implementácia nad Xiaomi Wear Third-Party App SDK.
 *
 * Tento súbor sa kompiluje LEN ak je v app/libs/ .aar súbor SDK (pozri app/build.gradle.kts → sourceSets "xiaomi").
 * ⚠ Mená tried a metód sú podľa verejnej dokumentácie SDK; ak sa v stiahnutej verzii líšia, uprav ich tu –
 * zvyšok aplikácie pozná len rozhranie [WearSdk]. Krok 1 spiku = dostať tento súbor do kompilovateľného stavu.
 */
class XiaomiWearSdkImpl(ctx: Context) : WearSdk {
    private val nodeApi = Wearable.getNodeApi(ctx)
    private val authApi = Wearable.getAuthApi(ctx)
    private val messageApi = Wearable.getMessageApi(ctx)
    private val serviceApi = Wearable.getServiceApi(ctx)

    /**
     * Niektoré verzie Mi Fitness vracajú prázdne connectedNodes, hoci náramok je pripojený
     * (rovnaký problém rieši VelaWatchNav). Záchrana: WEAR_NODE_ID z local.properties.
     */
    override suspend fun firstConnectedNode(): String? =
        nodeApi.connectedNodes.await()?.firstOrNull()?.let { (it as Node).id }
            ?: BuildConfig.WEAR_NODE_ID.takeIf { it.isNotBlank() }

    override suspend fun hasPermission(node: String): Boolean =
        PERMS.all { authApi.checkPermission(node, it).await() == true }

    // DEVICE_MANAGER = správy a spúšťanie appky, NOTIFY = posielanie správ do appky na náramku
    override suspend fun requestPermission(node: String): Boolean =
        authApi.requestPermission(node, *PERMS).await()?.size == PERMS.size

    override suspend fun isWearAppInstalled(node: String): Boolean =
        nodeApi.isWearAppInstalled(node).await() == true

    override suspend fun launchWearApp(node: String, uri: String): Boolean =
        runCatching { nodeApi.launchWearApp(node, uri).await(); true }.getOrDefault(false)

    override suspend fun sendMessage(node: String, data: ByteArray): Boolean =
        runCatching { messageApi.sendMessage(node, data).await(); true }.getOrDefault(false)

    override fun addMessageListener(node: String, cb: (ByteArray) -> Unit) {
        messageApi.addListener(node, OnMessageReceivedListener { _, bytes -> cb(bytes) })
    }

    override fun removeMessageListener(node: String) { messageApi.removeListener(node) }

    /** Stav spojenia so službou Mi Fitness (cez ňu ide všetko BLE). Pri odpojení treba connect() znova. */
    override fun onConnectionChanged(node: String, cb: (Boolean) -> Unit) {
        serviceApi.registerServiceConnectionListener(object : OnServiceConnectionListener {
            override fun onServiceConnected() = cb(true)
            override fun onServiceDisconnected() = cb(false)
        })
        cb(true)
    }

    private companion object {
        val PERMS = arrayOf(Permission.DEVICE_MANAGER, Permission.NOTIFY)
    }
}

private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c ->
    addOnSuccessListener { if (c.isActive) c.resume(it) }
    addOnFailureListener { if (c.isActive) c.resume(null) }
}
