package id.optmobileku.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.AppManager
import id.optmobileku.core.Optimizer
import id.optmobileku.data.OptStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tab Aplikasi (v0.2): daftar semua aplikasi + detail per aplikasi.
 * Aksi destruktif (nonaktifkan, copot user-0) wajib konfirmasi, dan
 * aplikasi dalam daftar lindung tidak punya tombol destruktif sama sekali.
 */
@Composable
fun AppsTab(
    ready: Boolean,
    onAfterAction: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppManager.AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) } // 0 semua, 1 pengguna, 2 sistem, 3 nonaktif, 4 tercopot, 5 umum dicopot
    var selected by remember { mutableStateOf<AppManager.AppEntry?>(null) }
    var detail by remember { mutableStateOf<AppManager.AppDetailState?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
    var confirmUninstall by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var confirmSuspend by remember { mutableStateOf(false) }
    var confirmCompile by remember { mutableStateOf(false) }
    var massRestoreTargets by remember { mutableStateOf<List<AppManager.AppEntry>?>(null) }
    var sortMode by remember { mutableStateOf(0) } // 0 nama, 1 ukuran APK terbesar
    var appSize by remember { mutableStateOf<AppManager.AppSize?>(null) }
    var profiles by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var failedRoles by remember { mutableStateOf<List<String>>(emptyList()) }
    // Konfirmasi kuat tier Risiko tinggi: judul + aksi yang menerima
    // flag confirmedHighRisk untuk core.
    var pendingHighRisk by remember {
        mutableStateOf<Pair<String, (Boolean) -> Unit>?>(null)
    }
    var typedRisk by remember { mutableStateOf("") }

    fun refreshProfiles() {
        // Parse JSON profil di IO, bukan di main saat tab dibuka.
        scope.launch {
            profiles = withContext(Dispatchers.IO) {
                OptStore.getAllAppProfiles(context)
            }
        }
    }

    fun loadApps(forceRefresh: Boolean = false) {
        scope.launch {
            when (val r = AppManager.loadAppsResult(context, forceRefresh)) {
                is AppManager.LoadAppsResult.Ok -> {
                    apps = r.apps
                    failedRoles = r.failedCriticalRoles
                    loadError = null
                }
                is AppManager.LoadAppsResult.Failed -> {
                    // Gagal muat dibedakan dari daftar kosong.
                    apps = emptyList()
                    loadError = r.reason
                }
            }
            refreshProfiles()
        }
    }

    LaunchedEffect(Unit) { refreshProfiles(); loadApps() }

    fun loadDetail(pkg: String) {
        if (!ready) {
            detail = null
            return
        }
        scope.launch { detail = AppManager.loadDetail(pkg) }
    }

    // Kunci per package: refresh entri yang sama sesudah aksi tidak
    // menghapus hasil aksi, pindah aplikasi lain membersihkannya.
    LaunchedEffect(selected?.pkg) {
        detail = null
        appSize = null
        results = emptyList()
        selected?.let { entry ->
            loadDetail(entry.pkg)
            scope.launch { appSize = AppManager.loadAppSize(context, entry.pkg) }
        }
    }

    // Catatan: fungsi lokal Kotlin hanya terlihat SETELAH deklarasinya,
    // jadi doActionList (yang dipakai doAction) wajib ditulis lebih dulu.
    fun doActionList(name: String, block: suspend () -> List<Optimizer.TweakResult>) {
        if (busy != null) return
        busy = name
        scope.launch {
            results = try {
                block()
            } catch (e: CancellationException) {
                // Dibatalkan bukan "Error": keadaan mungkin sebagian,
                // nyatakan apa adanya lalu teruskan pembatalan.
                results = listOf(
                    Optimizer.TweakResult(
                        name, false,
                        "Aksi dibatalkan di tengah — sebagian perubahan mungkin " +
                            "sudah terjadi; periksa status aplikasi di bawah.",
                    ),
                )
                busy = null
                throw e
            } catch (e: Exception) {
                listOf(Optimizer.TweakResult(name, false, "Error: ${e.message}"))
            }
            // Segarkan daftar seperlunya; busy dipertahankan sampai
            // refresh selesai agar aksi tidak tumpang tindih dengan
            // entri terpilih yang basi. Aksi satu aplikasi (detail
            // terbuka) cukup menyegarkan entri itu; aksi massal tanpa
            // pilihan memuat ulang penuh.
            val selPkg = selected?.pkg
            val freshResult = runCatching {
                if (selPkg != null) {
                    AppManager.refreshAppEntry(context, selPkg)
                        ?: AppManager.loadAppsResult(context, forceRefresh = true)
                } else {
                    AppManager.loadAppsResult(context, forceRefresh = true)
                }
            }.getOrNull()
            if (freshResult is AppManager.LoadAppsResult.Ok) {
                val fresh = freshResult.apps
                apps = fresh
                failedRoles = freshResult.failedCriticalRoles
                loadError = null
                selected?.let { sel ->
                    selected = fresh.firstOrNull { it.pkg == sel.pkg } ?: sel
                }
            } else if (freshResult is AppManager.LoadAppsResult.Failed) {
                loadError = freshResult.reason
            }
            refreshProfiles()
            busy = null
            selected?.let { loadDetail(it.pkg) }
            onAfterAction()
        }
    }

    fun doAction(name: String, block: suspend () -> Optimizer.TweakResult) {
        doActionList(name) { listOf(block()) }
    }

    /**
     * Aksi membatasi pada aplikasi tier Risiko tinggi wajib konfirmasi
     * kuat (ketik RISIKO) sebelum flag confirmedHighRisk diteruskan ke
     * core; tier lain langsung jalan dengan flag false.
     */
    fun confirmHighRisk(
        entry: AppManager.AppEntry,
        title: String,
        action: (Boolean) -> Unit,
    ) {
        if (entry.riskTier == AppManager.RiskTier.TINGGI) {
            typedRisk = ""
            pendingHighRisk = title to action
        } else {
            action(false)
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

    val sel = selected
    if (sel == null) {
        Column(Modifier.fillMaxSize()) {
            NeoBanner(
                "Hanya profil utama (user 0) — profil kerja, Private Space, " +
                    "Secure Folder, dan aplikasi kloning di luar sasaran.",
                fill = OptBlue, dot = null,
            )
            Spacer(Modifier.height(12.dp))
            if (!ready) {
                NeoBanner(
                    "Mode lihat saja — aktifkan Shizuku untuk mengubah aplikasi. " +
                        "Daftar tetap bisa ditelusuri.",
                )
                Spacer(Modifier.height(12.dp))
            }
            if (failedRoles.isNotEmpty()) {
                NeoBanner(
                    "Deteksi peran kritis gagal (${failedRoles.joinToString(", ")}) — " +
                        "daftar lindung mungkin tidak lengkap, jadi aksi membatasi " +
                        "ditolak fail-closed di lapisan inti sampai deteksi pulih.",
                    fill = WarnFill, dot = null,
                )
                Spacer(Modifier.height(12.dp))
            }
            val loadErr = loadError
            if (loadErr != null) {
                NeoCard(fill = ErrorFill) {
                    Text("Daftar Aplikasi Gagal Dimuat", fontWeight = FontWeight.Black, fontSize = 15.sp)
                    Text(
                        loadErr, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    NeoButton("Muat Ulang Daftar", fill = OptYellow) {
                        loadApps(forceRefresh = true)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (profiles.isNotEmpty()) {
                val nGame = profiles.values.count { it == AppManager.PROFILE_GAME }
                val nTidur = profiles.values.count { it == AppManager.PROFILE_TIDUR }
                NeoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Profil tersimpan: $nGame Game • $nTidur Tidur",
                                fontWeight = FontWeight.Black, fontSize = 14.sp, lineHeight = 18.sp,
                            )
                            Text(
                                "Bucket + Doze + background sekaligus. Terapkan ulang " +
                                    "berguna sesudah HP restart.",
                                color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        NeoButton(
                            "Terapkan Ulang",
                            modifier = Modifier.width(150.dp),
                            fill = CardSurface,
                            enabled = ready && busy == null,
                        ) {
                            doActionList("Terapkan semua profil") { AppManager.applyAllProfiles(context) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (busy != null || results.isNotEmpty()) {
                ResultsCard(busy = busy, results = results)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari aplikasi / package") },
                singleLine = true,
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = { query = "" },
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = "Bersihkan pencarian" },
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
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "Semua", "Pengguna", "Sistem", "Nonaktif", "Tercopot", "Umum dicopot",
                ).forEachIndexed { i, label ->
                    NeoChip(label = label, selected = filter == i) { filter = i }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NeoChip(label = "Urut: Nama", selected = sortMode == 0) { sortMode = 0 }
                NeoChip(label = "Urut: Ukuran APK", selected = sortMode == 1) { sortMode = 1 }
            }
            if (filter == 5) {
                Spacer(Modifier.height(8.dp))
                NeoCard(fill = WarnFill) {
                    Text(
                        "Label \"Umum dicopot\" adalah daftar terkurasi konservatif: aplikasi " +
                            "sistem pra-pasang yang dikenal luas sebagai bloatware dan bisa " +
                            "dipulihkan. Ini hanya petunjuk — tidak ada copot massal sekali " +
                            "ketuk. Periksa alasan di detail tiap aplikasi, lalu copot satu " +
                            "per satu dengan konfirmasi. Aplikasi terlindungi tidak pernah " +
                            "masuk daftar ini.",
                        fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val all = apps
            if (all == null) {
                Text("Memuat daftar aplikasi…", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                repeat(3) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(76.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(NeutralFill)
                            .clearAndSetSemantics { }
                    )
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                // Filter+sortir hanya dihitung ulang bila masukan berubah,
                // bukan tiap recomposition (busy/results ikut berubah).
                val filtered = remember(all, query, filter, sortMode) {
                    val q = query.trim().lowercase()
                    val matched = all.filter { e ->
                        val matchesQuery = q.isBlank() ||
                            e.labelLower.contains(q) ||
                            e.pkgLower.contains(q)
                        val matchesFilter = when (filter) {
                            1 -> !e.isSystem && e.installedForUser0
                            2 -> e.isSystem
                            3 -> !e.enabled && e.installedForUser0
                            4 -> !e.installedForUser0
                            5 -> e.bloatwareReason != null && e.installedForUser0
                            else -> true
                        }
                        matchesQuery && matchesFilter
                    }
                    if (sortMode == 1) {
                        // Terbesar dulu; ukuran tidak diketahui paling belakang.
                        matched.sortedWith(
                            compareByDescending<AppManager.AppEntry> { it.apkSizeBytes ?: -1L }
                                .thenBy { it.labelLower },
                        )
                    } else {
                        matched
                    }
                }
                Text("${filtered.size} aplikasi", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                if (filter == 4 && filtered.isNotEmpty()) {
                    NeoCard {
                        NeoSectionTitle("PULIHKAN MASSAL TERCOPOT")
                        Text(
                            "${filtered.size} aplikasi tercopot yang tampil bisa dipulihkan " +
                                "sekaligus (install-existing per aplikasi). Daftarnya " +
                                "dipratinjau dulu sebelum jalan; hasil per aplikasi " +
                                "dilaporkan apa adanya.",
                            color = Muted, fontSize = 12.5.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        NeoButton(
                            "Pulihkan Semua yang Tampil (${filtered.size})",
                            fill = OptYellow,
                            enabled = ready && busy == null,
                        ) { massRestoreTargets = filtered }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (filtered.isEmpty()) {
                    NeoEmptyState(
                        title = "Tidak ada aplikasi yang cocok",
                        desc = "Tidak ada hasil untuk pencarian/filter ini. " +
                            "Bersihkan pencarian untuk melihat semua aplikasi lagi.",
                        actionLabel = "Bersihkan Pencarian & Filter",
                    ) {
                        query = ""
                        filter = 0
                    }
                }
                // Layar lebar (tablet/lipat terbuka): grid dua kolom;
                // layar sempit: satu kolom seperti sebelumnya.
                @Composable
                fun AppCard(e: AppManager.AppEntry) {
                    NeoCard(
                        onClick = { selected = e },
                        contentDescription = "${e.label}, ${e.pkg}" +
                            (if (!e.installedForUser0) ", tercopot untuk user ini" else "") +
                            (e.protectedReason?.let { ", dilindungi: $it" } ?: ""),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(e.pkg, e.label)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.label, fontWeight = FontWeight.Black, fontSize = 14.5.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    e.pkg, color = Muted, fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "APK: " + (e.apkSizeBytes?.let { formatBytes(it) }
                                        ?: "tidak diketahui"),
                                    color = Muted, fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .horizontalScroll(rememberScrollState()),
                                ) {
                                    Chip(if (e.isSystem) "Sistem" else "Pengguna", OptBlue)
                                    if (!e.installedForUser0) Chip("Tercopot — bisa dipulihkan", ErrorFillStrong)
                                    else if (!e.enabled) Chip("Nonaktif", ErrorFillStrong)
                                    if (e.bloatwareReason != null) Chip("Umum dicopot", WarnFill)
                                    Chip(tierChipText(e.riskTier), tierChipColor(e.riskTier))
                                    if (e.protectedReason != null) Chip("Dilindungi", NeutralFill)
                                    when (profiles[e.pkg]) {
                                        AppManager.PROFILE_GAME -> Chip("Game", SuccessFill)
                                        AppManager.PROFILE_TIDUR -> Chip("Tidur", SleepFill)
                                    }
                                }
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
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    if (maxWidth >= 600.dp) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 320.dp),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            gridItems(filtered, key = { it.pkg }) { e -> AppCard(e) }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(filtered, key = { it.pkg }) { e -> AppCard(e) }
                        }
                    }
                }
            }
        }
        // Pratinjau pulihkan massal: daftar persis yang akan dijalankan.
        val targets = massRestoreTargets
        if (targets != null) {
            AlertDialog(
                shape = RoundedCornerShape(20.dp),
                onDismissRequest = { massRestoreTargets = null },
                title = {
                    Text(
                        "Pulihkan ${targets.size} Aplikasi Tercopot?",
                        fontWeight = FontWeight.Black,
                    )
                },
                text = {
                    Column {
                        Text(
                            "Aplikasi berikut dipulihkan satu per satu " +
                                "(install-existing). Hasil per aplikasi dilaporkan; " +
                                "yang gagal tidak menghentikan sisanya, dan bila " +
                                "Shizuku terputus di tengah, sisanya dinyatakan " +
                                "tidak dijalankan.",
                            fontSize = 13.sp, lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            targets.forEach { e ->
                                Text(
                                    "• ${e.label}\n  ${e.pkg}",
                                    fontSize = 12.5.sp, lineHeight = 17.sp,
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        massRestoreTargets = null
                        doActionList("Pulihkan massal tercopot") {
                            AppManager.restoreAllUninstalled(
                                context, targets.map { it.pkg },
                            )
                        }
                    }) { Text("Ya, Pulihkan Semua", fontWeight = FontWeight.Black) }
                },
                dismissButton = {
                    TextButton(onClick = { massRestoreTargets = null }) { Text("Batal") }
                },
            )
        }
        return
    }

    // ---------- Detail per aplikasi ----------
    Column(Modifier.fillMaxSize()) {
        NeoButton(
            "Kembali ke Daftar",
            modifier = Modifier.width(190.dp),
            fill = CardSurface,
        ) { selected = null }
        // Hasil aksi lengket di atas daftar detail: terlihat dekat
        // titik ketuk, tidak terkubur di dasar scroll.
        if (busy != null || results.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            ResultsCard(busy = busy, results = results)
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NeoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(sel.pkg, sel.label)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sel.label, fontWeight = FontWeight.Black, fontSize = 17.sp, lineHeight = 22.sp)
                            Text(
                                sel.pkg, color = Muted, fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(if (sel.isSystem) "Sistem" else "Pengguna", OptBlue)
                        if (!sel.installedForUser0) {
                            Chip("Tercopot untuk user ini", ErrorFillStrong)
                        } else {
                            Chip(if (sel.enabled) "Aktif" else "Nonaktif", if (sel.enabled) SuccessFill else ErrorFillStrong)
                        }
                        Chip(tierChipText(sel.riskTier), tierChipColor(sel.riskTier))
                        if (sel.protectedReason != null) Chip("Dilindungi", NeutralFill)
                        when (profiles[sel.pkg]) {
                            AppManager.PROFILE_GAME -> Chip("Mode Game", SuccessFill)
                            AppManager.PROFILE_TIDUR -> Chip("Mode Tidur", SleepFill)
                        }
                    }
                    if (sel.riskReason != null) {
                        Text(
                            sel.riskReason,
                            color = Muted, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (ready) {
                        Spacer(Modifier.height(8.dp))
                        val d = detail
                        Text(
                            if (d == null) "Memuat status…"
                            else "Bucket standby: ${d.bucketLabel ?: "tidak diketahui"}\n" +
                                "Whitelist Doze: ${boolTextId(d.dozeWhitelisted)}\n" +
                                "Background dibatasi: ${boolTextId(d.backgroundIgnored)}\n" +
                                "Terpasang untuk user ini: ${boolTextId(d.installedForUser0)}\n" +
                                "Dibekukan (suspend): ${boolTextId(d.suspended)}",
                            fontSize = 12.5.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        NeoButton(
                            "Muat Ulang Status",
                            fill = CardSurface,
                            enabled = busy == null,
                        ) { loadDetail(sel.pkg) }
                    }
                }
            }

            if (sel.bloatwareReason != null) {
                item {
                    NeoCard(fill = WarnFill) {
                        Text(
                            "Umum dicopot",
                            fontWeight = FontWeight.Black, fontSize = 15.sp,
                        )
                        Text(
                            "${sel.bloatwareReason}. Label dari daftar terkurasi " +
                                "konservatif — tetap periksa sendiri sebelum mencopot; " +
                                "copot aplikasi sistem bisa dipulihkan dari filter Tercopot.",
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }

            item {
                NeoCard {
                    NeoSectionTitle("UKURAN")
                    Spacer(Modifier.height(4.dp))
                    val size = appSize
                    Text(
                        when {
                            size == null -> "Memuat ukuran…"
                            else -> "APK: " +
                                (size.apkBytes?.let { formatBytes(it) } ?: "tidak diketahui") +
                                "\nData: " +
                                (size.dataBytes?.let { formatBytes(it) } ?: "tidak diketahui") +
                                "\nCache: " +
                                (size.cacheBytes?.let { formatBytes(it) } ?: "tidak diketahui")
                        },
                        fontSize = 13.sp, lineHeight = 18.sp,
                    )
                    if (size != null && !size.usageAccessGranted) {
                        Text(
                            "Ukuran APK dibaca dari berkas pemasangan nyata. Data dan " +
                                "cache hanya bisa dibaca Android bila kamu memberi " +
                                "\"Akses penggunaan\" ke Opt Mobileku di Pengaturan — " +
                                "aplikasi ini tidak meminta izin itu diam-diam dan " +
                                "tidak mengarang angkanya.",
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        NeoButton(
                            "Buka Pengaturan Akses Penggunaan",
                            fill = CardSurface,
                            enabled = busy == null,
                        ) { AppManager.openUsageAccessSettings(context) }
                        Spacer(Modifier.height(8.dp))
                        NeoButton(
                            "Muat Ulang Ukuran",
                            fill = CardSurface,
                            enabled = busy == null,
                        ) {
                            scope.launch {
                                appSize = AppManager.loadAppSize(context, sel.pkg)
                            }
                        }
                    }
                }
            }

            item {
                ActionCard(
                    title = "Compile Speed-Profile",
                    desc = if (!sel.installedForUser0) {
                        "Aplikasi tercopot untuk user ini — pulihkan dulu bila mau " +
                            "mengompilasinya."
                    } else {
                        "Kompilasi aplikasi ini memakai profil pemakaiannya " +
                            "(cmd package compile -m speed-profile). Bisa makan " +
                            "beberapa menit, HP hangat dan baterai terkuras — " +
                            "sebaiknya sambil dicas. Android yang memutuskan " +
                            "profilnya dipakai; tidak ada klaim performa tertentu."
                    },
                    buttonText = "Compile Aplikasi Ini",
                    enabled = ready && busy == null && sel.installedForUser0,
                ) { confirmCompile = true }
            }

            if (sel.protectedReason == null) {
                item {
                    NeoSectionTitle("PROFIL — DITERAPKAN SEKALIGUS")
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Mode Game: bucket Aktif + bebas Doze + background diizinkan.\n" +
                            "Mode Tidur: bucket Dibatasi + Doze penuh + background dibatasi (notifikasi bisa telat).\n" +
                            "Keadaan asal aplikasi disnapshot dulu; Lepas Profil memulihkannya.",
                        color = Muted, fontSize = 12.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BucketButton(
                            "Mode Game", Modifier.weight(1f), ready && busy == null,
                            selected = profiles[sel.pkg] == AppManager.PROFILE_GAME,
                        ) {
                            doActionList("Profil Game") { AppManager.applyProfile(context, sel.pkg, AppManager.PROFILE_GAME) }
                        }
                        BucketButton(
                            "Mode Tidur", Modifier.weight(1f), ready && busy == null,
                            selected = profiles[sel.pkg] == AppManager.PROFILE_TIDUR,
                        ) {
                            confirmHighRisk(sel, "Mode Tidur untuk ${sel.label}") { confirmed ->
                                doActionList("Profil Tidur") {
                                    AppManager.applyProfile(
                                        context, sel.pkg,
                                        AppManager.PROFILE_TIDUR, confirmed,
                                    )
                                }
                            }
                        }
                        // Snapshot trio ada = jalan pulang tersedia, walau
                        // penanda profil tidak tersimpan karena penerapan
                        // sebelumnya hanya sebagian berhasil.
                        val hasSnapshot = remember(sel.pkg, results, profiles) {
                            OptStore.getProfileSnapshot(context, sel.pkg) != null
                        }
                        if (profiles[sel.pkg] != null || hasSnapshot) {
                            BucketButton(
                                if (profiles[sel.pkg] != null) "Lepas Profil" else "Pulihkan Trio Asal",
                                Modifier.weight(1f), ready && busy == null,
                            ) {
                                doActionList("Lepas profil") { AppManager.removeProfile(context, sel.pkg) }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle("BATASAN — BUCKET STANDBY (JARANG DIPAKAI = MAKIN DIBATASI)")
                    Spacer(Modifier.height(2.dp))
                    Text("Mengubah bucket memengaruhi seberapa bebas aplikasi jalan di latar.", color = Muted, fontSize = 12.sp)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val buckets = listOf(
                            "active" to "Aktif", "working_set" to "Sering dipakai",
                            "frequent" to "Kadang", "rare" to "Jarang", "restricted" to "Dibatasi",
                        )
                        // Dua baris agar muat: 3 + 2
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                buckets.take(3).forEach { (value, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f), ready && busy == null,
                                        selected = detail?.bucketLabel?.startsWith(label) == true,
                                    ) {
                                        if (value in setOf("rare", "restricted")) {
                                            confirmHighRisk(sel, "Bucket $label untuk ${sel.label}") { confirmed ->
                                                doAction("Bucket $label") {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction("Bucket $label") {
                                                AppManager.setStandbyBucket(context, sel.pkg, value, label)
                                            }
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                buckets.drop(3).forEach { (value, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f), ready && busy == null,
                                        selected = detail?.bucketLabel?.startsWith(label) == true,
                                    ) {
                                        if (value in setOf("rare", "restricted")) {
                                            confirmHighRisk(sel, "Bucket $label untuk ${sel.label}") { confirmed ->
                                                doAction("Bucket $label") {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction("Bucket $label") {
                                                AppManager.setStandbyBucket(context, sel.pkg, value, label)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        title = "Whitelist Doze",
                        desc = when (detail?.dozeWhitelisted) {
                            true -> "Saat ini aplikasi BEBAS dari Doze (boleh jalan di latar)."
                            false -> "Saat ini aplikasi tunduk pada Doze (dihemat Android)."
                            null -> "Status tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        },
                        buttonText = when (detail?.dozeWhitelisted) {
                            true -> "Cabut dari Whitelist"
                            false -> "Masukkan Whitelist"
                            null -> "Status Tidak Diketahui"
                        },
                        enabled = ready && busy == null && detail?.dozeWhitelisted != null,
                    ) {
                        val add = detail?.dozeWhitelisted == false
                        if (add) {
                            doAction("Whitelist Doze") {
                                AppManager.setDozeWhitelist(context, sel.pkg, true)
                            }
                        } else {
                            confirmHighRisk(sel, "Cabut Whitelist Doze ${sel.label}") { confirmed ->
                                doAction("Whitelist Doze") {
                                    AppManager.setDozeWhitelist(context, sel.pkg, false, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        title = "Background Aplikasi",
                        desc = when (detail?.backgroundIgnored) {
                            true -> "Saat ini background DIBATASI (AppOps ignore) — notifikasi bisa telat."
                            false -> "Saat ini background diizinkan."
                            null -> "Status tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        },
                        buttonText = when (detail?.backgroundIgnored) {
                            true -> "Izinkan Background"
                            false -> "Batasi Background"
                            null -> "Status Tidak Diketahui"
                        },
                        enabled = ready && busy == null && detail?.backgroundIgnored != null,
                    ) {
                        val ignore = detail?.backgroundIgnored == false
                        if (!ignore) {
                            doAction("Background") {
                                AppManager.setBackgroundIgnored(context, sel.pkg, false)
                            }
                        } else {
                            confirmHighRisk(sel, "Batasi Background ${sel.label}") { confirmed ->
                                doAction("Background") {
                                    AppManager.setBackgroundIgnored(context, sel.pkg, true, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle("ZONA BAHAYA", color = ErrorText)
                    Text(
                        "Aksi di bawah menghentikan/menyembunyikan aplikasi. " +
                            "Yang destruktif tetap meminta konfirmasi.",
                        color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item {
                    ActionCard(
                        title = "Paksa Berhenti",
                        desc = "Hentikan aplikasi sekarang (bisa dibuka lagi seperti biasa).",
                        buttonText = "Paksa Berhenti",
                        enabled = ready && busy == null,
                    ) {
                        confirmHighRisk(sel, "Paksa Berhenti ${sel.label}") { confirmed ->
                            doAction("Paksa berhenti") {
                                AppManager.forceStop(context, sel.pkg, confirmed)
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        title = when (detail?.suspended) {
                            true -> "Cairkan (Unsuspend)"
                            false -> "Bekukan (Suspend)"
                            null -> "Bekukan / Cairkan"
                        },
                        desc = if (detail?.suspended == null) {
                            "Status beku tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        } else {
                            "Suspend membuat aplikasi tidak bisa dibuka/di-notifikasi sampai dicairkan — lebih ringan dari nonaktifkan."
                        },
                        buttonText = when (detail?.suspended) {
                            true -> "Cairkan"
                            false -> "Bekukan"
                            null -> "Status Tidak Diketahui"
                        },
                        enabled = ready && busy == null && detail?.suspended != null,
                    ) {
                        if (detail?.suspended == true) {
                            doAction("Cairkan") { AppManager.setSuspended(context, sel.pkg, false) }
                        } else {
                            typedRisk = ""; confirmSuspend = true
                        }
                    }
                }
                item {
                    ActionCard(
                        title = if (sel.enabled) "Nonaktifkan Aplikasi" else "Aktifkan Aplikasi",
                        desc = if (sel.enabled) "Aplikasi hilang dari launcher dan tidak jalan sama sekali sampai diaktifkan lagi."
                        else "Aplikasi ini sedang nonaktif.",
                        buttonText = if (sel.enabled) "Nonaktifkan" else "Aktifkan",
                        enabled = ready && busy == null,
                        danger = sel.enabled,
                    ) {
                        if (sel.enabled) {
                            typedRisk = ""; confirmDisable = true
                        } else {
                            doAction("Aktifkan") { AppManager.setEnabled(context, sel.pkg, true) }
                        }
                    }
                }
                item {
                    when {
                        !sel.installedForUser0 || detail?.installedForUser0 == false -> {
                            ActionCard(
                                title = "Pulihkan Aplikasi",
                                desc = "Aplikasi sistem ini sedang tercopot untuk user ini. " +
                                    "Pulihkan dari APK sistem yang masih ada (install-existing); " +
                                    "data yang dipertahankan saat copot (-k) ikut kembali dipakai.",
                                buttonText = "Pulihkan Aplikasi",
                                enabled = ready && busy == null,
                            ) { doAction("Pulihkan aplikasi") { AppManager.installExisting(context, sel.pkg) } }
                        }
                        sel.isSystem -> {
                            ActionCard(
                                title = "Copot untuk User Ini",
                                desc = "pm uninstall -k --user 0: aplikasi hilang untuk user ini, " +
                                    "APK sistem tetap ada dan BISA dipulihkan dari daftar Tercopot. " +
                                    "Flag -k berarti data aplikasi DIPERTAHANKAN, bukan dihapus.",
                                buttonText = "Copot (User Ini Saja)",
                                enabled = ready && busy == null,
                                danger = true,
                            ) { typedRisk = ""; confirmUninstall = true }
                        }
                        else -> {
                            NeoCard(fill = WarnFill) {
                                Text("Copot Aplikasi Pengguna", fontWeight = FontWeight.Black, fontSize = 15.sp)
                                Text(
                                    "Ini aplikasi pengguna: tidak ada APK sistem yang tersisa, jadi " +
                                        "dicopot TIDAK bisa dipulihkan dari sini (install-existing hanya " +
                                        "untuk aplikasi sistem) — harus dipasang ulang dari Play Store/APK " +
                                        "dan datanya bisa hilang. Karena itu tombol copot tidak disediakan; " +
                                        "copot lewat Pengaturan Android bila memang mau, atau pakai " +
                                        "Bekukan/Nonaktifkan di atas yang bisa dibatalkan.",
                                    color = Muted, fontSize = 12.5.sp,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    NeoCard(fill = NeutralFill) {
                        Text(
                            "Aplikasi ini dilindungi (${sel.protectedReason}) — tombol membatasi/menghapus " +
                                "sengaja tidak disediakan dan juga ditolak lapisan inti demi keamanan HP.",
                            fontSize = 13.sp, fontWeight = FontWeight.Bold
                        )
                        if (!sel.installedForUser0) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Aplikasi ini tercopot untuk user ini — memulihkannya adalah arah " +
                                    "pemulihan, jadi tetap disediakan.",
                                color = Muted, fontSize = 12.5.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            NeoButton(
                                "Pulihkan Aplikasi",
                                fill = OptYellow,
                                enabled = ready && busy == null,
                            ) { doAction("Pulihkan aplikasi") { AppManager.installExisting(context, sel.pkg) } }
                        }
                    }
                }
            }

            if (busy == null && results.any { !it.success && !it.info }) {
                item {
                    val hasSnapshot = remember(sel.pkg, results) {
                        OptStore.getProfileSnapshot(context, sel.pkg) != null
                    }
                    if (hasSnapshot) {
                        NeoCard(fill = WarnFill) {
                            Text(
                                "Sebagian perubahan belum berhasil — sisa di hasil di atas. " +
                                    "Snapshot trio asal (bucket/Doze/background) masih tersimpan, " +
                                    "jadi jalan pulangnya belum hilang.",
                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(12.dp))
                            NeoButton(
                                "Coba Pulihkan Trio Asal Lagi",
                                fill = CardSurface,
                                enabled = ready,
                            ) {
                                doActionList("Pulihkan trio asal") {
                                    AppManager.removeProfile(context, sel.pkg)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val highRisk = pendingHighRisk
    if (highRisk != null) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { pendingHighRisk = null },
            title = { Text("Risiko Tinggi — ${highRisk.first}", fontWeight = FontWeight.Black) },
            text = {
                Column {
                    Text(
                        "${sel.label} (${sel.pkg}) adalah komponen risiko tinggi" +
                            (sel.riskReason?.let { ": $it" } ?: "") +
                            ". Membatasinya bisa membuat fitur HP lain " +
                            "berhenti bekerja. Lapisan inti menolak aksi ini " +
                            "tanpa konfirmasi kuat.\n\nKetik RISIKO untuk melanjutkan.",
                        fontSize = 13.sp, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = typedRisk,
                        onValueChange = { typedRisk = it },
                        label = { Text("Ketik RISIKO") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = typedRisk.trim() == "RISIKO",
                    onClick = {
                        pendingHighRisk = null
                        typedRisk = ""
                        highRisk.second(true)
                    },
                ) { Text("Ya, Saya Paham Risikonya", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { pendingHighRisk = null }) { Text("Batal") }
            },
        )
    }

    if (confirmCompile) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { confirmCompile = false },
            title = { Text("Compile ${sel.label}?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "Android akan mengompilasi ${sel.label} dengan speed-profile. " +
                        "Prosesnya bisa beberapa menit: HP terasa sibuk/hangat dan " +
                        "baterai terkuras — sebaiknya sambil dicas dan jangan tutup " +
                        "aplikasi ini sampai hasilnya tampil. Ruang simpan bisa " +
                        "bertambah sedikit. Hasilnya dilaporkan apa adanya; " +
                        "kenaikan performa tidak dijanjikan.\n\nLanjutkan?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCompile = false
                    doAction("Compile speed-profile") {
                        AppManager.compileSpeedProfile(context, sel.pkg)
                    }
                }) { Text("Ya, Compile", fontWeight = FontWeight.Black) }
            },
            dismissButton = { TextButton(onClick = { confirmCompile = false }) { Text("Batal") } }
        )
    }

    if (confirmDisable) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { confirmDisable = false },
            title = { Text("Nonaktifkan ${sel.label}?", fontWeight = FontWeight.Black) },
            text = {
                Column {
                    Text(
                    "Aplikasi akan hilang dari launcher dan berhenti total sampai kamu " +
                        "mengaktifkannya lagi dari sini." +
                        (sel.riskReason?.let { "\n\n$it" } ?: "") +
                        "\n\nLanjutkan?" +
                            if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                "\n\nAplikasi risiko tinggi: ketik RISIKO di bawah " +
                                    "untuk mengaktifkan tombol konfirmasi."
                            } else {
                                ""
                            },
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text("Ketik RISIKO") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == "RISIKO",
                    onClick = {
                    confirmDisable = false
                    typedRisk = ""
                    doAction("Nonaktifkan") {
                            AppManager.setEnabled(
                                context, sel.pkg, false,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text("Ya, Nonaktifkan", fontWeight = FontWeight.Black) }
            },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("Batal") } }
        )
    }

    if (confirmSuspend) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { confirmSuspend = false },
            title = { Text("Bekukan ${sel.label}?", fontWeight = FontWeight.Black) },
            text = {
                Column {
                    Text(
                    "Aplikasi tidak bisa dibuka dan notifikasinya berhenti sampai kamu " +
                        "mencairkannya lagi dari layar ini." +
                        (sel.riskReason?.let { "\n\n$it" } ?: "") +
                        "\n\nLanjutkan?" +
                            if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                "\n\nAplikasi risiko tinggi: ketik RISIKO di bawah " +
                                    "untuk mengaktifkan tombol konfirmasi."
                            } else {
                                ""
                            },
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text("Ketik RISIKO") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == "RISIKO",
                    onClick = {
                    confirmSuspend = false
                    typedRisk = ""
                    doAction("Bekukan") {
                            AppManager.setSuspended(
                                context, sel.pkg, true,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text("Ya, Bekukan", fontWeight = FontWeight.Black) }
            },
            dismissButton = { TextButton(onClick = { confirmSuspend = false }) { Text("Batal") } }
        )
    }

    if (confirmUninstall) {
        AlertDialog(
            shape = RoundedCornerShape(20.dp),
            onDismissRequest = { confirmUninstall = false },
            title = { Text("Copot ${sel.label} untuk user ini?", fontWeight = FontWeight.Black) },
            text = {
                Column {
                    Text(
                    "Ini pm uninstall -k --user 0 untuk APLIKASI SISTEM: aplikasi hilang untuk " +
                        "user ini, APK sistem tetap ada, dan data DIPERTAHANKAN karena flag -k. " +
                        "Kamu bisa memulihkannya kapan pun dari filter Tercopot di daftar " +
                        "(tombol Pulihkan)." +
                        (sel.riskReason?.let { "\n\n$it" } ?: "") +
                        "\n\nLanjutkan?" +
                            if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                "\n\nAplikasi risiko tinggi: ketik RISIKO di bawah " +
                                    "untuk mengaktifkan tombol konfirmasi."
                            } else {
                                ""
                            },
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text("Ketik RISIKO") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == "RISIKO",
                    onClick = {
                    confirmUninstall = false
                    typedRisk = ""
                    doAction("Copot user-0") {
                            AppManager.uninstallUser0(
                                context, sel.pkg,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text("Ya, Copot", fontWeight = FontWeight.Black) }
            },
            dismissButton = { TextButton(onClick = { confirmUninstall = false }) { Text("Batal") } }
        )
    }
}

@Composable
private fun Chip(text: String, fill: Color) {
    val spoken = spokenLabel(text)
    Box(
        Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(fill)
            .border(1.5.dp, LineStrong, RoundedCornerShape(99.dp))
            .then(
                if (spoken != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = spoken
                    }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) { Text(text, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun BucketButton(
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    NeoChip(label = label, selected = selected, enabled = enabled, modifier = modifier, onClick = onClick)
}

@Composable
private fun ActionCard(
    title: String,
    desc: String,
    buttonText: String,
    enabled: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    NeoCard {
        Text(title, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Text(desc, color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp))
        Spacer(Modifier.height(12.dp))
        NeoButton(
            buttonText,
            fill = if (danger) OptRed else CardSurface,
            enabled = enabled,
        ) { onClick() }
    }
}

private fun boolTextId(v: Boolean?): String = when (v) {
    true -> "Ya"
    false -> "Tidak"
    null -> "tidak diketahui"
}

private fun tierChipText(tier: AppManager.RiskTier): String = when (tier) {
    AppManager.RiskTier.TERKUNCI -> "Terkunci"
    AppManager.RiskTier.TINGGI -> "Risiko tinggi"
    AppManager.RiskTier.SEDANG -> "Risiko sedang"
    AppManager.RiskTier.AMAN -> "Risiko rendah"
}

@Composable
private fun tierChipColor(tier: AppManager.RiskTier): Color = when (tier) {
    AppManager.RiskTier.TERKUNCI -> NeutralFill
    AppManager.RiskTier.TINGGI -> ErrorFillStrong
    AppManager.RiskTier.SEDANG -> WarnFill
    AppManager.RiskTier.AMAN -> SuccessFill
}

/**
 * Ikon aplikasi asli 40dp dari PackageManager; bila tidak terbaca
 * (mis. tercopot), kotak inisial nama. Dekoratif bagi TalkBack —
 * nama aplikasi sudah ada di teks/semantics baris.
 */
@Composable
private fun AppIcon(pkg: String, label: String) {
    val context = LocalContext.current
    // Ukuran bitmap mengikuti ukuran tampil 40dp × densitas layar.
    val sizePx = with(LocalDensity.current) { 40.dp.roundToPx() }.coerceAtLeast(48)
    var bitmap by remember(pkg) { mutableStateOf(AppIconCache.get(pkg)) }
    LaunchedEffect(pkg) {
        if (bitmap == null && !AppIconCache.isFailed(pkg)) {
            bitmap = withContext(Dispatchers.IO) {
                loadAppIcon(context, pkg, sizePx).also { loaded ->
                    if (loaded != null) AppIconCache.put(pkg, loaded)
                    else AppIconCache.markFailed(pkg)
                }
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clearAndSetSemantics { },
        )
    } else {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(NeutralFill)
                .border(1.dp, Line, RoundedCornerShape(10.dp))
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.firstOrNull()?.uppercase() ?: "?",
                fontWeight = FontWeight.Black, fontSize = 16.sp,
            )
        }
    }
}

/**
 * Cache ikon seumur proses, berbatas 128 entri: scroll bolak-balik
 * daftar ratusan aplikasi tidak memuat ulang ikon yang sama, dan
 * memori tetap terjaga. Kegagalan (mis. tercopot) diingat terpisah
 * agar tidak dicoba ulang tiap baris tampil lagi; himpunannya
 * dikosongkan bila membengkak (percobaan ulang sesekali tidak apa).
 */
private object AppIconCache {
    private val cache = android.util.LruCache<String, ImageBitmap>(128)
    private val failed = HashSet<String>()

    fun get(pkg: String): ImageBitmap? = synchronized(cache) { cache.get(pkg) }

    fun put(pkg: String, bitmap: ImageBitmap) {
        synchronized(cache) { cache.put(pkg, bitmap) }
    }

    fun isFailed(pkg: String): Boolean = synchronized(failed) { pkg in failed }

    fun markFailed(pkg: String) {
        synchronized(failed) {
            if (failed.size >= 256) failed.clear()
            failed += pkg
        }
    }
}

private fun loadAppIcon(
    context: android.content.Context,
    pkg: String,
    sizePx: Int,
): ImageBitmap? =
    runCatching {
        val drawable = context.packageManager.getApplicationIcon(pkg)
        val bmp = android.graphics.Bitmap.createBitmap(
            sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val canvas = android.graphics.Canvas(bmp)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        bmp.asImageBitmap()
    }.getOrNull()
