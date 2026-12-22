package id.optmobileku.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.FeatureLogic
import id.optmobileku.core.Optimizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Paket kenyamanan layar & notifikasi (v1.0.0) di tab Optimasi:
 * batas waktu layar, tetap menyala saat dicas, notifikasi melayang
 * (heads-up), rotasi otomatis, kecerahan adaptif. Semua lewat jalur
 * setting terlacak yang sama (snapshot + read-back + jurnal +
 * Pulihkan Semua), nilai dibatasi rentang pagar tab Rahasia.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComfortSection(
    ready: Boolean,
    onAfterAction: () -> Unit,
    onBusyChange: (String?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Optimizer.ComfortState?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }

    fun reload() {
        if (!ready) return
        scope.launch { state = Optimizer.readComfortState() }
    }

    LaunchedEffect(ready) { if (ready) reload() }
    LaunchedEffect(busy) { onBusyChange(busy) }

    fun doAction(name: String, block: suspend () -> Optimizer.TweakResult) {
        if (busy != null) return
        busy = name
        scope.launch {
            results = try {
                listOf(block())
            } catch (e: CancellationException) {
                busy = null
                throw e
            } catch (e: Exception) {
                listOf(
                    Optimizer.TweakResult(
                        name, false,
                        "Gagal tak terduga — tidak ada yang diklaim berhasil. " +
                            "Coba lagi; rincian teknis ada di Log.",
                    ),
                )
            }
            busy = null
            if (ready) state = Optimizer.readComfortState()
            onAfterAction()
        }
    }

    val enabled = ready && busy == null
    val s = state

    Spacer(Modifier.height(20.dp))
    NeoSectionTitle("KENYAMANAN LAYAR & NOTIFIKASI", modifier = modifier)
    Spacer(Modifier.height(8.dp))
    ResultsCard(busy = busy, results = results)
    NeoCard {
        Text("Batas Waktu Layar", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Layar mati sendiri sesudah tidak disentuh selama ini. Saat ini: " +
                FeatureLogic.screenOffLabel(s?.screenOffTimeout) +
                if (s == null && !ready) " — aktifkan Shizuku dulu." else "",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeatureLogic.SCREEN_OFF_CHOICES.forEach { (ms, label) ->
                NeoChip(
                    label = label,
                    selected = s?.screenOffTimeout?.toIntOrNull() == ms,
                    enabled = enabled,
                ) {
                    doAction("Batas waktu layar") {
                        Optimizer.setComfortValue(
                            context, FeatureLogic.COMFORT_SCREEN_OFF, ms.toString(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ComfortToggle(
            title = "Tetap Menyala Saat Dicas",
            desc = "Layar tidak mati selama charger terhubung (AC/USB/nirkabel). " +
                "Berguna saat membaca atau memantau unduhan; layar menyala terus " +
                "memakai daya dan bisa meninggalkan bayangan di panel OLED.",
            on = s?.stayOnWhilePlugged,
            enabled = enabled,
        ) { on ->
            doAction("Tetap menyala saat dicas") {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_STAY_ON, if (on) "7" else "0",
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ComfortToggle(
            title = "Notifikasi Melayang (Heads-Up)",
            desc = "Notifikasi penting melayang di atas layar. Matikan bila " +
                "mengganggu saat main game atau menonton; notifikasi tetap " +
                "masuk panel seperti biasa.",
            on = s?.headsUpEnabled,
            enabled = enabled,
        ) { on ->
            doAction("Notifikasi melayang") {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_HEADS_UP, if (on) "1" else "0",
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ComfortToggle(
            title = "Rotasi Otomatis",
            desc = "Layar berputar mengikuti arah HP. Sebagian OEM mengabaikan " +
                "kunci ini — hasil verifikasinya dilaporkan apa adanya.",
            on = s?.rotationEnabled,
            enabled = enabled,
        ) { on ->
            doAction("Rotasi otomatis") {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_ROTATION, if (on) "1" else "0",
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ComfortToggle(
            title = "Kecerahan Adaptif",
            desc = "Kecerahan layar menyesuaikan cahaya sekitar secara otomatis. " +
                "Matikan bila kecerahan suka naik-turun sendiri.",
            on = s?.adaptiveBrightness,
            enabled = enabled,
        ) { on ->
            doAction("Kecerahan adaptif") {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_BRIGHTNESS_MODE, if (on) "1" else "0",
                )
            }
        }
        Text(
            "Semua saklar di seksi ini dicatat nilai asalnya dan ikut " +
                "Pulihkan Semua serta Urungkan di tab Log.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun ComfortToggle(
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                desc, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                when (on) {
                    true -> "Status: Aktif ✓"
                    false -> "Status: Mati"
                    null -> "Status: belum terbaca"
                },
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
    }
}
