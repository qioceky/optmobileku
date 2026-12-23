package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.AppManager
import id.optmobileku.core.Optimizer
import id.optmobileku.core.RarelyUsed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * State rekomendasi jarang dipakai disimpan di luar komposisi:
 * pindai ratusan bucket dan aksi per aplikasi tidak batal hanya
 * karena user pindah tab/filter, dan hasil pindai tidak diulang
 * tiap kembali ke daftar ini. Pindai ulang selalu atas permintaan.
 */
private object RarelyUsedSession {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val scanning = mutableStateOf(false)
    val progress = mutableStateOf<Pair<Int, Int>?>(null)
    val result = mutableStateOf<RarelyUsed.ScanResult?>(null)
    val scanNote = mutableStateOf<String?>(null)
    val busyPkg = mutableStateOf<String?>(null)
    val lastResults = mutableStateOf<List<Optimizer.TweakResult>>(emptyList())
    // Sesudah aksi berhasil baris disesuaikan setempat; pindai ulang
    // membersihkan tanda ini dan membaca keadaan segar lagi.
    val dismissedPkgs = mutableStateOf<Set<String>>(emptySet())
    val sleptPkgs = mutableStateOf<Set<String>>(emptySet())
    val cacheTrimmedPkgs = mutableStateOf<Set<String>>(emptySet())
    var scanJob: Job? = null
    var onAfterAction: (() -> Unit)? = null
}

/**
 * Daftar rekomendasi "jarang dipakai" di tab Aplikasi.
 *
 * Seluruh chrome (judul, peringatan, status pindai, hasil aksi)
 * tinggal di dalam [LazyColumn] yang sama dengan daftarnya, jadi
 * tidak ada tumpukan kartu tetap yang menelan ruang daftar di layar
 * sempit/font besar. Tidak ada centang bawaan dan tidak ada
 * terapkan-otomatis: tiap aksi dipilih sendiri per aplikasi dan
 * melewati konfirmasi + tier risiko yang sudah ada, lalu dijalankan
 * fungsi [AppManager] yang sudah ada.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RarelyUsedSection(
    apps: List<AppManager.AppEntry>,
    profiles: Map<String, String>,
    failedRoles: List<String>,
    ready: Boolean,
    externalBusy: Boolean,
    query: String,
    onOpenApp: (AppManager.AppEntry) -> Unit,
    onAfterAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    RarelyUsedSession.onAfterAction = onAfterAction

    var scanning by RarelyUsedSession.scanning
    var progress by RarelyUsedSession.progress
    var scanResult by RarelyUsedSession.result
    var scanNote by RarelyUsedSession.scanNote
    var busyPkg by RarelyUsedSession.busyPkg
    var lastResults by RarelyUsedSession.lastResults
    var dismissedPkgs by RarelyUsedSession.dismissedPkgs
    var sleptPkgs by RarelyUsedSession.sleptPkgs
    var cacheTrimmedPkgs by RarelyUsedSession.cacheTrimmedPkgs

    var pending by remember {
        mutableStateOf<Pair<RarelyUsed.Recommendation, RarelyUsed.Action>?>(null)
    }
    var typedRisk by remember { mutableStateOf("") }

    val protectionUncertain = failedRoles.isNotEmpty()
    val actionsEnabled = ready && !externalBusy && busyPkg == null && !scanning

    fun startScan() {
        if (scanning || busyPkg != null || !ready) return
        val appContext = context.applicationContext
        val appsSnapshot = apps
        val profilesSnapshot = profiles
        scanNote = null
        lastResults = emptyList()
        scanning = true
        progress = 0 to appsSnapshot.count {
            it.installedForUser0 && it.enabled &&
                it.protectedReason == null &&
                it.riskTier != AppManager.RiskTier.TERKUNCI
        }
        RarelyUsedSession.scanJob = RarelyUsedSession.scope.launch {
            try {
                val scanned = RarelyUsed.scan(
                    context = appContext,
                    apps = appsSnapshot,
                    profiles = profilesSnapshot,
                    protectionUncertain = protectionUncertain,
                ) { done, total -> progress = done to total }
                scanResult = scanned
                dismissedPkgs = emptySet()
                sleptPkgs = emptySet()
                cacheTrimmedPkgs = emptySet()
            } catch (e: CancellationException) {
                // Hasil sebagian tidak ditampilkan seolah lengkap;
                // hasil pindai lama (bila ada) tetap apa adanya.
                scanNote = L10n.s(R.string.f2_scan_cancelled)
                throw e
            } catch (e: Exception) {
                scanNote = L10n.s(
                    R.string.f2_scan_failed,
                    e.message ?: e.javaClass.simpleName,
                )
            } finally {
                scanning = false
                progress = null
            }
        }
    }

    fun runAction(
        recommendation: RarelyUsed.Recommendation,
        action: RarelyUsed.Action,
        confirmedHighRisk: Boolean,
    ) {
        if (busyPkg != null) return
        val appContext = context.applicationContext
        val pkg = recommendation.pkg
        busyPkg = pkg
        lastResults = emptyList()
        RarelyUsedSession.scope.launch {
            val results = try {
                when (action) {
                    RarelyUsed.Action.SLEEP -> AppManager.applyProfile(
                        appContext, pkg, AppManager.PROFILE_TIDUR,
                        confirmedHighRisk,
                    )
                    RarelyUsed.Action.FREEZE -> listOf(
                        AppManager.setSuspended(
                            appContext, pkg, true, confirmedHighRisk,
                        ),
                    )
                    RarelyUsed.Action.TRIM_CACHE -> listOf(
                        AppManager.clearAppCache(appContext, pkg),
                    )
                    RarelyUsed.Action.UNINSTALL_USER0 -> listOf(
                        AppManager.uninstallUser0(
                            appContext, pkg, confirmedHighRisk,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                busyPkg = null
                throw e
            } catch (e: Exception) {
                listOf(
                    Optimizer.TweakResult(
                        recommendation.label, false,
                        L10n.s(R.string.f2_action_failed, e.message ?: ""),
                    ),
                )
            }
            lastResults = results
            val fullyOk = results.isNotEmpty() &&
                results.all { it.success && !it.info }
            if (fullyOk) {
                when (action) {
                    RarelyUsed.Action.FREEZE,
                    RarelyUsed.Action.UNINSTALL_USER0,
                    -> dismissedPkgs = dismissedPkgs + pkg
                    RarelyUsed.Action.SLEEP -> sleptPkgs = sleptPkgs + pkg
                    RarelyUsed.Action.TRIM_CACHE ->
                        cacheTrimmedPkgs = cacheTrimmedPkgs + pkg
                }
            }
            busyPkg = null
            // Daftar utama + profil disegarkan pemanggil; baris di
            // sini juga dinilai ulang dari entri segar itu.
            RarelyUsedSession.onAfterAction?.invoke()
        }
    }

    // Nilai ulang kandidat dari entri/profil segar: aplikasi yang
    // kini terlindungi, tercopot, atau nonaktif gugur dari daftar,
    // dan aksi Profil Tidur hilang begitu profilnya aktif.
    val current = scanResult
    val recommendations = remember(
        current, apps, profiles, protectionUncertain,
        dismissedPkgs, sleptPkgs, cacheTrimmedPkgs, query,
    ) {
        if (current == null) {
            emptyList()
        } else {
            val freshByPkg = apps.associateBy { it.pkg }
            val inputs = current.evaluation.recommendations
                .filter { it.pkg !in dismissedPkgs }
                .mapNotNull { rec ->
                    val fresh = freshByPkg[rec.pkg] ?: return@mapNotNull null
                    rec.input.copy(
                        label = fresh.label,
                        isSystem = fresh.isSystem,
                        enabled = fresh.enabled,
                        installedForUser0 = fresh.installedForUser0,
                        protectedReason = fresh.protectedReason,
                        tier = fresh.riskTier,
                        cacheBytes = if (rec.pkg in cacheTrimmedPkgs) {
                            null
                        } else {
                            rec.input.cacheBytes
                        },
                        profile = profiles[rec.pkg]
                            ?: if (rec.pkg in sleptPkgs) {
                                AppManager.PROFILE_TIDUR
                            } else {
                                rec.input.profile
                            },
                    )
                }
            val q = query.trim().lowercase()
            RarelyUsed.evaluate(inputs, protectionUncertain)
                .recommendations
                .filter {
                    q.isBlank() ||
                        it.label.lowercase().contains(q) ||
                        it.pkg.lowercase().contains(q)
                }
        }
    }

    LazyColumn(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "f2-header") {
            NeoCard {
                NeoSubTitle(
                    OptIcons.Moon,
                    L10n.s(R.string.f2_title),
                    L10n.s(R.string.f2_desc),
                )
                Spacer(Modifier.height(OptSpace.md))
                NeoBanner(L10n.s(R.string.f2_warning), fill = WarnFill, dot = null)
                Spacer(Modifier.height(OptSpace.md))
                when {
                    // Standby bucket sejak Android 9 (API 28); di
                    // bawah itu tidak ada sinyal untuk dinilai.
                    android.os.Build.VERSION.SDK_INT < 28 -> Text(
                        L10n.s(
                            R.string.f2_unsupported_android,
                            android.os.Build.VERSION.RELEASE ?: "?",
                        ),
                        color = Muted, fontSize = OptType.body, lineHeight = 19.sp,
                    )
                    !ready -> Text(
                        L10n.s(R.string.f2_shizuku_off),
                        color = Muted, fontSize = OptType.body, lineHeight = 19.sp,
                    )
                    scanning -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NeoSpinner()
                            Spacer(Modifier.width(OptSpace.sm))
                            Text(
                                progress?.let {
                                    L10n.s(R.string.f2_scanning, it.first, it.second)
                                } ?: L10n.s(R.string.f2_busy),
                                color = Muted, fontSize = OptType.body,
                                lineHeight = 19.sp,
                                modifier = Modifier.weight(1f).liveResults(),
                            )
                        }
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.f2_cancel_scan),
                            icon = OptIcons.Xmark,
                            fill = CardSurface,
                        ) { RarelyUsedSession.scanJob?.cancel() }
                    }
                    current == null -> {
                        Text(
                            L10n.s(R.string.f2_not_scanned),
                            color = Muted, fontSize = OptType.body, lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.f2_scan),
                            icon = OptIcons.Search,
                            fill = OptYellow,
                            enabled = !externalBusy && busyPkg == null,
                        ) { startScan() }
                    }
                    else -> {
                        Text(
                            L10n.s(R.string.f2_count, recommendations.size),
                            fontWeight = FontWeight.Bold,
                            fontSize = OptType.title, lineHeight = 20.sp,
                            modifier = Modifier.liveResults(),
                        )
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoButton(
                            L10n.s(R.string.f2_rescan),
                            icon = OptIcons.Refresh,
                            fill = CardSurface,
                            enabled = !externalBusy && busyPkg == null,
                        ) { startScan() }
                    }
                }
                val note = scanNote
                if (note != null && !scanning) {
                    Text(
                        note,
                        color = ErrorText, fontSize = OptType.secondary,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = OptSpace.sm),
                    )
                }
                if (protectionUncertain) {
                    Text(
                        L10n.s(
                            R.string.f2_uncertain_roles,
                            failedRoles.joinToString(", "),
                        ),
                        color = ErrorText, fontSize = OptType.secondary,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = OptSpace.sm),
                    )
                }
                if (current != null && !current.usageAccessGranted) {
                    Text(
                        L10n.s(R.string.f2_size_unknown),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = OptSpace.sm),
                    )
                    Spacer(Modifier.height(OptSpace.sm))
                    NeoButton(
                        L10n.s(R.string.f2_open_usage),
                        icon = OptIcons.Gear,
                        fill = CardSurface,
                        enabled = busyPkg == null,
                    ) { AppManager.openUsageAccessSettings(context) }
                }
            }
        }
        if (busyPkg != null || lastResults.isNotEmpty()) {
            item(key = "f2-results") {
                ResultsCard(
                    busy = if (busyPkg != null) {
                        L10n.s(R.string.f2_busy)
                    } else {
                        null
                    },
                    results = lastResults,
                )
            }
        }
        if (current != null && !scanning) {
            when {
                current.allUnknown -> item(key = "f2-all-unknown") {
                    NeoEmptyState(
                        icon = OptIcons.Warning,
                        title = L10n.s(R.string.f2_all_unknown),
                        desc = L10n.s(R.string.f2_shizuku_off),
                        actionLabel = L10n.s(R.string.f2_rescan),
                        actionEnabled = ready && !externalBusy,
                    ) { startScan() }
                }
                recommendations.isEmpty() -> item(key = "f2-empty") {
                    NeoEmptyState(
                        icon = OptIcons.Check,
                        title = if (query.isBlank()) {
                            L10n.s(R.string.f2_empty)
                        } else {
                            L10n.s(R.string.f2_search_empty)
                        },
                        desc = L10n.s(R.string.f2_desc),
                    )
                }
            }
        }
        items(recommendations, key = { it.pkg }) { rec ->
            RarelyUsedRow(
                recommendation = rec,
                usageAccessGranted = current?.usageAccessGranted ?: false,
                actionsEnabled = actionsEnabled,
                onOpen = {
                    apps.firstOrNull { it.pkg == rec.pkg }?.let(onOpenApp)
                },
                onAction = { action ->
                    typedRisk = ""
                    pending = rec to action
                },
            )
        }
        if (current != null && !scanning) {
            item(key = "f2-footer") {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    if (current.evaluation.unknownCount > 0) {
                        Text(
                            L10n.s(
                                R.string.f2_unknown_note,
                                current.evaluation.unknownCount,
                            ),
                            color = Muted, fontSize = OptType.secondary,
                            lineHeight = 18.sp,
                        )
                    }
                    if (current.evaluation.protectedSkippedCount > 0) {
                        Text(
                            L10n.s(
                                R.string.f2_protected_note,
                                current.evaluation.protectedSkippedCount,
                            ),
                            color = Muted, fontSize = OptType.secondary,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    val pendingAction = pending
    if (pendingAction != null) {
        val (rec, action) = pendingAction
        val highRisk = rec.input.tier == AppManager.RiskTier.TINGGI &&
            action != RarelyUsed.Action.TRIM_CACHE
        val titleRes = when (action) {
            RarelyUsed.Action.SLEEP -> R.string.f2_confirm_sleep_title
            RarelyUsed.Action.FREEZE -> R.string.f2_confirm_freeze_title
            RarelyUsed.Action.TRIM_CACHE -> R.string.f2_confirm_cache_title
            RarelyUsed.Action.UNINSTALL_USER0 ->
                R.string.f2_confirm_uninstall_title
        }
        val bodyRes = when (action) {
            RarelyUsed.Action.SLEEP -> R.string.f2_confirm_sleep_body
            RarelyUsed.Action.FREEZE -> R.string.f2_confirm_freeze_body
            RarelyUsed.Action.TRIM_CACHE -> R.string.f2_confirm_cache_body
            RarelyUsed.Action.UNINSTALL_USER0 ->
                R.string.f2_confirm_uninstall_body
        }
        val yesRes = when (action) {
            RarelyUsed.Action.SLEEP -> R.string.f2_confirm_yes_sleep
            RarelyUsed.Action.FREEZE -> R.string.f2_confirm_yes_freeze
            RarelyUsed.Action.TRIM_CACHE -> R.string.f2_confirm_yes_cache
            RarelyUsed.Action.UNINSTALL_USER0 ->
                R.string.f2_confirm_yes_uninstall
        }
        NeoDialog(
            onDismissRequest = { pending = null },
            title = { Text(L10n.s(titleRes, rec.label)) },
            text = {
                Column {
                    Text(
                        L10n.s(bodyRes) +
                            if (highRisk) {
                                L10n.s(R.string.apps_high_risk_type)
                            } else {
                                ""
                            },
                        fontSize = OptType.body, lineHeight = 19.sp,
                    )
                    if (highRisk) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = {
                                Text(L10n.s(R.string.apps_ketik_risiko_31017b))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(
                    primary = true,
                    danger = action != RarelyUsed.Action.SLEEP,
                    enabled = actionsEnabled &&
                        (!highRisk ||
                            typedRisk.trim() ==
                            L10n.s(R.string.apps_risiko_c23d5a)),
                    onClick = {
                        pending = null
                        typedRisk = ""
                        runAction(rec, action, confirmedHighRisk = highRisk)
                    },
                ) {
                    Text(L10n.s(yesRes), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pending = null }) {
                    Text(L10n.s(R.string.app_batal_fa7c8f))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RarelyUsedRow(
    recommendation: RarelyUsed.Recommendation,
    usageAccessGranted: Boolean,
    actionsEnabled: Boolean,
    onOpen: () -> Unit,
    onAction: (RarelyUsed.Action) -> Unit,
) {
    val input = recommendation.input
    NeoCard(compact = true) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(OptRadius.iconBox))
                    .background(NeutralFill)
                    .border(1.dp, Line, RoundedCornerShape(OptRadius.iconBox))
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    input.label.firstOrNull()?.uppercase() ?: "?",
                    fontWeight = FontWeight.Bold, fontSize = 16.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    input.label,
                    fontWeight = FontWeight.Bold,
                    fontSize = OptType.bodyLarge, lineHeight = 19.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    middleEllipsis(input.pkg, 36),
                    color = Muted, fontSize = OptType.caption,
                    lineHeight = 16.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Alasan rekomendasi terbaca per baris: bucket +
                // ukuran yang benar-benar diketahui.
                val bucketLabel = L10n.s(
                    when (recommendation.bucket) {
                        RarelyUsed.Bucket.RARE -> R.string.f2_bucket_rare
                        RarelyUsed.Bucket.RESTRICTED ->
                            R.string.f2_bucket_restricted
                        else -> R.string.f2_bucket_never
                    },
                )
                val sizeParts = buildList {
                    input.apkBytes?.let {
                        add(L10n.s(R.string.f2_size_apk, formatBytes(it)))
                    }
                    input.dataBytes?.let {
                        add(L10n.s(R.string.f2_size_data, formatBytes(it)))
                    }
                    input.cacheBytes?.let {
                        add(L10n.s(R.string.f2_size_cache, formatBytes(it)))
                    }
                }
                Text(
                    (listOf(bucketLabel) + sizeParts).joinToString(" • "),
                    color = Muted, fontSize = OptType.secondary,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (!usageAccessGranted) {
                    Text(
                        L10n.s(R.string.f2_size_unknown),
                        color = Muted, fontSize = OptType.caption,
                        lineHeight = 16.sp,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    NeoBadge(
                        if (input.isSystem) {
                            L10n.s(R.string.apps_sistem_4aaa29)
                        } else {
                            L10n.s(R.string.apps_pengguna_a354cc)
                        },
                        OptBlue,
                    )
                    when (input.tier) {
                        AppManager.RiskTier.TINGGI -> NeoBadge(
                            L10n.s(R.string.appmgr_risiko_tinggi_463c5c),
                            ErrorFillStrong,
                        )
                        AppManager.RiskTier.SEDANG -> NeoBadge(
                            L10n.s(R.string.appmgr_risiko_sedang_776af2),
                            WarnFill,
                        )
                        else -> Unit
                    }
                    if (input.profile == AppManager.PROFILE_TIDUR) {
                        NeoBadge(
                            L10n.s(R.string.f2_already_sleep),
                            SleepFill,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NeoChip(
                label = L10n.s(R.string.f2_action_open),
                icon = OptIcons.ChevronRight,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription =
                        "${L10n.s(R.string.f2_action_open)}: ${input.label}"
                },
            ) { onOpen() }
            recommendation.actions.forEach { action ->
                val labelRes = when (action) {
                    RarelyUsed.Action.SLEEP -> R.string.f2_action_sleep
                    RarelyUsed.Action.FREEZE -> R.string.f2_action_freeze
                    RarelyUsed.Action.TRIM_CACHE -> R.string.f2_action_cache
                    RarelyUsed.Action.UNINSTALL_USER0 ->
                        R.string.f2_action_uninstall
                }
                val icon = when (action) {
                    RarelyUsed.Action.SLEEP -> OptIcons.Moon
                    RarelyUsed.Action.FREEZE -> OptIcons.Snow
                    RarelyUsed.Action.TRIM_CACHE -> OptIcons.Trash
                    RarelyUsed.Action.UNINSTALL_USER0 -> OptIcons.Xmark
                }
                NeoChip(
                    label = L10n.s(labelRes),
                    icon = icon,
                    enabled = actionsEnabled,
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription =
                            "${L10n.s(labelRes)}: ${input.label}"
                    },
                ) { onAction(action) }
            }
        }
    }
}
