package id.optmobileku.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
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
    val scope = rememberCoroutineScope()

    var keys by remember { mutableStateOf<HiddenScanner.KeyScanResult?>(null) }
    var acts by remember { mutableStateOf<HiddenScanner.ActivityScanResult?>(null) }
    var keysScanFailed by remember { mutableStateOf(false) }
    var actsScanFailed by remember { mutableStateOf(false) }
    var pendingActivity by remember { mutableStateOf<HiddenScanner.HiddenActivity?>(null) }
    var pendingSecretCode by remember { mutableStateOf<HiddenScanner.SecretCode?>(null) }
    var pendingRiskKey by remember { mutableStateOf<Pair<HiddenScanner.HiddenKey, String>?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
    var detailTarget by remember { mutableStateOf<HiddenScanner.HiddenKey?>(null) }
    var editValue by remember { mutableStateOf("") }

    fun refreshKeys() {
        scope.launch {
            val result = runCatching { HiddenScanner.scanKeys() }.getOrNull()
            keysScanFailed = result == null
            if (result != null) keys = result
        }
    }
    fun refreshActs(forceRefresh: Boolean = false) {
        scope.launch {
            val result = runCatching {
                HiddenScanner.scanActivities(context, forceRefresh)
            }.getOrNull()
            actsScanFailed = result == null || result.failed
            if (result != null) acts = result
        }
    }
    fun launchHidden(a: HiddenScanner.HiddenActivity) {
        val ok = HiddenScanner.launchActivity(context, a)
        results = listOf(
            Optimizer.TweakResult(
                "Buka ${a.shortName}", ok,
                if (ok) "Intent terkirim — cek layar HP (aplikasi tujuan bisa saja langsung menutup)"
                else "Gagal membuka — aktivitas mungkin menolak dibuka dari luar",
            )
        )
    }

    LaunchedEffect(Unit) { refreshActs() }
    LaunchedEffect(ready) { if (ready) refreshKeys() }

    fun runAction(name: String, after: (() -> Unit)? = null, block: suspend () -> List<Optimizer.TweakResult>) {
        if (busy != null) return
        busy = name
        scope.launch {
            results = try {
                block()
            } catch (e: CancellationException) {
                busy = null
                throw e
            } catch (e: Exception) {
                listOf(Optimizer.TweakResult(name, false, "Error: ${e.message}"))
            }
            busy = null
            after?.invoke()
            onAfterAction()
        }
    }

    var segment by rememberSaveable { mutableStateOf(0) } // 0 kunci, 1 menu

    Column(Modifier.fillMaxSize()) {
        Text(
            "Kunci setting di luar Pengaturan dan menu/layar rahasia aplikasi. " +
                "Mengubah kunci selalu disnapshot dulu (ikut Pulihkan Semua) dan dibaca-balik.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (!ready) {
            NeoBanner(
                "Mode lihat saja — pindai kunci & kode rahasia butuh Shizuku aktif. " +
                    "Pindai menu aplikasi tetap jalan.",
            )
            Spacer(Modifier.height(12.dp))
        }
        if (busy != null || results.isNotEmpty()) {
            ResultsCard(busy = busy, results = results)
        }
        NeoSegmented(
            options = listOf("Kunci Setting", "Menu Tersembunyi"),
            selected = segment,
        ) { segment = it }
        Spacer(Modifier.height(12.dp))

        if (segment == 0) {
            // ---------- Kunci setting: cari lengket di atas daftar ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    NeoSectionTitle("KUNCI SETTING TERSEMBYI")
                    Text(
                        "Dari system/secure/global, disaring pola menarik " +
                            "(refresh, GPU, game, vendor tran_*/miui_*/samsung_*/oplus_*/vivo_*…).",
                        color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                NeoButton(
                    if (keys == null) "Pindai" else "Pindai Ulang",
                    modifier = Modifier.width(130.dp),
                    fill = CardSurface,
                    enabled = ready && busy == null,
                ) { refreshKeys() }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari kunci / nilai") },
                singleLine = true,
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = { query = "" },
                            modifier = Modifier.size(48.dp),
                        ) { Text("×", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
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
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (keysScanFailed) {
                    item {
                        NeoEmptyState(
                            title = "Pindai kunci gagal",
                            desc = "Ini bukan 0 hasil — pemindaian tidak selesai. " +
                                "Periksa Shizuku di Beranda, lalu coba lagi.",
                            actionLabel = "Coba Pindai Lagi",
                            actionEnabled = ready,
                        ) { refreshKeys() }
                    }
                }
                val scan = keys
                if (scan == null) {
                    if (!keysScanFailed) {
                        item {
                            NeoEmptyState(
                                title = "Belum dipindai",
                                desc = "Aktifkan Shizuku, lalu ketuk Pindai untuk membaca " +
                                    "kunci tersembunyi dari system/secure/global.",
                                actionLabel = "Pindai Sekarang",
                                actionEnabled = ready,
                            ) { refreshKeys() }
                        }
                    }
                } else {
                    val ks = scan.keys
                    if (scan.failedNamespaces.isNotEmpty()) {
                        item {
                            NeoBanner(
                                "Sebagian namespace gagal dibaca: " +
                                    scan.failedNamespaces.joinToString(", ") +
                                    ". Hasil di bawah tidak lengkap — bukan berarti kuncinya tidak ada.",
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
                            "${filtered.size} dari ${ks.size} kunci menarik " +
                                "(dari ${scan.totalScanned} kunci terbaca) • " +
                                "${ks.count { it.editable }} bisa diubah (titik aksen)",
                            color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            lineHeight = 16.sp,
                        )
                    }
                    if (filtered.isEmpty()) {
                        item {
                            NeoEmptyState(
                                title = "Tidak ada kunci yang cocok",
                                desc = "Tidak ada hasil untuk pencarian ini. " +
                                    "Bersihkan pencarian untuk melihat semua kunci lagi.",
                                actionLabel = "Bersihkan Pencarian",
                            ) { query = "" }
                        }
                    }
                    filtered.groupBy { it.namespace }.forEach { (namespace, group) ->
                        item(key = "ns-$namespace") {
                            NeoSectionTitle(namespace.uppercase())
                        }
                        items(group, key = { it.namespace + ":" + it.key }) { k ->
                            NeoCard(
                                onClick = {
                                    detailTarget = k
                                    editValue = k.value ?: ""
                                },
                                contentDescription = "Kunci ${k.namespace} ${k.key}, " +
                                    "nilai ${k.value ?: "tidak ada"}" +
                                    if (k.editable) ", bisa diubah" else "",
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (k.editable) {
                                        StatusDot(true)
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            k.key,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "= ${k.value ?: "(tidak ada)"}",
                                            color = Muted, fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        OptIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = Muted,
                                        modifier = Modifier.size(20.dp).clearAndSetSemantics { },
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
                    NeoSectionTitle("KODE RAHASIA")
                    Text(
                        "Kode dikirim sebagai broadcast SECRET_CODE lewat shell — setara mengetik " +
                            "*#*#kode#*#* di dialer. Tidak semua HP punya penerimanya; aplikasi " +
                            "tidak bisa memastikan layarnya muncul.",
                        color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(HiddenScanner.SECRET_CODES, key = { it.code }) { sc ->
                    val hasReceiver = remember(sc.code) {
                        HiddenScanner.secretCodeHasReceiver(context, sc.code)
                    }
                    NeoCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(sc.title, fontWeight = FontWeight.Black, fontSize = 14.5.sp)
                                Text(
                                    "*#*#${sc.code}#*#*",
                                    fontFamily = FontFamily.Monospace, color = Muted, fontSize = 12.sp,
                                )
                                Text(
                                    sc.desc, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Text(
                                    when (hasReceiver) {
                                        true -> "Penerima kode terdeteksi di HP ini."
                                        false -> "Tidak ada penerima kode ini terdeteksi di HP ini — kemungkinan tidak akan membuka apa-apa."
                                        null -> "Penerima kode tidak bisa dipastikan dari sini."
                                    },
                                    color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            NeoButton(
                                "Kirim Kode",
                                modifier = Modifier.width(118.dp),
                                fill = CardSurface,
                                enabled = ready && busy == null,
                            ) { pendingSecretCode = sc }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            NeoSectionTitle("LAYAR APLIKASI")
                            Text(
                                "Aktivitas exported yang namanya berpola engineer/test/debug/hidden/dll. " +
                                    "Ketuk untuk mencoba membuka.",
                                color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        NeoButton(
                            "Pindai Ulang",
                            modifier = Modifier.width(130.dp),
                            fill = CardSurface,
                            enabled = busy == null,
                        ) { refreshActs(forceRefresh = true) }
                    }
                }
                if (actsScanFailed) {
                    item {
                        NeoEmptyState(
                            title = "Pindai layar aplikasi gagal",
                            desc = "Ini bukan 0 hasil — pemindaian tidak selesai. Coba pindai ulang.",
                            actionLabel = "Coba Pindai Lagi",
                        ) { refreshActs(forceRefresh = true) }
                    }
                }
                val actScan = acts
                if (actScan == null) {
                    if (!actsScanFailed) {
                        item {
                            Text("Memindai layar aplikasi…", color = Muted, fontSize = 12.5.sp)
                        }
                    }
                } else if (actScan.activities.isEmpty()) {
                    if (!actScan.failed) {
                        item {
                            NeoEmptyState(
                                title = "Tidak ada layar tersembunyi ditemukan",
                                desc = "Tidak ditemukan layar berpola rahasia yang exported " +
                                    "(dari ${actScan.packagesScanned} aplikasi dipindai).",
                            )
                        }
                    }
                } else {
                    val ac = actScan.activities
                    item {
                        Text(
                            "${ac.size} layar ditemukan dari ${actScan.packagesScanned} aplikasi",
                            color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    items(ac, key = { it.pkg + "/" + it.activity }) { a ->
                        NeoCard(
                            onClick = {
                                if (a.risky) pendingActivity = a else launchHidden(a)
                            },
                            contentDescription = "${a.appLabel}, ${a.shortName}" +
                                if (a.risky) ", layar factory atau engineer, konfirmasi dulu" else "",
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.appLabel, fontWeight = FontWeight.Black, fontSize = 14.sp)
                                    Text(
                                        a.shortName, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        a.pkg + " • " + (if (a.isSystem) "Sistem" else "Pengguna") +
                                            (if (a.risky) " • factory/engineer — konfirmasi dulu" else "") +
                                            (a.permission?.let { " • butuh izin $it" } ?: ""),
                                        color = Muted, fontSize = 11.5.sp, lineHeight = 15.sp,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    OptIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = Muted,
                                    modifier = Modifier.size(20.dp).clearAndSetSemantics { },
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
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { detailTarget = null },
            title = { Text(target.key, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Black) },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("Namespace: ${target.namespace}\nNilai sekarang: ${target.value ?: "(tidak ada)"}", fontSize = 13.sp)
                    if (editableNow) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = editValue,
                            onValueChange = { editValue = it },
                            label = { Text("Nilai baru (angka / true / false)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (editValue.isNotBlank() && verdict.reason != null) {
                            Text(
                                verdict.reason,
                                color = if (verdict.allowed) Muted else ErrorText,
                                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        Text(
                            "Perubahan: ${target.value ?: "(tidak ada)"} → ${editValue.ifBlank { "…" }}\n" +
                                "Nilai asal disnapshot dulu dan ikut Pulihkan Semua. " +
                                "Perhatian: sebagian kunci adalah cerminan sistem — diubah pun bisa ditimpa lagi oleh HP; baca-balik akan membuktikannya.",
                            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
                        )
                    } else {
                        Text(
                            "Nilai ini bukan angka/boolean sederhana (teks/JSON/daftar) — hanya bisa dilihat dan disalin namanya, demi keamanan.",
                            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                if (editableNow) {
                    TextButton(
                        enabled = ready && busy == null && valueValid,
                        onClick = {
                            val t = target
                            val v = editValue
                            detailTarget = null
                            if (verdict.needsExtraConfirm) {
                                // Kunci tak dikenal/vendor: satu konfirmasi
                                // ekstra berisi asal → baru + alasannya.
                                pendingRiskKey = t to v
                            } else {
                                runAction("Ubah kunci", after = { refreshKeys() }) {
                                    listOf(HiddenScanner.setKey(context, t.namespace, t.key, v))
                                }
                            }
                        },
                    ) { Text("Terapkan", fontWeight = FontWeight.Black) }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onCopyText(target.key) }) { Text("Salin Nama") }
                    TextButton(onClick = { detailTarget = null }) { Text("Tutup") }
                }
            },
        )
    }

    // ---------- Konfirmasi ekstra kunci tak dikenal/vendor ----------
    val riskKey = pendingRiskKey
    if (riskKey != null) {
        val (t, v) = riskKey
        val verdict = HiddenScanner.validateValue(t.key, t.value, v)
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { pendingRiskKey = null },
            title = { Text("Kunci tidak dikenal — yakin?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "${t.namespace}/${t.key}\n" +
                        "Nilai asal: ${t.value ?: "(tidak ada)"} → baru: $v\n\n" +
                        (verdict.reason ?: "") +
                        "\n\nNilai asal tetap disnapshot dan ikut Pulihkan Semua, " +
                        "tetapi akibat nilai ini pada HP tidak terdokumentasi."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRiskKey = null
                    runAction("Ubah kunci", after = { refreshKeys() }) {
                        listOf(
                            HiddenScanner.setKey(
                                context, t.namespace, t.key, v,
                                confirmedRisk = true,
                            )
                        )
                    }
                }) { Text("Ya, Terapkan", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRiskKey = null }) { Text("Batal") }
            },
        )
    }

    // ---------- Konfirmasi aktivitas factory/engineer ----------
    val pendingAct = pendingActivity
    if (pendingAct != null) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { pendingActivity = null },
            title = { Text("Buka layar factory/engineer?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "${pendingAct.appLabel}\n${pendingAct.pkg}\n${pendingAct.activity}\n\n" +
                        "Layar factory/aging/kalibrasi/engineer bisa memulai tes perangkat, " +
                        "menampilkan info sensitif (mis. IMEI), atau mengubah keadaan HP. " +
                        "Aplikasi ini tidak bisa membatalkan apa pun yang kamu lakukan di layar itu."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingActivity = null
                    launchHidden(pendingAct)
                }) { Text("Ya, Buka", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { pendingActivity = null }) { Text("Batal") }
            },
        )
    }

    // ---------- Konfirmasi kode rahasia ----------
    val pendingCode = pendingSecretCode
    if (pendingCode != null) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { pendingSecretCode = null },
            title = { Text("Kirim kode *#*#${pendingCode.code}#*#*?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "${pendingCode.title}\n${pendingCode.desc}\n\n" +
                        "Kode dikirim sebagai broadcast SECRET_CODE lewat shell. " +
                        "Layar yang muncul (bila ada) adalah menu pengujian sistem — " +
                        "hati-hati mengubah apa pun di dalamnya."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSecretCode = null
                    runAction("Kode ${pendingCode.code}") {
                        listOf(HiddenScanner.sendSecretCode(context, pendingCode.code))
                    }
                }) { Text("Ya, Kirim", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSecretCode = null }) { Text("Batal") }
            },
        )
    }
}
