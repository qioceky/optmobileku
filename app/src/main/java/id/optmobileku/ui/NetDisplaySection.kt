package id.optmobileku.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.Optimizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Seksi JARINGAN & TAMPILAN (v0.3) di tab Optimasi.
 * Punya state + busy sendiri; setiap aksi tetap lewat Optimizer
 * (snapshot + read-back + log). Aksi wm wajib konfirmasi karena
 * tampilannya langsung berubah.
 */
@Composable
fun NetDisplaySection(
    ready: Boolean,
    onAfterAction: () -> Unit,
    onBusyChange: (String?) -> Unit = {},
    jaringanModifier: Modifier = Modifier,
    tampilanModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<Optimizer.NetDisplayState?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
    var dnsHost by remember { mutableStateOf("") }
    var dnsPresetConfirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var wmConfirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    // Revert otomatis wm: sesudah density/size diterapkan, user punya
    // 15 detik mengonfirmasi tampilan terbaca; tanpa konfirmasi,
    // tampilan kembali sendiri ke sebelum aksi.
    var wmRevert by remember {
        mutableStateOf<Pair<String, suspend () -> List<Optimizer.TweakResult>>?>(null)
    }
    var wmSecondsLeft by remember { mutableStateOf(15) }

    fun reload() {
        if (!ready) return
        scope.launch {
            state = Optimizer.readNetDisplayState()
            dnsHost = state?.dnsHost ?: dnsHost
        }
    }

    LaunchedEffect(ready) { if (ready) reload() }
    // Busy seksi ini dilaporkan ke strip status di root agar umpan
    // balik terlihat dekat tab bar, bukan hanya di ujung seksi.
    LaunchedEffect(busy) { onBusyChange(busy) }

    fun doAction(
        name: String,
        onSuccess: ((List<Optimizer.TweakResult>) -> Unit)? = null,
        block: suspend () -> List<Optimizer.TweakResult>,
    ) {
        if (busy != null) return
        busy = name
        scope.launch {
            results = try {
                block()
            } catch (e: CancellationException) {
                busy = null
                throw e
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    id.optmobileku.data.OptStore.addLog(
                        context, "$name GAGAL tak terduga: ${e.message}",
                    )
                }
                listOf(
                        Optimizer.TweakResult(
                            name, false,
                            "Gagal tak terduga — tidak ada yang diklaim berhasil. " +
                                "Coba lagi; rincian teknis ada di Log.",
                        ),
                    )
            }
            busy = null
            state = if (ready) Optimizer.readNetDisplayState() else null
            if (results.any { it.success && !it.info }) onSuccess?.invoke(results)
            onAfterAction()
        }
    }

    // Hitung mundur revert wm; habis waktu tanpa konfirmasi = kembali.
    LaunchedEffect(wmRevert) {
        val pending = wmRevert ?: return@LaunchedEffect
        wmSecondsLeft = 15
        while (wmSecondsLeft > 0) {
            delay(1000)
            if (wmRevert !== pending) return@LaunchedEffect
            wmSecondsLeft--
        }
        if (wmRevert === pending) {
            wmRevert = null
            doAction("Kembalikan tampilan (revert otomatis)") { pending.second() }
        }
    }

    val enabled = ready && busy == null
    val s = state

    // Hasil seksi ini di atas, dekat awal seksi — bukan terkubur
    // sesudah kartu wm di paling bawah.
    Spacer(Modifier.height(20.dp))
    ResultsCard(busy = busy, results = results)

    // ---------------- JARINGAN ----------------
    NeoSectionTitle("JARINGAN", modifier = jaringanModifier)
    Spacer(Modifier.height(8.dp))

    NeoCard {
        Text("DNS Pribadi", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            if (s == null) {
                "Mode saat ini: belum terbaca" +
                    if (ready) " — sedang membaca…" else " — aktifkan Shizuku dulu."
            } else {
                "Mode saat ini: ${dnsModeLabel(s.dnsMode)}${s.dnsHost?.let { " • $it" } ?: ""}"
            },
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("Mati", s?.dnsMode == "off", enabled, Modifier.weight(1f)) {
                doAction("DNS mode Mati") { listOf(Optimizer.setPrivateDnsMode(context, "off", "Mati")) }
            }
            SegButton("Otomatis", s != null && (s.dnsMode == null || s.dnsMode == "opportunistic"), enabled, Modifier.weight(1f)) {
                doAction("DNS mode Otomatis") { listOf(Optimizer.setPrivateDnsMode(context, "opportunistic", "Otomatis")) }
            }
            // Mode Hostname strict: hanya bisa dipilih bila hostname di
            // kolom sah, dan menerapkannya sekaligus (host dulu, baru
            // mode) — tidak ada mode strict tanpa hostname.
            SegButton(
                "Hostname", s?.dnsMode == "hostname",
                enabled && Optimizer.isValidDnsHostname(dnsHost),
                Modifier.weight(1f),
            ) {
                doAction("DNS hostname") { Optimizer.setPrivateDnsHost(context, dnsHost) }
            }
        }
        Spacer(Modifier.height(12.dp))
        NeoTextField(
            value = dnsHost,
            onValueChange = { dnsHost = it },
            label = { Text("Hostname DNS (mis. dns.contoh.com)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Preset sekali ketuk (netral, tanpa penyaring iklan/konten):",
            color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            id.optmobileku.core.FeatureLogic.DNS_PRESETS.forEach { (label, host) ->
                NeoChip(
                    label = "$label ($host)",
                    selected = s?.dnsMode == "hostname" && s.dnsHost == host,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { dnsPresetConfirm = label to host }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (dnsHost.isNotBlank() && !Optimizer.isValidDnsHostname(dnsHost)) {
            Text(
                "Hostname belum sah: pakai nama host saja tanpa spasi, port, path, " +
                    "atau karakter shell.",
                color = ErrorText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Text(
            "Mode Hostname bersifat ketat: hostname salah/tidak mendukung " +
                "DNS-over-TLS membuat internet tampak mati. Pulihkan dari sini " +
                "(mode Otomatis/Pulihkan Semua) atau Pengaturan > DNS Pribadi.",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(8.dp))
        NeoButton(
            "Terapkan Hostname DNS", fill = CardSurface,
            enabled = enabled && Optimizer.isValidDnsHostname(dnsHost),
        ) {
            doAction("DNS hostname") { Optimizer.setPrivateDnsHost(context, dnsHost) }
        }
    }
    Spacer(Modifier.height(12.dp))

    NeoCard {
        ToggleRowV03(
            title = "Penghemat Data (semua aplikasi)",
            desc = "Aplikasi tidak bisa memakai data di latar belakang kecuali diizinkan per aplikasi di Pengaturan sistem.",
            on = s?.restrictBackground,
            enabled = enabled,
        ) { on -> doAction("Penghemat data") { listOf(Optimizer.setRestrictBackground(context, on)) } }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ToggleRowV03(
            title = "Pemindaian Wi-Fi Selalu Aktif",
            desc = "Bila mati, hemat baterai tapi lokasi berbasis Wi-Fi jadi kurang akurat. Bawaan Android biasanya aktif.",
            on = s?.wifiScanAlways,
            enabled = enabled,
        ) { on -> doAction("Pemindaian Wi-Fi") { listOf(Optimizer.setWifiScanAlways(context, on)) } }
    }

    // ---------------- TAMPILAN ----------------
    Spacer(Modifier.height(20.dp))
    NeoSectionTitle("TAMPILAN", modifier = tampilanModifier)
    Spacer(Modifier.height(8.dp))

    NeoCard {
        Text("Skala Font", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Ukuran teks sistem. Saat ini: ${s?.fontScale ?: "bawaan (1.0)"}",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("0.85" to "Kecil", "1" to "Normal", "1.15" to "Besar", "1.3" to "XL").forEach { (v, label) ->
                SegButton(label, s?.fontScale?.toFloatOrNull() == v.toFloatOrNull(), enabled, Modifier.weight(1f)) {
                    doAction("Skala font") { listOf(Optimizer.setFontScale(context, v)) }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    NeoCard(fill = WarnFill) {
        Text("Refresh Rate — Eksperimental", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Saat ini: puncak ${s?.peakHz ?: "bawaan"} • minimum ${s?.minHz ?: "bawaan"}" +
                if (s?.isTranssion == true) {
                    " • mode XOS ${s?.tranRefreshMode ?: "tidak terbaca"}"
                } else {
                    " • jalur vendor merek ini belum didukung"
                },
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        var refreshDetail by rememberSaveable { mutableStateOf(false) }
        if (refreshDetail) {
            Text(
                "Menulis jalur generik Android (peak_refresh_rate). Jalur vendor " +
                    "Transsion/XOS (tran_refresh_mode dkk) HANYA ditulis di HP " +
                    "Transsion (Infinix/Tecno/itel) atau bila kuncinya sudah ada; " +
                    "di merek lain kunci tran_* dilewati dan dilaporkan dilewati, " +
                    "bukan pura-pura berhasil. Hasil tiap kunci terverifikasi satu-satu.\n" +
                    "Catatan terverifikasi di Infinix (XOS): pengaturan ini menentukan PLAFON refresh. " +
                    "Di tampilan umum, XOS menahan refresh di 90Hz dari pabriknya (dari Pengaturan bawaan pun sama); " +
                    "120/144Hz-nya aktif di game & aplikasi terpilih. Jadi plafon 144 di sini = plafon 144 di Pengaturan bawaan.",
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        TextButton(
            onClick = { refreshDetail = !refreshDetail },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                if (refreshDetail) "Tutup rincian" else "Kenapa plafon 90Hz? Baca rincian",
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(12.dp))
        // Font-scale ekstrem: 4 tombol sebaris rawan label terpotong,
        // jadi dua baris 2+2.
        val hzOptions = listOf("60", "90", "120", "144")
        if (LocalDensity.current.fontScale >= 1.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hzOptions.chunked(2).forEach { rowHz ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowHz.forEach { hz ->
                            SegButton(
                                "${hz}Hz",
                                s?.peakHz?.toFloatOrNull() == hz.toFloatOrNull(),
                                enabled, Modifier.weight(1f),
                            ) {
                                doAction("Refresh rate $hz") {
                                    Optimizer.setPeakRefreshRate(context, hz)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hzOptions.forEach { hz ->
                    SegButton("${hz}Hz", s?.peakHz?.toFloatOrNull() == hz.toFloatOrNull(), enabled, Modifier.weight(1f)) {
                        doAction("Refresh rate $hz") { Optimizer.setPeakRefreshRate(context, hz) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeoButton("Lepas Semua", fill = CardSurface, enabled = enabled, modifier = Modifier.weight(1f)) {
                doAction("Refresh rate lepas") { Optimizer.clearPeakRefreshRate(context) }
            }
            NeoButton("Diagnosis ke Log", fill = CardSurface, enabled = enabled, modifier = Modifier.weight(1f)) {
                doAction("Diagnosis refresh") { listOf(Optimizer.diagnoseRefreshRate(context)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        NeoButton(
            if (s?.minHz != null) "Matikan Paksa Refresh Tetap" else "Paksa Refresh Tetap (Boros Baterai)",
            fill = CardSurface, enabled = enabled,
        ) {
            doAction("Paksa refresh tetap") {
                listOf(Optimizer.setForceConstantRefresh(context, s?.minHz == null))
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    var lanjutanOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = "Lanjutan — Kepadatan & Ukuran Layar (wm)",
        expanded = lanjutanOpen,
        onToggle = { lanjutanOpen = !lanjutanOpen },
    ) {
    NeoCard {
        Text("Kepadatan Layar (wm density)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Fisik: ${s?.densityPhysical ?: "?"} dpi • Override: ${s?.densityOverride ?: "tidak ada (bawaan)"}\n" +
                "Mengubah dpi mengubah ukuran tampilan seketika. Tombol Reset selalu tersedia.",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("−20 dpi", false, enabled, Modifier.weight(1f)) {
                val cur = (s?.densityOverride ?: s?.densityPhysical)?.toIntOrNull()
                if (cur != null) {
                    val beforeOverride = s?.densityOverride?.toIntOrNull()
                    wmConfirm = "Kepadatan jadi ${cur - 20} dpi? Tampilan akan berubah " +
                        "seketika. Sesudahnya kamu punya 15 detik mengonfirmasi " +
                        "tampilan terbaca; tanpa konfirmasi, tampilan kembali sendiri." to {
                        doAction(
                            "Kepadatan layar",
                            onSuccess = {
                                wmRevert = "Kepadatan layar ${cur - 20} dpi" to {
                                    val r = Optimizer.revertWmDensity(context, beforeOverride)
                                    if (r.success) listOf(r)
                                    else listOf(r, Optimizer.resetWmDensity(context))
                                }
                            },
                        ) { listOf(Optimizer.setWmDensity(context, cur - 20)) }
                    }
                }
            }
            SegButton("+20 dpi", false, enabled, Modifier.weight(1f)) {
                val cur = (s?.densityOverride ?: s?.densityPhysical)?.toIntOrNull()
                if (cur != null) {
                    val beforeOverride = s?.densityOverride?.toIntOrNull()
                    wmConfirm = "Kepadatan jadi ${cur + 20} dpi? Tampilan akan berubah " +
                        "seketika. Sesudahnya kamu punya 15 detik mengonfirmasi " +
                        "tampilan terbaca; tanpa konfirmasi, tampilan kembali sendiri." to {
                        doAction(
                            "Kepadatan layar",
                            onSuccess = {
                                wmRevert = "Kepadatan layar ${cur + 20} dpi" to {
                                    val r = Optimizer.revertWmDensity(context, beforeOverride)
                                    if (r.success) listOf(r)
                                    else listOf(r, Optimizer.resetWmDensity(context))
                                }
                            },
                        ) { listOf(Optimizer.setWmDensity(context, cur + 20)) }
                    }
                }
            }
            SegButton("Reset", false, enabled, Modifier.weight(1f)) {
                doAction("Kepadatan reset") { listOf(Optimizer.resetWmDensity(context)) }
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    NeoCard {
        Text("Ukuran Layar (wm size)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Fisik: ${s?.sizePhysical ?: "?"} • Override: ${s?.sizeOverride ?: "tidak ada (bawaan)"}\n" +
                "Mode 90% memberi sedikit ruang ekstra & bisa membantu sebagian game. Reset untuk kembali.",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("90%", false, enabled, Modifier.weight(1f)) {
                val beforeOverride = s?.sizeOverride
                wmConfirm = "Ukuran layar jadi 90% dari fisik? Tampilan akan berubah " +
                    "seketika. Sesudahnya kamu punya 15 detik mengonfirmasi " +
                    "tampilan terbaca; tanpa konfirmasi, tampilan kembali sendiri." to {
                    doAction(
                        "Ukuran layar",
                        onSuccess = {
                            wmRevert = "Ukuran layar 90%" to {
                                val r = Optimizer.revertWmSize(context, beforeOverride)
                                if (r.success) listOf(r)
                                else listOf(r, Optimizer.resetWmSize(context))
                            }
                        },
                    ) { listOf(Optimizer.setWmSizePercent(context, 90)) }
                }
            }
            SegButton("Reset", false, enabled, Modifier.weight(1f)) {
                doAction("Ukuran reset") { listOf(Optimizer.resetWmSize(context)) }
            }
        }
    }
    }
    val dnsPreset = dnsPresetConfirm
    if (dnsPreset != null) {
        NeoDialog(
            onDismissRequest = { dnsPresetConfirm = null },
            title = { Text("Pakai DNS ${dnsPreset.first}?") },
            text = {
                Text(
                    "DNS Pribadi diatur ke mode Hostname ketat dengan hostname " +
                        "${dnsPreset.second}. Preset ini netral (tanpa penyaring " +
                        "iklan/konten). Bila jaringanmu memblokir DNS-over-TLS, " +
                        "internet bisa tampak mati — pulihkan dari sini (mode " +
                        "Otomatis/Pulihkan Semua) atau Pengaturan > DNS Pribadi. " +
                        "Nilai asal dicatat dan ikut Pulihkan Semua.",
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    dnsPresetConfirm = null
                    dnsHost = dnsPreset.second
                    doAction("DNS preset ${dnsPreset.first}") {
                        Optimizer.setPrivateDnsHost(context, dnsPreset.second)
                    }
                }) { Text("Ya, Terapkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { dnsPresetConfirm = null }) { Text("Batal") }
            },
        )
    }
    val confirm = wmConfirm
    if (confirm != null) {
        NeoDialog(
            onDismissRequest = { wmConfirm = null },
            title = { Text("Ubah Tampilan?") },
            text = { Text(confirm.first) },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    wmConfirm = null
                    confirm.second()
                }) { Text("Ya, Ubah", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { wmConfirm = null }) { Text("Batal") } }
        )
    }
    val revert = wmRevert
    if (revert != null) {
        NeoDialog(
            onDismissRequest = {
                // Menutup dialog tanpa konfirmasi = kembalikan sekarang.
                wmRevert = null
                doAction("Kembalikan tampilan") { revert.second() }
            },
            title = { Text("Tampilan Terbaca?") },
            text = {
                Text(
                    "${revert.first} diterapkan. Bila tampilan ini terbaca dan " +
                        "terketuk, ketuk Tetap Pakai. Tanpa konfirmasi, tampilan " +
                        "kembali sendiri dalam $wmSecondsLeft detik.",
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = { wmRevert = null }) {
                    Text("Tetap Pakai", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = {
                    wmRevert = null
                    doAction("Kembalikan tampilan") { revert.second() }
                }) { Text("Kembalikan Sekarang") }
            },
        )
    }
}

@Composable
private fun SegButton(
    label: String,
    isCurrent: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    NeoChip(
        label = label,
        selected = isCurrent,
        enabled = enabled,
        modifier = modifier,
        onClick = onClick,
    )
}

@Composable
private fun ToggleRowV03(
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(desc, color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
                Text(
                    when (on) {
                        true -> "Status: Aktif ✓"
                        false -> "Status: Mati"
                        null -> "Status: belum terbaca"
                    },
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)
                )
        }
        Spacer(Modifier.width(12.dp))
        NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
    }
}

private fun dnsModeLabel(mode: String?): String = when (mode) {
    "off" -> "Mati"
    "hostname" -> "Hostname"
    "opportunistic" -> "Otomatis"
    null -> "Otomatis (bawaan)"
    else -> mode
}
