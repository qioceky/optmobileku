package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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
    var filter by AppsSession.filter // 0 semua, 1 pengguna, 2 sistem, 3 nonaktif, 4 tercopot, 5 umum dicopot, 6 jarang dipakai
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
    var searchFocused by remember { mutableStateOf(false) }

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
        scope.launch {
            val loaded = AppManager.loadDetail(context, pkg)
            // Hasil hanya diterima bila paketnya masih terpilih:
            // detail aplikasi A tidak boleh menimpa/menjadi aksi B.
            if (selected?.pkg == pkg) detail = loaded
        }
    }

    fun loadSize(pkg: String) {
        scope.launch {
            val loaded = AppManager.loadAppSize(context, pkg)
            if (selected?.pkg == pkg) appSize = loaded
        }
    }

    // Kunci per package: refresh entri yang sama sesudah aksi tidak
    // menghapus hasil aksi, pindah aplikasi lain membersihkannya.
    // Kunci ikut ready: memilih aplikasi sebelum Shizuku siap tidak
    // mengunci detail "memuat" selamanya; tanda termuat hanya
    // dipasang sesudah muatan benar-benar selesai, jadi pindah tab
    // di tengah muat memuat ulang saat kembali.
    LaunchedEffect(selected?.pkg, ready) {
        val entry = selected
        if (entry == null) {
            AppsSession.detailLoadedFor = null
        } else if (AppsSession.detailLoadedFor != entry.pkg) {
            detail = null
            appSize = null
            results = emptyList()
            if (ready) {
                loadDetail(entry.pkg)
                loadSize(entry.pkg)
                AppsSession.detailLoadedFor = entry.pkg
            }
        } else if (ready && detail == null) {
            loadDetail(entry.pkg)
            if (appSize == null) loadSize(entry.pkg)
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
                        L10n.s(R.string.apps_aksi_dibatalkan_di_tengah_5061d3),
                    ),
                )
                busy = null
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) {
                    OptStore.addLog(context, L10n.s(R.string.app_gagal_tak_terduga_a20997, name, e.message))
                }
                listOf(
                    Optimizer.TweakResult(
                        name, false,
                        L10n.s(R.string.app_gagal_tak_terduga_tidak_d1384a),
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
    // Landscape/keyboard: chrome tetap dilipat agar daftar (weight)
    // tidak menyusut ke 0 dan pencarian tetap terjangkau.
    val compactChrome = LocalConfiguration.current.screenHeightDp < 480 ||
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    if (sel == null) {
        Column(Modifier.fillMaxSize()) {
            if (!ready && !compactChrome) {
                NeoBanner(
                    L10n.s(R.string.apps_hanya_bisa_dilihat_lihat_bd7cb8),
                )
                Spacer(Modifier.height(OptSpace.md))
            }
            if (failedRoles.isNotEmpty() && !compactChrome) {
                NeoBanner(
                    L10n.s(R.string.apps_deteksi_peran_kritis_gagal_8d36fc, failedRoles.joinToString(", ")),
                    fill = WarnFill, dot = null,
                )
                Spacer(Modifier.height(OptSpace.md))
            }
            val loadErr = loadError
            if (loadErr != null) {
                NeoCard(fill = ErrorFill) {
                    Text(L10n.s(R.string.apps_daftar_aplikasi_gagal_dimuat_b69f7e), fontWeight = FontWeight.Bold, fontSize = OptType.title)
                    Text(
                        loadErr, color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(OptSpace.md))
                    NeoButton(L10n.s(R.string.apps_muat_ulang_daftar_447a78), fill = OptYellow, icon = OptIcons.Refresh)  {
                        loadApps(forceRefresh = true)
                    }
                }
                Spacer(Modifier.height(OptSpace.md))
            }
            if (profiles.isNotEmpty() && !searchFocused && !compactChrome) {
                val nGame = profiles.values.count { it == AppManager.PROFILE_GAME }
                val nTidur = profiles.values.count { it == AppManager.PROFILE_TIDUR }
                NeoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                L10n.s(R.string.apps_profil_tersimpan_game_tidur_524563, nGame, nTidur),
                                fontWeight = FontWeight.Bold, fontSize = OptType.title, lineHeight = 18.sp,
                            )
                        }
                        Spacer(Modifier.width(OptSpace.md))
                        NeoButton(
                            L10n.s(R.string.apps_terapkan_ulang_7715ca),
                            icon = OptIcons.Refresh,
                            modifier = Modifier.width(
                                if (LocalDensity.current.fontScale >= 1.3f) 160.dp else 132.dp,
                            ),
                            fill = CardSurface,
                            enabled = ready && busy == null,
                        ) {
                            doActionList(L10n.s(R.string.appmgr_terapkan_semua_profil_7263c3)) { AppManager.applyAllProfiles(context) }
                        }
                    }
                }
                Spacer(Modifier.height(OptSpace.md))
            }
            // Audit izin khusus lintas-aplikasi (v1.4.0): akordeon
            // tertutup bawaan, isi bergulir terbatas di dalamnya.
            if (!searchFocused && !compactChrome && filter != 6) {
                SpecialAccessSection(
                    ready = ready,
                    busy = busy != null,
                    onAction = { name, block -> doAction(name, block) },
                )
                Spacer(Modifier.height(OptSpace.md))
            }
            if (!compactChrome && (busy != null || results.isNotEmpty())) {
                ResultsCard(busy = busy, results = results)
            }
            NeoTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(L10n.s(R.string.apps_cari_aplikasi_atau_nama_f38795)) },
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
                modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused },
            )
            Spacer(Modifier.height(OptSpace.md))
            // Filter membungkus: semua pilihan terlihat, tidak ada yang
            // tersembunyi di ujung guliran mendatar.
            if (!searchFocused && !compactChrome) NeoChipScrollRow(fadeColor = Paper) {
                listOf(
                    L10n.s(R.string.app_semua_830cea), L10n.s(R.string.apps_pengguna_a354cc), L10n.s(R.string.apps_sistem_4aaa29), L10n.s(R.string.apps_nonaktif_af5dff), L10n.s(R.string.apps_tercopot_80314c), L10n.s(R.string.apps_umum_dicopot_612377),
                ).forEachIndexed { i, label ->
                    NeoChip(label = label, selected = filter == i) { filter = i }
                }
                // Rekomendasi jarang dipakai: daftar tersendiri dari
                // standby bucket, bukan filter daftar utama. Mode
                // pilih banyak dimatikan agar tidak tercampur.
                NeoChip(label = L10n.s(R.string.f2_chip), selected = filter == 6) {
                    filter = 6
                    batchMode = false
                    batchSelected = emptySet()
                }
                // Sortir + pilih banyak hanya untuk daftar utama;
                // urutan rekomendasi tetap (bucket, lalu ukuran).
                if (filter != 6) {
                NeoChip(label = L10n.s(R.string.apps_urut_nama_cb354b), selected = sortMode == 0) { sortMode = 0 }
                NeoChip(label = L10n.s(R.string.apps_urut_ukuran_apk_cf8cfc), selected = sortMode == 1) { sortMode = 1 }
                NeoChip(
                    label = if (batchMode) L10n.s(R.string.apps_batal_pilih_banyak_2dcc5b) else L10n.s(R.string.apps_pilih_banyak_8b0475),
                    selected = batchMode,
                ) {
                    batchMode = !batchMode
                    if (!batchMode) batchSelected = emptySet()
                }
                }
            }
            // Pangkas cache terpilih (v1.4.0): akordeon di atas daftar;
            // disembunyikan saat chrome dilipat (keyboard/landscape)
            // seperti kartu batch, agar daftar tidak menyusut habis,
            // dan di mode Jarang dipakai yang daftarnya sendiri.
            if (!searchFocused && !compactChrome && filter != 6) {
                Spacer(Modifier.height(OptSpace.md))
                CacheTrimSection(
                    ready = ready,
                    busy = busy != null,
                    runAction = { name, block -> doActionList(name, block) },
                )
            }
            if (batchMode && filter != 6 && !compactChrome) {
                Spacer(Modifier.height(OptSpace.sm))
                NeoBanner(
                    L10n.s(R.string.apps_mode_pilih_banyak_ketuk_e9f8e1),
                    fill = OptBlue, dot = null,
                )
            }
            if (filter == 5 && !compactChrome) {
                Spacer(Modifier.height(OptSpace.sm))
                NeoCard(fill = WarnFill) {
                    Text(
                        L10n.s(R.string.apps_label_umum_dicopot_adalah_9afaaf),
                        fontSize = OptType.secondary, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(OptSpace.md))
            val all = apps
            if (all == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeoSpinner()
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(L10n.s(R.string.apps_memuat_daftar_aplikasi_268992), color = Muted, fontSize = OptType.body, modifier = Modifier.liveResults())
                }
                Spacer(Modifier.height(OptSpace.md))
                repeat(3) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                            .clip(RoundedCornerShape(OptRadius.card))
                            .background(NeutralFill)
                            .clearAndSetSemantics { }
                    )
                    Spacer(Modifier.height(OptSpace.md))
                }
            } else if (filter == 6) {
                // Rekomendasi jarang dipakai menempati ruang daftar
                // yang sama (weight), bukan kartu tambahan di atas
                // daftar: chrome tidak menelan daftar.
                RarelyUsedSection(
                    apps = all,
                    profiles = profiles,
                    failedRoles = failedRoles,
                    ready = ready,
                    externalBusy = busy != null,
                    query = query,
                    onOpenApp = { select(it) },
                    onAfterAction = {
                        loadApps(forceRefresh = true)
                        onAfterAction()
                    },
                    modifier = Modifier.weight(1f),
                )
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
                if (batchMode && !searchFocused && !compactChrome) {
                    val selectableShown = filtered.filter {
                        it.riskTier != AppManager.RiskTier.TERKUNCI &&
                            it.protectedReason == null && it.installedForUser0
                    }
                    NeoCard(fill = SelectedFill) {
                        Text(
                            L10n.plural(R.plurals.apps_selected_count, batchSelected.size, batchSelected.size),
                            fontWeight = FontWeight.Bold, fontSize = OptType.title,
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NeoButton(
                                L10n.s(R.string.apps_pilih_semua_yang_tampil_8b7ad4),
                                icon = OptIcons.Check,
                                fill = CardSurface,
                                enabled = selectableShown.isNotEmpty() && busy == null,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                batchSelected = batchSelected +
                                    selectableShown
                                        .filter { it.pkg !in batchSelected }
                                        .take(
                                            (id.optmobileku.core.FeatureLogic.MAX_BATCH -
                                                batchSelected.size).coerceAtLeast(0),
                                        ).map { it.pkg }
                            }
                            NeoButton(
                                L10n.s(R.string.apps_bersihkan_pilihan_c39fa0),
                                icon = OptIcons.Trash,
                                fill = CardSurface,
                                enabled = batchSelected.isNotEmpty() && busy == null,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) { batchSelected = emptySet() }
                        }
                        Spacer(Modifier.height(OptSpace.sm))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            id.optmobileku.core.FeatureLogic.BatchAction.entries
                                .chunked(2).forEach { rowActions ->
                                  Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowActions.forEach { action ->
                                    NeoButton(
                                        "${action.label} (${batchSelected.size})",
                                        icon = OptIcons.Layers,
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
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    ) {
                                        batchTypedRisk = ""
                                        batchAction = action
                                    }
                                    }
                                  }
                                }
                        }
                        if (!ready) {
                            Text(
                                L10n.s(R.string.apps_aktifkan_shizuku_dulu_untuk_0f39fb),
                                color = Muted, fontSize = OptType.secondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(OptSpace.md))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        L10n.plural(R.plurals.apps_count, filtered.size, filtered.size),
                        color = Muted, fontSize = OptType.secondary,
                        fontWeight = FontWeight.SemiBold,
                        // Jumlah hasil diumumkan TalkBack saat menyaring.
                        modifier = Modifier.weight(1f).semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                    TextButton(
                        onClick = { loadApps(forceRefresh = true) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(L10n.s(R.string.apps_muat_ulang_daftar_447a78), fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(OptSpace.sm))
                if (filter == 4 && filtered.isNotEmpty() && !compactChrome) {
                    NeoCard {
                        NeoSectionTitle(L10n.s(R.string.apps_pulihkan_massal_tercopot_27c216), icon = OptIcons.Undo)
                        Text(
                            L10n.s(R.string.apps_aplikasi_tercopot_yang_tampil_e41177, filtered.size),
                            color = Muted, fontSize = OptType.secondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.apps_pulihkan_semua_yang_tampil_dd8fa7, filtered.size),
                            icon = OptIcons.Undo,
                            fill = OptYellow,
                            enabled = ready && busy == null,
                        ) { massRestoreTargets = filtered }
                    }
                    Spacer(Modifier.height(OptSpace.md))
                }
                if (filtered.isEmpty() && loadError == null) {
                    NeoEmptyState(
                        icon = OptIcons.Search,
                        title = L10n.s(R.string.apps_tidak_ada_aplikasi_yang_d1eb33),
                        desc = L10n.s(R.string.apps_tidak_ada_hasil_untuk_dca17b),
                        actionLabel = L10n.s(R.string.apps_bersihkan_pencarian_filter_3bdb36),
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
                        compact = true,
                        fill = when { batchMode && batchLocked -> NeutralFill; batchMode && batchChecked -> SelectedFill; else -> CardSurface },
                        emphasis = batchMode && batchChecked,
                        onClick = {
                            if (batchMode) {
                                if (!batchLocked) {
                                    batchSelected = if (batchChecked) {
                                        batchSelected - e.pkg
                                    } else if (batchSelected.size <
                                        id.optmobileku.core.FeatureLogic.MAX_BATCH
                                    ) {
                                        batchSelected + e.pkg
                                    } else {
                                        batchSelected
                                    }
                                }
                            } else {
                                select(e)
                            }
                        },
                        contentDescription = "${e.label}, ${e.pkg}, ${tierChipText(e.riskTier)}" +
                            (if (!e.installedForUser0) L10n.s(R.string.apps_cd_removed) else "") +
                            (e.protectedReason?.let { L10n.s(R.string.apps_cd_protected, it) } ?: "") +
                            if (batchMode) {
                                when {
                                    batchLocked -> L10n.s(R.string.apps_cd_locked)
                                    batchChecked -> L10n.s(R.string.apps_cd_selected)
                                    else -> L10n.s(R.string.apps_cd_tap_select)
                                }
                            } else {
                                ""
                            },
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            if (batchMode) {
                                Box(
                                    Modifier
                                        .padding(top = 5.dp)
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
                                        FaIcon(
                                            OptIcons.Lock,
                                            contentDescription = null,
                                            tint = Muted,
                                            modifier = Modifier.size(16.dp),
                                            size = 16.dp,
                                        )
                                    } else if (batchChecked) {
                                        FaIcon(
                                            OptIcons.Check,
                                            contentDescription = null,
                                            tint = OnAccent,
                                            modifier = Modifier.size(16.dp),
                                            size = 16.dp,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                            }
                            Box(Modifier.padding(top = 1.dp)) { AppIcon(e.pkg, e.label, size = 38.dp) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.label, fontWeight = FontWeight.Bold, fontSize = OptType.bodyLarge,
                                    lineHeight = 19.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    e.pkg + "  •  " + (e.apkSizeBytes?.let { formatBytes(it) }
                                        ?: L10n.s(R.string.batt_tidak_diketahui_5f2c41)),
                                    color = Muted, fontSize = 11.5.sp, lineHeight = 15.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                // Chip status ringkas: maks 3 + penanda sisa,
                                // tidak gulir mendatar di dalam kartu ketuk.
                                val statusChips = buildList {
                                    add(tierChipText(e.riskTier) to tierChipColor(e.riskTier))
                                    add((if (e.isSystem) L10n.s(R.string.apps_sistem_4aaa29) else L10n.s(R.string.apps_pengguna_a354cc)) to OptBlue)
                                    if (!e.installedForUser0) {
                                        add(L10n.s(R.string.apps_tercopot_bisa_dipulihkan_1dec31) to ErrorFillStrong)
                                    } else if (!e.enabled) {
                                        add(L10n.s(R.string.apps_nonaktif_af5dff) to ErrorFillStrong)
                                    }
                                    if (e.bloatwareReason != null) {
                                        add(L10n.s(R.string.apps_umum_dicopot_612377) to WarnFill)
                                    }
                                    if (e.protectedReason != null) {
                                        add(L10n.s(R.string.apps_dilindungi_7dbe45) to NeutralFill)
                                    }
                                    when (profiles[e.pkg]) {
                                        AppManager.PROFILE_GAME -> add(L10n.s(R.string.apps_game_63d720) to SuccessFill)
                                        AppManager.PROFILE_TIDUR -> add(L10n.s(R.string.apps_tidur_d09b3d) to SleepFill)
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 6.dp),
                                ) {
                                    statusChips.take(2).forEach { (label, fill) ->
                                        NeoBadge(label, fill)
                                    }
                                    if (statusChips.size > 2) {
                                        NeoBadge("+${statusChips.size - 2}", NeutralFill)
                                    }
                                }
                            }
                            if (!batchMode) {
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
                // weight(1f), bukan fillMaxSize: di Column bersaudara
                // fillMaxSize mengambil tinggi penuh kolom sehingga
                // viewport daftar melewati bawah layar dan item
                // terakhir tidak terjangkau.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if (maxWidth >= 600.dp) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 320.dp),
                            state = AppsSession.gridState,
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            gridItems(filtered, key = { it.pkg }) { e -> AppCard(e) }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = AppsSession.listState,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        L10n.plural(R.plurals.apps_restored_count, targets.size, targets.size),
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column {
                        Text(
                            L10n.s(R.string.apps_aplikasi_berikut_dipulihkan_satu_74cc1b),
                            fontSize = OptType.body, lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            targets.forEach { e ->
                                Text(
                                    "• ${e.label}\n  ${e.pkg}",
                                    fontSize = OptType.secondary, lineHeight = 18.sp,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    NeoDialogButton(primary = true, danger = true, onClick = {
                        massRestoreTargets = null
                        doActionList(L10n.s(R.string.appmgr_pulihkan_massal_tercopot_2fb716)) {
                            AppManager.restoreAllUninstalled(
                                context, targets.map { it.pkg },
                            )
                        }
                    }) { Text(L10n.s(R.string.apps_ya_pulihkan_semua_322d7c), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { massRestoreTargets = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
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
                        L10n.s(R.string.apps_pratinjau_batch_aplikasi_e34866, pendingBatch.label, plan.executable.size),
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
                                    L10n.s(R.string.apps_aplikasi_berikut_dibekukan_suspend_af9eca)
                                id.optmobileku.core.FeatureLogic.BatchAction.BATASI_DATA_LATAR ->
                                    L10n.s(R.string.apps_data_latar_aplikasi_berikut_79f37c)
                                id.optmobileku.core.FeatureLogic.BatchAction.COPOT ->
                                    L10n.s(R.string.apps_aplikasi_sistem_berikut_dicopot_a89009)
                            } +
                                L10n.s(R.string.apps_dieksekusi_berurutan_hasil_per_9313cc),
                            fontSize = OptType.body, lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(OptSpace.md))
                        listOf(
                            id.optmobileku.core.FeatureLogic.TIER_TINGGI to L10n.s(R.string.appmgr_risiko_tinggi_463c5c),
                            id.optmobileku.core.FeatureLogic.TIER_SEDANG to L10n.s(R.string.appmgr_risiko_sedang_776af2),
                            id.optmobileku.core.FeatureLogic.TIER_AMAN to L10n.s(R.string.appmgr_risiko_rendah_94ff84),
                        ).forEach { (tier, tierLabel) ->
                            val group = plan.executable.filter { it.tier == tier }
                            if (group.isNotEmpty()) {
                                Text(
                                    "$tierLabel (${group.size})",
                                    fontWeight = FontWeight.Bold, fontSize = OptType.body,
                                )
                                group.forEach { c ->
                                    Text(
                                        "• ${c.label}\n  ${c.pkg}",
                                        fontSize = OptType.secondary, lineHeight = 18.sp,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                                Spacer(Modifier.height(OptSpace.sm))
                            }
                        }
                        if (plan.rejected.isNotEmpty()) {
                            Text(
                                L10n.s(R.string.apps_ditolak_pagar_tidak_dieksekusi_7f3513, plan.rejected.size),
                                fontWeight = FontWeight.Bold, fontSize = OptType.body,
                                color = ErrorText,
                            )
                            plan.rejected.forEach { rejection ->
                                Text(
                                    "• ${rejection.candidate.label}: ${rejection.reason}",
                                    fontSize = OptType.secondary, lineHeight = 18.sp,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            Spacer(Modifier.height(OptSpace.sm))
                        }
                        if (plan.executable.isEmpty()) {
                            Text(
                                L10n.s(R.string.apps_tidak_ada_aplikasi_yang_d6d99f),
                                fontSize = OptType.body, fontWeight = FontWeight.Bold,
                            )
                        }
                        if (plan.needsTypedConfirm) {
                            Text(
                                L10n.s(R.string.apps_batch_ini_memuat_aplikasi_9dabde),
                                fontSize = OptType.body, lineHeight = 18.sp,
                            )
                            Spacer(Modifier.height(OptSpace.sm))
                            NeoTextField(
                                value = batchTypedRisk,
                                onValueChange = { batchTypedRisk = it },
                                label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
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
                                batchTypedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a)),
                        onClick = {
                            val pkgs = plan.executable.map { it.pkg }
                            val confirmed = plan.needsTypedConfirm
                            batchAction = null
                            batchTypedRisk = ""
                            batchSelected = emptySet()
                            batchMode = false
                            doActionList(L10n.s(R.string.apps_batch_69fc47, pendingBatch.label)) {
                                AppManager.executeBatch(
                                    context, pendingBatch, pkgs, confirmed,
                                )
                            }
                        },
                    ) {
                        Text(
                            L10n.s(R.string.apps_ya_aplikasi_f24a2e, pendingBatch.label, plan.executable.size),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { batchAction = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
                },
            )
        }
        return
    }

    // ---------- Detail per aplikasi ----------
    Column(Modifier.fillMaxSize()) {
        NeoButton(
            L10n.s(R.string.apps_kembali_ke_daftar_d9653e),
            icon = OptIcons.ChevronLeft,
            modifier = Modifier.widthIn(min = 160.dp), fillWidth = false,
            fill = CardSurface,
        ) { select(null) }
        // Hasil aksi lengket di atas daftar detail: terlihat dekat
        // titik ketuk, tidak terkubur di dasar scroll.
        if (!compactChrome && (busy != null || results.isNotEmpty())) {
            Spacer(Modifier.height(OptSpace.md))
            ResultsCard(busy = busy, results = results)
        }
        Spacer(Modifier.height(OptSpace.md))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NeoCard {
                    Row(verticalAlignment = Alignment.Top) {
                        AppIcon(sel.pkg, sel.label, size = 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sel.label, fontWeight = FontWeight.Bold, fontSize = OptType.titleLarge, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                middleEllipsis(sel.pkg, 36), color = Muted, fontSize = OptType.caption,
                                lineHeight = 16.sp, fontFamily = FontFamily.Monospace,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(OptSpace.md))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NeoBadge(if (sel.isSystem) L10n.s(R.string.apps_sistem_4aaa29) else L10n.s(R.string.apps_pengguna_a354cc), OptBlue)
                        if (!sel.installedForUser0) {
                            NeoBadge(L10n.s(R.string.apps_tercopot_dari_profil_utama_c2c2f4), ErrorFillStrong)
                        } else {
                            NeoBadge(if (sel.enabled) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.apps_nonaktif_af5dff), if (sel.enabled) SuccessFill else ErrorFillStrong)
                        }
                        NeoBadge(tierChipText(sel.riskTier), tierChipColor(sel.riskTier))
                        if (sel.protectedReason != null) NeoBadge(L10n.s(R.string.apps_dilindungi_7dbe45), NeutralFill)
                        when (profiles[sel.pkg]) {
                            AppManager.PROFILE_GAME -> NeoBadge(L10n.s(R.string.apps_mode_game_a802c7), SuccessFill)
                            AppManager.PROFILE_TIDUR -> NeoBadge(L10n.s(R.string.apps_mode_tidur_a8350e), SleepFill)
                        }
                    }
                    if (sel.riskReason != null) {
                        Text(
                            sel.riskReason,
                            color = Muted, fontSize = OptType.secondary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (ready) {
                        Spacer(Modifier.height(OptSpace.sm))
                        val d = detail
                        if (d == null) {
                            Text(L10n.s(R.string.apps_memuat_status_2cc7f2), fontSize = OptType.secondary)
                        } else {
                            // Label-nilai dua kolom ringkas, bukan dump 8 baris.
                            L10n.s(R.string.apps_batasan_latar_pengecualian_doze_7f3304, d.bucketLabel ?: L10n.s(R.string.batt_tidak_diketahui_5f2c41), boolTextId(d.dozeWhitelisted), boolTextId(d.backgroundIgnored), boolTextId(d.netpolicyRestricted), id.optmobileku.core.FeatureLogic.appOpModeLabel(d.wakeLockMode), id.optmobileku.core.FeatureLogic.gameModeLabel(d.gameMode), boolTextId(d.installedForUser0), boolTextId(d.suspended))
                                .lines().forEach { line ->
                                    val parts = line.split(": ", limit = 2)
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            parts.getOrElse(0) { line },
                                            color = Muted, fontSize = OptType.secondary,
                                            lineHeight = 18.sp, modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            parts.getOrElse(1) { "" },
                                            fontSize = OptType.secondary, lineHeight = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                            maxLines = 2,
                                            modifier = Modifier.width(104.dp),
                                        )
                                    }
                                }
                        }
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.apps_muat_ulang_status_412879),
                            icon = OptIcons.Refresh,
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
                            L10n.s(R.string.apps_umum_dicopot_612377),
                            fontWeight = FontWeight.Bold, fontSize = OptType.title,
                        )
                        Text(
                            L10n.s(R.string.apps_label_dari_daftar_terkurasi_e6e98d, sel.bloatwareReason),
                            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            item {
                var maintenanceOpen by rememberSaveable { mutableStateOf(false) }
                NeoAccordion(
                    title = L10n.s(R.string.ui_maintenance),
        icon = OptIcons.Wrench,
                    expanded = maintenanceOpen,
                    onToggle = { maintenanceOpen = !maintenanceOpen },
                ) {
                NeoCard {
                    NeoSectionTitle(L10n.s(R.string.apps_ukuran_f15f0b), icon = OptIcons.Database)
                    Spacer(Modifier.height(4.dp))
                    val size = appSize
                    Text(
                        when {
                            size == null -> L10n.s(R.string.apps_memuat_ukuran_a48065)
                            else -> L10n.s(R.string.apps_apk_data_cache_6c07b3, (size.apkBytes?.let { formatBytes(it) } ?: L10n.s(R.string.batt_tidak_diketahui_5f2c41)), (size.dataBytes?.let { formatBytes(it) } ?: L10n.s(R.string.batt_tidak_diketahui_5f2c41)), (size.cacheBytes?.let { formatBytes(it) } ?: L10n.s(R.string.batt_tidak_diketahui_5f2c41)))
                        },
                        fontSize = OptType.body, lineHeight = 18.sp,
                    )
                    if (size != null && !size.usageAccessGranted) {
                        Text(
                            L10n.s(R.string.apps_ukuran_apk_dibaca_dari_72d7e3),
                            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.apps_buka_pengaturan_akses_penggunaan_eeeabd),
                            icon = OptIcons.Gear,
                            fill = CardSurface,
                            enabled = busy == null,
                        ) { AppManager.openUsageAccessSettings(context) }
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.apps_muat_ulang_ukuran_1a46ed),
                            icon = OptIcons.Refresh,
                            fill = CardSurface,
                            enabled = busy == null,
                        ) {
                            scope.launch {
                                appSize = AppManager.loadAppSize(context, sel.pkg)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(OptSpace.md))
                ActionCard(
                    icon = OptIcons.Layers,
                    title = L10n.s(R.string.apps_kompilasi_profil_kecepatan_8b2a7b),
                    desc = if (!sel.installedForUser0) {
                        L10n.s(R.string.apps_aplikasi_tercopot_dari_profil_3c05da)
                    } else {
                        L10n.s(R.string.apps_kompilasi_aplikasi_ini_memakai_188965)
                    },
                    buttonText = L10n.s(R.string.apps_kompilasi_aplikasi_ini_487fdc),
                    enabled = ready && busy == null && sel.installedForUser0,
                ) { confirmCompile = true }
                Spacer(Modifier.height(OptSpace.md))
                ActionCard(
                    icon = OptIcons.Trash,
                    title = L10n.s(R.string.apps_bersihkan_cache_aplikasi_ini_60e732),
                    desc = L10n.s(R.string.apps_hanya_cache_aplikasi_ini_fe9ae3, (appSize?.cacheBytes?.let { formatBytes(it) }
                            ?: L10n.s(R.string.misc_tidak_diketahui_butuh_akses_e09f8f))),
                    buttonText = L10n.s(R.string.app_bersihkan_cache_36aaa8),
                    enabled = ready && busy == null && sel.installedForUser0,
                ) { confirmCache = true }
                }
            }

            if (sel.protectedReason == null) {
                item {
                    NeoSectionTitle(L10n.s(R.string.apps_profil_diterapkan_sekaligus_d0e797), icon = OptIcons.Layers)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        L10n.s(R.string.apps_mode_game_batasan_latar_975f9b),
                        color = Muted, fontSize = OptType.secondary
                    )
                    Spacer(Modifier.height(OptSpace.sm))
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BucketButton(
                            L10n.s(R.string.apps_mode_game_a802c7), Modifier.weight(1f), ready && busy == null,
                            selected = profiles[sel.pkg] == AppManager.PROFILE_GAME,
                        ) {
                            doActionList(L10n.s(R.string.apps_profil_game_65a6f2)) { AppManager.applyProfile(context, sel.pkg, AppManager.PROFILE_GAME) }
                        }
                        BucketButton(
                            L10n.s(R.string.apps_mode_tidur_a8350e), Modifier.weight(1f), ready && busy == null,
                            selected = profiles[sel.pkg] == AppManager.PROFILE_TIDUR,
                        ) {
                            confirmHighRisk(sel, L10n.s(R.string.apps_mode_tidur_untuk_4f7b30, sel.label)) { confirmed ->
                                doActionList(L10n.s(R.string.apps_profil_tidur_cd598c)) {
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
                                if (profiles[sel.pkg] != null) L10n.s(R.string.apps_lepas_profil_a4ad2c) else L10n.s(R.string.apps_pulihkan_keadaan_asal_fe5814),
                                Modifier.weight(1f), ready && busy == null,
                            ) {
                                doActionList(L10n.s(R.string.apps_lepas_profil_84f079)) { AppManager.removeProfile(context, sel.pkg) }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle(L10n.s(R.string.apps_batasan_latar_makin_jarang_a4010a), icon = OptIcons.Moon)
                    Spacer(Modifier.height(2.dp))
                    Text(L10n.s(R.string.apps_android_mengelompokkan_aplikasi_ke_6fee91), color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp)
                }
                item {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val buckets = listOf(
                            "active" to L10n.s(R.string.appmgr_aktif_81c335), "working_set" to L10n.s(R.string.appmgr_sering_dipakai_f64813),
                            "frequent" to L10n.s(R.string.appmgr_kadang_cd701d), "rare" to L10n.s(R.string.appmgr_jarang_93857d), "restricted" to L10n.s(R.string.appmgr_dibatasi_ce5c23),
                        )
                        // Dua baris agar muat: 3 + 2
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                buckets.take(3).forEach { (value, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f), ready && busy == null,
                                        selected = detail?.bucketLabel?.startsWith(label) == true,
                                    ) {
                                        if (value in setOf("rare", "restricted")) {
                                            confirmHighRisk(sel, L10n.s(R.string.apps_batasan_latar_untuk_8637cc, label, sel.label)) { confirmed ->
                                                doAction(L10n.s(R.string.apps_batasan_latar_5eaab0, label)) {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction(L10n.s(R.string.apps_batasan_latar_5eaab0, label)) {
                                                AppManager.setStandbyBucket(context, sel.pkg, value, label)
                                            }
                                        }
                                    }
                                }
                            }
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                buckets.drop(3).forEach { (value, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f), ready && busy == null,
                                        selected = detail?.bucketLabel?.startsWith(label) == true,
                                    ) {
                                        if (value in setOf("rare", "restricted")) {
                                            confirmHighRisk(sel, L10n.s(R.string.apps_batasan_latar_untuk_8637cc, label, sel.label)) { confirmed ->
                                                doAction(L10n.s(R.string.apps_batasan_latar_5eaab0, label)) {
                                                    AppManager.setStandbyBucket(
                                                        context, sel.pkg, value, label, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction(L10n.s(R.string.apps_batasan_latar_5eaab0, label)) {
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
                        icon = OptIcons.Moon,
                        title = L10n.s(R.string.batt_pengecualian_doze_2b5dda),
                        desc = when (detail?.dozeWhitelisted) {
                            true -> L10n.s(R.string.apps_saat_ini_aplikasi_bebas_9d0fbf)
                            false -> L10n.s(R.string.apps_saat_ini_aplikasi_tunduk_753b99)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_belum_d817be)
                        },
                        buttonText = when (detail?.dozeWhitelisted) {
                            true -> L10n.s(R.string.apps_tundukkan_ke_doze_f80d45)
                            false -> L10n.s(R.string.apps_bebaskan_dari_doze_609126)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_0e6718)
                        },
                        enabled = ready && busy == null && detail?.dozeWhitelisted != null,
                    ) {
                        val add = detail?.dozeWhitelisted == false
                        if (add) {
                            doAction(L10n.s(R.string.batt_pengecualian_doze_2b5dda)) {
                                AppManager.setDozeWhitelist(context, sel.pkg, true)
                            }
                        } else {
                            confirmHighRisk(sel, L10n.s(R.string.apps_tundukkan_ke_doze_ed88ea, sel.label)) { confirmed ->
                                doAction(L10n.s(R.string.batt_pengecualian_doze_2b5dda)) {
                                    AppManager.setDozeWhitelist(context, sel.pkg, false, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        icon = OptIcons.Globe,
                        title = L10n.s(R.string.apps_data_latar_belakang_514473),
                        desc = when (detail?.backgroundIgnored) {
                            true -> L10n.s(R.string.apps_saat_ini_data_latar_10e8ee)
                            false -> L10n.s(R.string.apps_saat_ini_data_latar_471e39)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_belum_d817be)
                        },
                        buttonText = when (detail?.backgroundIgnored) {
                            true -> L10n.s(R.string.apps_izinkan_data_latar_fb7d4e)
                            false -> L10n.s(R.string.feat_batasi_data_latar_b8aa0d)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_0e6718)
                        },
                        enabled = ready && busy == null && detail?.backgroundIgnored != null,
                    ) {
                        val ignore = detail?.backgroundIgnored == false
                        if (!ignore) {
                            doAction(L10n.s(R.string.apps_data_latar_c47fd5)) {
                                AppManager.setBackgroundIgnored(context, sel.pkg, false)
                            }
                        } else {
                            confirmHighRisk(sel, L10n.s(R.string.apps_batasi_data_latar_31f48c, sel.label)) { confirmed ->
                                doAction(L10n.s(R.string.apps_data_latar_c47fd5)) {
                                    AppManager.setBackgroundIgnored(context, sel.pkg, true, confirmed)
                                }
                            }
                        }
                    }
                }
                item {
                    NeoSectionTitle(L10n.s(R.string.apps_pembatasan_per_aplikasi_e2dc74), icon = OptIcons.Shield)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        L10n.s(R.string.apps_keadaan_asal_tiap_pembatasan_33f9f2),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    )
                }
                item {
                    ActionCard(
                        icon = OptIcons.Globe,
                        title = L10n.s(R.string.apps_data_latar_per_aplikasi_d9f2b9),
                        desc = when (detail?.netpolicyRestricted) {
                            true -> L10n.s(R.string.apps_saat_ini_aplikasi_masuk_6efbfe)
                            false -> L10n.s(R.string.apps_saat_ini_aplikasi_tidak_ccd816)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_probe_ae101d)
                        },
                        buttonText = when (detail?.netpolicyRestricted) {
                            true -> L10n.s(R.string.apps_izinkan_data_latar_aplikasi_0dbb71)
                            false -> L10n.s(R.string.apps_batasi_data_latar_aplikasi_e094e6)
                            null -> L10n.s(R.string.apps_tidak_tersedia_di_hp_6b6920)
                        },
                        enabled = ready && busy == null &&
                            detail?.netpolicyRestricted != null,
                    ) {
                        if (detail?.netpolicyRestricted == true) {
                            doAction(L10n.s(R.string.appmgr_data_latar_per_aplikasi_39d9b6)) {
                                AppManager.setNetpolicyRestricted(context, sel.pkg, false)
                            }
                        } else {
                            confirmNetpolicy = true
                        }
                    }
                }
                item {
                    ActionCard(
                        icon = OptIcons.Clock,
                        title = L10n.s(R.string.apps_wake_lock_menahan_hp_38084a),
                        desc = when (detail?.wakeLockMode) {
                            "ignore" -> L10n.s(R.string.apps_saat_ini_wake_lock_e48ece)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_belum_d817be)
                            else -> L10n.s(R.string.apps_saat_ini_wake_lock_997a20, id.optmobileku.core.FeatureLogic.appOpModeLabel(
                                    detail?.wakeLockMode,
                                ))
                        },
                        buttonText = when (detail?.wakeLockMode) {
                            "ignore" -> L10n.s(R.string.apps_izinkan_wake_lock_lagi_89e80f)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_0e6718)
                            else -> L10n.s(R.string.apps_batasi_wake_lock_702559)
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
                            L10n.s(R.string.apps_game_mode_resmi_android_d71c54),
                            fontWeight = FontWeight.Bold, fontSize = OptType.title,
                        )
                        Text(
                            when {
                                android.os.Build.VERSION.SDK_INT < 31 ->
                                    L10n.s(R.string.apps_game_mode_resmi_butuh_313207, android.os.Build.VERSION.RELEASE)
                                detail?.gameMode == null ->
                                    L10n.s(R.string.apps_perintah_game_mode_cmd_abd56c)
                                else ->
                                    L10n.s(R.string.apps_mode_saat_ini_hanya_df770c, id.optmobileku.core.FeatureLogic.gameModeLabel(
                                            detail?.gameMode,
                                        ))
                            },
                            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (android.os.Build.VERSION.SDK_INT >= 31 &&
                            detail?.gameMode != null
                        ) {
                            Spacer(Modifier.height(OptSpace.md))
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "standard" to L10n.s(R.string.feat_standar_0663ea),
                                    "performance" to L10n.s(R.string.feat_performa_9f10aa),
                                    "battery" to L10n.s(R.string.app_hemat_dad4fb),
                                ).forEach { (mode, label) ->
                                    BucketButton(
                                        label, Modifier.weight(1f),
                                        ready && busy == null,
                                        selected = detail?.gameMode == mode,
                                    ) {
                                        if (mode == "battery") {
                                            confirmHighRisk(
                                                sel, L10n.s(R.string.apps_game_mode_hemat_untuk_4705ff, sel.label),
                                            ) { confirmed ->
                                                doAction(L10n.s(R.string.appmgr_game_mode_dc9929)) {
                                                    AppManager.setGameMode(
                                                        context, sel.pkg, mode, confirmed,
                                                    )
                                                }
                                            }
                                        } else {
                                            doAction(L10n.s(R.string.appmgr_game_mode_dc9929)) {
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
                        NeoSectionTitle(L10n.s(R.string.apps_izin_privasi_2000ba), icon = OptIcons.Lock)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            L10n.s(R.string.apps_izin_sensitif_yang_sedang_5ec08c),
                            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        )
                        val privacy = detail?.privacyPermissions.orEmpty()
                        if (detail == null) {
                            Text(
                                L10n.s(R.string.apps_memuat_izin_290c3f), color = Muted, fontSize = OptType.secondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else if (privacy.isEmpty()) {
                            Text(
                                L10n.s(R.string.apps_tidak_ada_izin_privasi_a7b5a9),
                                color = Muted, fontSize = OptType.secondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                            privacy.forEach { state ->
                                Spacer(Modifier.height(OptSpace.md))
                                NeoDivider()
                                Spacer(Modifier.height(OptSpace.md))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            state.label,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = OptType.bodyLarge,
                                        )
                                        Text(
                                            when {
                                                state.granted -> L10n.s(R.string.apps_status_terberi_f2b4a0)
                                                state.revokedByUs ->
                                                    L10n.s(R.string.apps_status_dicabut_lewat_opt_bdd5a8)
                                                else -> L10n.s(R.string.apps_status_tidak_terberi_46c967)
                                            },
                                            color = Muted, fontSize = OptType.secondary,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(OptSpace.md))
                                    NeoButton(
                                        if (state.granted) L10n.s(R.string.apps_cabut_c63524) else L10n.s(R.string.apps_berikan_lagi_c81f4b),
                                        fill = if (state.granted) OptRed else OptYellow,
                                        textColor = if (state.granted) OnRed else null,
                                        enabled = ready && busy == null,
                                        modifier = Modifier.widthIn(min = 112.dp), fillWidth = false,
                                        icon = if (state.granted) OptIcons.Lock else OptIcons.LockOpen,
                                    ) {
                                        if (state.granted) {
                                            typedRisk = ""
                                            confirmRevoke = state
                                        } else {
                                            doAction(L10n.s(R.string.apps_berikan_lagi_izin_cc3202, state.label)) {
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
                    NeoSectionTitle(L10n.s(R.string.apps_zona_bahaya_723ab9), color = ErrorText, icon = OptIcons.Warning)
                    Text(
                        L10n.s(R.string.apps_aksi_di_bawah_menghentikan_5dac91),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item {
                    ActionCard(
                        icon = OptIcons.Stop,
                        title = L10n.s(R.string.apps_paksa_berhenti_56ffc7),
                        desc = L10n.s(R.string.apps_hentikan_aplikasi_sekarang_bisa_182bd0),
                        buttonText = L10n.s(R.string.apps_paksa_berhenti_56ffc7),
                        enabled = ready && busy == null,
                    ) {
                        confirmHighRisk(sel, L10n.s(R.string.apps_paksa_berhenti_b55e92, sel.label)) { confirmed ->
                            doAction(L10n.s(R.string.apps_paksa_berhenti_1fd56a)) {
                                AppManager.forceStop(context, sel.pkg, confirmed)
                            }
                        }
                    }
                }
                item {
                    ActionCard(
                        icon = OptIcons.Snow,
                        title = when (detail?.suspended) {
                            true -> L10n.s(R.string.apps_cairkan_31172a)
                            false -> L10n.s(R.string.feat_bekukan_d030fe)
                            null -> L10n.s(R.string.apps_bekukan_cairkan_b08a78)
                        },
                        desc = if (detail?.suspended == null) {
                            L10n.s(R.string.apps_status_beku_tidak_diketahui_dc6fa5)
                        } else {
                            L10n.s(R.string.apps_membekukan_suspend_membuat_aplikasi_d8d18f)
                        },
                        buttonText = when (detail?.suspended) {
                            true -> L10n.s(R.string.apps_cairkan_31172a)
                            false -> L10n.s(R.string.feat_bekukan_d030fe)
                            null -> L10n.s(R.string.apps_status_tidak_diketahui_0e6718)
                        },
                        enabled = ready && busy == null && detail?.suspended != null,
                    ) {
                        if (detail?.suspended == true) {
                            doAction(L10n.s(R.string.apps_cairkan_31172a)) { AppManager.setSuspended(context, sel.pkg, false) }
                        } else {
                            typedRisk = ""; confirmSuspend = true
                        }
                    }
                }
                item {
                    ActionCard(
                        icon = if (sel.enabled) OptIcons.EyeOff else OptIcons.Eye,
                        title = if (sel.enabled) L10n.s(R.string.apps_nonaktifkan_aplikasi_a7ee1b) else L10n.s(R.string.apps_aktifkan_aplikasi_b9b0f7),
                        desc = if (sel.enabled) L10n.s(R.string.apps_aplikasi_hilang_dari_launcher_06b931)
                        else L10n.s(R.string.apps_aplikasi_ini_sedang_nonaktif_90240a),
                        buttonText = if (sel.enabled) L10n.s(R.string.apps_nonaktifkan_5f6050) else L10n.s(R.string.apps_aktifkan_206e87),
                        enabled = ready && busy == null,
                        danger = sel.enabled,
                    ) {
                        if (sel.enabled) {
                            typedRisk = ""; confirmDisable = true
                        } else {
                            doAction(L10n.s(R.string.apps_aktifkan_206e87)) { AppManager.setEnabled(context, sel.pkg, true) }
                        }
                    }
                }
                item {
                    when {
                        !sel.installedForUser0 || detail?.installedForUser0 == false -> {
                            ActionCard(
                                icon = OptIcons.Undo,
                                title = L10n.s(R.string.apps_pulihkan_aplikasi_3755a5),
                                desc = L10n.s(R.string.apps_aplikasi_sistem_ini_sedang_e6103e),
                                buttonText = L10n.s(R.string.apps_pulihkan_aplikasi_3755a5),
                                enabled = ready && busy == null,
                            ) { doAction(L10n.s(R.string.apps_pulihkan_aplikasi_1198c2)) { AppManager.installExisting(context, sel.pkg) } }
                        }
                        sel.isSystem -> {
                            ActionCard(
                                icon = OptIcons.Trash,
                                title = L10n.s(R.string.feat_copot_dari_profil_utama_a8795d),
                                desc = L10n.s(R.string.apps_aplikasi_hilang_dari_profil_1b387a),
                                buttonText = L10n.s(R.string.feat_copot_dari_profil_utama_a8795d),
                                enabled = ready && busy == null,
                                danger = true,
                            ) { typedRisk = ""; confirmUninstall = true }
                        }
                        else -> {
                            NeoCard(fill = WarnFill) {
                                NeoSubTitle(OptIcons.Trash, L10n.s(R.string.apps_copot_aplikasi_pengguna_7d848c))
                                Text(
                                    L10n.s(R.string.apps_ini_aplikasi_pengguna_tidak_36d03e),
                                    color = Muted, fontSize = OptType.secondary,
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
                            L10n.s(R.string.apps_aplikasi_ini_dilindungi_tombol_a3ba92, sel.protectedReason),
                            fontSize = OptType.body, fontWeight = FontWeight.Bold
                        )
                        if (!sel.installedForUser0) {
                            Spacer(Modifier.height(OptSpace.md))
                            Text(
                                L10n.s(R.string.apps_aplikasi_ini_tercopot_dari_2b33c3),
                                color = Muted, fontSize = OptType.secondary,
                            )
                            Spacer(Modifier.height(OptSpace.md))
                            NeoButton(
                                L10n.s(R.string.apps_pulihkan_aplikasi_3755a5),
                                icon = OptIcons.Undo,
                                fill = OptYellow,
                                enabled = ready && busy == null,
                            ) { doAction(L10n.s(R.string.apps_pulihkan_aplikasi_1198c2)) { AppManager.installExisting(context, sel.pkg) } }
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
                                L10n.s(R.string.apps_sebagian_perubahan_belum_berhasil_53f365),
                                fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(OptSpace.md))
                            NeoButton(
                                L10n.s(R.string.apps_coba_pulihkan_keadaan_asal_07d30a),
                                icon = OptIcons.Undo,
                                fill = CardSurface,
                                enabled = ready,
                            ) {
                                doActionList(L10n.s(R.string.apps_pulihkan_keadaan_asal_41dc24)) {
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
            title = { Text(L10n.s(R.string.apps_risiko_tinggi_766dfc, highRisk.first)) },
            text = {
                Column {
                    Text(
                        L10n.s(R.string.apps_adalah_komponen_risiko_tinggi_75529c, sel.label, sel.pkg, (sel.riskReason?.let { ": $it" } ?: "")),
                        fontSize = OptType.body, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(OptSpace.md))
                    NeoTextField(
                        value = typedRisk,
                        onValueChange = { typedRisk = it },
                        label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, 
                    enabled = typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                        pendingHighRisk = null
                        typedRisk = ""
                        highRisk.second(true)
                    },
                ) { Text(L10n.s(R.string.apps_ya_saya_paham_risikonya_4537db), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingHighRisk = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    if (confirmCompile) {
        NeoDialog(
            onDismissRequest = { confirmCompile = false },
            title = { Text(L10n.s(R.string.apps_kompilasi_0d7e53, sel.label)) },
            text = {
                Text(
                    L10n.s(R.string.apps_android_akan_mengompilasi_dengan_4b1fea, sel.label)
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    confirmCompile = false
                    doAction(L10n.s(R.string.appmgr_kompilasi_profil_kecepatan_ef7a27)) {
                        AppManager.compileSpeedProfile(context, sel.pkg)
                    }
                }) { Text(L10n.s(R.string.apps_ya_kompilasi_2641d0)) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmCompile = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) } }
        )
    }

    if (confirmDisable) {
        NeoDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text(L10n.s(R.string.apps_nonaktifkan_931135, sel.label)) },
            text = {
                Column {
                    Text(
                    L10n.s(R.string.apps_aplikasi_akan_hilang_dari_a6424f, (sel.riskReason?.let { "\n\n$it" } ?: ""), if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                L10n.s(R.string.apps_high_risk_type)
                            } else {
                                ""
                            }),
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, 
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                    confirmDisable = false
                    typedRisk = ""
                    doAction(L10n.s(R.string.apps_nonaktifkan_5f6050)) {
                            AppManager.setEnabled(
                                context, sel.pkg, false,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text(L10n.s(R.string.apps_ya_nonaktifkan_d2a38c), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmDisable = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) } }
        )
    }

    if (confirmSuspend) {
        NeoDialog(
            onDismissRequest = { confirmSuspend = false },
            title = { Text(L10n.s(R.string.apps_bekukan_bcd24c, sel.label)) },
            text = {
                Column {
                    Text(
                    L10n.s(R.string.apps_aplikasi_tidak_bisa_dibuka_820c2d, (sel.riskReason?.let { "\n\n$it" } ?: ""), if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                L10n.s(R.string.apps_high_risk_type)
                            } else {
                                ""
                            }),
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, 
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                    confirmSuspend = false
                    typedRisk = ""
                    doAction(L10n.s(R.string.feat_bekukan_d030fe)) {
                            AppManager.setSuspended(
                                context, sel.pkg, true,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text(L10n.s(R.string.apps_ya_bekukan_61dfe9), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmSuspend = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) } }
        )
    }

    if (confirmUninstall) {
        NeoDialog(
            onDismissRequest = { confirmUninstall = false },
            title = { Text(L10n.s(R.string.apps_copot_dari_profil_utama_ea3e24, sel.label)) },
            text = {
                Column {
                    Text(
                    L10n.s(R.string.apps_ini_pencopotan_aplikasi_sistem_15cdcf, (sel.riskReason?.let { "\n\n$it" } ?: ""), if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                L10n.s(R.string.apps_high_risk_type)
                            } else {
                                ""
                            }),
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, 
                    enabled = sel.riskTier != AppManager.RiskTier.TINGGI ||
                        typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                    confirmUninstall = false
                    typedRisk = ""
                    doAction(L10n.s(R.string.apps_copot_dari_profil_utama_b36c6c)) {
                            AppManager.uninstallUser0(
                                context, sel.pkg,
                                confirmedHighRisk = sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                }) { Text(L10n.s(R.string.apps_ya_copot_78d990), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { NeoDialogButton(onClick = { confirmUninstall = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) } }
        )
    }

    if (confirmCache) {
        NeoDialog(
            onDismissRequest = { confirmCache = false },
            title = { Text(L10n.s(R.string.apps_bersihkan_cache_f7982a, sel.label)) },
            text = {
                Text(
                    L10n.s(R.string.apps_hanya_cache_yang_dibersihkan_b2d7fc, sel.label, (appSize?.cacheBytes?.let {
                            L10n.s(R.string.misc_saat_ini_1d8367, formatBytes(it))
                        } ?: L10n.s(R.string.misc_ukuran_cache_tidak_diketahui_e77b21))),
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    confirmCache = false
                    doAction(L10n.s(R.string.apps_bersihkan_cache_b250c1)) {
                        AppManager.clearAppCache(context, sel.pkg)
                    }
                }) { Text(L10n.s(R.string.apps_ya_bersihkan_cache_a4f1aa), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmCache = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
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
                        L10n.s(R.string.apps_batasi_wake_lock_585723, sel.label)
                    } else {
                        L10n.s(R.string.apps_izinkan_wake_lock_lagi_a6de4a, sel.label)
                    },
                )
            },
            text = {
                Text(
                    if (wakeLockTarget == "ignore") {
                        L10n.s(R.string.apps_langkah_1_dari_2_9fb2e6, sel.label)
                    } else {
                        L10n.s(R.string.apps_boleh_menahan_hp_tetap_ffff77, sel.label)
                    },
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = wakeLockTarget == "ignore", onClick = {
                    confirmWakeLock = null
                    if (wakeLockTarget == "ignore") {
                        confirmHighRisk(sel, L10n.s(R.string.apps_batasi_wake_lock_bcf12e, sel.label)) { confirmed ->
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
                            L10n.s(R.string.apps_langkah_2_ya_batasi_6a2c68)
                        } else {
                            L10n.s(R.string.apps_ya_izinkan_lagi_efd05f)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmWakeLock = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    if (confirmNetpolicy) {
        NeoDialog(
            onDismissRequest = { confirmNetpolicy = false },
            title = { Text(L10n.s(R.string.apps_batasi_data_latar_aad6dd, sel.label)) },
            text = {
                Text(
                    L10n.s(R.string.apps_masuk_daftar_hitam_data_9895c7, sel.label),
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, onClick = {
                    confirmNetpolicy = false
                    confirmHighRisk(sel, L10n.s(R.string.apps_batasi_data_latar_71b8e9, sel.label)) { confirmed ->
                        doAction(L10n.s(R.string.appmgr_data_latar_per_aplikasi_39d9b6)) {
                            AppManager.setNetpolicyRestricted(
                                context, sel.pkg, true, confirmed,
                            )
                        }
                    }
                }) { Text(L10n.s(R.string.apps_ya_batasi_8058e2), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmNetpolicy = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    val revokeTarget = confirmRevoke
    if (revokeTarget != null) {
        NeoDialog(
            onDismissRequest = { confirmRevoke = null },
            title = { Text(L10n.s(R.string.apps_cabut_izin_dari_43e99e, revokeTarget.label, sel.label)) },
            text = {
                Column {
                    Text(
                        L10n.s(R.string.apps_izin_dicabut_dari_aplikasi_0070ce, revokeTarget.label, revokeTarget.permission, sel.label, if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                                L10n.s(R.string.apps_high_risk_type)
                            } else {
                                ""
                            }),
                    )
                    if (sel.riskTier == AppManager.RiskTier.TINGGI) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text(L10n.s(R.string.apps_ketik_risiko_31017b)) },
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
                        typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                        confirmRevoke = null
                        typedRisk = ""
                        doAction(L10n.s(R.string.apps_cabut_izin_e0e5a6, revokeTarget.label)) {
                            AppManager.revokePrivacyPermission(
                                context, sel.pkg, revokeTarget.permission,
                                confirmedHighRisk =
                                    sel.riskTier == AppManager.RiskTier.TINGGI,
                            )
                        }
                    },
                ) { Text(L10n.s(R.string.apps_ya_cabut_izin_13d21a), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmRevoke = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
}

@Composable
private fun BucketButton(
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    NeoChip(label = label, selected = selected, enabled = enabled, modifier = modifier.fillMaxHeight(), onClick = onClick)
}

@Composable
private fun ActionCard(
    icon: String,
    title: String,
    desc: String,
    buttonText: String,
    enabled: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    NeoCard {
        NeoSubTitle(icon, title, desc)
        Spacer(Modifier.height(OptSpace.md))
        NeoButton(
            buttonText,
            icon = icon,
            fill = if (danger) OptRed else CardSurface,
            enabled = enabled,
        ) { onClick() }
    }
}

private fun boolTextId(v: Boolean?): String = when (v) {
    true -> L10n.s(R.string.apps_ya_582d9f)
    false -> L10n.s(R.string.apps_tidak_13a2d2)
    null -> L10n.s(R.string.batt_tidak_diketahui_5f2c41)
}

private fun tierChipText(tier: AppManager.RiskTier): String = when (tier) {
    AppManager.RiskTier.TERKUNCI -> L10n.s(R.string.appmgr_terkunci_8b1933)
    AppManager.RiskTier.TINGGI -> L10n.s(R.string.appmgr_risiko_tinggi_463c5c)
    AppManager.RiskTier.SEDANG -> L10n.s(R.string.appmgr_risiko_sedang_776af2)
    AppManager.RiskTier.AMAN -> L10n.s(R.string.appmgr_risiko_rendah_94ff84)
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
private fun AppIcon(pkg: String, label: String, size: androidx.compose.ui.unit.Dp = 38.dp) {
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
                .size(size)
                .clip(RoundedCornerShape(OptRadius.iconBox))
                .clearAndSetSemantics { },
        )
    } else {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(OptRadius.iconBox))
                .background(NeutralFill)
                .border(1.dp, Line, RoundedCornerShape(OptRadius.iconBox))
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
