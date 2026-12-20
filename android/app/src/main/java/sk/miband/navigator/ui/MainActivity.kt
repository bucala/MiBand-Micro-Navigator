package sk.miband.navigator.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text

/**
 * MVP: obrazovky (Compose) – Plánovač (MapLibre + Mapy.com dlaždice, ťuk = waypoint),
 * Zoznam trás / GPX import, Navigácia (štart NavigationService), Nastavenia (režim, zoom, profil).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Text("MiBand Micro Navigator – TODO UI") }
    }
}
