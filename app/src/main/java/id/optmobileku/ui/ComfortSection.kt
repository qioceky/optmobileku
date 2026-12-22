package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.saveable.rememberSaveable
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
    externalBusy: String? = null,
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
        if (busy != null || externalBusy != null) return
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
                        L10n.s(R.string.app_gagal_tak_terduga_tidak_d1384a),
                    ),
                )
            }
            busy = null
            if (ready) state = Optimizer.readComfortState()
            onAfterAction()
        }
    }

    val enabled = ready && busy == null && externalBusy == null
    val s = state

    Spacer(Modifier.height(OptSpace.xl))
    ResultsCard(busy = busy, results = results)
    // Kenyamanan terlipat: 4 saklar + batas layar tidak lagi
    // memakan ±600dp tampilan awal tab Optimasi.
    var comfortOpen by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
    NeoAccordion(
        title = L10n.s(R.string.comfort_kenyamanan_layar_notifikasi_4394e5),
        icon = OptIcons.Sun,
        expanded = comfortOpen,
        onToggle = { comfortOpen = !comfortOpen },
    ) {
    NeoCard {
        NeoSubTitle(OptIcons.Clock, L10n.s(R.string.comfort_batas_waktu_layar_ee9e30))
        Text(
            L10n.s(R.string.comfort_layar_mati_sendiri_sesudah_382507, FeatureLogic.screenOffLabel(s?.screenOffTimeout), if (s == null && !ready) L10n.s(R.string.misc_aktifkan_shizuku_dulu_fac32e) else ""),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(OptSpace.md))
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
                    doAction(L10n.s(R.string.feat_batas_waktu_layar_2b2fd0)) {
                        Optimizer.setComfortValue(
                            context, FeatureLogic.COMFORT_SCREEN_OFF, ms.toString(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        ComfortToggle(
            icon = OptIcons.Sun,
            title = L10n.s(R.string.comfort_tetap_menyala_saat_dicas_f4b9a6),
            desc = L10n.s(R.string.comfort_layar_tidak_mati_selama_cc186c),
            on = s?.stayOnWhilePlugged,
            enabled = enabled,
        ) { on ->
            doAction(L10n.s(R.string.feat_tetap_menyala_saat_dicas_bcc05a)) {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_STAY_ON, if (on) "7" else "0",
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        ComfortToggle(
            icon = OptIcons.Bell,
            title = L10n.s(R.string.comfort_notifikasi_melayang_heads_up_8c845d),
            desc = L10n.s(R.string.comfort_notifikasi_penting_melayang_di_283c4e),
            on = s?.headsUpEnabled,
            enabled = enabled,
        ) { on ->
            doAction(L10n.s(R.string.comfort_notifikasi_melayang_483ba0)) {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_HEADS_UP, if (on) "1" else "0",
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        ComfortToggle(
            icon = OptIcons.Rotate,
            title = L10n.s(R.string.comfort_rotasi_otomatis_4fe562),
            desc = L10n.s(R.string.comfort_layar_berputar_mengikuti_arah_05c79b),
            on = s?.rotationEnabled,
            enabled = enabled,
        ) { on ->
            doAction(L10n.s(R.string.feat_rotasi_otomatis_6973e5)) {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_ROTATION, if (on) "1" else "0",
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        ComfortToggle(
            icon = OptIcons.Sun,
            title = L10n.s(R.string.comfort_kecerahan_adaptif_7aae74),
            desc = L10n.s(R.string.comfort_kecerahan_layar_menyesuaikan_cahaya_c213ff),
            on = s?.adaptiveBrightness,
            enabled = enabled,
        ) { on ->
            doAction(L10n.s(R.string.feat_kecerahan_adaptif_32c034)) {
                Optimizer.setComfortValue(
                    context, FeatureLogic.COMFORT_BRIGHTNESS_MODE, if (on) "1" else "0",
                )
            }
        }
        Text(
            L10n.s(R.string.comfort_semua_saklar_di_seksi_687806),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    }
    }
}

@Composable
private fun ComfortToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NeoIconBox(icon)
        Spacer(Modifier.width(OptSpace.md))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = OptType.title)
            Text(
                desc, color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (on == null) {
                Text(
                    L10n.s(R.string.app_status_belum_terbaca_8df63f),
                    fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(OptSpace.md))
        NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
    }
}
