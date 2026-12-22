package id.optmobileku.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
 * State tab Aplikasi disimpan di luar komposisi: pencarian, filter,
 * sortir, aplikasi terpilih, hasil aksi, dan posisi gulir tidak
 * hilang saat pindah tab. Daftar dimuat ulang hanya atas permintaan
 * (tombol Muat Ulang) atau sesudah aksi, bukan tiap kembali ke tab.
 */
private object AppsSession {
    val apps = mutableStateOf<List<AppManager.AppEntry>?>(null)
    val query = mutableStateOf("")
    val filter = mutableStateOf(0)
    val selected = mutableStateOf<AppManager.AppEntry?>(null)
    val detail = mutableStateOf<AppManager.AppDetailState?>(null)
    val results = mutableStateOf<List<Optimizer.TweakResult>>(emptyList())
    val sortMode = mutableStateOf(0)
    val appSize = mutableStateOf<AppManager.AppSize?>(null)
    val profiles = mutableStateOf<Map<String, String>>(emptyMap())
    val loadError = mutableStateOf<String?>(null)
    val failedRoles = mutableStateOf<List<String>>(emptyList())
    val listState = LazyListState()
    val gridState = LazyGridState()
    var detailLoadedFor: String? = null
    // Batch multi-pilih (v1.0.0): mode + pilihan bertahan antar tab.
    val batchMode = mutableStateOf(false)
    val batchSelected = mutableStateOf<Set<String>>(emptySet())
}

/**
 * Tab Aplikasi (v0.2): daftar semua aplikasi + detail per aplikasi.
 * Aksi destruktif (nonaktifkan, copot user-0) wajib konfirmasi, dan
 * aplikasi dalam daftar lindung tidak punya tombol destruktif sama sekali.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsTab(
    ready: Boolean,
    onAfterAction: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apps by AppsSession.apps
    var query by AppsSession.query
    var filter by AppsSession.filter // 0 semua, 1 pengguna, 2 sistem, 3 nonaktif, 4 tercopot, 5 umum dicopot
    var selected by AppsSession.selected
    // Package terpilih juga saveable: proses mati -> detail dibuka lagi.
    var selectedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by AppsSession.detail
    var busy by remember { mutableStateOf<String?>(null) }
    var results by AppsSession.results
    var confirmUninstall by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var confirmSuspend by remember { mutableStateOf(false) }
    var confirmCompile by remember { mutableStateOf(false) }
    var confirmCache by remember { mutableStateOf(false) }
    var confirmWakeLock by remember { mutableStateOf<String?>(null) }
    var confirmNetpolicy by remember { mutableStateOf(false) }
    var confirmRevoke by remember {
        mutableStateOf<AppManager.PrivacyState?>(null)
    }
    var massRestoreTargets by remember { mutableStateOf<List<AppManager.AppEntry>?>(null) }
    var sortMode by AppsSession.sortMode // 0 nama, 1 ukuran APK terbesar
    var appSize by AppsSession.appSize
    var profiles by AppsSession.profiles
    var loadError by AppsSession.loadError
    var failedRoles by AppsSession.failedRoles
    // Konfirmasi kuat tier Risiko tinggi: judul + aksi yang menerima
    // flag confirmedHighRisk untuk core.
    var pendingHighRisk by remember {
        mutableStateOf<Pair<String, (Boolean) -> Unit>?>(null)
    }
    var typedRisk by remember { mutableStateOf("") }
    var batchMode by AppsSession.batchMode
    var batchSelected by AppsSession.batchSelected
    var batchAction by remember {
        mutableStateOf<id.optmobileku.core.FeatureLogic.BatchAction?>(null)
    }
    var batchTypedRisk by remember { mutableStateOf("") }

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

    LaunchedEffect(Unit) {
        refreshProfiles()
        if (apps == null) loadApps()
    }
    // Pulihkan detail terpilih sesudah proses dibuat ulang.
    LaunchedEffect(apps) {
        val pkg = selectedPkg
        if (selected == null && pkg != null) {
            selected = apps?.firstOrNull { it.pkg == pkg }
        }
    }
    fun select(entry: AppManager.AppEntry?) {
        selected = entry
        selectedPkg = entry?.pkg
    }

    fun loadDetail(pkg: String) {
        if (!ready) {
            detail = null
            return
        }
        scope.launch { detail = AppManager.loadDetail(context, pkg) }
    }

    // Kunci per package: refresh entri yang sama sesudah aksi tidak
    // menghapus hasil aksi, pindah aplikasi lain membersihkannya.
    LaunchedEffect(selected?.pkg) {
        // Kembali ke tab dengan aplikasi yang sama: hasil & detail
        // dipertahankan, tidak dimuat ulang dari nol.
        if (AppsSession.detailLoadedFor != selected?.pkg) {
            AppsSession.detailLoadedFor = selected?.pkg
            detail = null
            appSize = null
            results = emptyList()
            selected?.let { entry ->
                loadDetail(entry.pkg)
                scope.launch { appSize = AppManager.loadAppSize(context, entry.pkg) }
            }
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
                withContext(Dispatchers.IO) {
                    OptStore.addLog(context, "$name GAGAL tak terduga: ${e.message}")
                }
                listOf(
                    Optimizer.TweakResult(
                        name, false,
                        "Gagal tak terduga — tidak ada yang diklaim berhasil. " +
                            "Coba lagi; rincian teknis ada di Log.",
                    ),
                )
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

    BackHandler(enabled = selected != null) { select(null) }
    BackHandler(enabled = selected == null && batchMode) {
        batchMode = false
        batchSelected = emptySet()
    }

    val sel = selected
    if (sel == null) {
        Column(Modifier.fillMaxSize()) {
            NeoBanner(
                "Hanya profil utama — profil kerja, Private Space, " +
                    "Secure Folder, dan aplikasi kloning di luar sasaran.",
                fill = OptBlue, dot = null,
            )
            Spacer(Modifier.height(12.dp))
            if (!ready) {
                NeoBanner(
                    "Hanya bisa dilihat-lihat — aktifkan Shizuku untuk mengubah aplikasi. " +
                        "Daftar tetap bisa ditelusuri.",
                )
                Spacer(Modifier.height(12.dp))
            }
            if (failedRoles.isNotEmpty()) {
                NeoBanner(
                    "Deteksi peran kritis gagal (${failedRoles.joinToString(", ")}) — " +
                        "daftar lindung mungkin tidak lengkap, jadi aksi membatasi " +
                        "dibatalkan demi keamanan sampai deteksi pulih.",
                    fill = WarnFill, dot = null,
                )
                Spacer(Modifier.height(12.dp))
            }
            val loadErr = loadError
            if (loadErr != null) {
                NeoCard(fill = ErrorFill) {
                    Text("Daftar Aplikasi Gagal Dimuat", fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                                fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp,
                            )
                            Text(
                                "Batasan latar + pengecualian Doze + data latar sekaligus. Terapkan ulang " +
                                    "berguna sesudah HP restart.",
                                color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        NeoButton(
                            "Terapkan Ulang",
                            modifier = if (LocalDensity.current.fontScale >= 1.3f) {
                                Modifier.fillMaxWidth()
                            } else {
                                Modifier.width(150.dp)
                            },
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
            NeoTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari aplikasi atau nama paket") },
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
            // Filter membungkus: semua pilihan terlihat, tidak ada yang
            // tersembunyi di ujung guliran mendatar.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "Semua", "Pengguna", "Sistem", "Nonaktif", "Tercopot", "Umum dicopot",
                ).forEachIndexed { i, label ->
                    NeoChip(label = label, selected = filter == i) { filter = i }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeoChip(label = "Urut: Nama", selected = sortMode == 0) { sortMode = 0 }
                NeoChip(label = "Urut: Ukuran APK", selected = sortMode == 1) { sortMode = 1 }
                NeoChip(
                    label = if (batchMode) "Batal Pilih Banyak" else "Pilih Banyak",
                    selected = batchMode,
                ) {
                    batchMode = !batchMode
                    if (!batchMode) batchSelected = emptySet()
                }
            }
            if (batchMode) {
                Spacer(Modifier.height(8.dp))
                NeoBanner(
                    "Mode pilih banyak: ketuk aplikasi untuk memilih. Aplikasi " +
                        "terkunci/terlindungi tidak bisa dipilih. Aksi massal " +
                        "dipratinjau per tier risiko dulu sebelum jalan.",
                    fill = OptBlue, dot = null,
                )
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
                if (batchMode) {
                    val selectableShown = filtered.filter {
                        it.riskTier != AppManager.RiskTier.TERKUNCI &&
                            it.protectedReason == null && it.installedForUser0
                    }
                    NeoCard(fill = SelectedFill) {
                        Text(
                            "${batchSelected.size} aplikasi terpilih",
                            fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                        Text(
                            "Bekukan = suspend. Batasi Data Latar = AppOps latar " +
                                "diabaikan (notifikasi bisa telat). Copot hanya " +
                                "aplikasi sistem (bisa dipulihkan). Hasil per " +
                                "aplikasi dilaporkan; satu entri jurnal untuk " +
                                "seluruh batch, bisa diurungkan di tab Log.",
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NeoButton(
                                "Pilih Semua yang Tampil",
                                fill = CardSurface,
                                enabled = selectableShown.isNotEmpty() && busy == null,
                                modifier = Modifier.weight(1f),
                            ) {
                                batchSelected = batchSelected +
                                    selectableShown.take(
                                        id.optmobileku.core.FeatureLogic.MAX_BATCH,
                                    ).map { it.pkg }
                            }
                            NeoButton(
                                "Bersihkan Pilihan",
                                fill = CardSurface,
                                enabled = batchSelected.isNotEmpty() && busy == null,
                                modifier = Modifier.weight(1f),
                            ) { batchSelected = emptySet() }
                        }
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            id.optmobileku.core.FeatureLogic.BatchAction.entries
                                .forEach { action ->
                                    NeoButton(
                                        "${action.label} (${batchSelected.size})",
                                        fill = if (action ==
                                            id.optmobileku.core.FeatureLogic.BatchAction.COPOT
                                        ) {
                                            OptRed
                                        } else {
                                            OptYellow
                                        },
                                        textColor = if (action ==
                                            id.optmobileku.core.FeatureLogic.BatchAction.COPOT
                                        ) {
                                            OnRed
                                        } else {
                                            null
                                        },
                                        enabled = ready && busy == null &&
                                            batchSelected.isNotEmpty(),
                                    ) {
                                        batchTypedRisk = ""
                                        batchAction = action
                                    }
                                }
                        }
                        if (!ready) {
                            Text(
                                "Aktifkan Shizuku dulu untuk menjalankan aksi massal.",
                                color = Muted, fontSize = 12.5.sp,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${filtered.size} aplikasi",
                        color = Muted, fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        // Jumlah hasil diumumkan TalkBack saat menyaring.
                        modifier = Modifier.weight(1f).semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                    TextButton(
                        onClick = { loadApps(forceRefresh = true) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Muat Ulang Daftar", fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(8.dp))
                if (filter == 4 && filtered.isNotEmpty()) {
                    NeoCard {
                        NeoSectionTitle("PULIHKAN MASSAL TERCOPOT")
                        Text(
                            "${filtered.size} aplikasi tercopot yang tampil bisa dipulihkan " +
                                "sekaligus dari APK sistem yang masih ada. Daftarnya " +
                                "dipratinjau dulu sebelum jalan; hasil per aplikasi " +
                                "dilaporkan apa adanya.",
                            color = Muted, fontSize = 12.5.sp,
                            modifier = Modifier.padding(top = 4.dp),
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
                    val batchLocked = e.riskTier == AppManager.RiskTier.TERKUNCI ||
                        e.protectedReason != null || !e.installedForUser0
                    val batchChecked = e.pkg in batchSelected
                    NeoCard(
                        fill = if (batchMode && batchChecked) SelectedFill else CardSurface,
                        onClick = {
                            if (batchMode) {
                                if (!batchLocked) {
                                    batchSelected = if (batchChecked) {
                                        batchSelected - e.pkg
                                    } else {
                                        batchSelected + e.pkg
                                    }
                                }
                            } else {
                                select(e)
                            }
                        },
                        contentDescription = "${e.label}, ${e.pkg}" +
                            (if (!e.installedForUser0) ", tercopot dari profil utama" else "") +
                            (e.protectedReason?.let { ", dilindungi: $it" } ?: "") +
                            if (batchMode) {
                                when {
                                    batchLocked -> ", terkunci, tidak bisa dipilih"
                                    batchChecked -> ", terpilih untuk batch"
                                    else -> ", ketuk untuk memilih"
                                }
                            } else {
                                ""
                            },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (batchMode) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                batchLocked -> NeutralFill
                                                batchChecked -> OptYellow
                                                else -> CardSurface
                                            },
                                        )
                                        .border(1.5.dp, LineStrong, RoundedCornerShape(8.dp))
                                        .clearAndSetSemantics { },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (batchLocked) {
                                        Icon(
                                            OptIcons.Lock,
                                            contentDescription = null,
                                            tint = Muted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    } else if (batchChecked) {
                                        Icon(
                                            OptIcons.Check,
                                            contentDescription = null,
                                            tint = OnAccent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                            }
                            AppIcon(e.pkg, e.label)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.label, fontWeight = FontWeight.Bold, fontSize = 15.sp,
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
                                // Chip status ringkas: maks 3 + penanda sisa,
                                // tidak gulir mendatar di dalam kartu ketuk.
                                val statusChips = buildList {
                                    add((if (e.isSystem) "Sistem" else "Pengguna") to OptBlue)
                                    if (!e.installedForUser0) {
                                        add("Tercopot — bisa dipulihkan" to ErrorFillStrong)
                                    } else if (!e.enabled) {
                                        add("Nonaktif" to ErrorFillStrong)
                                    }
                                    if (e.bloatwareReason != null) {
                                        add("Umum dicopot" to WarnFill)
                                    }
                                    add(tierChipText(e.riskTier) to tierChipColor(e.riskTier))
                                    if (e.protectedReason != null) {
                                        add("Dilindungi" to NeutralFill)
                                    }
                                    when (profiles[e.pkg]) {
                                        AppManager.PROFILE_GAME -> add("Game" to SuccessFill)
                                        AppManager.PROFILE_TIDUR -> add("Tidur" to SleepFill)
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 8.dp),
                                ) {
                                    statusChips.take(3).forEach { (label, fill) ->
                                        Chip(label, fill)
                                    }
                                    if (statusChips.size > 3) {
                                        Chip("+${statusChips.size - 3}", NeutralFill)
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                OptIcons.ChevronRight,
                                contentDescription = null,
                                tint = Muted,
                                modifier = Modifier.size(22.dp).clearAndSetSemantics { },
                            )
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    if (maxWidth >= 600.dp) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 320.dp),
                            state = AppsSession.gridState,
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            gridItems(filtered, key = { it.pkg }) { e -> AppCard(e) }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = AppsSession.listState,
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
            NeoDialog(
                onDismissRequest = { massRestoreTargets = null },
                title = {
                    Text(
                        "Pulihkan ${targets.size} Aplikasi Tercopot?",
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column {
                        Text(
                            "Aplikasi berikut dipulihkan satu per satu " +
                                "dari APK sistem yang masih ada. Hasil per aplikasi dilaporkan; " +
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
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    NeoDialogButton(primary = true, danger = true, onClick = {
                        massRestoreTargets = null
                        doActionList("Pulihkan massal tercopot") {
                            AppManager.restoreAllUninstalled(
                                context, targets.map { it.pkg },
                            )
                        }
                    }) { Text("Ya, Pulihkan Semua", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { massRestoreTargets = null }) { Text("Batal") }
                },
            )
        }
        // Pratinjau batch: pilihan dikelompokkan per tier risiko,
        // yang terkunci/ditolak disebut alasannya dan tidak
        // dieksekusi; tier Tinggi wajib ketik RISIKO.
        val pendingBatch = batchAction
        if (pendingBatch != null) {
            val selectedEntries = (apps ?: emptyList())
                .filter { it.pkg in batchSelected }
            val plan = id.optmobileku.core.FeatureLogic.planBatch(
                selectedEntries.map { e ->
                    id.optmobileku.core.FeatureLogic.BatchCandidate(
                        pkg = e.pkg,
                        label = e.label,
                        tier = e.riskTier.name,
                        isSystem = e.isSystem,
                        installedForUser0 = e.installedForUser0,
                        protectedReason = e.protectedReason,
                    )
                },
                pendingBatch,
            )
            NeoDialog(
                onDismissRequest = { batchAction = null },
                title = {
                    Text(
                        "Pratinjau Batch: ${pendingBatch.label} " +
                            "${plan.executable.size} Aplikasi",
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            when (pendingBatch) {
                                id.optmobileku.core.FeatureLogic.BatchAction.BEKUKAN ->
                                    "Aplikasi berikut dibekukan (suspend): tidak bisa " +
                                        "dibuka dan notifikasinya berhenti sampai dicairkan."
                                id.optmobileku.core.FeatureLogic.BatchAction.BATASI_DATA_LATAR ->
                                    "Data latar aplikasi berikut dibatasi (AppOps): " +
                                        "notifikasi bisa tertunda."
                                id.optmobileku.core.FeatureLogic.BatchAction.COPOT ->
                                    "Aplikasi sistem berikut dicopot dari profil utama: " +
                                        "APK sistem tetap ada, data dipertahankan, bisa " +
                                        "dipulihkan dari filter Tercopot."
                            } +
                                " Dieksekusi berurutan, hasil per aplikasi dilaporkan, " +
                                "dan seluruh batch tercatat satu entri jurnal yang " +
                                "bisa diurungkan di tab Log.",
                            fontSize = 13.sp, lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        listOf(
                            id.optmobileku.core.FeatureLogic.TIER_TINGGI to "Risiko tinggi",
                            id.optmobileku.core.FeatureLogic.TIER_SEDANG to "Risiko sedang",
                            id.optmobileku.core.FeatureLogic.TIER_AMAN to "Risiko rendah",
                        ).forEach { (tier, tierLabel) ->
                            val group = plan.executable.filter { it.tier == tier }
                            if (group.isNotEmpty()) {
                                Text(
                                    "$tierLabel (${group.size})",
                                    fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                )
                                group.forEach { c ->
                                    Text(
                                        "• ${c.label}\n  ${c.pkg}",
                                        fontSize = 12.5.sp, lineHeight = 17.sp,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        if (plan.rejected.isNotEmpty()) {
                            Text(
                                "Ditolak pagar (${plan.rejected.size}) — tidak dieksekusi",
                                fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                color = ErrorText,
                            )
                            plan.rejected.forEach { rejection ->
                                Text(
                                    "• ${rejection.candidate.label}: ${rejection.reason}",
                                    fontSize = 12.5.sp, lineHeight = 17.sp,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (plan.executable.isEmpty()) {
                            Text(
                                "Tidak ada aplikasi yang bisa dijalankan dari pilihan ini.",
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                        if (plan.needsTypedConfirm) {
                            Text(
                                "Batch ini memuat aplikasi risiko tinggi. Ketik RISIKO " +
                                    "untuk mengaktifkan tombol eksekusi.",
                                fontSize = 13.sp, lineHeight = 18.sp,
                            )
                            Spacer(Modifier.height(8.dp))
                            NeoTextField(
                                value = batchTypedRisk,
                                onValueChange = { batchTypedRisk = it },
                                label = { Text("Ketik RISIKO") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                },
                confirmButton = {
                    NeoDialogButton(
                        primary = true,
                        danger = pendingBatch ==
                            id.optmobileku.core.FeatureLogic.BatchAction.COPOT,
                        enabled = plan.executable.isNotEmpty() &&
                            (!plan.needsTypedConfirm ||
                                batchTypedRisk.trim() == "RISIKO"),
                        onClick = {
                            val pkgs = plan.executable.map { it.pkg }
                            val confirmed = plan.needsTypedConfirm
                            batchAction = null
                            batchTypedRisk = ""
                            batchSelected = emptySet()
                            batchMode = false
                            doActionList("Batch ${pendingBatch.label}") {
                                AppManager.executeBatch(
                                    context, pendingBatch, pkgs, confirmed,
                                )
                            }
                        },
                    ) {
                        Text(
                            "Ya, ${pendingBatch.label} ${plan.executable.size} Aplikasi",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { batchAction = null }) { Text("Batal") }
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
        ) { select(null) }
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
                            Text(sel.label, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
                            Text(
                                sel.pkg, color = Muted, fontSize = 12.5.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(if (sel.isSystem) "Sistem" else "Pengguna", OptBlue)
                        if (!sel.installedForUser0) {
                            Chip("Tercopot dari profil utama", ErrorFillStrong)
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
                            color = Muted, fontSize = 12.5.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (ready) {
                        Spacer(Modifier.height(8.dp))
                        val d = detail
                        Text(
                            if (d == null) "Memuat status…"
                            else "Batasan latar: ${d.bucketLabel ?: "tidak diketahui"}\n" +
                                "Pengecualian Doze: ${boolTextId(d.dozeWhitelisted)}\n" +
                                "Data latar dibatasi: ${boolTextId(d.backgroundIgnored)}\n" +
                                "Data latar per aplikasi (netpolicy): ${boolTextId(d.netpolicyRestricted)}\n" +
                                "WAKE_LOCK: ${id.optmobileku.core.FeatureLogic.appOpModeLabel(d.wakeLockMode)}\n" +
                                "Game Mode resmi: ${id.optmobileku.core.FeatureLogic.gameModeLabel(d.gameMode)}\n" +
                                "Terpasang di profil utama: ${boolTextId(d.installedForUser0)}\n" +
                                "Dibekukan: ${boolTextId(d.suspended)}",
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
                            fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                        Text(
                            "${sel.bloatwareReason}. Label dari daftar terkurasi " +
                                "konservatif — tetap periksa sendiri sebelum mencopot; " +
                                "copot aplikasi sistem bisa dipulihkan dari filter Tercopot.",
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 4.dp),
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
                            modifier = Modifier.padding(top = 4.dp),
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
                    title = "Kompilasi Profil Kecepatan",
                    desc = if (!sel.installedForUser0) {
                        "Aplikasi tercopot dari profil utama — pulihkan dulu bila mau " +
                            "mengompilasinya."
                    } else {
                        "Kompilasi aplikasi ini memakai profil pemakaiannya " +
                            "(mode speed-profile). Bisa makan " +
                            "beberapa menit, HP hangat dan baterai terkuras — " +
                            "sebaiknya sambil diisi daya. Android yang memutuskan " +
                            "profilnya dipakai; tidak ada klaim performa tertentu."
                    },
                    buttonText = "Kompilasi Aplikasi Ini",
                    enabled = ready && busy == null && sel.installedForUser0,
                ) { confirmCompile = true }
            }

            item {
                ActionCard(
                    title = "Bersihkan Cache Aplikasi Ini",
                    desc = "Hanya cache aplikasi ini yang dibersihkan (pm clear " +
                        "--cache-only) — data dan login tidak disentuh, cache yang " +
                        "hilang tidak bisa dipulihkan. Ukuran cache saat ini: " +
                        (appSize?.cacheBytes?.let { formatBytes(it) }
                            ?: "tidak diketahui (butuh Akses penggunaan)") +
                        ". Bila HP ini tidak mendukung perintahnya, hasilnya " +
                        "dinyatakan jujur dan data tidak dihapus sebagai pengganti.",
                    buttonText = "Bersihkan Cache",
                    enabled = ready && busy == null && sel.installedForUser0,
                ) { confirmCache = true }
            }

            if (sel.protectedReason == null) {
                item {
                    NeoSectionTitle("PROFIL — DITERAPKAN SEKALIGUS")
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Mode Game: batasan latar Aktif + bebas Doze + data latar diizinkan.\n" +
                            "Mode Tidur: batasan latar Dibatasi + Doze penuh + data latar dibatasi (notifikasi bisa telat).\n" +
                            "Keadaan asal aplikasi dicatat dulu; Lepas Profil memulihkannya.",
                        color = Muted, fontSize = 12.5.sp
                    )
                    Spacer(Modifier.height(8.dp))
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
                                if (profiles[sel.pkg] != null) "Lepas Profil" else "Pulihkan Keadaan Asal",
                                Modifier.weight(1f), ready && busy == null,
                            ) {
                                doActionList("Lepas profil") { AppManager.removeProfile(context, sel.pkg) }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle("BATASAN LATAR — MAKIN JARANG DIPAKAI, MAKIN DIBATASI")
                    Spacer(Modifier.height(2.dp))
                    Text("Android mengelompokkan aplikasi ke bucket standby menurut pemakaian; mengubahnya memengaruhi seberapa bebas aplikasi jalan di latar belakang.", color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp)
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
                                            confirmHighRisk(sel, "Batasan latar $label untuk ${sel.label}") { confirmed ->
                                                doAction("Batasan latar $label") {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction("Batasan latar $label") {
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
                                            confirmHighRisk(sel, "Batasan latar $label untuk ${sel.label}") { confirmed ->
                                                doAction("Batasan latar $label") {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction("Batasan latar $label") {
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
                        title = "Pengecualian Doze",
                        desc = when (detail?.dozeWhitelisted) {
                            true -> "Saat ini aplikasi BEBAS dari Doze (boleh jalan di latar)."
                            false -> "Saat ini aplikasi tunduk pada Doze (dihemat Android)."
                            null -> "Status tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        },
                        buttonText = when (detail?.dozeWhitelisted) {
                            true -> "Tundukkan ke Doze"
                            false -> "Bebaskan dari Doze"
                            null -> "Status Tidak Diketahui"
                        },
                        enabled = ready && busy == null && detail?.dozeWhitelisted != null,
                    ) {
                        val add = detail?.dozeWhitelisted == false
                        if (add) {
                            doAction("Pengecualian Doze") {
                                AppManager.setDozeWhitelist(context, sel.pkg, true)
                            }
                        } else {
                            confirmHighRisk(sel, "Tundukkan ke Doze ${sel.label}") { confirmed ->
                                doAction("Pengecualian Doze") {
                                    AppManager.setDozeWhitelist(context, sel.pkg, false, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        title = "Data Latar Belakang",
                        desc = when (detail?.backgroundIgnored) {
                            true -> "Saat ini data latar DIBATASI — notifikasi bisa telat."
                            false -> "Saat ini data latar diizinkan."
                            null -> "Status tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        },
                        buttonText = when (detail?.backgroundIgnored) {
                            true -> "Izinkan Data Latar"
                            false -> "Batasi Data Latar"
                            null -> "Status Tidak Diketahui"
                        },
                        enabled = ready && busy == null && detail?.backgroundIgnored != null,
                    ) {
                        val ignore = detail?.backgroundIgnored == false
                        if (!ignore) {
                            doAction("Data latar") {
                                AppManager.setBackgroundIgnored(context, sel.pkg, false)
                            }
                        } else {
                            confirmHighRisk(sel, "Batasi Data Latar ${sel.label}") { confirmed ->
                                doAction("Data latar") {
                                    AppManager.setBackgroundIgnored(context, sel.pkg, true, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle("PEMBATASAN PER APLIKASI")
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Keadaan asal tiap pembatasan dicatat sebelum diubah, " +
                            "ikut Pulihkan Semua, dan bisa diurungkan per aksi " +
                            "di tab Log.",
                        color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                    )
                }
                item {
                    ActionCard(
                        title = "Data Latar per Aplikasi (Netpolicy)",
                        desc = when (detail?.netpolicyRestricted) {
                            true -> "Saat ini aplikasi masuk daftar hitam data latar. " +
                                "Batasan berlaku saat Penghemat Data global aktif " +
                                "(Optimasi > Jaringan); saat itu aplikasi tidak bisa " +
                                "memakai data di latar dan notifikasinya bisa tertunda."
                            false -> "Saat ini aplikasi tidak dibatasi data latarnya " +
                                "secara khusus. Membatasi memasukkannya ke daftar hitam " +
                                "netpolicy: batasan berlaku saat Penghemat Data global " +
                                "aktif, tanpa VPN. Untuk aplikasi pesan/browser, " +
                                "notifikasi bisa tertunda saat penghemat data aktif."
                            null -> "Status tidak diketahui — probe netpolicy tidak " +
                                "menjawab di HP ini, jadi fitur ini tidak tersedia " +
                                "di sini dan tombol dimatikan agar tidak mengaku bisa."
                        },
                        buttonText = when (detail?.netpolicyRestricted) {
                            true -> "Izinkan Data Latar Aplikasi Ini"
                            false -> "Batasi Data Latar Aplikasi Ini"
                            null -> "Tidak Tersedia di HP Ini"
                        },
                        enabled = ready && busy == null &&
                            detail?.netpolicyRestricted != null,
                    ) {
                        if (detail?.netpolicyRestricted == true) {
                            doAction("Data latar per aplikasi") {
                                AppManager.setNetpolicyRestricted(context, sel.pkg, false)
                            }
                        } else {
                            confirmNetpolicy = true
                        }
                    }
                }
                item {
                    ActionCard(
                        title = "WAKE_LOCK — Menahan HP Tetap Bangun",
                        desc = when (detail?.wakeLockMode) {
                            "ignore" -> "Saat ini WAKE_LOCK diabaikan: aplikasi tidak " +
                                "bisa menahan HP tetap bangun. Notifikasi/pesan bisa " +
                                "tertunda sampai HP bangun sendiri."
                            null -> "Status tidak diketahui — belum terbaca. Muat ulang " +
                                "status dulu; tombol dimatikan agar arah perubahan " +
                                "tidak ditebak."
                            else -> "Saat ini WAKE_LOCK: " +
                                id.optmobileku.core.FeatureLogic.appOpModeLabel(
                                    detail?.wakeLockMode,
                                ) +
                                ". Membatasinya (ignore) mencegah aplikasi bandel " +
                                "menahan HP bangun, tapi notifikasi/pesan bisa " +
                                "tertunda. Ini berdiri sendiri, tidak dibundel " +
                                "diam-diam ke Mode Tidur."
                        },
                        buttonText = when (detail?.wakeLockMode) {
                            "ignore" -> "Izinkan WAKE_LOCK Lagi"
                            null -> "Status Tidak Diketahui"
                            else -> "Batasi WAKE_LOCK"
                        },
                        enabled = ready && busy == null && detail?.wakeLockMode != null,
                    ) {
                        confirmWakeLock =
                            if (detail?.wakeLockMode == "ignore") "allow" else "ignore"
                    }
                }
                item {
                    NeoCard(fill = WarnFill) {
                        Text(
                            "Game Mode Resmi Android — Eksperimental",
                            fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                        Text(
                            when {
                                android.os.Build.VERSION.SDK_INT < 31 ->
                                    "Game Mode resmi butuh Android 12 ke atas; HP ini " +
                                        "Android ${android.os.Build.VERSION.RELEASE}, " +
                                        "jadi fitur ini dilewati."
                                detail?.gameMode == null ->
                                    "Perintah Game Mode (cmd game) tidak menjawab untuk " +
                                        "aplikasi ini di HP ini — fitur eksperimental ini " +
                                        "tidak tersedia di sini. Mode Game rakitan di " +
                                        "Profil di atas tetap bisa dipakai."
                                else ->
                                    "Mode saat ini: " +
                                        id.optmobileku.core.FeatureLogic.gameModeLabel(
                                            detail?.gameMode,
                                        ) +
                                        ". Hanya game yang dikenali sistem dan " +
                                        "menghormati Game Mode yang terpengaruh; OEM bisa " +
                                        "mengabaikannya dan hasil verifikasinya dilaporkan " +
                                        "apa adanya. Tidak ada klaim kenaikan performa/FPS."
                            },
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (android.os.Build.VERSION.SDK_INT >= 31 &&
                            detail?.gameMode != null
                        ) {
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "standard" to "Standar",
                                    "performance" to "Performa",
                                    "battery" to "Hemat",
                                ).forEach { (mode, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f),
                                        ready && busy == null,
                                        selected = detail?.gameMode == mode,
                                    ) {
                                        if (mode == "battery") {
                                            confirmHighRisk(
                                                sel, "Game Mode Hemat untuk ${sel.label}",
                                            ) { confirmed ->
                                                doAction("Game Mode") {
                                                    AppManager.setGameMode(
                                                        context, sel.pkg, mode, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction("Game Mode") {
                                                AppManager.setGameMode(context, sel.pkg, mode)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    NeoCard {
                        NeoSectionTitle("IZIN PRIVASI")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Izin sensitif yang sedang terberi ke aplikasi ini bisa " +
                                "dicabut tanpa root. Aplikasi bisa mogok atau meminta " +
                                "izinnya lagi saat dibuka — itu normal. Izin yang " +
                                "dicabut dari sini bisa diberikan lagi dari sini; " +
                                "izin lain tetap urusan Pengaturan Android. Izin " +
                                "sistem/signature tidak disentuh.",
                            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                        )
                        val privacy = detail?.privacyPermissions.orEmpty()
                        if (detail == null) {
                            Text(
                                "Memuat izin…", color = Muted, fontSize = 12.5.sp,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else if (privacy.isEmpty()) {
                            Text(
                                "Tidak ada izin privasi terberi yang ditawarkan " +
                                    "untuk aplikasi ini.",
                                color = Muted, fontSize = 12.5.sp,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                            privacy.forEach { state ->
                                Spacer(Modifier.height(12.dp))
                                NeoDivider()
                                Spacer(Modifier.height(12.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            state.label,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                        )
                                        Text(
                                            when {
                                                state.granted -> "Status: terberi"
                                                state.revokedByUs ->
                                                    "Status: dicabut lewat Opt Mobileku"
                                                else -> "Status: tidak terberi"
                                            },
                                            color = Muted, fontSize = 12.5.sp,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    NeoButton(
                                        if (state.granted) "Cabut" else "Berikan Lagi",
                                        fill = if (state.granted) OptRed else OptYellow,
                                        textColor = if (state.granted) OnRed else null,
                                        enabled = ready && busy == null,
                                        modifier = Modifier.width(140.dp),
                                    ) {
                                        if (state.granted) {
                                            typedRisk = ""
                                            confirmRevoke = state
                                        } else {
                                            doAction("Berikan lagi izin ${state.label}") {
                                                AppManager.grantPrivacyPermission(
                                                    context, sel.pkg, state.permission,
                                                )
                                            }
                                        }
                                    }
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
                        color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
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
                            true -> "Cairkan"
                            false -> "Bekukan"
                            null -> "Bekukan / Cairkan"
                        },
                        desc = if (detail?.suspended == null) {
                            "Status beku tidak diketahui — belum terbaca. Muat ulang status dulu; tombol dimatikan agar arah perubahan tidak ditebak."
                        } else {
                            "Membekukan (suspend) membuat aplikasi tidak bisa dibuka dan notifikasinya berhenti sampai dicairkan — lebih ringan dari nonaktifkan."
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
                                desc = "Aplikasi sistem ini sedang tercopot dari profil utama. " +
                                    "Pulihkan dari APK sistem yang masih ada; " +
                                    "data yang dipertahankan saat copot (-k) ikut kembali dipakai.",
                                buttonText = "Pulihkan Aplikasi",
                                enabled = ready && busy == null,
                            ) { doAction("Pulihkan aplikasi") { AppManager.installExisting(context, sel.pkg) } }
                        }
                        sel.isSystem -> {
                            ActionCard(
                                title = "Copot dari Profil Utama",
                                desc = "Aplikasi hilang dari profil utama, " +
                                    "APK sistem tetap ada dan BISA dipulihkan dari daftar Tercopot. " +
                                    "Flag -k berarti data aplikasi DIPERTAHANKAN, bukan dihapus.",
                                buttonText = "Copot dari Profil Utama",
                                enabled = ready && busy == null,
                                danger = true,
                            ) { typedRisk = ""; confirmUninstall = true }
                        }
                        else -> {
                            NeoCard(fill = WarnFill) {
                                Text("Copot Aplikasi Pengguna", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    "Ini aplikasi pengguna: tidak ada APK sistem yang tersisa, jadi " +
                                        "dicopot TIDAK bisa dipulihkan dari sini (pemulihan dari APK sistem hanya " +
                                        "untuk aplikasi sistem) — harus dipasang ulang dari Play Store/APK " +
                                        "dan datanya bisa hilang. Karena itu tombol copot tidak disediakan; " +
                                        "copot lewat Pengaturan Android bila memang mau, atau pakai " +
                                        "Bekukan/Nonaktifkan di atas yang bisa dibatalkan.",
                                    color = Muted, fontSize = 12.5.sp,
                                    modifier = Modifier.padding(top = 4.dp),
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
                                "Aplikasi ini tercopot dari profil utama — memulihkannya adalah arah " +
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
                                    "Keadaan asal profil (batasan latar/Doze/data latar) masih tersimpan, " +
                                    "jadi jalan pulangnya belum hilang.",
                                fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(12.dp))
                            NeoButton(
                                "Coba Pulihkan Keadaan Asal Lagi",
                                fill = CardSurface,
                                enabled = ready,
                            ) {
                                doActionList("Pulihkan keadaan asal") {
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
        NeoDialog(
            onDismissRequest = { pendingHighRisk = null },
            title = { Text("Risiko Tinggi — ${highRisk.first}") },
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
                    NeoTextField(
                        value = typedRisk,
                        onValueChange = { typedRisk = it },
                        label = { Text("Ketik RISIKO") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, 
                    enabled = typedRisk.trim() == "RISIKO",
                    onClick = {
                        pendingHighRisk = null
                        typedRisk = ""
                        highRisk.second(true)
                    },
                ) { Text("Ya, Saya Paham Risikonya", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingHighRisk = null }) { Text("Batal") }
            },
        )
    }

    if (confirmCompile) {
        NeoDialog(
            onDismissRequest = { confirmCompile = false },
            title = { Text("Kompilasi ${sel.label}?") },
            text = {
                Text(
                    "Android akan mengompilasi ${sel.label} dengan profil kecepatan (speed-profile). " +
                        "Prosesnya bisa beberapa menit: HP terasa sibuk/hangat dan " +
                        "baterai terkuras — sebaiknya sambil diisi daya dan jangan tutup " +
                        "aplikasi ini sampai hasilnya tampil. Ruang simpan bisa " +
                        "bertambah sedikit. Hasilnya dilaporkan apa adanya; " +
                        "kenaikan performa tidak dijanjikan.\n\nLanjutkan?"
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    confirmCompile = false
                    doAction("Kompilasi profil kecepatan") {
                        AppManager.compileSpeedProfile(context, sel.pkg)
                    }
                }) { Text("Ya, Kompilasi") }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmCompile = false }) { Text("Batal") } }
        )
    }

    if (confirmDisable) {
        NeoDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text("Nonaktifkan ${sel.label}?") },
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
                        NeoTextField(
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
                NeoDialogButton(primary = true, danger = true, 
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
                }) { Text("Ya, Nonaktifkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmDisable = false }) { Text("Batal") } }
        )
    }

    if (confirmSuspend) {
        NeoDialog(
            onDismissRequest = { confirmSuspend = false },
            title = { Text("Bekukan ${sel.label}?") },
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
                        NeoTextField(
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
                NeoDialogButton(primary = true, danger = true, 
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
                }) { Text("Ya, Bekukan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmSuspend = false }) { Text("Batal") } }
        )
    }

    if (confirmUninstall) {
        NeoDialog(
            onDismissRequest = { confirmUninstall = false },
            title = { Text("Copot ${sel.label} dari profil utama?") },
            text = {
                Column {
                    Text(
                    "Ini pencopotan APLIKASI SISTEM dari profil utama: aplikasi hilang dari " +
                        "profil utama, APK sistem tetap ada, dan data DIPERTAHANKAN. " +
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
                        NeoTextField(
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
                NeoDialogButton(primary = true, danger = true, 
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == "RISIKO",
                    onClick = {
                    confirmUninstall = false
                    typedRisk = ""
                    doAction("Copot dari profil utama") {
                            AppManager.uninstallUser0(
                                context, sel.pkg,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text("Ya, Copot", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmUninstall = false }) { Text("Batal") } }
        )
    }

    if (confirmCache) {
        NeoDialog(
            onDismissRequest = { confirmCache = false },
            title = { Text("Bersihkan Cache ${sel.label}?") },
            text = {
                Text(
                    "Hanya cache ${sel.label} yang dibersihkan" +
                        (appSize?.cacheBytes?.let {
                            " (saat ini ${formatBytes(it)})"
                        } ?: " (ukuran cache tidak diketahui)") +
                        ". Data aplikasi dan login tidak disentuh. Cache yang " +
                        "hilang tidak bisa dipulihkan; aplikasi akan membangunnya " +
                        "lagi saat dipakai, jadi pembukaan pertama bisa terasa " +
                        "lebih lambat.\n\nLanjutkan?",
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    confirmCache = false
                    doAction("Bersihkan cache") {
                        AppManager.clearAppCache(context, sel.pkg)
                    }
                }) { Text("Ya, Bersihkan Cache", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmCache = false }) { Text("Batal") }
            },
        )
    }

    val wakeLockTarget = confirmWakeLock
    if (wakeLockTarget != null) {
        NeoDialog(
            onDismissRequest = { confirmWakeLock = null },
            title = {
                Text(
                    if (wakeLockTarget == "ignore") {
                        "Batasi WAKE_LOCK ${sel.label}?"
                    } else {
                        "Izinkan WAKE_LOCK ${sel.label} Lagi?"
                    },
                )
            },
            text = {
                Text(
                    if (wakeLockTarget == "ignore") {
                        "Langkah 1 dari 2 — baca dulu: ${sel.label} tidak akan bisa " +
                            "menahan HP tetap bangun. Notifikasi dan pesan dari " +
                            "aplikasi ini bisa tertunda sampai HP bangun sendiri " +
                            "(layar dinyalakan / aplikasi lain membangunkan HP). " +
                            "Untuk aplikasi pesan utama, ini bisa berarti pesan " +
                            "terlambat masuk.\n\nKeadaan asal dicatat, ikut Pulihkan " +
                            "Semua, dan bisa diurungkan di tab Log."
                    } else {
                        "${sel.label} boleh menahan HP tetap bangun lagi seperti " +
                            "semula. Keadaan asal tercatat tetap ikut Pulihkan Semua."
                    },
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = wakeLockTarget == "ignore", onClick = {
                    confirmWakeLock = null
                    if (wakeLockTarget == "ignore") {
                        confirmHighRisk(sel, "Batasi WAKE_LOCK ${sel.label}") { confirmed ->
                            doAction("WAKE_LOCK") {
                                AppManager.setWakeLockMode(
                                    context, sel.pkg, "ignore", confirmed,
                                )
                            }
                        }
                    } else {
                        doAction("WAKE_LOCK") {
                            AppManager.setWakeLockMode(context, sel.pkg, "allow")
                        }
                    }
                }) {
                    Text(
                        if (wakeLockTarget == "ignore") {
                            "Langkah 2: Ya, Batasi WAKE_LOCK"
                        } else {
                            "Ya, Izinkan Lagi"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmWakeLock = null }) { Text("Batal") }
            },
        )
    }

    if (confirmNetpolicy) {
        NeoDialog(
            onDismissRequest = { confirmNetpolicy = false },
            title = { Text("Batasi Data Latar ${sel.label}?") },
            text = {
                Text(
                    "${sel.label} masuk daftar hitam data latar (netpolicy). " +
                        "Batasan berlaku saat Penghemat Data global aktif " +
                        "(Optimasi > Jaringan): saat itu aplikasi tidak bisa " +
                        "memakai data di latar belakang dan notifikasinya bisa " +
                        "tertunda. Tanpa penghemat data global, daftar ini " +
                        "belum menahan apa pun.\n\nKeadaan asal dicatat, ikut " +
                        "Pulihkan Semua, dan bisa diurungkan di tab Log.",
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    confirmNetpolicy = false
                    confirmHighRisk(sel, "Batasi data latar ${sel.label}") { confirmed ->
                        doAction("Data latar per aplikasi") {
                            AppManager.setNetpolicyRestricted(
                                context, sel.pkg, true, confirmed,
                            )
                        }
                    }
                }) { Text("Ya, Batasi", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmNetpolicy = false }) { Text("Batal") }
            },
        )
    }

    val revokeTarget = confirmRevoke
    if (revokeTarget != null) {
        NeoDialog(
            onDismissRequest = { confirmRevoke = null },
            title = { Text("Cabut Izin ${revokeTarget.label} dari ${sel.label}?") },
            text = {
                Column {
                    Text(
                        "Izin ${revokeTarget.label} (${revokeTarget.permission}) " +
                            "dicabut dari ${sel.label}. Aplikasi bisa mogok, " +
                            "kehilangan fitur terkait, atau meminta izin ini lagi " +
                            "saat dibuka — itu normal. Izin bisa diberikan lagi " +
                            "dari layar ini karena pencabutannya tercatat." +
                            if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                "\n\nAplikasi risiko tinggi: ketik RISIKO di bawah " +
                                    "untuk mengaktifkan tombol konfirmasi."
                            } else {
                                ""
                            },
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(12.dp))
                        NeoTextField(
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
                NeoDialogButton(
                    primary = true, danger = true,
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == "RISIKO",
                    onClick = {
                        confirmRevoke = null
                        typedRisk = ""
                        doAction("Cabut izin ${revokeTarget.label}") {
                            AppManager.revokePrivacyPermission(
                                context, sel.pkg, revokeTarget.permission,
                                confirmedHighRisk =
                                    sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                    },
                ) { Text("Ya, Cabut Izin", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmRevoke = null }) { Text("Batal") }
            },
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
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(text, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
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
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(desc, color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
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
                .clip(RoundedCornerShape(12.dp))
                .clearAndSetSemantics { },
        )
    } else {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NeutralFill)
                .border(1.dp, Line, RoundedCornerShape(12.dp))
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.firstOrNull()?.uppercase() ?: "?",
                fontWeight = FontWeight.Bold, fontSize = 16.sp,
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
