package sk.miband.navigator.fallback

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Záložný režim: číta prebiehajúcu navigačnú notifikáciu Google Maps.
 * Používateľ musí ručne povoliť "Prístup k upozorneniam" (Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).
 *
 * Formát notifikácie nie je verejné API Googlu → parsovanie je best-effort a môže sa zmeniť s update Máp.
 * Typicky: title = "150 m" (vzdialenosť), text = "Hlavná ulica" (ulica), largeIcon = šípka manévru.
 */
class GoogleMapsNotificationListener : NotificationListenerService() {

    data class GmapsNav(val distance: String, val street: String?, val arrow: Bitmap?, val dir: String)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != GMAPS || !sbn.isOngoing) return
        val e = sbn.notification.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val icon: Icon? = sbn.notification.getLargeIcon()
        val bmp = icon?.loadDrawable(this)?.let { d ->
            Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also { b ->
                val c = android.graphics.Canvas(b); d.setBounds(0, 0, 48, 48); d.draw(c)
            }
        }
        _state.value = GmapsNav(
            distance = title.substringBefore('·').trim(),
            street = text?.take(24),
            arrow = bmp,
            dir = ArrowClassifier.classify(bmp), // porovnanie s referenčnými šípkami (perceptual hash)
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == GMAPS) _state.value = null
    }

    companion object {
        const val GMAPS = "com.google.android.apps.maps"
        private val _state = MutableStateFlow<GmapsNav?>(null)
        /** NavigationService v GMAPS režime počúva tento flow a posiela NavPacket na náramok. */
        val state: StateFlow<GmapsNav?> = _state
    }
}

/** Klasifikácia ikony šípky → "left"/"right"/... (MVP: aHash 8×8 voči ~12 referenčným ikonám v assets). */
object ArrowClassifier {
    fun classify(b: Bitmap?): String = "straight" // TODO: dHash + Hammingova vzdialenosť voči referenciám
}
