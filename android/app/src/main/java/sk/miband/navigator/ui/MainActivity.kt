package sk.miband.navigator.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import sk.miband.navigator.spike.SpikeActivity

/**
 * MVP: obrazovky (Compose) – Plánovač (MapLibre + Mapy.com dlaždice, ťuk = waypoint),
 * Zoznam trás / GPX import, Navigácia (štart NavigationService), Nastavenia (režim, zoom, profil).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("MiBand Micro Navigator", style = MaterialTheme.typography.titleLarge)
                    Text("TODO: plánovač, trasy, navigácia")
                    Button({ startActivity(Intent(this@MainActivity, SpikeActivity::class.java)) }) {
                        Text("Spike / diagnostika spojenia")
                    }
                }
            }
        }
    }
}
