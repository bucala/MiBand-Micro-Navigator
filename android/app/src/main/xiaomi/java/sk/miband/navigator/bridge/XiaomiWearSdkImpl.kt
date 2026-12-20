package sk.miband.navigator.bridge

import android.content.Context
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.Node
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

    override suspend fun firstConnectedNode(): String? =
        nodeApi.connectedNodes.await()?.firstOrNull()?.let { (it as Node).id }

    override suspend fun hasPermission(node: String): Boolean =
        authApi.checkPermission(node, Permission.DEVICE_MANAGER).await() == true

    override suspend fun requestPermission(node: String): Boolean =
        authApi.requestPermission(node, Permission.DEVICE_MANAGER).await()?.isNotEmpty() == true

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

    override fun onConnectionChanged(node: String, cb: (Boolean) -> Unit) {
        // ⚠ SDK má ServiceApi / listener stavu spojenia – doplniť podľa verzie; zatiaľ predpokladáme pripojené.
        cb(true)
    }
}

private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c ->
    addOnSuccessListener { if (c.isActive) c.resume(it) }
    addOnFailureListener { if (c.isActive) c.resume(null) }
}
