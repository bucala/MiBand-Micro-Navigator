package sk.miband.navigator.spike

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import sk.miband.navigator.MainApplication
import sk.miband.navigator.bridge.XiaomiWearBridge

/**
 * Diagnostická obrazovka pre krok 0 roadmapy (docs/SPIKE.md).
 * Bez .aar Xiaomi SDK beží proti simulovanému náramku (LoopbackWearSdk) – výsledky vtedy nie sú merania.
 */
class SpikeActivity : ComponentActivity() {
    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bridge = XiaomiWearBridge(this, MainApplication.createWearSdk(this), launchPage = "/pages/spike")
        val runner = SpikeRunner(bridge)
        val device = if (MainApplication.usingRealBand) "${Build.MANUFACTURER} ${Build.MODEL}" else "LOOPBACK (simulácia)"

        setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                val log by runner.log.collectAsState()
                val res by runner.results.collectAsState()
                val link by bridge.state.collectAsState()
                var job by remember { mutableStateOf<Job?>(null) }
                fun run(block: suspend () -> Unit) {
                    if (job?.isActive == true) return
                    job = scope.launch { block() }
                }
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Spike – spojenie s náramkom", style = MaterialTheme.typography.titleLarge)
                    Text("Zariadenie: $device · spojenie: $link")
                    Text("Na náramku otvor stránku pages/spike.", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ run { bridge.connect() } }) { Text("Pripojiť") }
                        Button({ run { runner.ping() } }) { Text("Ping") }
                        Button({ run { runner.maxMessageSize() } }) { Text("Max. správa") }
                        Button({ run { runner.throughput() } }) { Text("Priepustnosť") }
                        Button({ run { runner.image() } }) { Text("Obrázok") }
                        Button({ run { runner.background() } }) { Text("Pozadie 2 min") }
                        OutlinedButton({ run { runner.runAll() } }) { Text("Všetko") }
                        OutlinedButton({ job?.cancel() }) { Text("Stop") }
                        OutlinedButton({
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"; putExtra(Intent.EXTRA_TEXT, res.toCsv(device))
                            }, "Export výsledkov"))
                        }) { Text("Export CSV") }
                    }
                    res.verdict().forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    LazyColumn(Modifier.weight(1f)) {
                        items(log) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
