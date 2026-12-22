package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.HiddenScanner
import id.optmobileku.core.Optimizer
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/**
 * State tab Rahasia di luar komposisi: hasil pindai kunci/menu,
 * pencarian, segmen, dan hasil aksi awet pindah tab. Cap waktu
 * pindai ditampilkan agar data lama tidak menyamar segar.
 */
private object HiddenSession {
    val keys = mutableStateOf<HiddenScanner.KeyScanResult?>(null)
    val acts = mutableStateOf<HiddenScanner.ActivityScanResult?>(null)
    val keysScanFailed = mutableStateOf(false)
    val actsScanFailed = mutableStateOf(false)
    val query = mutableStateOf("")
    val results = mutableStateOf<List<Optimizer.TweakResult>>(emptyList())
    val keysScannedAt = mutableStateOf<String?>(null)
    val actsScannedAt = mutableStateOf<String?>(null)
    var actsLoaded = false
    // Scope sesi seperti Terminal: aksi tidak hilang/diam saat user
    // pindah tab di tengah jalan; hasil ditulis ke sesi ini.
    val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main,
    )
    val busy = mutableStateOf<String?>(null)
    val scanningKeys = mutableStateOf(false)
    val scanningActs = mutableStateOf(false)
}

private fun scanClock(): String =
    java.text.SimpleDateFormat("HH:mm", L10n.locale()).format(java.util.Date())

/**
 * Tab Tersembunyi (v0.6): pemindai fitur tersembunyi.
 * - Kunci setting tersembunyi dari 3 namespace (pola refresh/gpu/game/
 *   vendor…), bisa dicari; nilai angka/boolean bisa diubah dengan
 *   snapshot + baca-balik (ikut Pulihkan Semua).
 * - Menu tersembunyi: kode rahasia (broadcast via shell) + aktivitas
 *   exported berpola rahasia yang bisa dibuka langsung.
 */
@Composable
fun HiddenTab(
    ready: Boolean,
    onCopyText: (String) -> Unit,
    onAfterAction: () -> Unit,
) {
    val context = LocalContext.current

    var keys by HiddenSession.keys
    var acts by HiddenSession.acts
    var keysScanFailed by HiddenSession.keysScanFailed
    var actsScanFailed by HiddenSession.actsScanFailed
    var keysScannedAt by HiddenSession.keysScannedAt
    var actsScannedAt by HiddenSession.actsScannedAt
    var pendingActivity by remember { mutableStateOf<HiddenScanner.HiddenActivity?>(null) }
    var pendingSecretCode by remember { mutableStateOf<HiddenScanner.SecretCode?>(null) }
    var pendingRiskKey by remember { mutableStateOf<Pair<HiddenScanner.HiddenKey, String>?>(null) }
    var query by HiddenSession.query
    var busy by HiddenSession.busy
    var results by HiddenSession.results
    var detailTarget by remember { mutableStateOf<HiddenScanner.HiddenKey?>(null) }
    var scanningKeys by HiddenSession.scanningKeys
    var scanningActs by HiddenSession.scanningActs
    var editValue by remember { mutableStateOf("") }

    fun refreshKeys() {
        if (scanningKeys) return
        scanningKeys = true
        HiddenSession.scope.launch {
            val result = runCatching { HiddenScanner.scanKeys() }.getOrNull()
            scanningKeys = false
            keysScanFailed = result == null
            if (result != null) {
                keys = result
                keysScannedAt = scanClock()
            }
        }
    }
    fun refreshActs(forceRefresh: Boolean = false) {
        if (scanningActs) return
        scanningActs = true
        HiddenSession.scope.launch {
            val result = runCatching {
                HiddenScanner.scanActivities(context, forceRefresh)
            }.getOrNull()
            scanningActs = false
            actsScanFailed = result == null || result.failed
            if (result != null) {
                acts = result
                actsScannedAt = scanClock()
            }
        }
    }
    fun launchHidden(a: HiddenScanner.HiddenActivity) {
        val ok = HiddenScanner.launchActivity(context, a)
        results = listOf(
            Optimizer.TweakResult(
                L10n.s(R.string.hidden_buka_5fbc80, a.shortName), ok,
                if (ok) L10n.s(R.string.hidden_intent_terkirim_cek_layar_9970e2)
                else L10n.s(R.string.hidden_gagal_membuka_aktivitas_mungkin_e76c29),
            )
        )
    }

    LaunchedEffect(Unit) {
        if (!HiddenSession.actsLoaded) {
            HiddenSession.actsLoaded = true
            refreshActs()
        }
    }
    LaunchedEffect(ready) { if (ready && keys == null) refreshKeys() }

    fun runAction(name: String, after: (() -> Unit)? = null, block: suspend () -> List<Optimizer.TweakResult>) {
        if (busy != null) return
        busy = name
        HiddenSession.scope.launch {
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
            after?.invoke()
            onAfterAction()
        }
    }

    var segment by rememberSaveable { mutableStateOf(0) } // 0 kunci, 1 menu

    // Landscape/keyboard: chrome tetap dilipat agar daftar kunci
    // (weight) tidak menyusut ke 0; pencarian+segmen tetap ada.
    val compactChrome = LocalConfiguration.current.screenHeightDp < 480 ||
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize()) {
        if (!compactChrome) {
            Text(
                L10n.s(R.string.hidden_kunci_pengaturan_di_luar_a1b4d0),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(OptSpace.md))
        }
        if (!ready && !compactChrome) {
            NeoBanner(
                L10n.s(R.string.hidden_hanya_bisa_dilihat_lihat_ea0072),
            )
            Spacer(Modifier.height(OptSpace.md))
        }
        if (!compactChrome && (busy != null || results.isNotEmpty())) {
            ResultsCard(busy = busy, results = results)
        }
        NeoSegmented(
            options = listOf(L10n.s(R.string.hidden_kunci_pengaturan_83ad40), L10n.s(R.string.hidden_menu_tersembunyi_7d3cf9)),
            selected = segment,
        ) { segment = it }
        Spacer(Modifier.height(OptSpace.md))

        if (segment == 0) {
            // ---------- Kunci setting: cari lengket di atas daftar ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compactChrome) Column(Modifier.weight(1f)) {
                    NeoSectionTitle(L10n.s(R.string.hidden_kunci_pengaturan_tersembyi_35b2e7), icon = OptIcons.Key)
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.width(OptSpace.md))
                NeoButton(
                    if (keys == null) L10n.s(R.string.hidden_pindai_3d4f56) else L10n.s(R.string.hidden_pindai_ulang_61cbf1),
                    icon = OptIcons.Refresh,
                    modifier = Modifier.widthIn(min = 112.dp), fillWidth = false,
                    fill = CardSurface,
                    busy = scanningKeys,
                    enabled = ready && busy == null && !scanningKeys,
                ) { refreshKeys() }
            }
            Spacer(Modifier.height(OptSpace.md))
            NeoTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(L10n.s(R.string.hidden_cari_kunci_nilai_e59939)) },
                singleLine = true,
                leadingIcon = {
                    FaIcon(
                        OptIcons.Search, contentDescription = null, tint = Muted,
                        modifier = Modifier.size(OptIconSize.md),
                    )
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        NeoIconButton(
                            icon = OptIcons.Xmark,
                            contentDescription = L10n.s(R.string.apps_bersihkan_pencarian_0ac4d4),
                        ) { query = "" }
                    }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(OptSpace.md))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (keysScanFailed) {
                    item {
                        NeoEmptyState(
                            icon = OptIcons.Warning,
                            title = L10n.s(R.string.hidden_pindai_kunci_gagal_905fa3),
                            desc = L10n.s(R.string.hidden_ini_bukan_0_hasil_a5787b),
                            actionLabel = L10n.s(R.string.hidden_coba_pindai_lagi_712849),
                            actionEnabled = ready,
                        ) { refreshKeys() }
                    }
                }
                if (scanningKeys) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NeoSpinner()
                            Spacer(Modifier.width(OptSpace.sm))
                            Text(L10n.s(R.string.ui_scanning), color = Muted, fontSize = OptType.body, modifier = Modifier.liveResults())
                        }
                    }
                }
                val scan = keys
                if (scan == null) {
                    if (!keysScanFailed) {
                        item {
                            NeoEmptyState(
                                icon = OptIcons.Key,
                                title = L10n.s(R.string.hidden_belum_dipindai_da9f59),
                                desc = L10n.s(R.string.hidden_aktifkan_shizuku_lalu_ketuk_b3e21e),
                                actionLabel = L10n.s(R.string.hidden_pindai_sekarang_fe9a1b),
                                actionEnabled = ready,
                            ) { refreshKeys() }
                        }
                    }
                } else {
                    val ks = scan.keys
                    if (scan.failedNamespaces.isNotEmpty()) {
                        item {
                            NeoBanner(
                                L10n.s(R.string.hidden_sebagian_namespace_gagal_dibaca_0aa92c, scan.failedNamespaces.joinToString(", ")),
                            )
                        }
                    }
                    val q = query.trim()
                    val filtered = ks.filter {
                        q.isBlank() || it.key.contains(q, ignoreCase = true) ||
                            it.namespace.contains(q, ignoreCase = true) ||
                            (it.value?.contains(q, ignoreCase = true) == true)
                    }
                    item {
                        Text(
                            L10n.s(R.string.hidden_dari_kunci_menarik_dari_a1f8e7, filtered.size, ks.size, scan.totalScanned, ks.count { it.editable }, (keysScannedAt?.let { L10n.s(R.string.ui_scanned_at, it) } ?: "")),
                            color = Muted, fontSize = OptType.secondary,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 18.sp,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    if (filtered.isEmpty()) {
                        item {
                            NeoEmptyState(
                                icon = OptIcons.Search,
                                title = L10n.s(R.string.hidden_tidak_ada_kunci_yang_2fc7bb),
                                desc = L10n.s(R.string.hidden_tidak_ada_hasil_untuk_c55218),
                                actionLabel = L10n.s(R.string.hidden_bersihkan_pencarian_6abbbc),
                            ) { query = "" }
                        }
                    }
                    filtered.groupBy { it.namespace }.forEach { (namespace, group) ->
                        item(key = "ns-$namespace") {
                            NeoSectionTitle(namespace.uppercase(), icon = OptIcons.Layers)
                        }
                        items(group, key = { it.namespace + ":" + it.key }) { k ->
                            NeoCard(
                                compact = true,
                                onClick = {
                                    detailTarget = k
                                    editValue = k.value ?: ""
                                },
                                contentDescription = L10n.s(R.string.hidden_kunci_nilai_edbc27, k.namespace, k.key, k.value ?: L10n.s(R.string.misc_tidak_ada_368ab0), if (k.editable) L10n.s(R.string.misc_bisa_diubah_2d9043) else ""),
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    // Slot titik tetap: kunci sejajar,
                                    // hijau = bisa diubah (legenda di hitungan).
                                    Box(Modifier.padding(top = 2.dp).size(12.dp), contentAlignment = Alignment.Center) {
                                        if (k.editable && !HiddenScanner.isProtectedKey(k.key)) {
                                            StatusDot(true)
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            middleEllipsis(k.key),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "= ${k.value ?: L10n.s(R.string.feat_tidak_ada_92ac0d)}",
                                            color = Muted, fontSize = 11.5.sp, lineHeight = 15.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(OptSpace.sm))
                                    FaIcon(
                                        OptIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = Muted,
                                        modifier = Modifier.align(Alignment.CenterVertically).size(OptIconSize.md).clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
        } else {
            // ---------- Menu tersembunyi ----------
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    NeoSectionTitle(L10n.s(R.string.hidden_kode_rahasia_cc9f38), icon = OptIcons.Terminal)
                    Text(
                        L10n.s(R.string.hidden_kode_dikirim_sebagai_broadcast_8c84ea),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(HiddenScanner.SECRET_CODES, key = { it.code }) { sc ->
                    val hasReceiver = remember(sc.code) {
                        HiddenScanner.secretCodeHasReceiver(context, sc.code)
                    }
                    NeoCard {
                        Column {
                            Column {
                                NeoSubTitle(OptIcons.Key, sc.title)
                                Text(
                                    "*#*#${sc.code}#*#*",
                                    fontFamily = FontFamily.Monospace, color = Muted, fontSize = 12.5.sp,
                                    modifier = Modifier.padding(start = 46.dp, top = 2.dp),
                                )
                                Text(
                                    sc.desc, color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                                    modifier = Modifier.padding(start = 46.dp, top = 4.dp),
                                )
                                Text(
                                    when (hasReceiver) {
                                        true -> L10n.s(R.string.hidden_penerima_kode_terdeteksi_di_3a40f8)
                                        false -> L10n.s(R.string.hidden_tidak_ada_penerima_kode_1cf3a8)
                                        null -> L10n.s(R.string.hidden_penerima_kode_tidak_bisa_1b90fa)
                                    },
                                    color = Muted, fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(start = 46.dp, top = 4.dp),
                                )
                            }
                            Spacer(Modifier.height(OptSpace.md))
                            NeoButton(
                                L10n.s(R.string.hidden_kirim_kode_8815c7),
                                icon = OptIcons.Key,
                                fill = CardSurface,
                                enabled = ready && busy == null,
                            ) { pendingSecretCode = sc }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(OptSpace.sm))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            NeoSectionTitle(L10n.s(R.string.hidden_layar_aplikasi_d971b2), icon = OptIcons.Grid)
                            Text(
                                L10n.s(R.string.hidden_aktivitas_exported_yang_namanya_ab855f),
                                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                            )
                        }
                        Spacer(Modifier.width(OptSpace.md))
                        NeoButton(
                            L10n.s(R.string.hidden_pindai_ulang_61cbf1),
                            icon = OptIcons.Refresh,
                            modifier = Modifier.widthIn(min = 112.dp), fillWidth = false,
                            fill = CardSurface,
                            busy = scanningActs,
                            enabled = busy == null && !scanningActs,
                        ) { refreshActs(forceRefresh = true) }
                    }
                }
                if (actsScanFailed) {
                    item {
                        NeoEmptyState(
                            icon = OptIcons.Warning,
                            title = L10n.s(R.string.hidden_pindai_layar_aplikasi_gagal_b60a42),
                            desc = L10n.s(R.string.hidden_ini_bukan_0_hasil_eaa64a),
                            actionLabel = L10n.s(R.string.hidden_coba_pindai_lagi_712849),
                        ) { refreshActs(forceRefresh = true) }
                    }
                }
                val actScan = acts
                if (actScan == null) {
                    if (!actsScanFailed) {
                        item {
                            Text(L10n.s(R.string.hidden_memindai_layar_aplikasi_ab70d0), color = Muted, fontSize = OptType.secondary)
                        }
                    }
                } else if (actScan.activities.isEmpty()) {
                    if (!actScan.failed) {
                        item {
                            NeoEmptyState(
                                icon = OptIcons.Grid,
                                title = L10n.s(R.string.hidden_tidak_ada_layar_tersembunyi_478d4f),
                                desc = L10n.s(R.string.hidden_tidak_ditemukan_layar_berpola_b36293, actScan.packagesScanned),
                            )
                        }
                    }
                } else {
                    val ac = actScan.activities
                    item {
                        Text(
                            L10n.s(R.string.hidden_layar_ditemukan_dari_aplikasi_3f0a35, ac.size, actScan.packagesScanned, (actsScannedAt?.let { L10n.s(R.string.ui_scanned_at, it) } ?: "")),
                            color = Muted, fontSize = OptType.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    items(ac, key = { it.pkg + "/" + it.activity }) { a ->
                        NeoCard(
                            compact = true,
                            onClick = {
                                if (a.risky) pendingActivity = a else launchHidden(a)
                            },
                            contentDescription = "${a.appLabel}, ${a.shortName}" +
                                if (a.risky) L10n.s(R.string.hidden_cd_factory) else "",
                        ) {
                            Row(verticalAlignment = Alignment.Top) {
                                NeoIconBox(OptIcons.Grid)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.appLabel, fontWeight = FontWeight.Bold, fontSize = OptType.bodyLarge, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        middleEllipsis(a.shortName, 36), fontFamily = FontFamily.Monospace, fontSize = OptType.caption,
                                        lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        a.pkg + " • " + (if (a.isSystem) L10n.s(R.string.apps_sistem_4aaa29) else L10n.s(R.string.apps_pengguna_a354cc)) +
                                            (if (a.risky) L10n.s(R.string.hidden_factory_confirm) else "") +
                                            (a.permission?.let { L10n.s(R.string.hidden_needs_permission, it) } ?: ""),
                                        color = Muted, fontSize = OptType.caption, lineHeight = 15.sp,
                                    )
                                }
                                Spacer(Modifier.width(OptSpace.sm))
                                FaIcon(
                                    OptIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = Muted,
                                    modifier = Modifier.align(Alignment.CenterVertically).size(OptIconSize.md).clearAndSetSemantics { },
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
        }
    }

    // ---------- Dialog detail/ubah kunci ----------
    val target = detailTarget
    if (target != null) {
        val editableNow = target.editable
        val verdict = HiddenScanner.validateValue(target.key, target.value, editValue)
        val valueValid = verdict.allowed
        NeoDialog(
            onDismissRequest = { detailTarget = null },
            title = { Text(target.key, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 18.sp) },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(L10n.s(R.string.hidden_namespace_nilai_sekarang_766bba, target.namespace, target.value ?: L10n.s(R.string.feat_tidak_ada_92ac0d)), fontSize = OptType.body)
                    if (editableNow) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = editValue,
                            onValueChange = { editValue = it },
                            label = { Text(L10n.s(R.string.hidden_nilai_baru_angka_true_6796f6)) },
                            singleLine = true,
                            errorText = when {
                                editValue.isBlank() -> L10n.s(R.string.ui_empty_value)
                                !verdict.allowed -> verdict.reason
                                else -> null
                            },
                            supportingText = if (editValue == (target.value ?: "")) {
                                L10n.s(R.string.ui_value_unchanged)
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            L10n.s(R.string.hidden_perubahan_nilai_asal_dicatat_0dfbfa, target.value ?: L10n.s(R.string.feat_tidak_ada_92ac0d), editValue.ifBlank { "…" }),
                            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 8.dp)
                        )
                    } else {
                        Text(
                            L10n.s(R.string.hidden_nilai_ini_bukan_angka_436cad),
                            color = Muted, fontSize = OptType.secondary, modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(OptSpace.md))
                    NeoChip(label = L10n.s(R.string.hidden_salin_nama_d43058)) {
                        onCopyText(target.key)
                    }
                }
            },
            confirmButton = {
                if (!editableNow) {
                    NeoDialogButton(primary = true, onClick = { detailTarget = null }) {
                        Text(L10n.s(R.string.app_tutup_348c43), fontWeight = FontWeight.Bold)
                    }
                } else {
                    NeoDialogButton(primary = true, 
                        enabled = ready && busy == null && valueValid && editValue.isNotBlank() && editValue != (target.value ?: ""),
                        onClick = {
                            val t = target
                            val v = editValue
                            detailTarget = null
                            if (verdict.needsExtraConfirm) {
                                // Kunci tak dikenal/vendor: satu konfirmasi
                                // ekstra berisi asal → baru + alasannya.
                                pendingRiskKey = t to v
                            } else {
                                runAction(L10n.s(R.string.hidden_ubah_kunci_35d0da), after = { refreshKeys() }) {
                                    listOf(HiddenScanner.setKey(context, t.namespace, t.key, v))
                                }
                            }
                        },
                    ) { Text(L10n.s(R.string.hidden_terapkan_032347), fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = if (editableNow) {
                {
                    NeoDialogButton(onClick = { detailTarget = null }) {
                        Text(L10n.s(R.string.app_batal_fa7c8f))
                    }
                }
            } else {
                null
            },
        )
    }

    // ---------- Konfirmasi ekstra kunci tak dikenal/vendor ----------
    val riskKey = pendingRiskKey
    if (riskKey != null) {
        val (t, v) = riskKey
        val verdict = HiddenScanner.validateValue(t.key, t.value, v)
        NeoDialog(
            onDismissRequest = { pendingRiskKey = null },
            title = { Text(L10n.s(R.string.hidden_kunci_tidak_dikenal_yakin_fe8396)) },
            text = {
                Text(
                    L10n.s(
                        R.string.hidden_risk_dialog, t.namespace, t.key,
                        t.value ?: L10n.s(R.string.feat_tidak_ada_92ac0d), v,
                        verdict.reason ?: "",
                    )
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    pendingRiskKey = null
                    runAction(L10n.s(R.string.hidden_ubah_kunci_35d0da), after = { refreshKeys() }) {
                        listOf(
                            HiddenScanner.setKey(
                                context, t.namespace, t.key, v,
                                confirmedRisk = true,
                            )
                        )
                    }
                }) { Text(L10n.s(R.string.hidden_ya_terapkan_ce4b4e), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingRiskKey = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    // ---------- Konfirmasi aktivitas factory/engineer ----------
    val pendingAct = pendingActivity
    if (pendingAct != null) {
        NeoDialog(
            onDismissRequest = { pendingActivity = null },
            title = { Text(L10n.s(R.string.hidden_buka_layar_factory_engineer_ab0033)) },
            text = {
                Text(
                    L10n.s(R.string.hidden_layar_factory_aging_kalibrasi_13d0b5, pendingAct.appLabel, pendingAct.pkg, pendingAct.activity)
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    pendingActivity = null
                    launchHidden(pendingAct)
                }) { Text(L10n.s(R.string.hidden_ya_buka_4e1128), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingActivity = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    // ---------- Konfirmasi kode rahasia ----------
    val pendingCode = pendingSecretCode
    if (pendingCode != null) {
        NeoDialog(
            onDismissRequest = { pendingSecretCode = null },
            title = { Text(L10n.s(R.string.hidden_kirim_kode_8d2b2c, pendingCode.code)) },
            text = {
                Text(
                    L10n.s(R.string.hidden_kode_dikirim_sebagai_broadcast_19d1b2, pendingCode.title, pendingCode.desc)
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    pendingSecretCode = null
                    runAction(L10n.s(R.string.hidden_kode_3154c6, pendingCode.code)) {
                        listOf(HiddenScanner.sendSecretCode(context, pendingCode.code))
                    }
                }) { Text(L10n.s(R.string.hidden_ya_kirim_73a0c9), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingSecretCode = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
}
