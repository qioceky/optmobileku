package id.optmobileku.ui

import id.optmobileku.AppLanguage
import id.optmobileku.L10n
import id.optmobileku.LanguagePref
import id.optmobileku.R

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.os.StatFs
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import id.optmobileku.tile.PresetTileService
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.BuildConfig
import id.optmobileku.boot.BootReceiver
import android.net.Uri
import id.optmobileku.core.ApkVerifier
import id.optmobileku.core.BatteryDiag
import id.optmobileku.core.HealthReport
import id.optmobileku.core.HiddenScanner
import id.optmobileku.core.Optimizer
import id.optmobileku.core.TempSession
import id.optmobileku.data.BackupEnvelope
import id.optmobileku.data.CrashLogger
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Tujuan navigasi utama. Enum (bukan indeks Int) agar tombol seperti
 * "Lihat Panduan" tidak bisa lagi salah membuka tab lain.
 */
private enum class Tab(val labelRes: Int) {
    Beranda(R.string.app_beranda_8dd37c),
    Optimasi(R.string.app_optimasi_8da82b),
    Aplikasi(R.string.app_aplikasi_3e301f),
    Rahasia(R.string.app_rahasia_a2b195),
    Terminal(R.string.app_terminal_514d8a),
    Log(R.string.app_log_ce0be7),
    Info(R.string.app_info_4059b0),
    ;

    val label: String get() = L10n.s(labelRes)
}

/** Hasil muat keadaan lokal dari IO, diterapkan ke state di main. */
private data class LocalState(
    val preset: String,
    val presetState: OptStore.PresetState,
    val hasSnapshot: Boolean,
    val notice: OptStore.SnapshotNotice?,
    val hasCrash: Boolean,
    /** Null = log tidak diminta (tab Log tidak tampil), state lama dipertahankan. */
    val log: List<String>?,
    val exec: List<String>?,
    val bootPending: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OptMobilekuApp() {
    val context = LocalContext.current
    OptMobilekuTheme {
        val scope = rememberCoroutineScope()

        var tab by rememberSaveable { mutableStateOf(Tab.Beranda) }
        var showMore by rememberSaveable { mutableStateOf(false) }
        // Back dari tujuan sheet Lainnya membuka kembali sheet itu,
        // bukan melompat ke Beranda melewati tempat user datang.
        var cameFromMore by rememberSaveable { mutableStateOf(false) }
        // Umpan balik salin satu pola (strip "Tersalin") untuk semua salin.
        var copiedWhat by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(copiedWhat) {
            if (copiedWhat != null) {
                delay(5000)
                copiedWhat = null
            }
        }
        fun copyWithFeedback(label: String, text: String, what: String, sensitive: Boolean = false) {
            if (copyToClipboard(context, label, text, sensitive)) {
                copiedWhat = what
            }
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var shizukuState by remember { mutableStateOf(ShizukuCtl.state(context)) }
        // Sebab kegagalan bind terakhir, ditampilkan di hero — bukan
        // ditelan seperti v1.0.0 ("Connecting…" selamanya).
        var bindError by remember { mutableStateOf<String?>(null) }
        var bindStage by remember { mutableStateOf(ShizukuCtl.bindStage) }
        var current by remember { mutableStateOf<Optimizer.CurrentState?>(null) }
        // Keadaan lokal mulai kosong dan dimuat async di IO (reloadLocal):
        // frame pertama tidak menunggu baca berkas + parse snapshot/log.
        var presetLabel by remember { mutableStateOf(L10n.s(R.string.store_belum_ada_3ea774)) }
        var presetState by remember { mutableStateOf(OptStore.PresetState.NONE) }
        var hasSnapshot by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf<String?>(null) }
        var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
        var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
        var execLines by remember { mutableStateOf<List<String>>(emptyList()) }
        var snapshotNotice by remember { mutableStateOf<OptStore.SnapshotNotice?>(null) }
        var bootPending by remember { mutableStateOf(false) }
        var hasCrash by remember { mutableStateOf(false) }
        // Dialog "Baru di versi ini": sekali sesudah update, tidak
        // untuk instalasi baru (lihat OptStore.shouldShowWhatsNew).
        // Instalasi baru langsung ditandai terlihat agar update
        // berikutnya yang memunculkan dialognya.
        var showWhatsNew by remember {
            val show = OptStore.shouldShowWhatsNew(context, BuildConfig.VERSION_CODE)
            if (!show) OptStore.markWhatsNewSeen(context, BuildConfig.VERSION_CODE)
            mutableStateOf(show)
        }
        var showNewSnapshotConfirm by remember { mutableStateOf(false) }
        var showRestoreConfirm by remember { mutableStateOf(false) }
        var showDexoptConfirm by remember { mutableStateOf(false) }
        var netBusy by remember { mutableStateOf<String?>(null) }
        // Posisi scroll per tab gulir: pindah tab tidak mewarisi offset
        // tab sebelumnya dan tidak hilang saat activity dibuat ulang.
        val berandaScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
        val optimasiScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
        val infoScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
        val currentScroll = when (tab) {
            Tab.Beranda -> berandaScroll
            Tab.Optimasi -> optimasiScroll
            Tab.Info -> infoScroll
            else -> null
        }

        // Tab terkini untuk closure lama (korutin aksi yang selesai
        // sesudah user pindah tab): log hanya dibaca bila tab Log
        // sedang tampil, bukan di-parse ulang sesudah setiap aksi.
        val currentTab by rememberUpdatedState(tab)
        // Penjaga urutan: hasil reload lama tidak menimpa yang lebih baru.
        val reloadGeneration = remember { intArrayOf(0) }

        fun reloadLocal() {
            val generation = ++reloadGeneration[0]
            val includeLogs = currentTab == Tab.Log
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    val snapshot = OptStore.snapshotState(context)
                    LocalState(
                        preset = OptStore.getPreset(context),
                        presetState = OptStore.getPresetState(context).first,
                        hasSnapshot = snapshot.hasSnapshot,
                        notice = snapshot.notice,
                        hasCrash = CrashLogger.exists(context),
                        log = if (includeLogs) OptStore.readLog(context) else null,
                        exec = if (includeLogs) OptStore.readExecLog(context) else null,
                        bootPending = OptStore.isBootPending(context) &&
                            OptStore.isBootReminderEnabled(context),
                    )
                }
                if (generation != reloadGeneration[0]) return@launch
                presetLabel = loaded.preset
                presetState = loaded.presetState
                hasSnapshot = loaded.hasSnapshot
                snapshotNotice = loaded.notice
                hasCrash = loaded.hasCrash
                loaded.log?.let { logLines = it }
                loaded.exec?.let { execLines = it }
                bootPending = loaded.bootPending
            }
        }

        fun loadCurrent() {
            if (!ShizukuCtl.isReady()) return
            scope.launch {
                current = Optimizer.readCurrentState()
                reloadLocal()
            }
        }

        fun refreshShizuku(forceRebind: Boolean = false) {
            shizukuState = ShizukuCtl.state(context)
            when (shizukuState) {
                ShizukuCtl.State.NOT_BOUND -> {
                    // Tombol Segarkan = bind ulang bersih (buang
                    // catatan macet di server), bukan antre di
                    // binding yang menggantung.
                    val bind: ((Boolean, String?) -> Unit) -> Unit = { cb ->
                        if (forceRebind) ShizukuCtl.rebind(context, cb)
                        else ShizukuCtl.ensureBound(context, cb)
                    }
                    bind { ok, err ->
                        scope.launch {
                            shizukuState = ShizukuCtl.state(context)
                            // Kegagalan dicatat sekali per percobaan
                            // oleh ShizukuCtl; di sini hanya tampil.
                            bindError = if (ok) null else err
                            if (ok) loadCurrent()
                        }
                    }
                }
                ShizukuCtl.State.READY -> {
                    bindError = null
                    loadCurrent()
                }
                else -> Unit
            }
        }

        // Reaksi hasil dialog izin Shizuku + binder mati/hidup lagi:
        // status tidak boleh basi READY sesudah Shizuku dimatikan.
        DisposableEffect(Unit) {
            val listener = Shizuku.OnRequestPermissionResultListener { _, _ ->
                refreshShizuku()
            }
            val deadListener = Shizuku.OnBinderDeadListener { refreshShizuku() }
            val receivedListener = Shizuku.OnBinderReceivedListener { refreshShizuku() }
            runCatching { Shizuku.addRequestPermissionResultListener(listener) }
            runCatching { Shizuku.addBinderDeadListener(deadListener) }
            runCatching { Shizuku.addBinderReceivedListener(receivedListener) }
            onDispose {
                runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
                runCatching { Shizuku.removeBinderDeadListener(deadListener) }
                runCatching { Shizuku.removeBinderReceivedListener(receivedListener) }
            }
        }

        LaunchedEffect(Unit) {
            // Deteksi restart dari BOOT_COUNT: tetap bekerja walau
            // penerima BOOT_COMPLETED diblokir autostart OEM.
            scope.launch {
                withContext(Dispatchers.IO) {
                    if (OptStore.detectBootSinceLastOpen(context) &&
                        OptStore.isBootReminderEnabled(context) &&
                        BootReceiver.hasSomethingToReapply(context)
                    ) {
                        OptStore.setBootPending(context, true)
                    }
                    // Sesi sementara: pulihkan yang kedaluwarsa bila
                    // Shizuku siap, tandai menunggu bila belum, dan
                    // pasang ulang alarm sesi yang masih berjalan.
                    TempSession.checkOnAppOpen(context)
                }
                reloadLocal()
            }
            refreshShizuku()
        }

        // Tahap bind hidup di hero selama NOT_BOUND: screenshot user
        // langsung menunjukkan bind berhenti di tahap mana.
        LaunchedEffect(shizukuState) {
            while (shizukuState == ShizukuCtl.State.NOT_BOUND) {
                bindStage = ShizukuCtl.bindStage
                kotlinx.coroutines.delay(500)
            }
            bindStage = ShizukuCtl.bindStage
        }

        // Log dibaca saat tab Log dibuka, bukan di startup/sesudah aksi lain.
        LaunchedEffect(tab) { if (tab == Tab.Log) reloadLocal() }

        fun doAction(name: String, block: suspend () -> List<Optimizer.TweakResult>) {
            if (busy != null) return
            busy = name
            scope.launch {
                results = try {
                    block()
                } catch (e: CancellationException) {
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
                busy = null
                if (ShizukuCtl.isReady()) current = Optimizer.readCurrentState()
                reloadLocal()
                // Segarkan tile Quick Settings (subtitle preset) sesudah aksi.
                PresetTileService.requestRefresh(context)
            }
        }

        // Back dari tujuan Lainnya membuka kembali sheet Lainnya;
        // dari tab utama lain kembali ke Beranda dulu, tidak langsung
        // keluar aplikasi.
        BackHandler(enabled = tab != Tab.Beranda && !showMore) {
            if (cameFromMore && tab !in listOf(Tab.Beranda, Tab.Optimasi, Tab.Aplikasi)) {
                showMore = true
                // Back berikutnya menutup sheet lalu ke Beranda,
                // bukan berputar membuka sheet lagi.
                cameFromMore = false
            } else {
                cameFromMore = false
                tab = Tab.Beranda
            }
        }

        // Breakpoint layar besar/lipat: konten melebar bertahap,
        // bukan kolom 640dp di tengah ruang kosong tablet.
        val configuration = LocalConfiguration.current
        val contentMaxWidth = when {
            configuration.screenWidthDp >= 840 -> 960.dp
            configuration.screenWidthDp >= 600 -> 760.dp
            else -> 640.dp
        }
        // Landscape HP pendek: header menyusut agar konten dapat ruang.
        val compactHeader = configuration.screenHeightDp < 480

        if (showWhatsNew) {
            fun dismissWhatsNew() {
                OptStore.markWhatsNewSeen(context, BuildConfig.VERSION_CODE)
                showWhatsNew = false
            }
            NeoDialog(
                onDismissRequest = { dismissWhatsNew() },
                title = {
                    Text(L10n.s(R.string.whats_new_title, BuildConfig.VERSION_NAME))
                },
                text = {
                    Text(
                        L10n.s(R.string.whats_new_body),
                        fontSize = OptType.body, lineHeight = 19.sp,
                    )
                },
                confirmButton = {
                    NeoDialogButton(primary = true, onClick = { dismissWhatsNew() }) {
                        Text(
                            L10n.s(R.string.whats_new_got_it),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
            )
        }

        // Pemilik inset tunggal: header mengambil status bar, tab bar
        // mengambil navigation/gesture bar, area konten mengambil IME.
        // Tab bar sengaja tertutup keyboard (imePadding hanya di konten).
        Column(
            Modifier
                .fillMaxSize()
                .background(Paper)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header tetap (di luar scroll) bebas status bar/cutout:
            // kotak logo aksen + judul + chip status Shizuku.
            Row(
                Modifier
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(
                        horizontal = 16.dp,
                        vertical = if (compactHeader) 4.dp else 6.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(if (compactHeader) 32.dp else 36.dp)
                        .clip(RoundedCornerShape(OptRadius.iconBox))
                        .background(OptYellow)
                        .border(1.5.dp, LineStrong, RoundedCornerShape(OptRadius.iconBox))
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    FaIcon(
                        OptIcons.BoltFilled,
                        contentDescription = null,
                        tint = OnAccent,
                        modifier = Modifier.size(OptIconSize.md),
                    )
                }
                Spacer(Modifier.width(OptSpace.sm))
                Text(
                    L10n.s(R.string.app_opt_mobileku_b66504),
                    fontSize = OptType.headline,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(Modifier.width(OptSpace.sm))
                val shizukuReady = shizukuState == ShizukuCtl.State.READY
                val headerLabel = when (shizukuState) {
                    ShizukuCtl.State.READY -> L10n.s(R.string.app_siap_2aa0db)
                    ShizukuCtl.State.NOT_INSTALLED -> L10n.s(R.string.ui_not_installed_short)
                    ShizukuCtl.State.NOT_RUNNING -> L10n.s(R.string.ui_not_running_short)
                    ShizukuCtl.State.DENIED -> L10n.s(R.string.ui_permission_short)
                    ShizukuCtl.State.NOT_BOUND ->
                        if (bindError != null) L10n.s(R.string.ui_connect_failed)
                        else L10n.s(R.string.ui_connecting)
                }
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = headerLabel
                        }
                        .clickable(role = Role.Button) { cameFromMore = false; tab = Tab.Beranda },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(OptRadius.chip))
                        .background(
                            when {
                                shizukuReady -> SuccessFill
                                shizukuState == ShizukuCtl.State.NOT_BOUND && bindError == null -> WarnFill
                                else -> CardSurface
                            },
                        )
                        .border(1.5.dp, LineStrong, RoundedCornerShape(OptRadius.chip))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    if (shizukuState == ShizukuCtl.State.NOT_BOUND && bindError == null) {
                        NeoSpinner(size = 14.dp)
                    } else {
                        StatusDot(
                            when (shizukuState) {
                                ShizukuCtl.State.READY -> true
                                ShizukuCtl.State.DENIED -> null
                                else -> false
                            },
                            size = 10.dp,
                        )
                    }
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(
                        headerLabel,
                        fontSize = OptType.secondary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                  }
                }
            }
            Box(
                Modifier
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(1.dp)
                    .background(Ink.copy(alpha = 0.12f))
                    .clearAndSetSemantics { }
            )

            // Area konten: keyboard tidak menutupi textfield di tab
            // mana pun (Terminal, pencarian, DNS, nilai Rahasia).
            Box(
                Modifier
                    .weight(1f)
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .imePadding()
            ) {
                val scrollState = currentScroll
                Column(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (scrollState != null) Modifier.verticalScroll(scrollState)
                            else Modifier
                        )
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    when (tab) {
                        Tab.Beranda -> BerandaTab(
                            context = context,
                            shizukuState = shizukuState,
                            current = current,
                            presetLabel = presetLabel,
                            presetState = presetState,
                            hasSnapshot = hasSnapshot,
                            snapshotNotice = snapshotNotice,
                            onDismissSnapshotNotice = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        OptStore.clearSnapshotNotice(context)
                                    }
                                    reloadLocal()
                                }
                            },
                            onStartNewSnapshot = { showNewSnapshotConfirm = true },
                            busy = busy,
                            results = results,
                            bindError = bindError,
                            bindStage = bindStage,
                            onRefreshShizuku = { refreshShizuku(forceRebind = true) },
                            onRequestPermission = { ShizukuCtl.requestPermission() },
                            onInstallShizuku = { ShizukuCtl.openInStore(context) },
                            onOpenShizuku = { ShizukuCtl.openShizukuApp(context) },
                            onGoInfo = { cameFromMore = false; tab = Tab.Info },
                            onPreset = { preset ->
                                doAction(L10n.s(R.string.opt_preset_0f7267, preset.label)) {
                                    Optimizer.applyPreset(context, preset)
                                }
                            },
                            onRestore = { showRestoreConfirm = true },
                            bootPending = bootPending,
                            onReapplyBoot = {
                                doAction(L10n.s(R.string.app_terapkan_ulang_sesudah_restart_809b7b)) {
                                    Optimizer.reapplyAfterBoot(context)
                                }
                            },
                            onDismissBoot = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        OptStore.setBootPending(context, false)
                                    }
                                    reloadLocal()
                                }
                            },
                            onGoApps = { cameFromMore = false; tab = Tab.Aplikasi },
                            onSessionAction = { name, block -> doAction(name, block) },
                        )
                        Tab.Optimasi -> OptimasiTab(
                            scrollState = optimasiScroll,
                            ready = shizukuState == ShizukuCtl.State.READY,
                            current = current,
                            busy = busy,
                            otherBusy = netBusy,
                            results = results,
                            onAnim = { scale ->
                                doAction(L10n.s(R.string.opt_skala_animasi_b8cea8)) {
                                    Optimizer.setAnimationScale(context, scale).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPresetState(context, OptStore.PresetState.KUSTOM)
                                        }
                                    }
                                }
                            },
                            onPowerSaver = { on ->
                                doAction(L10n.s(R.string.opt_penghemat_baterai_7de334)) {
                                    listOf(Optimizer.setPowerSaver(context, on)).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPresetState(context, OptStore.PresetState.KUSTOM)
                                        }
                                    }
                                }
                            },
                            onAdaptive = { on ->
                                doAction(L10n.s(R.string.opt_baterai_adaptif_b770be)) {
                                    listOf(Optimizer.setAdaptiveBattery(context, on)).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPresetState(context, OptStore.PresetState.KUSTOM)
                                        }
                                    }
                                }
                            },
                            onTrim = {
                                doAction(L10n.s(R.string.opt_pangkas_cache_50d3f4)) {
                                    listOf(Optimizer.trimCaches(context))
                                }
                            },
                            onDexopt = { showDexoptConfirm = true },
                            onAfterAction = { reloadLocal() },
                            onNetBusy = { netBusy = it },
                        )
                        Tab.Aplikasi -> AppsTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onAfterAction = { reloadLocal() },
                        )
                        Tab.Rahasia -> HiddenTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onCopyText = { copyWithFeedback("optmobileku-kunci", it, L10n.s(R.string.app_nama_kunci_2ad925)) },
                            onAfterAction = { reloadLocal() },
                        )
                        Tab.Terminal -> TerminalTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onCopyText = {
                                copyWithFeedback("optmobileku-terminal", it, "output terminal")
                            },
                        )
                        Tab.Log -> LogTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onAfterAction = { reloadLocal() },
                            logLines = logLines,
                            execLines = execLines,
                            onCopyLog = {
                                val changes = logLines
                                val exec = execLines
                                scope.launch {
                                    val redacted = withContext(Dispatchers.Default) {
                                        OptStore.redactSecrets(
                                            buildString {
                                                append(L10n.s(R.string.app_log_perubahan_8174ca))
                                                append(changes.joinToString("\n"))
                                                append(L10n.s(R.string.app_log_eksekusi_perintah_exit_92ce23))
                                                append(exec.joinToString("\n"))
                                            },
                                        )
                                    }
                                    copyWithFeedback(
                                        "optmobileku-log", redacted, "log",
                                        sensitive = true,
                                    )
                                }
                            },
                            onClearLog = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { OptStore.clearLog(context) }
                                    reloadLocal()
                                }
                            },
                            onCopyCrash = {
                                scope.launch {
                                    val crash = withContext(Dispatchers.IO) {
                                        CrashLogger.read(context)
                                            ?.let { OptStore.redactSecrets(it) }
                                    }
                                    crash?.let {
                                        copyWithFeedback(
                                            "optmobileku-crash", it, "log crash",
                                            sensitive = true,
                                        )
                                    }
                                }
                            },
                            hasCrash = hasCrash,
                            onDeleteCrash = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { CrashLogger.clear(context) }
                                    reloadLocal()
                                }
                            },
                        )
                        Tab.Info -> InfoTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onAfterImport = { reloadLocal() },
                            onCopySnapshot = {
                                copyWithFeedback(
                                    "optmobileku-snapshot",
                                    OptStore.exportSnapshotJson(context),
                                    L10n.s(R.string.app_snapshot_json_8ce9ac),
                                    sensitive = true,
                                )
                            },
                            onOpenShizuku = { ShizukuCtl.openShizukuApp(context) },
                        )
                    }
                    if (scrollState != null) Spacer(Modifier.height(OptSpace.lg))
                }
            }

            // Strip status dekat tab bar: umpan balik aksi terlihat
            // tanpa scroll ke kartu Hasil di ujung daftar.
            val stripBusy = busy ?: netBusy
            val (okCount, failCount) = remember(results) {
                val counted = results.filter { !it.info }
                val ok = counted.count { it.success }
                ok to (counted.size - ok)
            }
            // Satu permukaan hasil: strip ringkasan di sini, rincian di
            // kartu Hasil. Sukses penuh strip memudar sendiri sesudah
            // beberapa detik (kartu tetap), gagal tetap sampai ditutup.
            var stripDismissedFor by remember {
                mutableStateOf<List<Optimizer.TweakResult>?>(null)
            }
            LaunchedEffect(results, stripBusy) {
                if (stripBusy == null && results.isNotEmpty() && failCount == 0) {
                    delay(15000)
                    stripDismissedFor = results
                }
            }
            val showStrip = stripBusy != null ||
                (results.isNotEmpty() && stripDismissedFor !== results)
            if (copiedWhat != null) {
                Row(
                    Modifier
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(OptRadius.control))
                        .background(SuccessFill)
                        .border(1.5.dp, LineStrong, RoundedCornerShape(OptRadius.control))
                        .liveResults()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FaIcon(
                        OptIcons.Check, contentDescription = null, tint = Ink,
                        modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                        size = 18.dp,
                    )
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(
                        L10n.s(R.string.app_tersalin_c2c5c6, copiedWhat),
                        fontSize = OptType.body, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (showStrip) {
                Row(
                    Modifier
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(OptRadius.control))
                        .background(
                            when {
                                stripBusy != null -> OptBlue
                                failCount > 0 -> ErrorFill
                                else -> SuccessFill
                            }
                        )
                        .border(1.5.dp, LineStrong, RoundedCornerShape(OptRadius.control))
                        .heightIn(min = 56.dp)
                        .then(
                            if (stripBusy == null) {
                                Modifier.clickable(role = Role.Button) {
                                    // Ketuk strip: lompat ke kartu Hasil.
                                    if (tab != Tab.Beranda && tab != Tab.Optimasi) {
                                        cameFromMore = false
                                        tab = Tab.Beranda
                                    }
                                    val target = if (tab == Tab.Optimasi) {
                                        optimasiScroll
                                    } else {
                                        berandaScroll
                                    }
                                    scope.launch {
                                        if (tab == Tab.Optimasi) {
                                            target.animateScrollTo(0)
                                        } else {
                                            target.animateScrollTo(target.maxValue)
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stripBusy != null) {
                        NeoSpinner()
                        Spacer(Modifier.width(OptSpace.sm))
                    }
                    Text(
                        if (stripBusy != null) {
                            L10n.s(R.string.app_sedang_menjalankan_a301dc, stripBusy)
                        } else {
                            L10n.s(R.string.app_hasil_terakhir_berhasil_gagal_656c5d, okCount, failCount)
                        },
                        fontSize = OptType.secondary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).liveResults(),
                    )
                    if (stripBusy == null && failCount > 0 && tab != Tab.Log) {
                        TextButton(
                            onClick = { cameFromMore = false; tab = Tab.Log },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(L10n.s(R.string.app_lihat_log_d9a5a5), fontWeight = FontWeight.Bold) }
                    }
                    if (stripBusy == null) {
                        TextButton(
                            onClick = { results = emptyList() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(L10n.s(R.string.app_tutup_348c43), fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // Navbar floating pill 4 menu; Rahasia/Terminal/Log/Info
            // di sheet Lainnya. Bar di aliran layout (bukan
            // overlay) agar item terakhir tidak pernah tertutup bar,
            // dan disembunyikan saat keyboard tampil.
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            AnimatedVisibility(
                visible = !imeVisible,
                enter = slideInVertically(tween(180)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
            ) {
                PremiumNavBar(
                    tab = tab,
                    hasCrash = hasCrash,
                    terminalRunning = terminalRunningState.value,
                    onSelect = { tujuan ->
                        if (tab == tujuan) {
                            // Ketuk ulang tujuan aktif: gulir ke atas.
                            currentScroll?.let { scroll ->
                                scope.launch { scroll.animateScrollTo(0) }
                            }
                        } else {
                            cameFromMore = false
                            tab = tujuan
                        }
                    },
                    onMore = { showMore = true },
                )
            }
        }

        if (showMore) {
            ModalBottomSheet(
                onDismissRequest = { showMore = false },
                sheetState = sheetState,
                containerColor = CardSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            ) {
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp)
                ) {
                    NeoSectionTitle(L10n.s(R.string.app_lainnya_adc48f), icon = OptIcons.More)
                    Spacer(Modifier.height(OptSpace.md))
                    val moreTabs = listOf(
                        Triple(Tab.Rahasia, OptIcons.EyeOff, L10n.s(R.string.app_kunci_menu_tersembunyi_9fa46b)),
                        Triple(
                            Tab.Terminal, OptIcons.Terminal,
                            if (terminalRunningState.value) {
                                L10n.s(R.string.app_konsol_shell_shizuku_perintah_7674da)
                            } else {
                                L10n.s(R.string.app_konsol_shell_shizuku_5a52ba)
                            },
                        ),
                        Triple(Tab.Log, OptIcons.Log, L10n.s(R.string.app_riwayat_perubahan_eksekusi_46988f)),
                        Triple(Tab.Info, OptIcons.Info, L10n.s(R.string.app_panduan_tentang_aplikasi_25aa6d)),
                    )
                    moreTabs.forEach { (t, icon, desc) ->
                        val active = tab == t
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(OptRadius.control))
                                .background(if (active) SelectedFill else NeutralFill)
                                .border(
                                    if (active) 1.5.dp else 1.dp,
                                    if (active) LineStrong else Ink.copy(alpha = 0.12f),
                                    RoundedCornerShape(OptRadius.control),
                                )
                                .semantics(mergeDescendants = true) {
                                    contentDescription = L10n.s(R.string.app_tab_56e7b8, t.label, desc, if (active) L10n.s(R.string.misc_sedang_dibuka_a908fe) else "") +
                                        if (t == Tab.Log && hasCrash) ". " + L10n.s(R.string.app_ada_log_crash_terakhir_39c6f2) else ""
                                }
                                .selectable(selected = active, role = Role.Tab) {
                                    tab = t
                                    cameFromMore = true
                                    showMore = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            NeoIconBox(
                                icon,
                                fill = if (active) OptYellow else WarnFill,
                                tint = if (active) OnAccent else Ink,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.label,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = OptType.title,
                                    lineHeight = 21.sp,
                                )
                                Text(desc, color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp)
                                if (t == Tab.Log && hasCrash) {
                                    Text(
                                        L10n.s(R.string.app_ada_log_crash_terakhir_39c6f2),
                                        color = ErrorText,
                                        fontSize = OptType.secondary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            FaIcon(
                                if (active) OptIcons.Check else OptIcons.ChevronRight,
                                contentDescription = null,
                                tint = if (active) Ink else Muted,
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .size(OptIconSize.md)
                                    .clearAndSetSemantics { },
                            )
                        }
                        Spacer(Modifier.height(OptSpace.sm))
                    }
                    // Pemilih bahasa (v1.0.0): sistem/Indonesia/English,
                    // persisten, berlaku lewat recreate() tanpa reinstall.
                    Spacer(Modifier.height(OptSpace.sm))
                    NeoSectionTitle(L10n.s(R.string.language_title), icon = OptIcons.Language)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        L10n.s(R.string.language_desc),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    val currentLanguage = LanguagePref.get(context)
                    Row(
                        Modifier.height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            AppLanguage.SYSTEM to R.string.language_system,
                            AppLanguage.INDONESIAN to R.string.language_indonesian,
                            AppLanguage.ENGLISH to R.string.language_english,
                        ).forEach { (language, labelRes) ->
                            NeoChip(
                                label = L10n.s(labelRes),
                                selected = currentLanguage == language,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                if (currentLanguage != language) {
                                    showMore = false
                                    LanguagePref.set(context, language)
                                    L10n.init(context)
                                    PresetTileService.requestRefresh(context)
                                    (context as? android.app.Activity)?.recreate()
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showRestoreConfirm) {
            NeoDialog(
                onDismissRequest = { showRestoreConfirm = false },
                title = { Text(L10n.s(R.string.app_pulihkan_semua_b2a4b1)) },
                text = {
                    Text(
                        L10n.s(R.string.app_pengaturan_yang_nilai_asalnya_40cbc8)
                    )
                },
                confirmButton = {
                    NeoDialogButton(primary = true, danger = true, onClick = {
                        showRestoreConfirm = false
                        doAction(L10n.s(R.string.opt_pulihkan_semua_80f0aa)) { Optimizer.restoreAll(context) }
                    }) { Text(L10n.s(R.string.app_ya_pulihkan_cc94c5), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showRestoreConfirm = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
                }
            )
        }

        if (showNewSnapshotConfirm) {
            NeoDialog(
                onDismissRequest = { showNewSnapshotConfirm = false },
                title = { Text(L10n.s(R.string.app_mulai_snapshot_baru_028119)) },
                text = {
                    Text(
                        L10n.s(R.string.app_snapshot_lama_rusak_dan_3da21d)
                    )
                },
                confirmButton = {
                    NeoDialogButton(primary = true, danger = true, onClick = {
                        showNewSnapshotConfirm = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                OptStore.startNewSnapshotAfterCorruption(context)
                            }
                            reloadLocal()
                        }
                    }) { Text(L10n.s(R.string.app_ya_mulai_baru_151510), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showNewSnapshotConfirm = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
                }
            )
        }

        if (showDexoptConfirm) {
            NeoDialog(
                onDismissRequest = { showDexoptConfirm = false },
                title = { Text(L10n.s(R.string.app_optimasi_aplikasi_art_eb244e)) },
                text = {
                    Text(L10n.s(R.string.app_android_akan_mengompilasi_ulang_ced50f))
                },
                confirmButton = {
                    NeoDialogButton(primary = true, onClick = {
                        showDexoptConfirm = false
                        doAction(L10n.s(R.string.app_optimasi_art_5ef092)) { listOf(Optimizer.runBgDexopt(context)) }
                    }) { Text(L10n.s(R.string.app_ya_jalankan_7396ae)) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showDexoptConfirm = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
                }
            )
        }
    }
}

/**
 * Navbar floating pill: bar 68dp radius 24dp margin 16dp, pill aktif
 * meluncur antar-sel (spring <300ms; instan bila skala animasi
 * sistem dimatikan pengguna). Insets gestur sekali pemilik di sini.
 * Tujuan sheet yang aktif membuat sel Lainnya tampil aktif dengan
 * label nama tujuan itu, agar konteks tidak hilang.
 */
@Composable
private fun PremiumNavBar(
    tab: Tab,
    hasCrash: Boolean,
    terminalRunning: Boolean = false,
    onSelect: (Tab) -> Unit,
    onMore: () -> Unit,
) {
    val p = LocalOptPalette.current
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    // Ikon aktif filled, nonaktif stroke — konsisten di navbar.
    val primary = listOf(
        Triple(Tab.Beranda, OptIcons.Home, OptIcons.HomeFilled),
        Triple(Tab.Optimasi, OptIcons.Bolt, OptIcons.BoltFilled),
        Triple(Tab.Aplikasi, OptIcons.Grid, OptIcons.GridFilled),
    )
    val inMore = tab !in primary.map { it.first }
    val selectedIndex = if (inMore) 3 else primary.indexOfFirst { it.first == tab }
    val fontScale = LocalDensity.current.fontScale

    Box(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp, top = 4.dp)
    ) {
        if (p.hardShadow) {
            Box(
                Modifier
                    .matchParentSize()
                    .offset(x = 3.dp, y = 3.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(p.ink)
                    .clearAndSetSemantics { }
            )
        }
        // Tinggi TETAP, bukan heightIn(min): Row fillMaxSize di dalam
        // kontainer wrap mengambil maxHeight penuh dari Column induk
        // dan bar mengembang setinggi layar (bug lapangan v1.1.0).
        val barHeight = if (fontScale >= 1.3f) 76.dp else 62.dp
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .then(
                    if (p.hardShadow) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = 12.dp,
                            shape = RoundedCornerShape(24.dp),
                            clip = false,
                            ambientColor = p.ink.copy(alpha = 0.14f),
                            spotColor = p.ink.copy(alpha = 0.22f),
                        )
                    }
                )
                .clip(RoundedCornerShape(24.dp))
                .background(p.navSurface)
                .border(
                    if (p.hardShadow) 1.5.dp else 1.dp,
                    p.navLine,
                    RoundedCornerShape(24.dp),
                )
        ) {
            val cellWidth = (maxWidth - 12.dp) / 4
            val pillOffset by animateDpAsState(
                targetValue = 6.dp + cellWidth * selectedIndex,
                animationSpec = if (reducedMotion) {
                    snap()
                } else {
                    spring(dampingRatio = 0.85f, stiffness = 380f)
                },
                label = "navPill",
            )
            Box(
                Modifier
                    .offset(x = pillOffset + 2.dp, y = 8.dp)
                    .width(cellWidth - 4.dp)
                    .height(if (fontScale >= 1.3f) 60.dp else 46.dp)
                    .clip(RoundedCornerShape(OptRadius.control))
                    .background(p.navPill)
                    .clearAndSetSemantics { }
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(6.dp),
            ) {
                primary.forEach { (tujuan, icon, activeIcon) ->
                    NavCell(
                        label = tujuan.label,
                        icon = if (tab == tujuan) activeIcon else icon,
                        selected = tab == tujuan,
                        showLabel = true,
                        contentDescription = L10n.s(R.string.app_tab_7ef224, tujuan.label),
                        badge = false, badgeDanger = false,
                        modifier = Modifier.weight(1f),
                    ) { onSelect(tujuan) }
                }
                NavCell(
                    label = if (inMore) tab.label else L10n.s(R.string.app_lainnya_3872e7),
                    icon = OptIcons.More,
                    selected = inMore,
                    showLabel = true,
                    contentDescription = (if (inMore) {
                        L10n.s(R.string.app_tab_lainnya_saat_ini_7a305f, tab.label)
                    } else {
                        L10n.s(R.string.app_tab_lainnya_rahasia_terminal_176557)
                    }) + if (terminalRunning && tab != Tab.Terminal) {
                        L10n.s(R.string.app_perintah_terminal_sedang_berjalan_ccd718)
                    } else {
                        ""
                    } + if (hasCrash && tab != Tab.Log) {
                        ". " + L10n.s(R.string.app_ada_log_crash_terakhir_39c6f2)
                    } else {
                        ""
                    },
                    badge = (hasCrash && tab != Tab.Log) ||
                        (terminalRunning && tab != Tab.Terminal),
                    badgeDanger = hasCrash && tab != Tab.Log,
                    modifier = Modifier.weight(1f),
                ) { onMore() }
            }
        }
    }
}

@Composable
private fun NavCell(
    label: String,
    icon: String,
    selected: Boolean,
    showLabel: Boolean,
    contentDescription: String,
    badge: Boolean,
    badgeDanger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val fg = if (selected) p.navPillInk else p.navInactive
    Box(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(OptRadius.control))
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            }
            .selectable(selected = selected, role = Role.Tab) { onClick() }
    ) {
        Column(
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FaIcon(
                icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier
                    .size(OptIconSize.md)
                    .clearAndSetSemantics { },
            )
            if (showLabel) {
                Spacer(Modifier.height(2.dp))
                // Tinggi bar tetap: font besar label satu baris
                // ellipsis + ukuran turun agar tidak ter-clip pill
                // (fontScale 2,0 dua baris = ±86dp > sel 64dp).
                val wideFont = LocalDensity.current.fontScale >= 1.3f
                Text(
                    label,
                    color = fg,
                    fontSize = if (wideFont) 11.sp else OptType.caption,
                    lineHeight = if (wideFont) 14.sp else 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    maxLines = if (wideFont) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 10.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (badgeDanger) OptRed else OptYellow)
                    .border(1.5.dp, p.ink, CircleShape)
                    .clearAndSetSemantics { }
            )
        }
    }
}

private fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
    sensitive: Boolean = false,
): Boolean =
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Tandai sensitif: pratinjau clipboard sistem menyamarkan isinya.
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
    }.isSuccess

// ---------------- Beranda ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BerandaTab(
    context: Context,
    shizukuState: ShizukuCtl.State,
    current: Optimizer.CurrentState?,
    presetLabel: String,
    presetState: OptStore.PresetState,
    hasSnapshot: Boolean,
    snapshotNotice: OptStore.SnapshotNotice?,
    onDismissSnapshotNotice: () -> Unit,
    onStartNewSnapshot: () -> Unit,
    busy: String?,
    results: List<Optimizer.TweakResult>,
    onRefreshShizuku: () -> Unit,
    onRequestPermission: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Boolean,
    onGoInfo: () -> Unit,
    onPreset: (Optimizer.Preset) -> Unit,
    onRestore: () -> Unit,
    bootPending: Boolean = false,
    onReapplyBoot: () -> Unit = {},
    onDismissBoot: () -> Unit = {},
    onGoApps: () -> Unit = {},
    onSessionAction: (String, suspend () -> List<Optimizer.TweakResult>) -> Unit =
        { _, _ -> },
    bindError: String? = null,
    bindStage: String = "-",
) {
    // Hero satu-satunya di Beranda: status Shizuku (gerbang segalanya).
    val (dotOn, title, desc) = when (shizukuState) {
        ShizukuCtl.State.READY -> Triple(
            true, L10n.s(R.string.app_shizuku_siap_c417bb),
            if (ShizukuCtl.mode == ShizukuCtl.Mode.FALLBACK) {
                L10n.s(R.string.app_shizuku_fallback_desc)
            } else {
                L10n.s(R.string.app_optimasi_bisa_dijalankan_semua_525527)
            },
        )
        ShizukuCtl.State.NOT_INSTALLED -> Triple(false, L10n.s(R.string.app_shizuku_belum_terpasang_3d3fbe), L10n.s(R.string.app_opt_mobileku_butuh_aplikasi_09b90c))
        ShizukuCtl.State.NOT_RUNNING -> Triple(
            false, L10n.s(R.string.app_shizuku_belum_jalan_ea60ca),
            if (Build.VERSION.SDK_INT < 30) {
                L10n.s(R.string.app_hp_ini_android_wireless_81de9b, Build.VERSION.RELEASE)
            } else {
                L10n.s(R.string.app_aktifkan_shizuku_dulu_lewat_8a01d5)
            },
        )
        ShizukuCtl.State.DENIED -> Triple(null, L10n.s(R.string.app_izin_shizuku_belum_diberikan_d70a81), L10n.s(R.string.app_ketuk_tombol_di_bawah_68bc11))
        ShizukuCtl.State.NOT_BOUND -> if (bindError != null) {
            // Izin sudah diberikan, yang gagal menghubungkan service:
            // katakan apa adanya + sebabnya, jangan "Connecting…"
            // selamanya seperti v1.0.0.
            Triple(
                false, L10n.s(R.string.app_gagal_menghubungkan_ke_shizuku_8b2d41),
                L10n.s(R.string.app_izin_sudah_diberikan_tapi_5c7e02, bindError),
            )
        } else {
            Triple(
                null, L10n.s(R.string.app_menghubungkan_ke_shizuku_043d59),
                L10n.s(R.string.app_sedang_menyambungkan_service_shell_185a7c),
            )
        }
    }
    val ready = shizukuState == ShizukuCtl.State.READY
    var openShizukuFailed by remember { mutableStateOf(false) }
    // Siap vs belum siap beda isian DAN ikon, bukan cuma titik kecil:
    // siap hijau muda + centang, belum siap kuning muda + peringatan.
    NeoCard(fill = if (ready) SuccessFill else WarnFill, emphasis = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (shizukuState == ShizukuCtl.State.NOT_BOUND && bindError == null) {
                NeoSpinner(size = 22.dp)
            } else {
                FaIcon(
                    if (ready) OptIcons.Check else OptIcons.Warning,
                    contentDescription = null,
                    tint = Ink,
                    modifier = Modifier.size(OptIconSize.lg).clearAndSetSemantics { },
                    size = OptIconSize.lg,
                )
            }
            Spacer(Modifier.width(OptSpace.sm))
            Text(
                title, fontWeight = FontWeight.Bold, fontSize = OptType.titleLarge,
                lineHeight = 22.sp,
                modifier = Modifier.weight(1f).liveResults(),
            )
            if (ready) {
                NeoIconButton(
                    icon = OptIcons.Refresh,
                    contentDescription = L10n.s(R.string.ui_refresh),
                ) { onRefreshShizuku() }
            }
        }
        if (ready && ShizukuCtl.mode == ShizukuCtl.Mode.FALLBACK) {
            Spacer(Modifier.height(OptSpace.sm))
            NeoStatusChip(L10n.s(R.string.ui_fallback_chip), fill = WarnFill)
        }
        Text(
            desc, color = Muted, fontSize = OptType.body, lineHeight = 20.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (shizukuState == ShizukuCtl.State.NOT_BOUND) {
            Text(
                L10n.s(R.string.ui_last_stage, bindStage),
                color = Muted, fontSize = OptType.caption, lineHeight = 15.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (!ready) {
            // Ceklis onboarding 4 langkah: kemajuan terbaca dari status
            // Shizuku sendiri, berubah sendiri lewat listener binder.
            // NOT_BOUND berarti izin SUDAH diberikan (langkah 3
            // selesai); yang berjalan langkah 4 menghubungkan service
            // — v1.0.0 salah menandai langkah 3 sebagai langkah ini.
            val stepDone = when (shizukuState) {
                ShizukuCtl.State.NOT_INSTALLED -> 0
                ShizukuCtl.State.NOT_RUNNING -> 1
                ShizukuCtl.State.DENIED -> 2
                else -> 3
            }
            Spacer(Modifier.height(OptSpace.md))
            listOf(
                L10n.s(R.string.app_pasang_aplikasi_shizuku_662454),
                L10n.s(R.string.app_jalankan_shizuku_debugging_nirkabel_091c1b),
                L10n.s(R.string.app_beri_izin_ke_opt_551499),
                L10n.s(R.string.app_hubungkan_service_shell_9d4b17),
            ).forEachIndexed { i, step ->
                Row(
                    Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    i < stepDone -> OptGreen
                                    i == stepDone -> OptYellow
                                    else -> CardSurface
                                },
                            )
                            .border(1.5.dp, LineStrong, CircleShape)
                            .clearAndSetSemantics { },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i < stepDone) {
                            FaIcon(
                                OptIcons.Check, contentDescription = null,
                                tint = OnAccent, modifier = Modifier.size(OptIconSize.sm),
                                size = OptIconSize.sm,
                            )
                        } else {
                            Text(
                                "${i + 1}", fontSize = OptType.secondary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(
                        step + when {
                            i < stepDone -> L10n.s(R.string.app_selesai_dca4ab)
                            i == stepDone -> L10n.s(R.string.app_langkah_ini_1c822a)
                            else -> ""
                        },
                        fontSize = OptType.body, lineHeight = 18.sp,
                        fontWeight = if (i == stepDone) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = if (i > stepDone) Muted else Ink,
                    )
                }
            }
        }
        if (openShizukuFailed) {
            Text(
                L10n.s(R.string.app_aplikasi_shizuku_tidak_bisa_0c2fe0),
                color = ErrorText, fontSize = OptType.body, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).liveResults(),
            )
        }
        Spacer(Modifier.height(OptSpace.md))
        when (shizukuState) {
            ShizukuCtl.State.NOT_INSTALLED ->
                NeoButton(L10n.s(R.string.app_pasang_shizuku_e15bcc), fill = OptYellow, icon = OptIcons.Download) { onInstallShizuku() }
            ShizukuCtl.State.NOT_RUNNING -> {
                NeoButton(L10n.s(R.string.app_buka_shizuku_dec0f5), fill = OptYellow, icon = OptIcons.Rocket)  {
                    openShizukuFailed = !onOpenShizuku()
                }
                Spacer(Modifier.height(OptSpace.sm))
                NeoButton(L10n.s(R.string.app_lihat_panduan_b6ccbd), fill = CardSurface, icon = OptIcons.Book) { onGoInfo() }
            }
            ShizukuCtl.State.DENIED -> {
                NeoButton(L10n.s(R.string.app_minta_izin_shizuku_48ce9f), fill = OptYellow, icon = OptIcons.Shield) { onRequestPermission() }
                Spacer(Modifier.height(OptSpace.sm))
                NeoButton(L10n.s(R.string.app_buka_shizuku_dec0f5), fill = CardSurface, icon = OptIcons.Rocket)  {
                    openShizukuFailed = !onOpenShizuku()
                }
            }
            ShizukuCtl.State.NOT_BOUND -> NeoButton(
                L10n.s(R.string.app_segarkan_status_7ee6d5),
                icon = OptIcons.Refresh,
                fill = if (bindError != null) OptYellow else CardSurface,
                busy = bindError == null,
            ) { onRefreshShizuku() }
            ShizukuCtl.State.READY -> Unit
        }
    }
    Spacer(Modifier.height(OptSpace.md))

    // Pemberitahuan integritas snapshot (korup terkarantina / pulih dari .bak):
    // tetap mengganggu tepat di bawah hero, memang harus terlihat.
    if (snapshotNotice != null) {
        NeoCard(fill = WarnFill, emphasis = true) {
            NeoSubTitle(
                OptIcons.Warning,
                if (snapshotNotice.blocked) L10n.s(R.string.app_snapshot_rusak_perubahan_diblokir_bfb8bb)
                else L10n.s(R.string.app_snapshot_dipulihkan_dari_cadangan_f28b65),
            )
            Text(
                snapshotNotice.text,
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(OptSpace.md))
            if (snapshotNotice.blocked) {
                NeoButton(L10n.s(R.string.app_mulai_snapshot_baru_3cc6ee), fill = OptRed, icon = OptIcons.Refresh)  {
                    onStartNewSnapshot()
                }
            } else {
                NeoButton(L10n.s(R.string.app_tutup_pemberitahuan_766e0a), fill = CardSurface) { onDismissSnapshotNotice() }
            }
        }
        Spacer(Modifier.height(OptSpace.md))
    }

    // Tawaran terapkan ulang sesudah restart: hanya pengingat +
    // tawaran satu ketuk, tidak pernah menerapkan diam-diam dan
    // tidak mengaktifkan Shizuku sendiri (memang tidak bisa).
    if (bootPending) {
        NeoCard(fill = OptBlue, emphasis = true) {
            NeoSubTitle(OptIcons.Bell, L10n.s(R.string.app_hp_baru_restart_c0fe7f))
            Text(
                if (ready) {
                    L10n.s(R.string.app_shizuku_sudah_jalan_lagi_c06c56)
                } else {
                    L10n.s(R.string.app_shizuku_tanpa_root_mati_e31632)
                },
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(
                L10n.s(R.string.app_terapkan_ulang_preset_profil_de8898),
                icon = OptIcons.Refresh,
                fill = OptYellow,
                enabled = ready && busy == null,
            ) { onReapplyBoot() }
            Spacer(Modifier.height(OptSpace.sm))
            NeoButton(
                L10n.s(R.string.app_tutup_pengingat_ini_9b6f16),
                fill = CardSurface,
                enabled = busy == null,
            ) { onDismissBoot() }
            Text(
                L10n.s(R.string.app_pengingat_sesudah_restart_bisa_d59f75),
                color = Muted, fontSize = OptType.secondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(OptSpace.md))
    }

    // Perangkat turun kelas: satu kartu ringkas + chip status saat ini.
    // StatFs/baterai dibaca sekali per masuk Beranda, bukan tiap recomposition.
    val deviceInfoText = remember(context) { deviceInfo(context) }
    NeoCard {
        NeoSubTitle(OptIcons.Display, deviceTitle())
        Text(
            deviceInfoText, color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (current != null) {
            // Status perangkat sebagai baris teks ringkas, bukan
            // tiga chip yang membungkus dua baris di layar sempit.
            Text(
                listOf(
                    L10n.s(R.string.app_animasi_3785ed, current.animationScale ?: L10n.s(R.string.misc_bawaan_1_0_743992)),
                    L10n.s(R.string.app_penghemat_19917c, boolText(current.powerSaverOn)),
                    L10n.s(R.string.app_adaptif_e5a7ed, boolText(current.adaptiveBatteryOn)),
                ).joinToString("  •  "),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 10.dp),
            )
        } else if (ready) {
            Text(
                L10n.s(R.string.app_membaca_pengaturan_saat_ini_13ee86), color = Muted, fontSize = OptType.secondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    Spacer(Modifier.height(OptSpace.xl))

    NeoSectionTitle(L10n.s(R.string.app_preset_e02d65), icon = OptIcons.Sliders)
    Spacer(Modifier.height(OptSpace.sm))
    // Ketuk preset membuka pratinjau isi perubahan dulu; preset yang
    // sudah aktif tetap satu ketuk untuk menerapkan ulang.
    var pendingPreset by remember { mutableStateOf<Optimizer.Preset?>(null) }
    fun presetClicked(preset: Optimizer.Preset) {
        // Preset aktif pun lewat pratinjau: tidak menerapkan ulang
        // diam-diam hanya karena ketukan tidak sengaja.
        pendingPreset = preset
    }
    // Font-scale besar: 3 kolom preset rawan label terpotong,
    // jadi bertumpuk satu kolom penuh.
    if (LocalDensity.current.fontScale >= 1.3f || LocalConfiguration.current.screenWidthDp < 340) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PresetButton(
                L10n.s(R.string.app_hemat_dad4fb), OptIcons.Battery, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetState == OptStore.PresetState.HEMAT,
            ) { presetClicked(Optimizer.Preset.HEMAT) }
            PresetButton(
                L10n.s(R.string.opt_seimbang_7ab892), OptIcons.Sliders, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetState == OptStore.PresetState.SEIMBANG,
            ) { presetClicked(Optimizer.Preset.SEIMBANG) }
            PresetButton(
                L10n.s(R.string.feat_performa_9f10aa), OptIcons.BoltFilled, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetState == OptStore.PresetState.PERFORMA,
            ) { presetClicked(Optimizer.Preset.PERFORMA) }
        }
    } else {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PresetButton(
                L10n.s(R.string.app_hemat_dad4fb), OptIcons.Battery, Modifier.weight(1f).fillMaxHeight(), ready && busy == null,
                active = presetState == OptStore.PresetState.HEMAT,
            ) { presetClicked(Optimizer.Preset.HEMAT) }
            PresetButton(
                L10n.s(R.string.opt_seimbang_7ab892), OptIcons.Sliders, Modifier.weight(1f).fillMaxHeight(), ready && busy == null,
                active = presetState == OptStore.PresetState.SEIMBANG,
            ) { presetClicked(Optimizer.Preset.SEIMBANG) }
            PresetButton(
                L10n.s(R.string.feat_performa_9f10aa), OptIcons.BoltFilled, Modifier.weight(1f).fillMaxHeight(), ready && busy == null,
                active = presetState == OptStore.PresetState.PERFORMA,
            ) { presetClicked(Optimizer.Preset.PERFORMA) }
        }
    }
    val previewPreset = pendingPreset
    if (previewPreset != null) {
        // Isi persis applyPreset: animasi + penghemat + adaptif.
        val (animTarget, saverTarget, adaptiveTarget) = when (previewPreset) {
            Optimizer.Preset.HEMAT -> Triple("0.5x", true, true)
            Optimizer.Preset.SEIMBANG -> Triple("0.5x", false, true)
            Optimizer.Preset.PERFORMA -> Triple(L10n.s(R.string.app_0_mati_d0dc95), false, false)
        }
        NeoDialog(
            onDismissRequest = { pendingPreset = null },
            title = { Text(L10n.s(R.string.app_terapkan_preset_443025, previewPreset.label)) },
            text = {
                Column {
                    Text(L10n.s(R.string.app_perubahan_yang_akan_diterapkan_4ecbef))
                    Spacer(Modifier.height(OptSpace.sm))
                    PresetPreviewRow(
                        L10n.s(R.string.opt_skala_animasi_b8cea8),
                        current?.animationScale?.let { "${it}x" } ?: L10n.s(R.string.app_belum_terbaca_475067),
                        animTarget,
                    )
                    PresetPreviewRow(
                        L10n.s(R.string.opt_penghemat_baterai_7de334),
                        boolText(current?.powerSaverOn),
                        boolText(saverTarget),
                    )
                    if (Build.VERSION.SDK_INT >= Optimizer.MIN_API_ADAPTIVE_BATTERY) {
                        PresetPreviewRow(
                            L10n.s(R.string.opt_baterai_adaptif_b770be),
                            boolText(current?.adaptiveBatteryOn),
                            boolText(adaptiveTarget),
                        )
                    } else {
                        Text(
                            L10n.s(R.string.app_baterai_adaptif_dilewati_butuh_869172),
                            color = Muted, fontSize = OptType.body,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(OptSpace.sm))
                    Text(
                        L10n.s(R.string.app_nilai_asal_dicatat_otomatis_7f7c4a),
                        color = Muted, fontSize = OptType.body, lineHeight = 18.sp,
                    )
                }
            },
            confirmButton = {
                NeoDialogButton(
                    primary = true,
                    onClick = {
                        pendingPreset = null
                        onPreset(previewPreset)
                    },
                ) { Text(L10n.s(R.string.app_terapkan_preset_347ea3)) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingPreset = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
    if (!ready) {
        Text(
            L10n.s(R.string.app_preset_bisa_dijalankan_setelah_64b0a3),
            color = Muted, fontSize = OptType.secondary, lineHeight = 20.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
    Spacer(Modifier.height(OptSpace.xl))

    // Sesi sementara auto-pulih: preset berjangka dengan hitung
    // mundur; keadaan dibaca dari catatan persisten TempSession.
    TempSessionSection(
        context = context,
        ready = ready,
        busy = busy,
        onAction = onSessionAction,
    )
    Spacer(Modifier.height(OptSpace.xl))

    // Jalan pulang terjangkau: tepat sesudah preset, sebelum rincian hasil.
    if (hasSnapshot) {
        NeoButton(
            text = L10n.s(R.string.app_pulihkan_semua_ke_awal_b7779f),
            icon = OptIcons.Undo,
            fill = OptRed,
            textColor = OnRed,
            enabled = busy == null && ready,
        ) { onRestore() }
    } else {
        // Belum ada snapshot: teks penjelas, bukan tombol mati
        // setinggi 52dp yang tidak bisa diketuk.
        Text(
            L10n.s(R.string.app_belum_ada_yang_diubah_75f258),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
    if (hasSnapshot) {
        Text(
            if (ready) {
                L10n.s(R.string.app_nilai_asal_tersimpan_tercatat_9de0d9)
            } else {
                L10n.s(R.string.app_pulihkan_butuh_shizuku_siap_9de283)
            },
            color = Muted, fontSize = OptType.secondary, lineHeight = 20.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
    Spacer(Modifier.height(OptSpace.md))

    ResultsCard(busy = busy, results = results, announce = false)

    // Diagnosis baterai & Doze baca-saja (v0.8): terlipat di dasar agar
    // Beranda tetap layar sekilas; dimuat atas ketukan, bukan otomatis,
    // agar membuka Beranda tidak menjalankan dumpsys.
    val diagScope = rememberCoroutineScope()
    var diagnosis by remember { mutableStateOf<BatteryDiag.Diagnosis?>(null) }
    var diagBusy by remember { mutableStateOf(false) }
    var diagOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = L10n.s(R.string.app_diagnosis_baterai_doze_5a5e43),
        icon = OptIcons.Activity,
        expanded = diagOpen,
        onToggle = { diagOpen = !diagOpen },
    ) {
        NeoCard {
            Text(
                L10n.s(R.string.app_diagnosis_baca_saja_tidak_f3fd74),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            )
            val diag = diagnosis
            if (diag != null) {
                Spacer(Modifier.height(OptSpace.sm))
                Text(
                    diag.lines.joinToString("\n") { "${it.first}: ${it.second}" },
                    fontSize = OptType.body, lineHeight = 18.sp,
                )
                if (!diag.dozeReadable) {
                    Text(
                        L10n.s(R.string.app_bagian_doze_butuh_shizuku_626dad),
                        color = Muted, fontSize = OptType.secondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(
                text = when {
                    diagBusy -> L10n.s(R.string.app_memuat_diagnosis_6a8a59)
                    diag == null -> L10n.s(R.string.app_muat_diagnosis_83fc33)
                    else -> L10n.s(R.string.app_muat_ulang_diagnosis_2cfbbb)
                },
                icon = OptIcons.Activity,
                fill = CardSurface,
                enabled = !diagBusy && busy == null,
            ) {
                diagBusy = true
                diagScope.launch {
                    diagnosis = runCatching { BatteryDiag.load(context) }.getOrNull()
                    diagBusy = false
                }
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))

    // Laporan kesehatan baca-saja (v1.0.0): wakelock/alarm/job
    // teratas per aplikasi. Dimuat atas ketukan, pola dumpsys tidak
    // dikenali = jujur kosong + contoh mentah, bukan angka karangan.
    var health by remember { mutableStateOf<HealthReport.Report?>(null) }
    var healthBusy by remember { mutableStateOf(false) }
    var healthOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = L10n.s(R.string.app_laporan_kesehatan_wakelock_alarm_1aedac),
        icon = OptIcons.HeartPulse,
        expanded = healthOpen,
        onToggle = { healthOpen = !healthOpen },
    ) {
        NeoCard {
            Text(
                L10n.s(R.string.app_baca_saja_siapa_menahan_409e1f),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            )
            val report = health
            if (report != null && !report.shizukuReady) {
                Text(
                    L10n.s(R.string.app_shizuku_belum_siap_laporan_466c20),
                    color = ErrorText, fontSize = OptType.secondary, lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            report?.sections?.forEach { section ->
                Spacer(Modifier.height(OptSpace.lg))
                NeoDivider()
                Spacer(Modifier.height(OptSpace.lg))
                Text(section.title, fontWeight = FontWeight.Bold, fontSize = OptType.bodyLarge)
                Text(
                    section.explanation,
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                when {
                    !section.readable -> Text(
                        L10n.s(R.string.app_tidak_terbaca_di_hp_d693ac),
                        color = Muted, fontSize = OptType.secondary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    section.hits.isEmpty() -> Text(
                        section.rawExcerpt
                            ?: L10n.s(R.string.app_tidak_ada_temuan_terbaca_93a81e),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    else -> {
                        section.hits.forEach { hit ->
                            Text(
                                "• ${hit.pkg} — ${hit.count}x" +
                                    (hit.example?.let { " ($it)" } ?: ""),
                                fontSize = OptType.secondary, lineHeight = 18.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (section.truncated) {
                            Text(
                                L10n.s(R.string.app_output_dumpsys_terpotong_batas_f0c57c),
                                color = Muted, fontSize = OptType.secondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(
                text = when {
                    healthBusy -> L10n.s(R.string.app_memuat_laporan_a3c7e0)
                    health == null -> L10n.s(R.string.app_muat_laporan_kesehatan_dc7745)
                    else -> L10n.s(R.string.app_muat_ulang_laporan_c1911e)
                },
                icon = OptIcons.HeartPulse,
                fill = CardSurface,
                enabled = !healthBusy && busy == null,
            ) {
                healthBusy = true
                diagScope.launch {
                    health = runCatching { HealthReport.load(context) }.getOrNull()
                    healthBusy = false
                }
            }
            Spacer(Modifier.height(OptSpace.sm))
            NeoButton(
                L10n.s(R.string.app_batasi_aplikasi_di_tab_791af3),
                icon = OptIcons.Grid,
                fill = CardSurface,
                enabled = busy == null,
            ) { onGoApps() }
        }
    }
}


@Composable
private fun PresetButton(
    label: String,
    icon: String,
    modifier: Modifier,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val hard = p.hardShadow && active && enabled
    Box(
        modifier = modifier.padding(
            end = if (hard) 3.dp else 0.dp,
            bottom = if (hard) 3.dp else 0.dp,
        )
    ) {
        if (hard) {
            Box(
                Modifier
                    .matchParentSize()
                    .offset(x = 3.dp, y = 3.dp)
                    .clip(RoundedCornerShape(OptRadius.control))
                    .background(p.ink)
                    .clearAndSetSemantics { }
            )
        }
        val spoken = if (active) L10n.s(R.string.app_preset_aktif_d5a122, label) else L10n.s(R.string.app_preset_5ca647, label)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp).fillMaxHeight()
                .then(
                    if (hard) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = if (active) 4.dp else 2.dp,
                            shape = RoundedCornerShape(OptRadius.control),
                            clip = false,
                            ambientColor = p.ink.copy(alpha = 0.10f),
                            spotColor = p.ink.copy(alpha = 0.16f),
                        )
                    }
                )
                .clip(RoundedCornerShape(OptRadius.control))
                .background(
                    when {
                        active && enabled -> p.accent
                        active -> p.disabledFill
                        enabled -> p.card
                        else -> p.disabledFillSoft
                    }
                )
                .border(
                    if (enabled) 1.5.dp else 1.dp,
                    if (enabled) p.lineStrong else p.line,
                    RoundedCornerShape(OptRadius.control),
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = spoken
                }
                .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                    onClick()
                }
                .padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FaIcon(
                    icon,
                    contentDescription = null,
                    tint = when {
                        !enabled -> p.disabledText
                        active -> p.onAccent
                        else -> p.ink
                    },
                    modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = OptType.secondary,
                    lineHeight = 17.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = when {
                        !enabled -> p.disabledText
                        active -> p.onAccent
                        else -> p.ink
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Centang badge sudut: label tetap di tengah, tidak
            // bergeser saat preset menjadi aktif.
            if (active) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(p.card)
                        .border(1.5.dp, p.lineStrong, CircleShape)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    FaIcon(
                        OptIcons.Check, contentDescription = null,
                        tint = p.ink, modifier = Modifier.size(13.dp),
                        size = 13.dp,
                    )
                }
            }
        }
    }
}

/** Baris pratinjau preset: nama perubahan, nilai kini -> nilai preset. */
@Composable
private fun PresetPreviewRow(name: String, now: String, target: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, fontSize = OptType.title, modifier = Modifier.weight(1f), maxLines = 2)
        Text(now, color = Muted, fontSize = OptType.body)
        Text("  →  ", color = Muted, fontSize = OptType.body)
        Text(target, fontSize = OptType.body, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ResultsCard(
    busy: String?,
    results: List<Optimizer.TweakResult>,
    announce: Boolean = true,
) {
    if (busy != null) {
        NeoCard(
            fill = OptBlue, emphasis = true,
            modifier = if (announce) Modifier.liveResults() else Modifier,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NeoSpinner()
                Spacer(Modifier.width(OptSpace.md))
                Text(
                    L10n.s(R.string.app_sedang_menjalankan_ada6fc, busy),
                    fontWeight = FontWeight.SemiBold, fontSize = OptType.title,
                    lineHeight = 20.sp,
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        return
    }
    if (results.isEmpty()) return
    val counted = remember(results) { results.filter { !it.info } }
    val allOk = counted.isNotEmpty() && counted.all { it.success }
    val infoOnly = counted.isEmpty()
    NeoCard(
        fill = when { infoOnly -> OptBlue; allOk -> SuccessFill; else -> ErrorFill },
        emphasis = true,
        modifier = if (announce) Modifier.liveResults() else Modifier,
    ) {
        NeoSubTitle(OptIcons.Check, L10n.s(R.string.app_hasil_terakhir_d9280d))
        results.forEach { r ->
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                FaIcon(
                    when {
                        r.info -> OptIcons.Info
                        r.success -> OptIcons.Check
                        else -> OptIcons.Warning
                    },
                    contentDescription = when {
                        r.info -> L10n.s(R.string.app_info_4059b0)
                        r.success -> L10n.s(R.string.app_berhasil_f79610)
                        else -> L10n.s(R.string.app_gagal_3089a9)
                    },
                    tint = Ink,
                    size = 18.dp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.width(OptSpace.sm))
                Text(
                    "${r.name} — ${r.detail}",
                    fontSize = OptType.body, lineHeight = 18.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))
}

// ---------------- Optimasi ----------------

@Composable
private fun OptimasiTab(
    scrollState: ScrollState,
    ready: Boolean,
    current: Optimizer.CurrentState?,
    busy: String?,
    otherBusy: String? = null,
    results: List<Optimizer.TweakResult>,
    onAnim: (String) -> Unit,
    onPowerSaver: (Boolean) -> Unit,
    onAdaptive: (Boolean) -> Unit,
    onTrim: () -> Unit,
    onDexopt: () -> Unit,
    onAfterAction: () -> Unit,
    onNetBusy: (String?) -> Unit,
) {
    // Chip lompat seksi: posisi tiap judul seksi dicatat dari layout
    // (scrollState.value + posisi jendela = koordinat konten yang
    // tetap, berapa pun posisi scroll saat dicatat).
    val scope = rememberCoroutineScope()
    var sectionY by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    fun capture(key: String): Modifier = Modifier.onGloballyPositioned { coords ->
        val y = scrollState.value + coords.positionInWindow().y.toInt()
        if (sectionY[key] != y) sectionY = sectionY + (key to y)
    }
    fun jumpTo(key: String) {
        val target = sectionY[key] ?: return
        val origin = sectionY["chip"] ?: return
        scope.launch { scrollState.animateScrollTo(maxOf(0, target - origin)) }
    }

    if (!ready) {
        NeoBanner(
            L10n.s(R.string.app_hanya_bisa_dilihat_lihat_efca5f),
        )
        Spacer(Modifier.height(OptSpace.md))
    }

    val anyBusy = busy ?: otherBusy
    // Hasil di atas: terlihat tanpa scroll ke ujung daftar panjang.
    ResultsCard(busy = anyBusy, results = results, announce = false)

    NeoChipScrollRow(fadeColor = Paper, modifier = capture("chip")) {
        listOf(
            Triple("kelancaran", L10n.s(R.string.app_kelancaran_4bdc76), OptIcons.Gauge),
            Triple("baterai", L10n.s(R.string.batt_baterai_a162f9), OptIcons.Battery),
            Triple("jaringan", L10n.s(R.string.app_jaringan_8bc2eb), OptIcons.Globe),
            Triple("tampilan", L10n.s(R.string.app_tampilan_de504c), OptIcons.Display),
            Triple("kenyamanan", L10n.s(R.string.app_kenyamanan_a3686c), OptIcons.Sun),
        ).forEach { (key, label, icon) ->
            NeoChip(label = label, icon = icon) { jumpTo(key) }
        }
    }
    Spacer(Modifier.height(OptSpace.xl))

    NeoSectionTitle(L10n.s(R.string.app_kelancaran_2c9140), modifier = capture("kelancaran"), icon = OptIcons.Gauge)
    Spacer(Modifier.height(OptSpace.sm))
    NeoCard {
        NeoSubTitle(OptIcons.Gauge, L10n.s(R.string.app_skala_animasi_7f52dd))
        Text(
            L10n.s(R.string.app_jendela_transisi_animator_sekaligus_539231, current?.animationScale ?: L10n.s(R.string.misc_bawaan_1_0_743992)),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("0" to L10n.s(R.string.app_0_mati_d0dc95), "0.5" to "0.5x", "1" to "1x").forEach { (value, label) ->
                val isCurrent = current?.animationScale?.toFloatOrNull() == value.toFloatOrNull()
                NeoChip(
                    label = label,
                    selected = isCurrent,
                    enabled = ready && anyBusy == null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { onAnim(value) }
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        NeoSubTitle(OptIcons.Layers, L10n.s(R.string.app_optimasi_aplikasi_art_d0e8af))
        Text(
            L10n.s(R.string.app_kompilasi_ulang_semua_aplikasi_bdc66a),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        NeoButton(L10n.s(R.string.app_jalankan_optimasi_art_d58777), enabled = ready && anyBusy == null, icon = OptIcons.Layers) { onDexopt() }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        NeoSubTitle(OptIcons.Trash, L10n.s(R.string.app_pangkas_cache_170620))
        Text(
            L10n.s(R.string.app_bersihkan_cache_semua_aplikasi_b91d0e),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(OptSpace.md))
        var showTrimConfirm by remember { mutableStateOf(false) }
        NeoButton(L10n.s(R.string.app_bersihkan_cache_36aaa8), fill = CardSurface, enabled = ready && anyBusy == null, icon = OptIcons.Trash)  {
            showTrimConfirm = true
        }
        if (showTrimConfirm) {
            NeoDialog(
                onDismissRequest = { showTrimConfirm = false },
                title = { Text(L10n.s(R.string.app_bersihkan_cache_semua_aplikasi_c7cbf9)) },
                text = {
                    Text(
                        L10n.s(R.string.app_cache_semua_aplikasi_dibersihkan_e0de65),
                    )
                },
                confirmButton = {
                    NeoDialogButton(
                        primary = true, danger = true,
                        onClick = {
                            showTrimConfirm = false
                            onTrim()
                        },
                    ) { Text(L10n.s(R.string.app_ya_bersihkan_163e9a)) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showTrimConfirm = false }) {
                        Text(L10n.s(R.string.app_batal_fa7c8f))
                    }
                },
            )
        }
    }
    Spacer(Modifier.height(OptSpace.xl))

    NeoSectionTitle(L10n.s(R.string.app_baterai_f89e3a), modifier = capture("baterai"), icon = OptIcons.Battery)
    Spacer(Modifier.height(OptSpace.sm))
    NeoCard {
        NeoToggleRow(
            icon = OptIcons.Battery,
            title = L10n.s(R.string.app_penghemat_baterai_dfdec5),
            desc = L10n.s(R.string.app_mode_hemat_daya_sistem_2b787f),
            on = current?.powerSaverOn,
            enabled = ready && anyBusy == null,
        ) { onPowerSaver(it) }
        Spacer(Modifier.height(OptSpace.sm))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.sm))
        NeoToggleRow(
            icon = OptIcons.Moon,
            title = L10n.s(R.string.app_baterai_adaptif_4568bd),
            desc = L10n.s(R.string.app_android_membatasi_aplikasi_yang_ed470f),
            on = current?.adaptiveBatteryOn,
            enabled = ready && anyBusy == null,
        ) { onAdaptive(it) }
    }

    NetDisplaySection(
        ready = ready,
        externalBusy = anyBusy,
        onAfterAction = onAfterAction,
        onBusyChange = onNetBusy,
        jaringanModifier = capture("jaringan"),
        tampilanModifier = capture("tampilan"),
    )

    ComfortSection(
        ready = ready,
        externalBusy = anyBusy,
        onAfterAction = onAfterAction,
        onBusyChange = onNetBusy,
        modifier = capture("kenyamanan"),
    )
}


// ---------------- Log ----------------

@Composable
private fun LogTab(
    ready: Boolean,
    onAfterAction: () -> Unit,
    logLines: List<String>,
    execLines: List<String>,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit,
    onCopyCrash: () -> Unit,
    hasCrash: Boolean,
    onDeleteCrash: () -> Unit = {},
) {
    val anyLog = logLines.isNotEmpty() || execLines.isNotEmpty()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- Ekspor log ke file (v0.5) ----
    var pendingExport by remember { mutableStateOf<String?>(null) }
    // Cadangan pending ekspor di cache: bila proses dibuat ulang saat
    // pemilih berkas terbuka, teks ekspor tidak hilang. Dihapus
    // sesudah tertulis/gagal, dan dibersihkan berkala saat aplikasi
    // dibuka (OptApplication).
    fun pendingLogFile() = File(context.cacheDir, "log-pending.txt")
    // Aksi log yang menunggu pratinjau+peringatan: simpan/bagikan/salin.
    var pendingLogAction by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showDeleteCrashConfirm by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingExport
        pendingExport = null
        // Baca cadangan + tulis tujuan di IO, bukan di callback main.
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val body = text
                        ?: runCatching { pendingLogFile().readText() }.getOrNull()
                    if (uri != null && body != null) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)
                                ?.use { it.write(body.toByteArray()) }
                        }
                    }
                } finally {
                    runCatching { pendingLogFile().delete() }
                }
            }
        }
    }
    fun exportFileName(): String =
        "optmobileku-log-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".txt"

    /** Bagikan teks pratinjau yang sudah diperiksa user (tidak dibangun ulang). */
    fun shareLogFile(text: String) {
        scope.launch {
            val intent = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    // Ekspor lama tidak menumpuk di cache: hapus sebelum menulis baru.
                    dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                    val f = File(dir, exportFileName())
                    f.writeText(text)
                    val uri = FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", f,
                    )
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, f.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }.getOrNull()
            }
            intent?.let {
                runCatching { context.startActivity(Intent.createChooser(it, L10n.s(R.string.app_bagikan_log_c5439e))) }
            }
        }
    }

    // ---- Ringkasan hitungan (v0.5) ----
    val (okCount, failCount) = remember(logLines) {
        logLines.count { it.contains("✓") } to logLines.count { it.contains("GAGAL") || it.contains("FAILED") }
    }

    var logSegment by rememberSaveable { mutableStateOf(0) } // 0 perubahan, 1 eksekusi, 2 jurnal
    var logFilter by rememberSaveable { mutableStateOf(0) } // 0 semua, 1 berhasil, 2 gagal
    // Pasangan (indeks asal, baris): key LazyColumn stabil walau baris
    // kembar, dan filter/balik arah tidak dihitung tiap recomposition.
    val shownChanges = remember(logLines, logFilter) {
        logLines.withIndex().reversed().filter { (_, line) ->
            when (logFilter) {
                1 -> line.contains("✓")
                2 -> line.contains("GAGAL") || line.contains("FAILED")
                else -> true
            }
        }
    }
    // Entri eksekusi dikelompokkan per perintah (baris "[waktu] $ ..."
    // membuka entri), entri terbaru di atas, baris di dalam entri
    // tetap urutan aslinya — bukan dibalik per baris.
    val shownExec = remember(execLines) {
        val entries = mutableListOf<MutableList<String>>()
        execLines.forEach { line ->
            if (line.startsWith("[") && line.contains("] $ ") || entries.isEmpty()) {
                entries.add(mutableListOf(line))
            } else {
                entries.last().add(line)
            }
        }
        // Indeks asal sebagai key: baris pertama entri bisa kembar
        // (perintah sama dua kali semenit) dan key duplikat = crash.
        entries.withIndex().reversed()
    }

    // LazyColumn: log ratusan baris tidak dikomposisi sekaligus, dan
    // tombol aksi berada di atas (tidak terkubur sesudah seluruh log).
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            NeoSectionTitle(L10n.s(R.string.app_log_ce0be7), icon = OptIcons.Log)
        }
        if (hasCrash) {
            item {
                NeoCard(fill = ErrorFill, emphasis = true) {
                    Text(
                        L10n.s(R.string.app_ada_log_crash_terakhir_39c6f2),
                        fontWeight = FontWeight.Bold, fontSize = OptType.title,
                    )
                    Text(
                        L10n.s(R.string.app_salin_untuk_diagnosis_isinya_0108d4),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(OptSpace.md))
                    NeoButton(L10n.s(R.string.app_salin_log_crash_terakhir_385961), fill = OptRed, icon = OptIcons.Copy) {
                        onCopyCrash()
                    }
                    Spacer(Modifier.height(OptSpace.sm))
                    NeoButton(L10n.s(R.string.ui_delete_crash), fill = CardSurface, icon = OptIcons.Trash)  {
                        showDeleteCrashConfirm = true
                    }
                }
            }
        }
        item {
            // Ringkasan satu baris: log-nya yang bintang, bukan kartu angka.
            Text(
                L10n.s(R.string.ui_log_summary, okCount, failCount, logLines.size + execLines.size),
                fontWeight = FontWeight.Bold, fontSize = OptType.body, lineHeight = 20.sp,
                modifier = Modifier.liveResults(),
            )
        }
        item {
            // Chrome ramping: ekspor satu baris 3 tujuan sama tinggi
            // + hapus sebagai tombol ikon; log jadi bintang lagi.
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NeoButton(L10n.s(R.string.app_simpan_ke_berkas_e8542a), fill = OptYellow, enabled = anyLog, modifier = Modifier.weight(1f).fillMaxHeight(), icon = OptIcons.Save) {
                    pendingLogAction = "simpan"
                }
                NeoButton(L10n.s(R.string.app_bagikan_8972d1), fill = CardSurface, enabled = anyLog, modifier = Modifier.weight(1f).fillMaxHeight(), icon = OptIcons.Share) {
                    pendingLogAction = "bagikan"
                }
                NeoButton(L10n.s(R.string.app_salin_cb8b8e), fill = CardSurface, enabled = anyLog, modifier = Modifier.weight(1f).fillMaxHeight(), icon = OptIcons.Copy) {
                    pendingLogAction = "salin"
                }
                NeoIconButton(
                    icon = OptIcons.Trash,
                    contentDescription = L10n.s(R.string.app_hapus_log_b3003a),
                    enabled = anyLog,
                ) { showClearConfirm = true }
            }
        }
        item {
            NeoSegmented(
                options = listOf(L10n.s(R.string.app_perubahan_19f568), L10n.s(R.string.app_eksekusi_0b51f8), L10n.s(R.string.app_jurnal_f143f9)),
                selected = logSegment,
            ) { logSegment = it }
        }
        if (logSegment == 2) {
            item {
                JournalSection(ready = ready, onAfterAction = onAfterAction)
            }
        } else if (logSegment == 0) {
            item {
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(L10n.s(R.string.app_semua_830cea), L10n.s(R.string.app_berhasil_f79610), L10n.s(R.string.app_gagal_3089a9)).forEachIndexed { i, label ->
                        NeoChip(
                            label = label,
                            selected = logFilter == i,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) { logFilter = i }
                    }
                }
            }
            if (shownChanges.isEmpty()) {
                item {
                    NeoEmptyState(
                        icon = OptIcons.Log,
                        title = if (logLines.isEmpty()) L10n.s(R.string.app_belum_ada_perubahan_tercatat_3dc98b) else L10n.s(R.string.app_tidak_ada_catatan_pada_5284fa),
                        desc = if (logLines.isEmpty()) {
                            L10n.s(R.string.app_jalankan_preset_di_beranda_ca006b)
                        } else {
                            L10n.s(R.string.app_coba_filter_semua_untuk_509266)
                        },
                    )
                }
            } else {
                items(shownChanges, key = { it.index }) { (_, line) ->
                    Column {
                        SelectionContainer {
                            Text(
                                line, fontSize = 12.5.sp, lineHeight = 17.sp,
                                fontFamily = FontFamily.Monospace,
                                color = when {
                                    line.contains("GAGAL") || line.contains("FAILED") -> ErrorText
                                    else -> Ink
                                },
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        } else {
            if (execLines.isEmpty()) {
                item {
                    NeoEmptyState(
                        icon = OptIcons.Terminal,
                        title = L10n.s(R.string.app_belum_ada_eksekusi_tercatat_e6e98a),
                        desc = L10n.s(R.string.app_perintah_dari_tab_terminal_f288fe),
                    )
                }
            } else {
                items(shownExec, key = { it.index }) { (_, entry) ->
                    NeoCard {
                        SelectionContainer {
                            Column {
                                entry.forEach { line ->
                                    Text(
                                        line,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = when {
                                            line.contains("exit=0") -> Ink
                                            line.contains("exit=") -> ErrorText
                                            else -> Ink
                                        },
                                        fontWeight = if (line.contains("] $ ")) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }

    if (showDeleteCrashConfirm) {
        NeoDialog(
            onDismissRequest = { showDeleteCrashConfirm = false },
            title = { Text(L10n.s(R.string.ui_delete_crash)) },
            text = { Text(L10n.s(R.string.ui_delete_crash_confirm)) },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    showDeleteCrashConfirm = false
                    onDeleteCrash()
                }) { Text(L10n.s(R.string.app_ya_hapus_84d25c), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { showDeleteCrashConfirm = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
    if (showClearConfirm) {
        NeoDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(L10n.s(R.string.app_hapus_semua_log_429ef5)) },
            text = {
                Text(
                    L10n.s(R.string.app_log_perubahan_dan_log_edf02c) + "\n\n" + L10n.s(R.string.ui_clear_log_scope)
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    showClearConfirm = false
                    onClearLog()
                }) { Text(L10n.s(R.string.app_ya_hapus_84d25c), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { showClearConfirm = false }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    // Pratinjau + peringatan sebelum log keluar dari aplikasi.
    val logAction = pendingLogAction
    var showAllPreview by remember(logAction) { mutableStateOf(false) }
    if (logAction != null) {
        // Pratinjau dibangun di IO (baca+redaksi kedua log), bukan
        // sinkron di main saat dialog dibuka. Konfirmasi menunggu
        // pratinjau siap agar user benar-benar memeriksanya dulu.
        var preview by remember(logAction, logLines, execLines) {
            mutableStateOf<String?>(null)
        }
        LaunchedEffect(logAction, logLines, execLines) {
            preview = withContext(Dispatchers.IO) { OptStore.buildExportText(context) }
        }
        val previewText = preview
        NeoDialog(
            onDismissRequest = { pendingLogAction = null },
            title = { Text(L10n.s(R.string.app_periksa_log_sebelum_keluar_884244)) },
            text = {
                Column {
                    Text(
                        L10n.s(R.string.app_log_berisi_perintah_shell_bcea1d, when (logAction) {
                                "simpan" -> L10n.s(R.string.ui_log_before_save)
                                "bagikan" -> L10n.s(R.string.ui_log_before_share)
                                else -> L10n.s(R.string.ui_log_before_copy)
                            }),
                        fontSize = OptType.body, lineHeight = 18.sp,
                    )
                    if (previewText != null && previewText.length > 3000 && !showAllPreview) {
                        Spacer(Modifier.height(OptSpace.sm))
                        NeoChip(
                            label = L10n.s(R.string.app_lihat_semua_karakter_4dc194, previewText.length),
                        ) { showAllPreview = true }
                    }
                    Spacer(Modifier.height(OptSpace.sm))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(OptRadius.iconBox))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                when {
                                    previewText == null -> L10n.s(R.string.app_menyiapkan_pratinjau_ad0633)
                                    showAllPreview || previewText.length <= 3000 ->
                                        previewText
                                    else -> previewText.take(3000) +
                                        L10n.s(R.string.app_pratinjau_dipotong_total_karakter_6c1480, previewText.length)
                                },
                                color = ConsoleFg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp, lineHeight = 17.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(
                        primary = true,
                        enabled = previewText != null,
                        onClick = {
                            val text = previewText
                            if (text != null) {
                            pendingLogAction = null
                            when (logAction) {
                                "simpan" -> {
                                    pendingExport = text
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            runCatching { pendingLogFile().writeText(text) }
                                        }
                                        saveLauncher.launch(exportFileName())
                                    }
                                }
                                "bagikan" -> shareLogFile(text)
                                else -> onCopyLog()
                            }
                            }
                        },
                    ) {
                    Text(
                        when (logAction) {
                            "simpan" -> L10n.s(R.string.app_ya_simpan_471210)
                            "bagikan" -> L10n.s(R.string.app_ya_bagikan_8713a5)
                            else -> L10n.s(R.string.app_ya_salin_d27975)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingLogAction = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
}

// ---------------- Info ----------------

@Composable
private fun InfoTab(
    ready: Boolean,
    onAfterImport: () -> Unit = {},
    onCopySnapshot: () -> Unit = {},
    onOpenShizuku: () -> Boolean = { false },
) {
    val context = LocalContext.current
    var openSection by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(key: String) {
        openSection = if (openSection == key) null else key
    }

    var guideExpanded by rememberSaveable { mutableStateOf(false) }
    // Satu tingkat judul: Panduan Shizuku, Update, Panduan — tanpa
    // judul induk ganda di atasnya.
    NeoSectionTitle(L10n.s(R.string.app_panduan_shizuku_923b03), icon = OptIcons.Book)
    Spacer(Modifier.height(OptSpace.sm))
    NeoCard(fill = SelectedFill) {
        Text(
            if (ready) L10n.s(R.string.app_statusmu_shizuku_siap_optimasi_415bbe)
            else L10n.s(R.string.app_statusmu_shizuku_belum_jalan_a095bf),
            fontWeight = FontWeight.Bold, fontSize = OptType.title, lineHeight = 20.sp,
        )
        Text(
            L10n.s(R.string.app_prasyarat_aplikasi_shizuku_terpasang_9143f4),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (ready) {
            Spacer(Modifier.height(OptSpace.sm))
            NeoChip(
                label = if (guideExpanded) L10n.s(R.string.app_tutup_panduan_v130) else L10n.s(R.string.app_lihat_panduan_b6ccbd),
                icon = OptIcons.Book,
            ) { guideExpanded = !guideExpanded }
        }
        if (!ready || guideExpanded) {
        Spacer(Modifier.height(OptSpace.md))
        val steps = listOf(
            L10n.s(R.string.app_pasang_aplikasi_shizuku_play_3f7c1a),
            L10n.s(R.string.app_aktifkan_opsi_pengembang_pengaturan_662863),
            L10n.s(R.string.app_di_opsi_pengembang_nyalakan_4d493a),
            L10n.s(R.string.app_buka_shizuku_start_via_91bcef),
            L10n.s(R.string.app_ketuk_start_di_shizuku_771152),
            L10n.s(R.string.app_kembali_ke_opt_mobileku_e7a04d),
            L10n.s(R.string.app_bila_shizuku_sering_mati_9321ff),
        )
        steps.forEachIndexed { i, step ->
            Row {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(OptYellow)
                        .border(1.dp, LineStrong, CircleShape)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        color = OnAccent, fontWeight = FontWeight.Bold, fontSize = OptType.body,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    step, fontSize = OptType.body, lineHeight = 19.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp),
                )
            }
            if (i < steps.lastIndex) Spacer(Modifier.height(10.dp))
        }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoBanner(
            L10n.s(R.string.app_tiap_restart_hp_shizuku_2e44e9),
            dot = null,
        )
        Spacer(Modifier.height(OptSpace.md))
        var openShizukuFailed by remember { mutableStateOf(false) }
        NeoButton(L10n.s(R.string.app_buka_shizuku_dec0f5), fill = OptYellow, icon = OptIcons.Rocket)  {
            openShizukuFailed = !onOpenShizuku()
        }
        if (openShizukuFailed) {
            Text(
                L10n.s(R.string.app_aplikasi_shizuku_tidak_bisa_c5be7c),
                color = ErrorText, fontSize = OptType.body, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).liveResults(),
            )
        }
        Spacer(Modifier.height(OptSpace.sm))
        NeoButton(L10n.s(R.string.app_buka_pengaturan_android_f97df2), fill = CardSurface, icon = OptIcons.Gear)  {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    Spacer(Modifier.height(OptSpace.xl))

    // Kartu Update: cek manual via browser + pemeriksa APK unduhan.
    // Aplikasi tetap tanpa izin INTERNET; yang online browser pilihan
    // pengguna atas ketukan sadar.
    NeoSectionTitle(L10n.s(R.string.update_title), icon = OptIcons.Download)
    Spacer(Modifier.height(OptSpace.sm))
    UpdateCard()
    Spacer(Modifier.height(OptSpace.xl))
    NeoSectionTitle(L10n.s(R.string.ui_info_guide), icon = OptIcons.Book)
    Spacer(Modifier.height(OptSpace.md))

    // Sisanya terlipat: satu lipatan terbuka sekali waktu.
    DeviceMatrixSection(
        ready = ready,
        expanded = openSection == "kemampuan",
        onToggle = { toggle("kemampuan") },
    )
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_catatan_per_merek_9a42d2), icon = OptIcons.Info, expanded = openSection == "merek", onToggle = { toggle("merek") }) {
        NeoCard {
            val brands = listOf(
                Triple("transsion", L10n.s(R.string.app_infinix_tecno_itel_xos_0929f5),
                    L10n.s(R.string.app_pengaturan_sistem_opsi_pengembang_129905)),
                Triple("xiaomi", L10n.s(R.string.app_xiaomi_redmi_poco_hyperos_2cde26),
                    L10n.s(R.string.app_selain_debugging_nirkabel_sebagian_41b2e9)),
                Triple("samsung", L10n.s(R.string.app_samsung_one_ui_belum_649d65),
                    L10n.s(R.string.app_opsi_pengembang_wireless_debugging_21e0ca)),
                Triple("oppo", L10n.s(R.string.app_oppo_realme_oneplus_coloros_cb902e),
                    L10n.s(R.string.app_opsi_pengembang_wireless_debugging_70db30)),
                Triple("vivo", L10n.s(R.string.app_vivo_iqoo_funtouch_originos_b9b5b6),
                    L10n.s(R.string.app_opsi_pengembang_wireless_debugging_01756e)),
                Triple("pixel", L10n.s(R.string.app_pixel_aosp_belum_teruji_e3eab7),
                    L10n.s(R.string.app_jalur_standar_langkah_umum_96f4b1)),
            )
            // Merek HP ini terdeteksi dari MANUFACTURER/BRAND dan
            // catatannya ditaruh paling atas; merek lain tetap ada
            // di bawahnya dengan label belum teruji.
            val deviceGroup = HiddenScanner.deviceVendorGroup()
            val orderedBrands = brands.sortedByDescending { it.first == deviceGroup }
            if (deviceGroup != null) {
                Text(
                    L10n.s(R.string.app_merek_hp_ini_terdeteksi_4dd1bc, Build.MANUFACTURER, Build.MODEL),
                    fontWeight = FontWeight.Bold, fontSize = OptType.body, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(OptSpace.md))
                NeoDivider()
                Spacer(Modifier.height(OptSpace.md))
            }
            orderedBrands.forEachIndexed { i, (group, name, body) ->
                Text(
                    if (group == deviceGroup) L10n.s(R.string.app_hp_ini_281faf, name) else name,
                    fontWeight = FontWeight.Bold, fontSize = OptType.body, lineHeight = 18.sp,
                )
                Text(
                    body, color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (i < orderedBrands.lastIndex) {
                    Spacer(Modifier.height(OptSpace.md))
                    NeoDivider()
                    Spacer(Modifier.height(OptSpace.md))
                }
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_cakupan_prasyarat_07cd2a), icon = OptIcons.Shield, expanded = openSection == "cakupan", onToggle = { toggle("cakupan") }) {
        NeoCard {
            Text(
                L10n.s(R.string.app_hanya_profil_utama_daftar_975141),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_tab_rahasia_88e881), icon = OptIcons.EyeOff, expanded = openSection == "rahasia", onToggle = { toggle("rahasia") }) {
        NeoCard {
            Text(
                L10n.s(R.string.app_tab_rahasia_di_menu_cfe1ad),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_tile_quick_settings_f761b6), icon = OptIcons.Grid, expanded = openSection == "tile", onToggle = { toggle("tile") }) {
        NeoCard {
            Text(
                L10n.s(R.string.app_ganti_preset_tanpa_membuka_6a810b),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_pengingat_sesudah_restart_ca72a1), icon = OptIcons.Bell, expanded = openSection == "restart", onToggle = { toggle("restart") }) {
        NeoCard {
            var reminderOn by remember {
                mutableStateOf(OptStore.isBootReminderEnabled(context))
            }
            var notifGranted by remember {
                mutableStateOf(
                    android.os.Build.VERSION.SDK_INT < 33 ||
                        androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.POST_NOTIFICATIONS,
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                )
            }
            val notifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted -> notifGranted = granted }
            NeoToggleRow(
                icon = OptIcons.Bell,
                title = L10n.s(R.string.app_pengingat_sesudah_restart_a1d702),
                desc = L10n.s(R.string.app_shizuku_tanpa_root_mati_2aa87c),
                on = reminderOn,
                enabled = true,
            ) { on ->
                    reminderOn = on
                    OptStore.setBootReminderEnabled(context, on)
                    if (on && android.os.Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                        notifLauncher.launch(
                            android.Manifest.permission.POST_NOTIFICATIONS,
                        )
                    }
            }
            if (reminderOn && android.os.Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                Spacer(Modifier.height(OptSpace.md))
                Text(
                    L10n.s(R.string.app_izin_notifikasi_belum_diberikan_68b8ef),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(OptSpace.sm))
                NeoButton(L10n.s(R.string.app_izinkan_notifikasi_pengingat_96e7c5), fill = CardSurface, icon = OptIcons.Bell)  {
                    notifLauncher.launch(
                        android.Manifest.permission.POST_NOTIFICATIONS,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_snapshot_cadangan_8922bf), icon = OptIcons.Save, expanded = openSection == "cadangan", onToggle = { toggle("cadangan") }) {
        BackupCard(onAfterImport = onAfterImport)
        Spacer(Modifier.height(OptSpace.md))
        NeoCard {
            Text(
                L10n.s(R.string.app_salin_catatan_nilai_asal_0e6397),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(L10n.s(R.string.app_salin_snapshot_json_faa19e), fill = CardSurface, icon = OptIcons.Copy)  {
                onCopySnapshot()
            }
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_batas_jujur_934d0f), icon = OptIcons.Warning, expanded = openSection == "batas", onToggle = { toggle("batas") }) {
        NeoCard {
            Text(
                L10n.s(R.string.app_shizuku_hak_shell_adb_608ac4),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(OptSpace.md))
    NeoAccordion(title = L10n.s(R.string.app_riwayat_versi_8bd526), icon = OptIcons.History, expanded = openSection == "riwayat", onToggle = { toggle("riwayat") }) {
        NeoCard {
            Text(
                L10n.s(R.string.app_v0_1_fondasi_shizuku_22402d)
                    .lines().reversed().joinToString("\n"),
                fontSize = OptType.body, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(OptSpace.xl))
    Text(
        L10n.s(R.string.app_opt_mobileku_v_tanpa_e28fc1, BuildConfig.VERSION_NAME),
        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        L10n.s(R.string.app_atribusi_font_awesome_v130),
        color = Muted, fontSize = OptType.caption, lineHeight = 16.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/**
 * Kartu Update (v1.0.0, tahap 1): cek manual membuka halaman rilis
 * resmi di browser pengguna (ACTION_VIEW, tanpa izin INTERNET),
 * fallback jujur + salin alamat bila tidak ada browser, dan pemeriksa
 * berkas APK unduhan via SAF (package/signer/versi/SHA-256).
 */
@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var noBrowser by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var apkResult by remember { mutableStateOf<Pair<String, Boolean?>?>(null) }

    val apkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        checking = true
        apkResult = null
        scope.launch {
            val (result, error) = withContext(Dispatchers.IO) {
                ApkVerifier.inspect(context, uri)
            }
            checking = false
            apkResult = (result?.describe() ?: error ?: "") to result?.isOfficialUpdate
        }
    }

    NeoCard {
        Text(
            L10n.s(R.string.update_installed, BuildConfig.VERSION_NAME),
            fontSize = OptType.body, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(OptSpace.md))
        NeoButton(L10n.s(R.string.update_check), fill = OptYellow, icon = OptIcons.Download)  {
            noBrowser = !runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(ApkVerifier.RELEASES_URL))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
        }
        if (noBrowser) {
            Spacer(Modifier.height(OptSpace.sm))
            Text(
                L10n.s(R.string.update_no_browser),
                color = ErrorText, fontSize = OptType.body, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.liveResults(),
            )
            Spacer(Modifier.height(OptSpace.sm))
            NeoButton(L10n.s(R.string.update_copy_address), fill = CardSurface, icon = OptIcons.Copy)  {
                copied = copyToClipboard(
                    context,
                    L10n.s(R.string.update_title),
                    ApkVerifier.RELEASES_URL,
                )
            }
            if (copied) {
                Text(
                    L10n.s(R.string.update_copied),
                    fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp).liveResults(),
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        NeoDivider()
        Spacer(Modifier.height(OptSpace.md))
        Text(
            L10n.s(R.string.update_verify_hint),
            color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(OptSpace.md))
        NeoButton(
            L10n.s(R.string.update_verify_apk),
            icon = OptIcons.Shield,
            fill = CardSurface,
            busy = checking,
            enabled = !checking,
        ) {
            apkLauncher.launch(
                arrayOf(
                    "application/vnd.android.package-archive",
                    "application/octet-stream",
                    "*/*",
                ),
            )
        }
        if (checking) {
            Spacer(Modifier.height(OptSpace.sm))
            Text(
                L10n.s(R.string.update_apk_checking),
                fontSize = OptType.secondary, fontWeight = FontWeight.Bold,
                modifier = Modifier.liveResults(),
            )
        }
        val result = apkResult
        if (result != null) {
            Spacer(Modifier.height(OptSpace.sm))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OptRadius.control))
                    .background(if (result.second == true) SuccessFill else ErrorFill)
                    .border(1.5.dp, LineStrong, RoundedCornerShape(OptRadius.control))
                    .padding(12.dp),
            ) {
                Text(
                    if (result.second == true) {
                        L10n.s(R.string.ui_official_verdict)
                    } else {
                        L10n.s(R.string.ui_danger_verdict)
                    },
                    fontWeight = FontWeight.Bold, fontSize = OptType.title, lineHeight = 21.sp,
                    color = if (result.second == true) Ink else ErrorText,
                    modifier = Modifier.liveResults(),
                )
                Spacer(Modifier.height(OptSpace.sm))
                SelectionContainer {
                    Text(
                        // Baris pertama describe() mengulang vonis judul.
                        result.first.lines().drop(1).joinToString("\n").ifBlank { result.first },
                        fontSize = OptType.caption, lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * Cadangan berkas snapshot+profil (v0.8) via pemilih berkas sistem
 * (SAF, tanpa izin baru). Ekspor menulis envelope berversi+checksum;
 * impor memvalidasi ketat, menampilkan pratinjau, dan hanya
 * memulihkan DATA sesudah konfirmasi — setting tidak langsung
 * diterapkan. Impor gagal tidak merusak data lama.
 */
/**
 * Rincian per entri jurnal/profil/pembatasan untuk pratinjau impor:
 * jurnal kind+target+before→after (termasuk anak grup), profil
 * paket→profil, pembatasan paket→knob/izin. Dibatasi 100 baris per
 * bagian agar satu Text tidak raksasa; sisanya disebut hitungannya.
 */
private fun importDetailText(parsed: BackupEnvelope.ParsedBackup): String {
    fun capped(lines: List<String>): String =
        if (lines.isEmpty()) {
            ""
        } else {
            "\n" + lines.take(100).joinToString("\n") +
                if (lines.size > 100) {
                    "\n" + L10n.s(R.string.misc_dan_lainnya_d07e60, lines.size - 100)
                } else {
                    ""
                }
        }
    val sb = StringBuilder()
    val journalLines = mutableListOf<String>()
    fun walk(entry: org.json.JSONObject) {
        val children = entry.optJSONArray("children")
        if (children != null && children.length() > 0) {
            for (i in 0 until children.length()) {
                children.optJSONObject(i)?.let { walk(it) }
            }
        } else {
            journalLines += "• ${entry.optString("kind")} • ${entry.optString("target")}: " +
                "${entry.opt("before")} → ${entry.opt("after")}" +
                entry.optString("extra").takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
        }
    }
    parsed.journal?.optJSONArray("entries")?.let { entries ->
        for (i in 0 until entries.length()) entries.optJSONObject(i)?.let { walk(it) }
    }
    if (journalLines.isNotEmpty()) {
        sb.append("\n\n").append(L10n.s(R.string.ui_import_journal_detail))
            .append(capped(journalLines))
    }
    val profileLines = parsed.profiles.keys().asSequence().sorted()
        .map { pkg -> "• $pkg → ${parsed.profiles.optString(pkg)}" }.toList()
    if (profileLines.isNotEmpty()) {
        sb.append("\n\n").append(L10n.s(R.string.ui_import_profiles_detail))
            .append(capped(profileLines))
    }
    val restrictionLines = parsed.appRestrictions?.keys()?.asSequence()?.sorted()
        ?.map { pkg ->
            val e = parsed.appRestrictions.optJSONObject(pkg)
            val parts = mutableListOf<String>()
            e?.opt("netpolicy")?.takeIf { it != org.json.JSONObject.NULL }
                ?.let { parts += "netpolicy=$it" }
            e?.optString("wakelock")?.takeIf { it.isNotEmpty() }
                ?.let { parts += "wakelock=$it" }
            e?.optString("gameMode")?.takeIf { it.isNotEmpty() }
                ?.let { parts += "gameMode=$it" }
            e?.optJSONObject("permissions")?.let { perms ->
                for (perm in perms.keys()) parts += "$perm=${perms.opt(perm)}"
            }
            "• $pkg: ${parts.joinToString(", ")}"
        }?.toList().orEmpty()
    if (restrictionLines.isNotEmpty()) {
        sb.append("\n\n").append(L10n.s(R.string.ui_import_restrictions_detail))
            .append(capped(restrictionLines))
    }
    return sb.toString()
}

@Composable
private fun BackupCard(onAfterImport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<BackupEnvelope.ParsedBackup?>(null) }
    var previewCurrent by remember { mutableStateOf(Triple(0, 0, 0)) }
    var exportNote by remember { mutableStateOf<String?>(null) }

    fun pendingFile() = File(context.cacheDir, "backup-pending.json")

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val note = exportNote
        exportNote = null
        if (uri == null) {
            runCatching { pendingFile().delete() }
            message = L10n.s(R.string.app_ekspor_dibatalkan_berkas_tidak_57dc92)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        val text = pendingFile().readText()
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(text.toByteArray(Charsets.UTF_8))
                        } ?: error(L10n.s(R.string.app_stream_kosong_754541))
                    }.isSuccess
                } finally {
                    // Teks polos cadangan tidak tertinggal di cache,
                    // sukses maupun gagal tulis.
                    runCatching { pendingFile().delete() }
                }
            }
            message = if (ok) {
                L10n.s(R.string.app_cadangan_tersimpan_ke_berkas_ff2510, (note?.let { "\n$it" } ?: ""))
            } else {
                L10n.s(R.string.app_ekspor_gagal_ditulis_ke_1d0273)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            message = L10n.s(R.string.app_impor_dibatalkan_data_lama_f929c7)
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > BackupEnvelope.MAX_FILE_BYTES) break
                            out.write(buffer, 0, read)
                        }
                        if (total > BackupEnvelope.MAX_FILE_BYTES) {
                            ByteArray(BackupEnvelope.MAX_FILE_BYTES + 1)
                        } else {
                            out.toByteArray()
                        }
                    }
                }.getOrNull()
                if (bytes == null) {
                    BackupEnvelope.ParseResult.Failed(
                        L10n.s(R.string.app_berkas_tidak_bisa_dibaca_610b91),
                    )
                } else {
                    BackupEnvelope.parse(bytes)
                }
            }
            busy = false
            when (result) {
                is BackupEnvelope.ParseResult.Failed -> message = result.reason
                is BackupEnvelope.ParseResult.Ok -> {
                    previewCurrent = withContext(Dispatchers.IO) {
                        OptStore.localDataCounts(context)
                    }
                    preview = result.backup
                }
            }
        }
    }

    NeoCard {
        Text(
            L10n.s(R.string.app_ekspor_catatan_nilai_asal_897841),
            fontSize = OptType.body, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(OptSpace.md))
        NeoButton(
            L10n.s(R.string.app_ekspor_cadangan_ke_berkas_9fbf13),
            icon = OptIcons.Save,
            fill = OptYellow,
            busy = busy,
            enabled = !busy,
        ) {
            busy = true
            scope.launch {
                val (text, note) = withContext(Dispatchers.IO) {
                    BackupEnvelope.buildExport(context)
                }
                busy = false
                if (text == null) {
                    message = note ?: L10n.s(R.string.app_ekspor_gagal_data_lokal_e6aa6c)
                } else {
                    val written = withContext(Dispatchers.IO) {
                        runCatching { pendingFile().writeText(text) }.isSuccess
                    }
                    if (!written) {
                        message = L10n.s(R.string.app_ekspor_gagal_disiapkan_coba_cbca89)
                    } else {
                        exportNote = note
                        val name = "optmobileku-cadangan-" +
                            SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) +
                            ".json"
                        exportLauncher.launch(name)
                    }
                }
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        NeoButton(
            L10n.s(R.string.app_impor_cadangan_dari_berkas_4b280a),
            icon = OptIcons.Download,
            fill = CardSurface,
            enabled = !busy,
        ) { importLauncher.launch(arrayOf("*/*")) }
        val msg = message
        if (msg != null) {
            Spacer(Modifier.height(OptSpace.sm))
            NeoBanner(
                msg,
                fill = if (msg.contains("gagal", true) || msg.contains("failed", true) ||
                    msg.contains("dibatalkan", true) || msg.contains("cancel", true)
                ) {
                    ErrorFill
                } else {
                    SuccessFill
                },
                dot = null,
                modifier = Modifier.liveResults(),
            )
        }
    }

    val parsed = preview
    if (parsed != null) {
        val exportedText = remember(parsed.exportedAtMs) {
            SimpleDateFormat("dd-MM-yyyy HH:mm", L10n.locale())
                .format(Date(parsed.exportedAtMs))
        }
        NeoDialog(
            onDismissRequest = { preview = null },
            title = { Text(L10n.s(R.string.app_pratinjau_impor_cadangan_9b74cb)) },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (parsed.risky.isNotEmpty() || parsed.rejected.isNotEmpty()) {
                        NeoBanner(
                            L10n.s(R.string.ui_import_warning_title) + ": " +
                                listOfNotNull(
                                    if (parsed.risky.isNotEmpty()) {
                                        L10n.s(R.string.app_perhatian_entri_berisiko_butuh_f4623f, parsed.risky.size, parsed.risky.joinToString("\n") { "• $it" })
                                    } else {
                                        null
                                    },
                                    if (parsed.rejected.isNotEmpty()) {
                                        L10n.s(R.string.app_perhatian_entri_dilewati_pagar_dff7ad, parsed.rejected.size, parsed.rejected.take(10).joinToString("\n") { "• $it" }, if (parsed.rejected.size > 10) L10n.s(R.string.misc_dan_lainnya_d07e60, parsed.rejected.size - 10) else "")
                                    } else {
                                        null
                                    },
                                ).joinToString("\n"),
                            fill = ErrorFill, dot = false,
                        )
                        Spacer(Modifier.height(OptSpace.md))
                    }
                    Text(
                        L10n.s(R.string.app_diekspor_isi_berkas_catatan_3a1578, exportedText, (parsed.appVersion?.let { L10n.s(R.string.misc_opt_mobileku_v_f3d609, it) } ?: ""), (parsed.deviceLabel?.let { L10n.s(R.string.misc_dari_perangkat_81e157, it) } ?: ""), parsed.snapshot.length(), parsed.profiles.length(), parsed.profileSnapshots.length(), (parsed.journal?.optJSONArray("entries")?.length()?.let {
                                L10n.s(R.string.app_preview_entries, it)
                            } ?: L10n.s(R.string.misc_tidak_ada_di_berkas_b4762f)), (parsed.appRestrictions?.length()?.let { L10n.s(R.string.misc_aplikasi_9165ca, it) }
                                ?: L10n.s(R.string.misc_tidak_ada_di_berkas_0190c7)), (if (previewCurrent.first < 0) {
                                L10n.s(R.string.app_preview_local_damaged)
                            } else {
                                L10n.s(
                                    R.string.app_preview_current_data,
                                    previewCurrent.first, previewCurrent.second, previewCurrent.third,
                                )
                            })) +
                            parsed.snapshot.keys().asSequence().sorted()
                                .joinToString("\n") { id ->
                                    "• $id = " + if (parsed.snapshot.isNull(id)) {
                                        L10n.s(R.string.app_preview_absent_restore)
                                    } else {
                                        parsed.snapshot.optString(id)
                                    }
                                } +
                            // Jurnal/profil/pembatasan dirinci per entri,
                            // bukan hanya hitungan: isinya adalah aksi
                            // laten (Urungkan/Terapkan/Pulihkan) dan
                            // label jurnal impor bisa menipu targetnya.
                            importDetailText(parsed),
                        fontSize = OptType.body, lineHeight = 18.sp,
                    )
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, 
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val error = withContext(Dispatchers.IO) {
                                OptStore.applyImportedData(
                                    context,
                                    parsed.snapshot,
                                    parsed.profiles,
                                    parsed.profileSnapshots,
                                    parsed.journal,
                                    parsed.appRestrictions,
                                )
                            }
                            busy = false
                            preview = null
                            message = error ?: (
                                L10n.s(R.string.app_impor_selesai_entri_catatan_e22400, parsed.snapshot.length(), parsed.profiles.length(), parsed.profileSnapshots.length(), (parsed.journal?.optJSONArray("entries")?.length()?.let {
                                        L10n.s(R.string.misc_entri_jurnal_f547e8, it)
                                    } ?: ""), (parsed.appRestrictions?.length()?.let {
                                        L10n.s(R.string.misc_pembatasan_per_aplikasi_430d95, it)
                                    } ?: ""))
                                )
                            if (error == null) onAfterImport()
                        }
                    },
                ) {
                    Text(
                        if (parsed.risky.isNotEmpty()) {
                            L10n.s(R.string.app_ya_impor_termasuk_entri_f9dd02, parsed.risky.size)
                        } else {
                            L10n.s(R.string.app_ya_impor_data_ini_2a8789)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { preview = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
}


// ---------------- Info perangkat ----------------

private fun deviceTitle(): String {
    val mfr = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
    return "$mfr ${Build.MODEL}"
}

private fun deviceInfo(context: Context): String {
    val sb = StringBuilder()
    sb.append(L10n.s(R.string.app_android_api_19db24, Build.VERSION.RELEASE, Build.VERSION.SDK_INT))
    runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        sb.append(L10n.s(R.string.app_ram_total_8a6349, formatBytes(mi.totalMem)))
    }
    runCatching {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        sb.append(L10n.s(R.string.app_penyimpanan_bebas_dari_bc6810, formatBytes(free), formatBytes(total)))
    }
    runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) {
            sb.append(L10n.s(R.string.app_baterai_fe1732, level * 100 / scale))
        }
    }
    return sb.toString()
}

private fun boolText(v: Boolean?): String = when (v) {
    true -> L10n.s(R.string.appmgr_aktif_81c335)
    false -> L10n.s(R.string.app_mati_8dfba9)
    null -> L10n.s(R.string.app_belum_terbaca_475067)
}
