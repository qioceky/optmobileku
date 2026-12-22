package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
    externalBusy: String? = null,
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
        force: Boolean = false,
        block: suspend () -> List<Optimizer.TweakResult>,
    ) {
        if (busy != null || (!force && externalBusy != null)) return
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
                        context, L10n.s(R.string.app_gagal_tak_terduga_a20997, name, e.message),
                    )
                }
                listOf(
                        Optimizer.TweakResult(
                            name, false,
                            L10n.s(R.string.app_gagal_tak_terduga_tidak_d1384a),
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
            doAction(L10n.s(R.string.net_kembalikan_tampilan_revert_otomatis_f00318), force = true) { pending.second() }
        }
    }

    val enabled = ready && busy == null && externalBusy == null
    val s = state

    // Hasil seksi ini di atas, dekat awal seksi — bukan terkubur
    // sesudah kartu wm di paling bawah.
    Spacer(Modifier.height(OptSpace.xl))
    ResultsCard(busy = busy, results = results)

    // ---------------- JARINGAN ----------------
    NeoSectionTitle(L10n.s(R.string.net_jaringan_5ae5f9), modifier = jaringanModifier, icon = OptIcons.Globe)
    Spacer(Modifier.height(OptSpace.sm))

    NeoCard {
        NeoSubTitle(OptIcons.Globe, L10n.s(R.string.opt_dns_pribadi_954e78))
        Text(
            if (s == null) {
                L10n.s(R.string.net_mode_saat_ini_belum_103f0c, if (ready) L10n.s(R.string.misc_sedang_membaca_8721bd) else L10n.s(R.string.misc_aktifkan_shizuku_dulu_fac32e))
            } else {
                L10n.s(R.string.net_mode_saat_ini_b5ee98, dnsModeLabel(s.dnsMode), s.dnsHost?.let { " • $it" } ?: "")
            },
            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton(L10n.s(R.string.app_mati_8dfba9), s?.dnsMode == "off", enabled, Modifier.weight(1f)) {
                doAction(L10n.s(R.string.net_dns_mode_mati_71102a)) { listOf(Optimizer.setPrivateDnsMode(context, "off", L10n.s(R.string.app_mati_8dfba9))) }
            }
            SegButton(L10n.s(R.string.net_otomatis_99abde), s != null && (s.dnsMode == null || s.dnsMode == "opportunistic"), enabled, Modifier.weight(1f)) {
                doAction(L10n.s(R.string.net_dns_mode_otomatis_ba349e)) { listOf(Optimizer.setPrivateDnsMode(context, "opportunistic", L10n.s(R.string.net_otomatis_99abde))) }
            }
            // Mode Hostname strict: hanya bisa dipilih bila hostname di
            // kolom sah, dan menerapkannya sekaligus (host dulu, baru
            // mode) — tidak ada mode strict tanpa hostname.
            SegButton(
                L10n.s(R.string.net_hostname_c8f4b8), s?.dnsMode == "hostname",
                enabled && Optimizer.isValidDnsHostname(dnsHost),
                Modifier.weight(1f),
            ) {
                doAction(L10n.s(R.string.net_dns_hostname_9c56d8)) { Optimizer.setPrivateDnsHost(context, dnsHost) }
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoTextField(
            value = dnsHost,
            onValueChange = { dnsHost = it },
            label = { Text(L10n.s(R.string.net_hostname_dns_mis_dns_a43255)) },
            singleLine = true,
            readOnly = !enabled,
            errorText = if (dnsHost.isNotBlank() && !Optimizer.isValidDnsHostname(dnsHost)) {
                L10n.s(R.string.net_hostname_belum_sah_pakai_569cd3)
            } else {
                null
            },
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onDone = {
                    if (enabled && Optimizer.isValidDnsHostname(dnsHost)) {
                        doAction(L10n.s(R.string.net_dns_hostname_9c56d8)) {
                            Optimizer.setPrivateDnsHost(context, dnsHost)
                        }
                    }
                },
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(OptSpace.md))
        Text(
            L10n.s(R.string.net_preset_sekali_ketuk_netral_10c9c2),
            color = Muted, fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(OptSpace.sm))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            id.optmobileku.core.FeatureLogic.DNS_PRESETS.forEach { (label, host) ->
                NeoChip(
                    label = label,
                    selected = s?.dnsMode == "hostname" && s.dnsHost == host,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { dnsPresetConfirm = label to host }
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        Text(
            L10n.s(R.string.net_mode_hostname_bersifat_ketat_39f4b7),
            color = Ink, fontSize = OptType.secondary, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(OptSpace.sm))
        NeoButton(
            L10n.s(R.string.net_terapkan_hostname_dns_f7dbf7), fill = CardSurface,
            icon = OptIcons.Globe,
            enabled = enabled && Optimizer.isValidDnsHostname(dnsHost),
        ) {
            doAction(L10n.s(R.string.net_dns_hostname_9c56d8)) { Optimizer.setPrivateDnsHost(context, dnsHost) }
        }
    }
    Spacer(Modifier.height(OptSpace.md))

    NeoCard {
        ToggleRowV03(
            icon = OptIcons.Globe,
            title = L10n.s(R.string.net_penghemat_data_semua_aplikasi_12a28e),
            desc = L10n.s(R.string.net_aplikasi_tidak_bisa_memakai_4a97a4),
            on = s?.restrictBackground,
            enabled = enabled,
        ) { on -> doAction(L10n.s(R.string.opt_penghemat_data_a32f3a)) { listOf(Optimizer.setRestrictBackground(context, on)) } }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        ToggleRowV03(
            icon = OptIcons.Wifi,
            title = L10n.s(R.string.net_pemindaian_wi_fi_selalu_f686ee),
            desc = L10n.s(R.string.net_bila_mati_hemat_baterai_5f89dc),
            on = s?.wifiScanAlways,
            enabled = enabled,
        ) { on -> doAction(L10n.s(R.string.net_pemindaian_wi_fi_94b428)) { listOf(Optimizer.setWifiScanAlways(context, on)) } }
    }

    // ---------------- TAMPILAN ----------------
    Spacer(Modifier.height(OptSpace.xl))
    NeoSectionTitle(L10n.s(R.string.net_tampilan_0e4ce0), modifier = tampilanModifier, icon = OptIcons.Display)
    Spacer(Modifier.height(OptSpace.sm))

    NeoCard {
        NeoSubTitle(OptIcons.Language, L10n.s(R.string.net_skala_font_f8738e))
        Text(
            L10n.s(R.string.net_ukuran_teks_sistem_saat_16ef6c, s?.fontScale ?: L10n.s(R.string.misc_bawaan_1_0_743992)),
            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("0.85" to L10n.s(R.string.net_kecil_06c08c), "1" to L10n.s(R.string.net_normal_960b44), "1.15" to L10n.s(R.string.net_besar_c8741d), "1.3" to L10n.s(R.string.net_xl_a7a4cc)).forEach { (v, label) ->
                SegButton(label, s?.fontScale?.toFloatOrNull() == v.toFloatOrNull(), enabled, Modifier.weight(1f)) {
                    doAction(L10n.s(R.string.opt_skala_font_044740)) { listOf(Optimizer.setFontScale(context, v)) }
                }
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))

    var refreshOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = L10n.s(R.string.net_refresh_rate_eksperimental_fa614d),
        icon = OptIcons.Gauge,
        expanded = refreshOpen,
        onToggle = { refreshOpen = !refreshOpen },
    ) {
    NeoCard(fill = WarnFill) {
        Text(
            L10n.s(R.string.net_saat_ini_puncak_minimum_340a1f, s?.peakHz ?: L10n.s(R.string.misc_bawaan_0b7aed), s?.minHz ?: L10n.s(R.string.misc_bawaan_0b7aed), if (s?.isTranssion == true) {
                    L10n.s(R.string.misc_mode_xos_f8fd39, s?.tranRefreshMode ?: L10n.s(R.string.misc_tidak_terbaca_5af912))
                } else {
                    L10n.s(R.string.misc_jalur_vendor_merek_ini_d5cc9c)
                }),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        var refreshDetail by rememberSaveable { mutableStateOf(false) }
        if (refreshDetail) {
            Text(
                L10n.s(R.string.net_menulis_jalur_generik_android_f3eaa0),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        TextButton(
            onClick = { refreshDetail = !refreshDetail },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                if (refreshDetail) L10n.s(R.string.net_tutup_rincian_46fcf7) else L10n.s(R.string.net_kenapa_plafon_90hz_baca_eec365),
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(OptSpace.md))
        // Font-scale ekstrem: 4 tombol sebaris rawan label terpotong,
        // jadi dua baris 2+2.
        val hzOptions = listOf("60", "90", "120", "144")
        if (LocalDensity.current.fontScale >= 1.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hzOptions.chunked(2).forEach { rowHz ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowHz.forEach { hz ->
                            SegButton(
                                L10n.s(R.string.net_hz_cfdbb7, hz),
                                s?.peakHz?.toFloatOrNull() == hz.toFloatOrNull(),
                                enabled, Modifier.weight(1f),
                            ) {
                                doAction(L10n.s(R.string.net_refresh_rate_41fe24, hz)) {
                                    Optimizer.setPeakRefreshRate(context, hz)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hzOptions.forEach { hz ->
                    SegButton(L10n.s(R.string.net_hz_cfdbb7, hz), s?.peakHz?.toFloatOrNull() == hz.toFloatOrNull(), enabled, Modifier.weight(1f)) {
                        doAction(L10n.s(R.string.net_refresh_rate_41fe24, hz)) { Optimizer.setPeakRefreshRate(context, hz) }
                    }
                }
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeoButton(L10n.s(R.string.net_lepas_semua_acdcdd), fill = CardSurface, enabled = enabled, modifier = Modifier.weight(1f), icon = OptIcons.Undo) {
                doAction(L10n.s(R.string.net_refresh_rate_lepas_242a89)) { Optimizer.clearPeakRefreshRate(context) }
            }
            NeoButton(L10n.s(R.string.net_diagnosis_ke_log_b36ba3), fill = CardSurface, enabled = enabled, modifier = Modifier.weight(1f), icon = OptIcons.Activity) {
                doAction(L10n.s(R.string.net_diagnosis_refresh_53d764)) { listOf(Optimizer.diagnoseRefreshRate(context)) }
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        NeoButton(
            if (s?.minHz != null) L10n.s(R.string.net_matikan_paksa_refresh_tetap_ec53fe) else L10n.s(R.string.net_paksa_refresh_tetap_boros_54743e),
            icon = OptIcons.Gauge,
            fill = CardSurface, enabled = enabled,
        ) {
            doAction(L10n.s(R.string.opt_paksa_refresh_tetap_27f34d)) {
                listOf(Optimizer.setForceConstantRefresh(context, s?.minHz == null))
            }
        }
    }
    }
    Spacer(Modifier.height(OptSpace.md))

    var lanjutanOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = L10n.s(R.string.net_lanjutan_kepadatan_ukuran_layar_51f3a4),
        icon = OptIcons.Display,
        expanded = lanjutanOpen,
        onToggle = { lanjutanOpen = !lanjutanOpen },
    ) {
    NeoCard {
        NeoSubTitle(OptIcons.Display, L10n.s(R.string.net_kepadatan_layar_wm_density_375963))
        Text(
            L10n.s(R.string.net_fisik_dpi_override_mengubah_8bdab1, s?.densityPhysical ?: "?", s?.densityOverride ?: L10n.s(R.string.misc_tidak_ada_bawaan_3d8df1)),
            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("−20 dpi", false, enabled, Modifier.weight(1f)) {
                val cur = (s?.densityOverride ?: s?.densityPhysical)?.toIntOrNull()
                if (cur != null) {
                    val beforeOverride = s?.densityOverride?.toIntOrNull()
                    wmConfirm = L10n.s(R.string.net_kepadatan_jadi_dpi_tampilan_893aeb, cur - 20) to {
                        doAction(
                            L10n.s(R.string.opt_kepadatan_layar_699ba6),
                            onSuccess = {
                                wmRevert = L10n.s(R.string.net_kepadatan_layar_dpi_e08b6e, cur - 20) to {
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
                    wmConfirm = L10n.s(R.string.net_kepadatan_jadi_dpi_tampilan_80547f, cur + 20) to {
                        doAction(
                            L10n.s(R.string.opt_kepadatan_layar_699ba6),
                            onSuccess = {
                                wmRevert = L10n.s(R.string.net_kepadatan_layar_dpi_362b0b, cur + 20) to {
                                    val r = Optimizer.revertWmDensity(context, beforeOverride)
                                    if (r.success) listOf(r)
                                    else listOf(r, Optimizer.resetWmDensity(context))
                                }
                            },
                        ) { listOf(Optimizer.setWmDensity(context, cur + 20)) }
                    }
                }
            }
            SegButton(L10n.s(R.string.net_reset_526d68), false, enabled, Modifier.weight(1f)) {
                doAction(L10n.s(R.string.net_kepadatan_reset_3bcba7)) { listOf(Optimizer.resetWmDensity(context)) }
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))

    NeoCard {
        NeoSubTitle(OptIcons.Display, L10n.s(R.string.net_ukuran_layar_wm_size_50f0f2))
        Text(
            L10n.s(R.string.net_fisik_override_mode_90_9c05d9, s?.sizePhysical ?: "?", s?.sizeOverride ?: L10n.s(R.string.misc_tidak_ada_bawaan_3d8df1)),
            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("90%", false, enabled, Modifier.weight(1f)) {
                val beforeOverride = s?.sizeOverride
                wmConfirm = L10n.s(R.string.net_ukuran_layar_jadi_90_1d76be) to {
                    doAction(
                        L10n.s(R.string.opt_ukuran_layar_e937c4),
                        onSuccess = {
                            wmRevert = L10n.s(R.string.net_ukuran_layar_90_4e5a2b) to {
                                val r = Optimizer.revertWmSize(context, beforeOverride)
                                if (r.success) listOf(r)
                                else listOf(r, Optimizer.resetWmSize(context))
                            }
                        },
                    ) { listOf(Optimizer.setWmSizePercent(context, 90)) }
                }
            }
            SegButton(L10n.s(R.string.net_reset_526d68), false, enabled, Modifier.weight(1f)) {
                doAction(L10n.s(R.string.net_ukuran_reset_cf63ca)) { listOf(Optimizer.resetWmSize(context)) }
            }
        }
    }
    }
    val dnsPreset = dnsPresetConfirm
    if (dnsPreset != null) {
        NeoDialog(
            onDismissRequest = { dnsPresetConfirm = null },
            title = { Text(L10n.s(R.string.net_pakai_dns_7ff12f, dnsPreset.first)) },
            text = {
                Text(
                    L10n.s(R.string.net_dns_pribadi_diatur_ke_eb5c59, dnsPreset.second),
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    dnsPresetConfirm = null
                    dnsHost = dnsPreset.second
                    doAction(L10n.s(R.string.net_dns_preset_f29f03, dnsPreset.first)) {
                        Optimizer.setPrivateDnsHost(context, dnsPreset.second)
                    }
                }) { Text(L10n.s(R.string.hidden_ya_terapkan_ce4b4e), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { dnsPresetConfirm = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
    val confirm = wmConfirm
    if (confirm != null) {
        NeoDialog(
            onDismissRequest = { wmConfirm = null },
            title = { Text(L10n.s(R.string.net_ubah_tampilan_3c8273)) },
            text = { Text(confirm.first) },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    wmConfirm = null
                    confirm.second()
                }) { Text(L10n.s(R.string.net_ya_ubah_220a36), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { wmConfirm = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) } }
        )
    }
    val revert = wmRevert
    if (revert != null) {
        NeoDialog(
            onDismissRequest = {
                // Menutup dialog tanpa konfirmasi = kembalikan sekarang.
                wmRevert = null
                doAction(L10n.s(R.string.net_kembalikan_tampilan_c25cf5)) { revert.second() }
            },
            title = { Text(L10n.s(R.string.net_tampilan_terbaca_85f754)) },
            text = {
                Text(
                    L10n.s(R.string.net_diterapkan_bila_tampilan_ini_35797e, revert.first, wmSecondsLeft),
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = { wmRevert = null }) {
                    Text(L10n.s(R.string.net_tetap_pakai_010ae5), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = {
                    wmRevert = null
                    doAction(L10n.s(R.string.net_kembalikan_tampilan_c25cf5)) { revert.second() }
                }) { Text(L10n.s(R.string.net_kembalikan_sekarang_44d4db)) }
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
        modifier = modifier.fillMaxHeight(),
        onClick = onClick,
    )
}

@Composable
private fun ToggleRowV03(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        NeoIconBox(icon)
        Spacer(Modifier.width(OptSpace.md))
        Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = OptType.title)
                Text(desc, color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 4.dp))
                if (on == null) {
                    Text(
                        L10n.s(R.string.app_status_belum_terbaca_8df63f),
                        fontSize = OptType.secondary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)
                    )
                }
        }
        Spacer(Modifier.width(OptSpace.md))
        NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
    }
}

private fun dnsModeLabel(mode: String?): String = when (mode) {
    "off" -> L10n.s(R.string.app_mati_8dfba9)
    "hostname" -> L10n.s(R.string.net_hostname_c8f4b8)
    "opportunistic" -> L10n.s(R.string.net_otomatis_99abde)
    null -> L10n.s(R.string.net_otomatis_bawaan_65b05b)
    else -> mode
}
