package id.optmobileku.ui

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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import id.optmobileku.core.BatteryDiag
import id.optmobileku.core.HealthReport
import id.optmobileku.core.HiddenScanner
import id.optmobileku.core.Optimizer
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
private enum class Tab(val label: String) {
    Beranda("Beranda"),
    Optimasi("Optimasi"),
    Aplikasi("Aplikasi"),
    Rahasia("Rahasia"),
    Terminal("Terminal"),
    Log("Log"),
    Info("Info"),
}

/** Hasil muat keadaan lokal dari IO, diterapkan ke state di main. */
private data class LocalState(
    val preset: String,
    val hasSnapshot: Boolean,
    val notice: OptStore.SnapshotNotice?,
    val hasCrash: Boolean,
    /** Null = log tidak diminta (tab Log tidak tampil), state lama dipertahankan. */
    val log: List<String>?,
    val exec: List<String>?,
    val bootPending: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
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
                delay(2500)
                copiedWhat = null
            }
        }
        fun copyWithFeedback(label: String, text: String, what: String, sensitive: Boolean = false) {
            if (copyToClipboard(context, label, text, sensitive)) {
                copiedWhat = what
            }
        }
        val sheetState = rememberModalBottomSheetState()
        var shizukuState by remember { mutableStateOf(ShizukuCtl.state(context)) }
        var current by remember { mutableStateOf<Optimizer.CurrentState?>(null) }
        // Keadaan lokal mulai kosong dan dimuat async di IO (reloadLocal):
        // frame pertama tidak menunggu baca berkas + parse snapshot/log.
        var presetLabel by remember { mutableStateOf("Belum ada") }
        var hasSnapshot by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf<String?>(null) }
        var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
        var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
        var execLines by remember { mutableStateOf<List<String>>(emptyList()) }
        var snapshotNotice by remember { mutableStateOf<OptStore.SnapshotNotice?>(null) }
        var bootPending by remember { mutableStateOf(false) }
        var hasCrash by remember { mutableStateOf(false) }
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

        fun refreshShizuku() {
            shizukuState = ShizukuCtl.state(context)
            when (shizukuState) {
                ShizukuCtl.State.NOT_BOUND -> {
                    ShizukuCtl.ensureBound(context) { ok, _ ->
                        scope.launch {
                            shizukuState = ShizukuCtl.state(context)
                            if (ok) loadCurrent()
                        }
                    }
                }
                ShizukuCtl.State.READY -> loadCurrent()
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
                }
                reloadLocal()
            }
            refreshShizuku()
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
                        horizontal = 20.dp,
                        vertical = if (compactHeader) 4.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(if (compactHeader) 32.dp else 40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(OptYellow)
                        .border(1.5.dp, LineStrong, RoundedCornerShape(12.dp))
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        OptIcons.BoltFilled,
                        contentDescription = null,
                        tint = OnAccent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    "Opt Mobileku",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(Modifier.width(12.dp))
                val shizukuReady = shizukuState == ShizukuCtl.State.READY
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(CardSurface)
                        .border(1.5.dp, LineStrong, RoundedCornerShape(99.dp))
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (shizukuReady) {
                                "Status Shizuku: siap. Ketuk untuk ke Beranda"
                            } else {
                                "Status Shizuku: belum jalan. Ketuk untuk ke Beranda"
                            }
                        }
                        .clickable(role = Role.Button) { tab = Tab.Beranda }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusDot(shizukuReady, size = 10.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (shizukuReady) "Siap" else "Belum jalan",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Box(
                Modifier
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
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
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    when (tab) {
                        Tab.Beranda -> BerandaTab(
                            context = context,
                            shizukuState = shizukuState,
                            current = current,
                            presetLabel = presetLabel,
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
                            onRefreshShizuku = { refreshShizuku() },
                            onRequestPermission = { ShizukuCtl.requestPermission() },
                            onInstallShizuku = { ShizukuCtl.openInStore(context) },
                            onOpenShizuku = { ShizukuCtl.openShizukuApp(context) },
                            onGoInfo = { tab = Tab.Info },
                            onPreset = { preset ->
                                doAction("Preset ${preset.label}") {
                                    Optimizer.applyPreset(context, preset)
                                }
                            },
                            onRestore = { showRestoreConfirm = true },
                            bootPending = bootPending,
                            onReapplyBoot = {
                                doAction("Terapkan ulang sesudah restart") {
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
                            onGoApps = { tab = Tab.Aplikasi },
                        )
                        Tab.Optimasi -> OptimasiTab(
                            scrollState = optimasiScroll,
                            ready = shizukuState == ShizukuCtl.State.READY,
                            current = current,
                            busy = busy,
                            results = results,
                            onAnim = { scale ->
                                doAction("Skala animasi") {
                                    Optimizer.setAnimationScale(context, scale).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPreset(context, "Kustom")
                                        }
                                    }
                                }
                            },
                            onPowerSaver = { on ->
                                doAction("Penghemat baterai") {
                                    listOf(Optimizer.setPowerSaver(context, on)).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPreset(context, "Kustom")
                                        }
                                    }
                                }
                            },
                            onAdaptive = { on ->
                                doAction("Baterai adaptif") {
                                    listOf(Optimizer.setAdaptiveBattery(context, on)).also {
                                        if (it.all { r -> r.success }) {
                                            OptStore.setPreset(context, "Kustom")
                                        }
                                    }
                                }
                            },
                            onTrim = {
                                doAction("Pangkas cache") {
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
                            onCopyText = { copyWithFeedback("optmobileku-kunci", it, "nama kunci") },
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
                                                append("=== LOG PERUBAHAN ===\n")
                                                append(changes.joinToString("\n"))
                                                append("\n\n=== LOG EKSEKUSI (perintah + exit + output, rahasia tersamar) ===\n")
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
                        )
                        Tab.Info -> InfoTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                            onAfterImport = { reloadLocal() },
                            onCopySnapshot = {
                                copyWithFeedback(
                                    "optmobileku-snapshot",
                                    OptStore.exportSnapshotJson(context),
                                    "snapshot (JSON)",
                                    sensitive = true,
                                )
                            },
                            onOpenShizuku = { ShizukuCtl.openShizukuApp(context) },
                        )
                    }
                    if (scrollState != null) Spacer(Modifier.height(16.dp))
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
                    delay(8000)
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
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SuccessFill)
                        .border(1.5.dp, LineStrong, RoundedCornerShape(16.dp))
                        .liveResults()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        OptIcons.Check, contentDescription = null, tint = Ink,
                        modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Tersalin: $copiedWhat.",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (showStrip) {
                Row(
                    Modifier
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            when {
                                stripBusy != null -> OptBlue
                                failCount > 0 -> ErrorFill
                                else -> SuccessFill
                            }
                        )
                        .border(1.5.dp, LineStrong, RoundedCornerShape(16.dp))
                        .liveResults()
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
                                        target.animateScrollTo(target.maxValue)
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
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        if (stripBusy != null) {
                            "Sedang menjalankan: $stripBusy…"
                        } else {
                            "Hasil terakhir: $okCount berhasil, $failCount gagal. " +
                                "Ketuk untuk rincian."
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (stripBusy == null && failCount > 0 && tab != Tab.Log) {
                        TextButton(
                            onClick = { tab = Tab.Log },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Lihat Log", fontWeight = FontWeight.Bold) }
                    }
                    if (stripBusy == null) {
                        TextButton(
                            onClick = { results = emptyList() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Tutup", fontWeight = FontWeight.Bold) }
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
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 16.dp)
                ) {
                    NeoSectionTitle("LAINNYA")
                    Spacer(Modifier.height(12.dp))
                    val moreTabs = listOf(
                        Triple(Tab.Rahasia, OptIcons.EyeOff, "Kunci & menu tersembunyi"),
                        Triple(
                            Tab.Terminal, OptIcons.Terminal,
                            if (terminalRunningState.value) {
                                "Konsol shell Shizuku — perintah sedang berjalan"
                            } else {
                                "Konsol shell Shizuku"
                            },
                        ),
                        Triple(Tab.Log, OptIcons.Log, "Riwayat perubahan & eksekusi"),
                        Triple(Tab.Info, OptIcons.Info, "Panduan & tentang aplikasi"),
                    )
                    moreTabs.forEach { (t, icon, desc) ->
                        val active = tab == t
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) SelectedFill else NeutralFill)
                                .border(
                                    if (active) 1.5.dp else 1.dp,
                                    if (active) LineStrong else Ink.copy(alpha = 0.12f),
                                    RoundedCornerShape(16.dp),
                                )
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "Tab ${t.label}. $desc" +
                                        if (active) ". Sedang dibuka" else ""
                                }
                                .selectable(selected = active, role = Role.Tab) {
                                    tab = t
                                    cameFromMore = true
                                    showMore = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) OptYellow else Paper)
                                    .border(1.5.dp, LineStrong, RoundedCornerShape(12.dp))
                                    .clearAndSetSemantics { },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (active) OnAccent else Ink,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.label,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                )
                                Text(desc, color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp)
                                if (t == Tab.Log && hasCrash) {
                                    Text(
                                        "Ada log crash terakhir",
                                        color = ErrorText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Icon(
                                if (active) OptIcons.Check else OptIcons.ChevronRight,
                                contentDescription = null,
                                tint = if (active) Ink else Muted,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clearAndSetSemantics { },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        if (showRestoreConfirm) {
            NeoDialog(
                onDismissRequest = { showRestoreConfirm = false },
                title = { Text("Pulihkan Semua?") },
                text = {
                    Text(
                        "Pengaturan yang nilai asalnya tercatat (animasi, baterai, DNS Pribadi, " +
                            "pemindaian Wi-Fi, font, refresh, kenyamanan layar, kunci tersembunyi, " +
                            "penghemat data global + per aplikasi, WAKE_LOCK, Game Mode, izin " +
                            "privasi, kepadatan/ukuran layar) dikembalikan seperti semula. " +
                            "Di luar cakupan: profil per aplikasi (lepas lewat tab " +
                            "Aplikasi), pangkas/bersihkan cache & optimasi ART (tidak bisa " +
                            "dibatalkan), dan aplikasi yang dibekukan/dinonaktifkan/dicopot " +
                            "(pulihkan lewat tab Aplikasi atau Urungkan di tab Log). " +
                            "Hasil per butir ditampilkan apa adanya bila ada yang gagal."
                    )
                },
                confirmButton = {
                    NeoDialogButton(primary = true, danger = true, onClick = {
                        showRestoreConfirm = false
                        doAction("Pulihkan Semua") { Optimizer.restoreAll(context) }
                    }) { Text("Ya, Pulihkan", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showRestoreConfirm = false }) { Text("Batal") }
                }
            )
        }

        if (showNewSnapshotConfirm) {
            NeoDialog(
                onDismissRequest = { showNewSnapshotConfirm = false },
                title = { Text("Mulai Snapshot Baru?") },
                text = {
                    Text(
                        "Snapshot lama rusak dan sudah dikarantina untuk diagnosis; jalan pulang " +
                            "ke nilai asal lama tidak tersedia lagi. Mulai snapshot baru berarti " +
                            "keadaan HP saat ini jadi titik asal berikutnya. Lanjutkan hanya bila " +
                            "kamu sadar konsekuensinya."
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
                    }) { Text("Ya, Mulai Baru", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showNewSnapshotConfirm = false }) { Text("Batal") }
                }
            )
        }

        if (showDexoptConfirm) {
            NeoDialog(
                onDismissRequest = { showDexoptConfirm = false },
                title = { Text("Optimasi Aplikasi (ART)?") },
                text = {
                    Text("Android akan mengompilasi ulang aplikasi di latar. HP bisa terasa sibuk/hangat selama beberapa menit — itu normal dan berhenti sendiri. Lanjutkan?")
                },
                confirmButton = {
                    NeoDialogButton(primary = true, onClick = {
                        showDexoptConfirm = false
                        doAction("Optimasi ART") { listOf(Optimizer.runBgDexopt(context)) }
                    }) { Text("Ya, Jalankan") }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showDexoptConfirm = false }) { Text("Batal") }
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
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(68.dp)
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
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.navPill)
                    .clearAndSetSemantics { }
            )
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            ) {
                primary.forEach { (tujuan, icon, activeIcon) ->
                    NavCell(
                        label = tujuan.label,
                        icon = if (tab == tujuan) activeIcon else icon,
                        selected = tab == tujuan,
                        showLabel = fontScale < 1.3f || tab == tujuan,
                        contentDescription = "Tab ${tujuan.label}",
                        badge = false,
                        modifier = Modifier.weight(1f),
                    ) { onSelect(tujuan) }
                }
                NavCell(
                    label = if (inMore) tab.label else "Lainnya",
                    icon = OptIcons.More,
                    selected = inMore,
                    showLabel = fontScale < 1.3f || inMore,
                    contentDescription = (if (inMore) {
                        "Tab Lainnya, saat ini ${tab.label}. Ketuk untuk Rahasia, " +
                            "Terminal, Log, Info"
                    } else {
                        "Tab Lainnya: Rahasia, Terminal, Log, Info"
                    }) + if (terminalRunning && tab != Tab.Terminal) {
                        ". Perintah Terminal sedang berjalan"
                    } else {
                        ""
                    },
                    badge = (hasCrash && tab != Tab.Log) ||
                        (terminalRunning && tab != Tab.Terminal),
                    modifier = Modifier.weight(1f),
                ) { onMore() }
            }
        }
    }
}

@Composable
private fun NavCell(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    showLabel: Boolean,
    contentDescription: String,
    badge: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val fg = if (selected) p.navPillInk else p.navInactive
    Box(
        modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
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
            Icon(
                icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier
                    .size(22.dp)
                    .clearAndSetSemantics { },
            )
            if (showLabel) {
                Spacer(Modifier.height(2.dp))
                Text(
                    label,
                    color = fg,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                    .background(OptRed)
                    .border(1.5.dp, p.navSurface, CircleShape)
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
) {
    // Hero satu-satunya di Beranda: status Shizuku (gerbang segalanya).
    val (dotOn, title, desc) = when (shizukuState) {
        ShizukuCtl.State.READY -> Triple(true, "Shizuku Siap", "Optimasi bisa dijalankan. Semua penulisan terverifikasi sesudah ditulis.")
        ShizukuCtl.State.NOT_INSTALLED -> Triple(false, "Shizuku Belum Terpasang", "Opt Mobileku butuh aplikasi Shizuku untuk optimasi tanpa root.")
        ShizukuCtl.State.NOT_RUNNING -> Triple(
            false, "Shizuku Belum Jalan",
            if (Build.VERSION.SDK_INT < 30) {
                "HP ini Android ${Build.VERSION.RELEASE}: Wireless Debugging " +
                    "belum ada (butuh Android 11+), jadi Shizuku hanya bisa " +
                    "distart lewat PC (ADB) atau root. Lihat tab Info."
            } else {
                "Aktifkan Shizuku dulu lewat debugging nirkabel (lihat tab Info), lalu kembali ke sini."
            },
        )
        ShizukuCtl.State.DENIED -> Triple(null, "Izin Shizuku Belum Diberikan", "Ketuk tombol di bawah dan setujui dialog izin Shizuku.")
        ShizukuCtl.State.NOT_BOUND -> Triple(null, "Menghubungkan ke Shizuku…", "Sedang menyambungkan service shell. Bila lama, ketuk Segarkan.")
    }
    val ready = shizukuState == ShizukuCtl.State.READY
    var openShizukuFailed by remember { mutableStateOf(false) }
    // Siap vs belum siap beda isian DAN ikon, bukan cuma titik kecil:
    // siap hijau muda + centang, belum siap kuning muda + peringatan.
    NeoCard(fill = if (ready) SuccessFill else WarnFill, emphasis = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ready) OptIcons.Check else OptIcons.Warning,
                contentDescription = null,
                tint = Ink,
                modifier = Modifier.size(22.dp).clearAndSetSemantics { },
            )
            Spacer(Modifier.width(8.dp))
            StatusDot(dotOn)
            Spacer(Modifier.width(8.dp))
            Text(
                title, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                lineHeight = 22.sp, modifier = Modifier.weight(1f),
            )
        }
        Text(
            desc, color = Muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (!ready) {
            // Ceklis onboarding 3 langkah: kemajuan terbaca dari status
            // Shizuku sendiri, berubah sendiri lewat listener binder.
            val stepDone = when (shizukuState) {
                ShizukuCtl.State.NOT_INSTALLED -> 0
                ShizukuCtl.State.NOT_RUNNING -> 1
                else -> 2
            }
            Spacer(Modifier.height(12.dp))
            listOf(
                "Pasang aplikasi Shizuku",
                "Jalankan Shizuku (debugging nirkabel)",
                "Beri izin ke Opt Mobileku",
            ).forEachIndexed { i, step ->
                Row(
                    Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                            Icon(
                                OptIcons.Check, contentDescription = null,
                                tint = OnAccent, modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Text(
                                "${i + 1}", fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        step + when {
                            i < stepDone -> " — selesai"
                            i == stepDone -> " — langkah ini"
                            else -> ""
                        },
                        fontSize = 13.sp, lineHeight = 18.sp,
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
                "Aplikasi Shizuku tidak bisa dibuka dari sini — buka manual " +
                    "dari layar utama, atau pasang dulu dari Play Store.",
                color = ErrorText, fontSize = 13.sp, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).liveResults(),
            )
        }
        Spacer(Modifier.height(12.dp))
        when (shizukuState) {
            ShizukuCtl.State.NOT_INSTALLED ->
                NeoButton("Pasang Shizuku", fill = OptYellow) { onInstallShizuku() }
            ShizukuCtl.State.NOT_RUNNING -> {
                NeoButton("Buka Shizuku", fill = OptYellow) {
                    openShizukuFailed = !onOpenShizuku()
                }
                Spacer(Modifier.height(8.dp))
                NeoButton("Lihat Panduan", fill = CardSurface) { onGoInfo() }
            }
            ShizukuCtl.State.DENIED -> {
                NeoButton("Minta Izin Shizuku", fill = OptYellow) { onRequestPermission() }
                Spacer(Modifier.height(8.dp))
                NeoButton("Buka Shizuku", fill = CardSurface) {
                    openShizukuFailed = !onOpenShizuku()
                }
            }
            else -> NeoButton("Segarkan Status", fill = CardSurface) { onRefreshShizuku() }
        }
    }
    Spacer(Modifier.height(12.dp))

    // Pemberitahuan integritas snapshot (korup terkarantina / pulih dari .bak):
    // tetap mengganggu tepat di bawah hero, memang harus terlihat.
    if (snapshotNotice != null) {
        NeoCard(fill = WarnFill, emphasis = true) {
            Text(
                if (snapshotNotice.blocked) "Snapshot Rusak — Perubahan Diblokir"
                else "Snapshot Dipulihkan dari Cadangan",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
            )
            Text(
                snapshotNotice.text,
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
            if (snapshotNotice.blocked) {
                NeoButton("Mulai Snapshot Baru", fill = OptRed) {
                    onStartNewSnapshot()
                }
            } else {
                NeoButton("Tutup Pemberitahuan", fill = CardSurface) { onDismissSnapshotNotice() }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    // Tawaran terapkan ulang sesudah restart: hanya pengingat +
    // tawaran satu ketuk, tidak pernah menerapkan diam-diam dan
    // tidak mengaktifkan Shizuku sendiri (memang tidak bisa).
    if (bootPending) {
        NeoCard(fill = OptBlue, emphasis = true) {
            Text(
                "HP Baru Restart",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
            )
            Text(
                if (ready) {
                    "Shizuku sudah jalan lagi. Preset dan profil terakhir " +
                        "bisa diterapkan ulang dengan satu ketuk untuk " +
                        "memastikan keadaan sesuai catatan terakhir — " +
                        "snapshot nilai asal tidak ditimpa. Sebagian " +
                        "pengaturan sistem sebenarnya tersimpan melewati " +
                        "restart, jadi ini penegasan, bukan perbaikan kerusakan."
                } else {
                    "Shizuku tanpa root mati tiap restart dan belum jalan " +
                        "lagi, jadi preset/profil terakhir belum bisa " +
                        "diterapkan ulang. Jalankan Shizuku dulu (kartu di " +
                        "atas / tab Info), lalu kembali ke sini."
                },
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            NeoButton(
                "Terapkan Ulang Preset & Profil",
                fill = OptYellow,
                enabled = ready && busy == null,
            ) { onReapplyBoot() }
            Spacer(Modifier.height(8.dp))
            NeoButton(
                "Tutup Pengingat Ini",
                fill = CardSurface,
                enabled = busy == null,
            ) { onDismissBoot() }
            Text(
                "Pengingat sesudah restart bisa dimatikan di tab Info.",
                color = Muted, fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    // Perangkat turun kelas: satu kartu ringkas + chip status saat ini.
    // StatFs/baterai dibaca sekali per masuk Beranda, bukan tiap recomposition.
    val deviceInfoText = remember(context) { deviceInfo(context) }
    NeoCard {
        Text(deviceTitle(), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            deviceInfoText, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (current != null) {
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NeoStatusChip("Animasi ${current.animationScale ?: "bawaan (1.0)"}")
                NeoStatusChip(
                    "Penghemat ${boolText(current.powerSaverOn)}",
                    fill = if (current.powerSaverOn == true) SuccessFill else NeutralFill,
                )
                NeoStatusChip(
                    "Adaptif ${boolText(current.adaptiveBatteryOn)}",
                    fill = if (current.adaptiveBatteryOn == true) SuccessFill else NeutralFill,
                )
            }
        } else if (ready) {
            Text(
                "Membaca pengaturan saat ini…", color = Muted, fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    Spacer(Modifier.height(20.dp))

    NeoSectionTitle("PRESET")
    Text(
        "Preset aktif: $presetLabel",
        color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
    )
    // Ketuk preset membuka pratinjau isi perubahan dulu; preset yang
    // sudah aktif tetap satu ketuk untuk menerapkan ulang.
    var pendingPreset by remember { mutableStateOf<Optimizer.Preset?>(null) }
    fun presetClicked(preset: Optimizer.Preset) {
        if (presetLabel.startsWith(preset.label)) onPreset(preset)
        else pendingPreset = preset
    }
    // Font-scale besar: 3 kolom preset rawan label terpotong,
    // jadi bertumpuk satu kolom penuh.
    if (LocalDensity.current.fontScale >= 1.3f) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetButton(
                "Hemat", OptIcons.Battery, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.HEMAT.label),
            ) { presetClicked(Optimizer.Preset.HEMAT) }
            PresetButton(
                "Seimbang", OptIcons.Sliders, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.SEIMBANG.label),
            ) { presetClicked(Optimizer.Preset.SEIMBANG) }
            PresetButton(
                "Performa", OptIcons.BoltFilled, Modifier.fillMaxWidth(), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.PERFORMA.label),
            ) { presetClicked(Optimizer.Preset.PERFORMA) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetButton(
                "Hemat", OptIcons.Battery, Modifier.weight(1f), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.HEMAT.label),
            ) { presetClicked(Optimizer.Preset.HEMAT) }
            PresetButton(
                "Seimbang", OptIcons.Sliders, Modifier.weight(1f), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.SEIMBANG.label),
            ) { presetClicked(Optimizer.Preset.SEIMBANG) }
            PresetButton(
                "Performa", OptIcons.BoltFilled, Modifier.weight(1f), ready && busy == null,
                active = presetLabel.startsWith(Optimizer.Preset.PERFORMA.label),
            ) { presetClicked(Optimizer.Preset.PERFORMA) }
        }
    }
    val previewPreset = pendingPreset
    if (previewPreset != null) {
        // Isi persis applyPreset: animasi + penghemat + adaptif.
        val (animTarget, saverTarget, adaptiveTarget) = when (previewPreset) {
            Optimizer.Preset.HEMAT -> Triple("0.5x", true, true)
            Optimizer.Preset.SEIMBANG -> Triple("0.5x", false, true)
            Optimizer.Preset.PERFORMA -> Triple("0 (mati)", false, false)
        }
        NeoDialog(
            onDismissRequest = { pendingPreset = null },
            title = { Text("Terapkan Preset ${previewPreset.label}?") },
            text = {
                Column {
                    Text("Perubahan yang akan diterapkan:")
                    Spacer(Modifier.height(8.dp))
                    PresetPreviewRow(
                        "Skala animasi",
                        current?.animationScale?.let { "${it}x" } ?: "belum terbaca",
                        animTarget,
                    )
                    PresetPreviewRow(
                        "Penghemat baterai",
                        boolText(current?.powerSaverOn),
                        boolText(saverTarget),
                    )
                    if (Build.VERSION.SDK_INT >= Optimizer.MIN_API_ADAPTIVE_BATTERY) {
                        PresetPreviewRow(
                            "Baterai adaptif",
                            boolText(current?.adaptiveBatteryOn),
                            boolText(adaptiveTarget),
                        )
                    } else {
                        Text(
                            "Baterai adaptif dilewati: butuh Android 9 ke atas.",
                            color = Muted, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Nilai asal dicatat otomatis sebelum diubah, dan tiap " +
                            "penulisan terverifikasi. Jalan pulangnya tombol " +
                            "Pulihkan Semua di bawah preset.",
                        color = Muted, fontSize = 13.sp, lineHeight = 18.sp,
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
                ) { Text("Terapkan Preset") }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingPreset = null }) { Text("Batal") }
            },
        )
    }
    if (!ready) {
        Text(
            "Preset bisa dijalankan setelah Shizuku siap. Tanpa Shizuku, aplikasi ini hanya bisa dilihat-lihat.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
    Spacer(Modifier.height(20.dp))

    // Jalan pulang terjangkau: tepat sesudah preset, sebelum rincian hasil.
    NeoButton(
        text = if (hasSnapshot) "Pulihkan Semua ke Awal" else "Belum Ada yang Diubah",
        fill = if (hasSnapshot) OptRed else CardSurface,
        textColor = if (hasSnapshot) OnRed else Muted,
        enabled = hasSnapshot && busy == null && ready,
    ) { onRestore() }
    if (hasSnapshot) {
        Text(
            if (ready) {
                "Nilai asal tersimpan tercatat. Profil aplikasi, pangkas cache, " +
                    "dan optimasi ART di luar cakupannya."
            } else {
                "Pulihkan butuh Shizuku siap — aktifkan dulu di kartu atas, " +
                    "baru tombol ini bisa dipakai."
            },
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
    Spacer(Modifier.height(12.dp))

    ResultsCard(busy = busy, results = results, announce = false)

    // Diagnosis baterai & Doze baca-saja (v0.8): terlipat di dasar agar
    // Beranda tetap layar sekilas; dimuat atas ketukan, bukan otomatis,
    // agar membuka Beranda tidak menjalankan dumpsys.
    val diagScope = rememberCoroutineScope()
    var diagnosis by remember { mutableStateOf<BatteryDiag.Diagnosis?>(null) }
    var diagBusy by remember { mutableStateOf(false) }
    var diagOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = "Diagnosis Baterai & Doze",
        expanded = diagOpen,
        onToggle = { diagOpen = !diagOpen },
    ) {
        NeoCard {
            Text(
                "Diagnosis baca-saja — tidak mengubah apa pun dan tidak mengklaim " +
                    "hemat sekian persen. Nilai yang tidak terbaca ditampilkan " +
                    "\"tidak diketahui\".",
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            )
            val diag = diagnosis
            if (diag != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    diag.lines.joinToString("\n") { "${it.first}: ${it.second}" },
                    fontSize = 13.sp, lineHeight = 18.sp,
                )
                if (!diag.dozeReadable) {
                    Text(
                        "Bagian Doze butuh Shizuku siap agar terbaca.",
                        color = Muted, fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            NeoButton(
                text = when {
                    diagBusy -> "Memuat Diagnosis…"
                    diag == null -> "Muat Diagnosis"
                    else -> "Muat Ulang Diagnosis"
                },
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
    Spacer(Modifier.height(12.dp))

    // Laporan kesehatan baca-saja (v1.0.0): wakelock/alarm/job
    // teratas per aplikasi. Dimuat atas ketukan, pola dumpsys tidak
    // dikenali = jujur kosong + contoh mentah, bukan angka karangan.
    var health by remember { mutableStateOf<HealthReport.Report?>(null) }
    var healthBusy by remember { mutableStateOf(false) }
    var healthOpen by rememberSaveable { mutableStateOf(false) }
    NeoAccordion(
        title = "Laporan Kesehatan — Wakelock, Alarm & Job",
        expanded = healthOpen,
        onToggle = { healthOpen = !healthOpen },
    ) {
        NeoCard {
            Text(
                "Baca-saja: siapa menahan HP tetap bangun, menjadwalkan alarm, " +
                    "dan job latar. Tidak mengubah apa pun dan tidak mengklaim " +
                    "hemat sekian persen. Butuh Shizuku siap.",
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            )
            val report = health
            if (report != null && !report.shizukuReady) {
                Text(
                    "Shizuku belum siap — laporan tidak bisa dibaca. Aktifkan " +
                        "Shizuku dulu, lalu muat ulang.",
                    color = ErrorText, fontSize = 12.5.sp, lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            report?.sections?.forEach { section ->
                Spacer(Modifier.height(16.dp))
                NeoDivider()
                Spacer(Modifier.height(16.dp))
                Text(section.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    section.explanation,
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                when {
                    !section.readable -> Text(
                        "Tidak terbaca di HP ini (dumpsys gagal/Shizuku terputus).",
                        color = Muted, fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    section.hits.isEmpty() -> Text(
                        section.rawExcerpt
                            ?: "Tidak ada temuan terbaca saat ini.",
                        color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    else -> {
                        section.hits.forEach { hit ->
                            Text(
                                "• ${hit.pkg} — ${hit.count}x" +
                                    (hit.example?.let { " ($it)" } ?: ""),
                                fontSize = 12.5.sp, lineHeight = 17.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (section.truncated) {
                            Text(
                                "Output dumpsys terpotong batas service; daftar " +
                                    "mungkin tidak lengkap.",
                                color = Muted, fontSize = 12.5.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            NeoButton(
                text = when {
                    healthBusy -> "Memuat Laporan…"
                    health == null -> "Muat Laporan Kesehatan"
                    else -> "Muat Ulang Laporan"
                },
                fill = CardSurface,
                enabled = !healthBusy && busy == null,
            ) {
                healthBusy = true
                diagScope.launch {
                    health = runCatching { HealthReport.load(context) }.getOrNull()
                    healthBusy = false
                }
            }
            Spacer(Modifier.height(8.dp))
            NeoButton(
                "Batasi Aplikasi di Tab Aplikasi",
                fill = CardSurface,
                enabled = busy == null,
            ) { onGoApps() }
        }
    }
}


@Composable
private fun PresetButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val hard = p.hardShadow && active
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
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.ink)
                    .clearAndSetSemantics { }
            )
        }
        val spoken = if (active) "Preset $label, aktif" else "Preset $label"
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .then(
                    if (hard) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = if (active) 4.dp else 2.dp,
                            shape = RoundedCornerShape(16.dp),
                            clip = false,
                            ambientColor = p.ink.copy(alpha = 0.10f),
                            spotColor = p.ink.copy(alpha = 0.16f),
                        )
                    }
                )
                .clip(RoundedCornerShape(16.dp))
                .background(
                    when {
                        active -> p.accent
                        enabled -> p.card
                        else -> p.disabledFillSoft
                    }
                )
                .border(
                    if (active) 1.5.dp else p.borderWidth,
                    if (active) p.lineStrong else p.line,
                    RoundedCornerShape(16.dp),
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = spoken
                }
                .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                    onClick()
                }
                .padding(horizontal = 6.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = when {
                        active -> p.onAccent
                        enabled -> p.ink
                        else -> p.disabledText
                    },
                    modifier = Modifier.size(22.dp).clearAndSetSemantics { },
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Slot centang selalu ada agar label tidak bergeser
                    // saat preset menjadi aktif.
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        if (active) {
                            Icon(
                                OptIcons.Check, contentDescription = null,
                                tint = p.onAccent, modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                    label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = when {
                        active -> p.onAccent
                        enabled -> p.ink
                        else -> p.disabledText
                    },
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
        Text(name, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(now, color = Muted, fontSize = 13.sp)
        Text("  →  ", color = Muted, fontSize = 13.sp)
        Text(target, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                Spacer(Modifier.width(12.dp))
                Text(
                    "Sedang menjalankan: $busy…",
                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        return
    }
    if (results.isEmpty()) return
    val allOk = remember(results) { results.filter { !it.info }.all { it.success } }
    NeoCard(
        fill = if (allOk) SuccessFill else ErrorFill,
        emphasis = true,
        modifier = if (announce) Modifier.liveResults() else Modifier,
    ) {
        Text("Hasil terakhir", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        results.forEach { r ->
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    when {
                        r.info -> OptIcons.Info
                        r.success -> OptIcons.Check
                        else -> OptIcons.Warning
                    },
                    contentDescription = when {
                        r.info -> "Info"
                        r.success -> "Berhasil"
                        else -> "Gagal"
                    },
                    tint = Ink,
                    modifier = Modifier.size(18.dp).padding(top = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${r.name} — ${r.detail}",
                    fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

// ---------------- Optimasi ----------------

@Composable
private fun OptimasiTab(
    scrollState: ScrollState,
    ready: Boolean,
    current: Optimizer.CurrentState?,
    busy: String?,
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
            "Hanya bisa dilihat-lihat — aktifkan Shizuku dulu (tab Beranda / Info). " +
                "Tanpa Shizuku, tombol optimasi sengaja dimatikan.",
        )
        Spacer(Modifier.height(12.dp))
    }

    // Hasil di atas: terlihat tanpa scroll ke ujung daftar panjang.
    ResultsCard(busy = busy, results = results, announce = false)

    NeoChipScrollRow(fadeColor = Paper, modifier = capture("chip")) {
        listOf(
            "kelancaran" to "Kelancaran",
            "baterai" to "Baterai",
            "jaringan" to "Jaringan",
            "tampilan" to "Tampilan",
            "kenyamanan" to "Kenyamanan",
        ).forEach { (key, label) ->
            NeoChip(label = label) { jumpTo(key) }
        }
    }
    Spacer(Modifier.height(20.dp))

    NeoSectionTitle("KELANCARAN", modifier = capture("kelancaran"))
    Spacer(Modifier.height(8.dp))
    NeoCard {
        Text("Skala Animasi", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Jendela + transisi + animator sekaligus. Saat ini: ${current?.animationScale ?: "bawaan (1.0)"}",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("0" to "0 (mati)", "0.5" to "0.5x", "1" to "1x").forEach { (value, label) ->
                val isCurrent = current?.animationScale?.toFloatOrNull() == value.toFloatOrNull()
                NeoChip(
                    label = label,
                    selected = isCurrent,
                    enabled = ready && busy == null,
                    modifier = Modifier.weight(1f),
                ) { onAnim(value) }
            }
        }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        Text("Optimasi Aplikasi (ART)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Kompilasi ulang semua aplikasi memakai profil pemakaiannya — jalan di latar belakang, HP sibuk beberapa menit.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        NeoButton("Jalankan Optimasi ART", enabled = ready && busy == null) { onDexopt() }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        Text("Pangkas Cache", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Bersihkan cache SEMUA aplikasi sekaligus. Hanya cache — data aplikasi tidak disentuh.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
        var showTrimConfirm by remember { mutableStateOf(false) }
        NeoButton("Bersihkan Cache", fill = CardSurface, enabled = ready && busy == null) {
            showTrimConfirm = true
        }
        if (showTrimConfirm) {
            NeoDialog(
                onDismissRequest = { showTrimConfirm = false },
                title = { Text("Bersihkan Cache Semua Aplikasi?") },
                text = {
                    Text(
                        "Cache SEMUA aplikasi dibersihkan sekaligus. Hanya cache — " +
                            "data aplikasi tidak disentuh. Cache yang terpangkas " +
                            "tidak bisa dibatalkan; aplikasi akan membangunnya lagi " +
                            "saat dipakai, jadi sebagian aplikasi bisa terasa lebih " +
                            "lambat pada pembukaan pertama. Android tidak melaporkan " +
                            "berapa ruang yang bebas.",
                    )
                },
                confirmButton = {
                    NeoDialogButton(
                        primary = true, danger = true,
                        onClick = {
                            showTrimConfirm = false
                            onTrim()
                        },
                    ) { Text("Ya, Bersihkan") }
                },
                dismissButton = {
                    NeoDialogButton(onClick = { showTrimConfirm = false }) {
                        Text("Batal")
                    }
                },
            )
        }
    }
    Spacer(Modifier.height(20.dp))

    NeoSectionTitle("BATERAI", modifier = capture("baterai"))
    Spacer(Modifier.height(8.dp))
    NeoCard {
        ToggleRow(
            title = "Penghemat Baterai",
            desc = "Mode hemat daya sistem (cmd power set-mode).",
            on = current?.powerSaverOn,
            enabled = ready && busy == null,
        ) { onPowerSaver(it) }
        Spacer(Modifier.height(16.dp))
        NeoDivider()
        Spacer(Modifier.height(16.dp))
        ToggleRow(
            title = "Baterai Adaptif",
            desc = "Android membatasi aplikasi yang jarang dipakai secara otomatis.",
            on = current?.adaptiveBatteryOn,
            enabled = ready && busy == null,
        ) { onAdaptive(it) }
    }

    NetDisplaySection(
        ready = ready,
        onAfterAction = onAfterAction,
        onBusyChange = onNetBusy,
        jaringanModifier = capture("jaringan"),
        tampilanModifier = capture("tampilan"),
    )

    ComfortSection(
        ready = ready,
        onAfterAction = onAfterAction,
        onBusyChange = onNetBusy,
        modifier = capture("kenyamanan"),
    )
}

/** Baris saklar di dalam kartu kelompok (tanpa kartu sendiri). */
@Composable
private fun ToggleRow(
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                desc, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                when (on) {
                    true -> "Status: Aktif ✓"
                    false -> "Status: Mati"
                    null -> "Status: belum terbaca"
                },
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
    }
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
                runCatching { context.startActivity(Intent.createChooser(it, "Bagikan log")) }
            }
        }
    }

    // ---- Ringkasan hitungan (v0.5) ----
    val (okCount, failCount) = remember(logLines) {
        logLines.count { it.contains("✓") } to logLines.count { it.contains("GAGAL") }
    }

    var logSegment by rememberSaveable { mutableStateOf(0) } // 0 perubahan, 1 eksekusi, 2 jurnal
    var logFilter by rememberSaveable { mutableStateOf(0) } // 0 semua, 1 berhasil, 2 gagal
    // Pasangan (indeks asal, baris): key LazyColumn stabil walau baris
    // kembar, dan filter/balik arah tidak dihitung tiap recomposition.
    val shownChanges = remember(logLines, logFilter) {
        logLines.withIndex().reversed().filter { (_, line) ->
            when (logFilter) {
                1 -> line.contains("✓")
                2 -> line.contains("GAGAL")
                else -> true
            }
        }
    }
    val shownExec = remember(execLines) { execLines.withIndex().reversed() }

    // LazyColumn: log ratusan baris tidak dikomposisi sekaligus, dan
    // tombol aksi berada di atas (tidak terkubur sesudah seluruh log).
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasCrash) {
            item {
                NeoCard(fill = ErrorFill, emphasis = true) {
                    Text(
                        "Ada log crash terakhir",
                        fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    )
                    Text(
                        "Salin untuk diagnosis; isinya tersamar pola rahasia seperti log lain.",
                        color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    NeoButton("Salin Log Crash Terakhir", fill = OptRed) {
                        onCopyCrash()
                    }
                }
            }
        }
        item { NeoSectionTitle("RINGKASAN") }
        item {
            NeoCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("$okCount", fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp)
                        Text("Berhasil ✓", color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("$failCount", fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp)
                        Text("Gagal ✗", color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${logLines.size + execLines.size}",
                            fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp,
                        )
                        Text(
                            "Total baris (${logLines.size} perubahan • ${execLines.size} eksekusi)",
                            color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
        item {
            // Font-scale besar: tiga tombol bertumpuk, tidak terjepit sebaris.
            if (LocalDensity.current.fontScale >= 1.3f) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeoButton("Simpan ke Berkas", fill = OptYellow, enabled = anyLog) {
                        pendingLogAction = "simpan"
                    }
                    NeoButton("Bagikan", fill = CardSurface, enabled = anyLog) {
                        pendingLogAction = "bagikan"
                    }
                    NeoButton("Salin", fill = CardSurface, enabled = anyLog) {
                        pendingLogAction = "salin"
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeoButton("Simpan ke Berkas", fill = OptYellow, enabled = anyLog, modifier = Modifier.weight(1f)) {
                        pendingLogAction = "simpan"
                    }
                    NeoButton("Bagikan", fill = CardSurface, enabled = anyLog, modifier = Modifier.weight(1f)) {
                        pendingLogAction = "bagikan"
                    }
                    NeoButton("Salin", fill = CardSurface, enabled = anyLog, modifier = Modifier.weight(1f)) {
                        pendingLogAction = "salin"
                    }
                }
            }
        }
        item {
            NeoSegmented(
                options = listOf("Perubahan", "Eksekusi", "Jurnal"),
                selected = logSegment,
            ) { logSegment = it }
        }
        if (logSegment == 2) {
            item {
                JournalSection(ready = ready, onAfterAction = onAfterAction)
            }
        } else if (logSegment == 0) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Semua", "Berhasil", "Gagal").forEachIndexed { i, label ->
                        NeoChip(
                            label = label,
                            selected = logFilter == i,
                            modifier = Modifier.weight(1f),
                        ) { logFilter = i }
                    }
                }
            }
            if (shownChanges.isEmpty()) {
                item {
                    NeoEmptyState(
                        title = if (logLines.isEmpty()) "Belum ada perubahan tercatat" else "Tidak ada catatan pada filter ini",
                        desc = if (logLines.isEmpty()) {
                            "Jalankan preset di Beranda — setiap perubahan yang " +
                                "diterapkan dan terverifikasi tercatat di sini."
                        } else {
                            "Coba filter Semua untuk melihat seluruh log perubahan."
                        },
                    )
                }
            } else {
                items(shownChanges, key = { it.index }) { (_, line) ->
                    SelectionContainer {
                        Text(line, fontSize = 12.5.sp, lineHeight = 17.sp)
                    }
                }
            }
        } else {
            item {
                Text(
                    "Setiap perintah shell: perintah ($), kode exit (0 = sukses), " +
                        "durasi, dan output — pola rahasia tersamar otomatis, output " +
                        "panjang dipotong berpenanda. exit=TIDAK-JALAN berarti Shizuku " +
                        "belum siap. Redaksi pola bukan jaminan mutlak: periksa " +
                        "pratinjau sebelum membagikan.",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
            }
            if (execLines.isEmpty()) {
                item {
                    NeoEmptyState(
                        title = "Belum ada eksekusi tercatat",
                        desc = "Perintah dari tab Terminal dan aksi optimasi " +
                            "tercatat di sini beserta kode exit-nya.",
                    )
                }
            } else {
                items(shownExec, key = { it.index }) { (_, line) ->
                    SelectionContainer {
                        Text(
                            line,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
        item {
            // Zona bahaya log: terpisah jauh dari aksi ekspor, wajib konfirmasi.
            TextButton(
                onClick = { showClearConfirm = true },
                enabled = anyLog,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    "Hapus Log",
                    color = if (anyLog) ErrorText else DisabledText,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }

    if (showClearConfirm) {
        NeoDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Hapus Semua Log?") },
            text = {
                Text(
                    "Log perubahan dan log eksekusi dihapus permanen dari HP ini " +
                        "dan tidak bisa dibatalkan. Snapshot Pulihkan Semua tidak ikut terhapus."
                )
            },
            confirmButton = {
                NeoDialogButton(primary = true, danger = true, onClick = {
                    showClearConfirm = false
                    onClearLog()
                }) { Text("Ya, Hapus", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { showClearConfirm = false }) { Text("Batal") }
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
            title = { Text("Periksa Log Sebelum Keluar") },
            text = {
                Column {
                    Text(
                        "Log berisi perintah shell, outputnya, model HP, dan preset aktif. " +
                            "Pola rahasia umum (token/password/cookie/kunci) sudah tersamar " +
                            "otomatis, tapi redaksi pola tidak bisa menjamin semuanya tertangkap — " +
                            "periksa pratinjau ini sebelum " +
                            when (logAction) {
                                "simpan" -> "menyimpan."
                                "bagikan" -> "membagikan."
                                else -> "menyalin."
                            },
                        fontSize = 13.sp, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .padding(9.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                when {
                                    previewText == null -> "Menyiapkan pratinjau…"
                                    showAllPreview || previewText.length <= 3000 ->
                                        previewText
                                    else -> previewText.take(3000) +
                                        "\n…(pratinjau dipotong; total " +
                                        "${previewText.length} karakter — ketuk " +
                                        "Lihat Semua untuk memeriksa sisanya " +
                                        "sebelum log keluar)"
                                },
                                color = ConsoleFg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (previewText != null && previewText.length > 3000 && !showAllPreview) {
                        NeoDialogButton(modifier = Modifier.weight(1f), onClick = { showAllPreview = true }) {
                            Text("Lihat Semua (${previewText.length} karakter)")
                        }
                    }
                    NeoDialogButton(
                        primary = true,
                        modifier = Modifier.weight(1f),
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
                            "simpan" -> "Ya, Simpan"
                            "bagikan" -> "Ya, Bagikan"
                            else -> "Ya, Salin"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    }
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingLogAction = null }) { Text("Batal") }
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

    // Hero: Panduan Shizuku — yang dicari pengguna baru, langkah bernomor.
    NeoSectionTitle("PANDUAN SHIZUKU")
    Spacer(Modifier.height(8.dp))
    NeoCard(fill = SelectedFill) {
        Text(
            if (ready) "Statusmu: Shizuku siap — optimasi bisa dijalankan."
            else "Statusmu: Shizuku belum jalan — ikuti langkah di bawah.",
            fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp,
        )
        Text(
            "Prasyarat: aplikasi Shizuku terpasang, dan HP + Wi-Fi yang sama untuk " +
                "pairing. Wireless debugging butuh Android 11 ke atas; Android 8–10 " +
                "hanya bisa start Shizuku lewat PC (ADB) atau root.",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(12.dp))
        val steps = listOf(
            "Pasang aplikasi Shizuku (Play Store / GitHub RikkaApps).",
            "Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk Nomor build 7 kali.",
            "Di Opsi Pengembang, nyalakan Debugging nirkabel (Wireless debugging), " +
                "lalu buka \"Pasangkan perangkat dengan kode pasangan\".",
            "Buka Shizuku > \"Start via Wireless debugging\" (Mulai lewat debugging " +
                "nirkabel) > Pairing, masukkan kode 6 digit yang muncul.",
            "Ketuk \"Start\" di Shizuku sampai statusnya berjalan (Running).",
            "Kembali ke Opt Mobileku (tab Beranda) > Minta Izin > setujui.",
            "Bila Shizuku sering mati sendiri, setel baterai Shizuku ke " +
                "\"Tanpa batasan\" dan kunci Shizuku di layar aplikasi terakhir.",
        )
        steps.forEachIndexed { i, step ->
            Row {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(OptYellow)
                        .border(1.dp, LineStrong, CircleShape)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        color = OnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    step, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp),
                )
            }
            if (i < steps.lastIndex) Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(12.dp))
        NeoBanner(
            "Tiap restart HP: Shizuku tanpa root mati dan harus dijalankan ulang " +
                "(langkah 3–5) — itu batas Shizuku, bukan kerusakan aplikasi ini.",
            dot = null,
        )
        Spacer(Modifier.height(12.dp))
        var openShizukuFailed by remember { mutableStateOf(false) }
        NeoButton("Buka Shizuku", fill = OptYellow) {
            openShizukuFailed = !onOpenShizuku()
        }
        if (openShizukuFailed) {
            Text(
                "Aplikasi Shizuku tidak bisa dibuka dari sini — mungkin belum " +
                    "terpasang. Pasang dari Play Store (RikkaApps), lalu kembali.",
                color = ErrorText, fontSize = 13.sp, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).liveResults(),
            )
        }
        Spacer(Modifier.height(8.dp))
        NeoButton("Buka Pengaturan Android", fill = CardSurface) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    Spacer(Modifier.height(20.dp))

    // Sisanya terlipat: satu lipatan terbuka sekali waktu.
    NeoAccordion("Catatan per Merek", openSection == "merek", { toggle("merek") }) {
        NeoCard {
            val brands = listOf(
                Triple("transsion", "Infinix / Tecno / itel (XOS/HiOS) — teruji di Infinix HOT 60 Pro",
                    "Pengaturan > Sistem > Opsi pengembang > Debugging nirkabel. Di " +
                    "sebagian XOS menunya di Pengaturan tambahan. Kunci refresh vendor " +
                    "tran_* hanya ditulis di merek ini (atau bila kuncinya sudah ada)."),
                Triple("xiaomi", "Xiaomi / Redmi / POCO (HyperOS/MIUI) — belum teruji di merek ini",
                    "Selain Debugging nirkabel, sebagian HyperOS meminta \"USB " +
                    "debugging (Security settings)\" dinyalakan juga (kadang butuh " +
                    "masuk akun Mi). Setel baterai Shizuku \"Tanpa batasan\" agar " +
                    "tidak dimatikan penghemat baterai HyperOS."),
                Triple("samsung", "Samsung (One UI) — belum teruji di merek ini",
                    "Opsi pengembang > Wireless debugging > Pair device with pairing " +
                    "code. Bila pairing selalu ditolak, periksa Auto Blocker di " +
                    "Pengaturan > Keamanan dan privasi — matikan sementara saat pairing."),
                Triple("oppo", "Oppo / Realme / OnePlus (ColorOS) — belum teruji di merek ini",
                    "Opsi pengembang > Wireless debugging. Bila ada opsi \"Disable " +
                    "permission monitoring\" / pemantauan izin, nyalakan opsi itu agar " +
                    "izin Shizuku tidak dicabut sistem. Izinkan Shizuku berjalan di latar."),
                Triple("vivo", "Vivo / iQOO (Funtouch/OriginOS) — belum teruji di merek ini",
                    "Opsi pengembang > Wireless debugging. Izinkan autostart dan " +
                    "aktivitas latar untuk Shizuku (Pengaturan baterai / iManager), " +
                    "kalau tidak Shizuku cepat dimatikan sistem."),
                Triple("pixel", "Pixel / AOSP — belum teruji di merek ini",
                    "Jalur standar langkah umum di atas, tanpa langkah tambahan."),
            )
            // Merek HP ini terdeteksi dari MANUFACTURER/BRAND dan
            // catatannya ditaruh paling atas; merek lain tetap ada
            // di bawahnya dengan label belum teruji.
            val deviceGroup = HiddenScanner.deviceVendorGroup()
            val orderedBrands = brands.sortedByDescending { it.first == deviceGroup }
            if (deviceGroup != null) {
                Text(
                    "Merek HP ini terdeteksi: ${Build.MANUFACTURER} ${Build.MODEL} — " +
                        "catatan merekmu di urutan pertama di bawah.",
                    fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
                NeoDivider()
                Spacer(Modifier.height(12.dp))
            }
            orderedBrands.forEachIndexed { i, (group, name, body) ->
                Text(
                    if (group == deviceGroup) "HP ini: $name" else name,
                    fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Text(
                    body, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (i < orderedBrands.lastIndex) {
                    Spacer(Modifier.height(12.dp))
                    NeoDivider()
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Cakupan & Prasyarat", openSection == "cakupan", { toggle("cakupan") }) {
        NeoCard {
            Text(
                "• Hanya profil utama: daftar aplikasi, aksi aplikasi, dan " +
                    "pengaturan yang diubah semuanya menyasar profil utama. Profil kerja, " +
                    "Private Space, Secure Folder, ruang kedua, dan aplikasi kloning " +
                    "di luar sasaran — aplikasi ini tidak mengubah apa pun di sana.\n" +
                     "• Pulihkan Semua mencakup pengaturan yang nilai asalnya tercatat " +
                    "(animasi, baterai, DNS Pribadi, pemindaian Wi-Fi, font, refresh, " +
                    "kunci tersembunyi, penghemat data, kepadatan/ukuran layar). Di luar " +
                    "cakupannya: profil per " +
                    "aplikasi (lepas lewat tab Aplikasi), pangkas cache & optimasi ART " +
                    "(tidak bisa dibatalkan), dan aplikasi yang dinonaktifkan/dicopot " +
                    "(pulihkan lewat tab Aplikasi).\n" +
                    "• Izin QUERY_ALL_PACKAGES dipakai agar daftar aplikasi lengkap " +
                    "(inti tab Aplikasi & pemindai menu tersembunyi). Aplikasi ini " +
                    "tanpa izin INTERNET: daftar aplikasi dan log tidak dikirim ke " +
                    "mana pun.\n" +
                    "• Ukuran data/cache per aplikasi hanya terbaca bila kamu " +
                    "memberi \"Akses penggunaan\" ke Opt Mobileku di Pengaturan " +
                    "Android. Itu bukan izin yang dideklarasikan aplikasi ini " +
                    "dan tidak diminta diam-diam; tanpa akses itu angkanya " +
                    "ditampilkan \"tidak diketahui\".\n" +
                    "• Jurnal perubahan (tab Log) mencatat tiap aksi terverifikasi " +
                    "dan bisa diurungkan satu per satu; pembatasan per aplikasi " +
                    "(data latar, WAKE_LOCK, Game Mode, izin privasi) ikut " +
                    "Pulihkan Semua. Keduanya ikut ekspor cadangan berkas.\n" +
                    "• Data lokal (catatan nilai asal/log) tidak ikut cadangan Android: " +
                    "ganti HP atau copot aplikasi berarti catatan itu hilang — ekspor cadangan " +
                    "berkas di bawah sebelum itu terjadi.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Tab Rahasia", openSection == "rahasia", { toggle("rahasia") }) {
        NeoCard {
            Text(
                "Tab Rahasia (di menu Lainnya) memindai fitur tersembunyi HP kamu: kunci pengaturan di luar Pengaturan " +
                    "(disaring dari system/secure/global) dan menu rahasia aplikasi. Mengubah nilai kunci " +
                    "selalu dicatat nilai asalnya dulu dan ikut Pulihkan Semua. Sebagian kunci hanyalah cerminan sistem " +
                    "yang akan ditimpa lagi oleh HP — hasil verifikasinya di tab itu akan mengatakannya terus terang.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Tile Quick Settings", openSection == "tile", { toggle("tile") }) {
        NeoCard {
            Text(
                "Ganti preset tanpa membuka aplikasi: tarik panel notifikasi dua kali → " +
                    "ikon pensil (edit) → cari tile \"Preset Opt Mobileku\" → tambahkan. " +
                    "Ketuk tile untuk memutar Hemat → Seimbang → Performa. " +
                    "Tile hanya bekerja bila Shizuku sedang jalan; bila belum, ketukan membuka aplikasi ini. " +
                    "Dari layar terkunci tile tidak memutar preset — ketukan membuka " +
                    "aplikasi sesudah kunci dibuka. Bila tile tidak muncul di editor " +
                    "panel, itu batas OEM HP ini (sebagian HyperOS/ColorOS membatasi " +
                    "tile pihak ketiga), bukan kerusakan aplikasi.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Pengingat Sesudah Restart", openSection == "restart", { toggle("restart") }) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Pengingat sesudah restart",
                        fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    )
                    Text(
                        "Shizuku tanpa root mati tiap restart. Bila menyala, " +
                            "Beranda menawarkan terapkan ulang preset/profil " +
                            "terakhir dengan satu ketuk sesudah HP restart, dan " +
                            "satu notifikasi tenang (tanpa bunyi/getar) muncul " +
                            "bila izin notifikasi diberikan dan ada preset/" +
                            "profil tercatat. Tidak ada yang diterapkan " +
                            "diam-diam. Sebagian OEM membatasi autostart, jadi " +
                            "notifikasi bisa tidak muncul — kartu Beranda tetap " +
                            "muncul saat aplikasi dibuka.",
                        color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        if (reminderOn) "Status: Aktif" else "Status: Mati",
                        fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                NeoSwitchPill(
                    title = "Pengingat sesudah restart",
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
            }
            if (reminderOn && android.os.Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Izin notifikasi belum diberikan: kartu tawaran di Beranda " +
                        "tetap bekerja, notifikasi sesudah restart saja yang " +
                        "tidak muncul.",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
                Spacer(Modifier.height(8.dp))
                NeoButton("Izinkan Notifikasi Pengingat", fill = CardSurface) {
                    notifLauncher.launch(
                        android.Manifest.permission.POST_NOTIFICATIONS,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Snapshot & Cadangan", openSection == "cadangan", { toggle("cadangan") }) {
        BackupCard(onAfterImport = onAfterImport)
        Spacer(Modifier.height(12.dp))
        NeoCard {
            Text(
                "Salin catatan nilai asal saja (JSON) untuk diagnosis cepat. Untuk cadangan " +
                    "yang bisa dipulihkan, pakai ekspor berkas di atas — salinan " +
                    "clipboard ini tidak memuat profil aplikasi.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(12.dp))
            NeoButton("Salin Snapshot (JSON)", fill = CardSurface) {
                onCopySnapshot()
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Batas Jujur", openSection == "batas", { toggle("batas") }) {
        NeoCard {
            Text(
                "• Shizuku = hak shell/ADB, BUKAN root. Aplikasi ini tidak bisa (dan tidak mengklaim bisa) mengubah governor CPU/GPU, kernel, atau \"FPS unlock\".\n" +
                    "• Tidak ada \"RAM booster\" yang menutup aplikasi berulang-ulang — itu justru membuat HP lebih lambat.\n" +
                    "• Setiap penulisan pengaturan terverifikasi sesudah ditulis. Bila HP kamu mengabaikan sebuah pengaturan, aplikasi ini bilang terus terang, bukan pura-pura berhasil.\n" +
                    "• Perubahan pengaturan yang nilai asalnya tercatat bisa dibatalkan lewat Pulihkan Semua di Beranda; profil aplikasi dilepas lewat tab Aplikasi, pangkas cache dan optimasi ART tidak bisa dibatalkan.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    NeoAccordion("Riwayat Versi", openSection == "riwayat", { toggle("riwayat") }) {
        NeoCard {
            Text(
                "v0.1: fondasi Shizuku, preset, dan Pulihkan Semua.\n" +
                    "v0.2: tab Aplikasi — batasi, bekukan, nonaktifkan, copot aplikasi " +
                    "sistem yang bisa dipulihkan, daftar lindung.\n" +
                    "v0.3: jaringan & tampilan — DNS Pribadi, penghemat data, pemindaian " +
                    "Wi-Fi, font, refresh rate, kepadatan/ukuran layar.\n" +
                    "v0.4: profil per aplikasi Mode Game / Mode Tidur.\n" +
                    "v0.5: ekspor Log ke berkas dan tile Quick Settings.\n" +
                    "v0.6: tab Rahasia — kunci pengaturan dan menu tersembunyi.\n" +
                    "v0.7: tab Terminal — konsol shell lewat Shizuku.\n" +
                    "v0.8: pengaman diperkuat, cadangan berkas, ukuran aplikasi, " +
                    "kompilasi profil kecepatan, diagnosis baterai, pulihkan massal.\n" +
                    "v0.9: tampilan premium, navbar kapsul melayang, ikon vektor.\n" +
                    "v0.9.1: tema tunggal Kuning Dirapikan.",
                fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
    Spacer(Modifier.height(20.dp))
    Text(
        "Opt Mobileku v${BuildConfig.VERSION_NAME} • Tanpa iklan, tanpa internet, " +
            "tanpa analytics. Semua data hanya di HP ini.",
        color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Cadangan berkas snapshot+profil (v0.8) via pemilih berkas sistem
 * (SAF, tanpa izin baru). Ekspor menulis envelope berversi+checksum;
 * impor memvalidasi ketat, menampilkan pratinjau, dan hanya
 * memulihkan DATA sesudah konfirmasi — setting tidak langsung
 * diterapkan. Impor gagal tidak merusak data lama.
 */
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
            message = "Ekspor dibatalkan — berkas tidak ditulis."
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        val text = pendingFile().readText()
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(text.toByteArray(Charsets.UTF_8))
                        } ?: error("stream kosong")
                    }.isSuccess
                } finally {
                    // Teks polos cadangan tidak tertinggal di cache,
                    // sukses maupun gagal tulis.
                    runCatching { pendingFile().delete() }
                }
            }
            message = if (ok) {
                "Cadangan tersimpan ke berkas pilihanmu. Simpan di tempat aman: " +
                    "berkas ini berisi daftar aplikasi berprofil dan nilai asal " +
                    "pengaturan HP ini." + (note?.let { "\n$it" } ?: "")
            } else {
                "Ekspor gagal ditulis ke berkas pilihanmu — coba lagi."
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            message = "Impor dibatalkan — data lama tidak berubah."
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
                        "Berkas tidak bisa dibaca — impor dibatalkan, data lama utuh.",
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
            "Ekspor catatan nilai asal + profil per aplikasi + keadaan asal profil + " +
                "jurnal perubahan + keadaan asal pembatasan per aplikasi " +
                "ke satu berkas JSON berversi dengan checksum, agar jalan " +
                "pulang tidak hilang saat aplikasi dicopot atau ganti HP. " +
                "Berkas berisi daftar aplikasi berprofil dan nilai asal " +
                "pengaturan — simpan seperti data pribadi, jangan dibagikan " +
                "sembarangan.\n\n" +
                "Impor memvalidasi berkas secara ketat dan menampilkan " +
                "pratinjau dulu. Impor hanya memulihkan data catatan/profil; " +
                "pengaturan TIDAK langsung diterapkan — sesudah impor, pakai " +
                "Pulihkan Semua / Lepas Profil / Terapkan Ulang Semua Profil " +
                "bila memang mau menerapkannya.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(12.dp))
        NeoButton(
            "Ekspor Cadangan ke Berkas",
            fill = OptYellow,
            enabled = !busy,
        ) {
            busy = true
            scope.launch {
                val (text, note) = withContext(Dispatchers.IO) {
                    BackupEnvelope.buildExport(context)
                }
                busy = false
                if (text == null) {
                    message = note ?: "Ekspor gagal — data lokal tidak terbaca."
                } else {
                    val written = withContext(Dispatchers.IO) {
                        runCatching { pendingFile().writeText(text) }.isSuccess
                    }
                    if (!written) {
                        message = "Ekspor gagal disiapkan — coba lagi."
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
        Spacer(Modifier.height(8.dp))
        NeoButton(
            "Impor Cadangan dari Berkas",
            fill = CardSurface,
            enabled = !busy,
        ) { importLauncher.launch(arrayOf("*/*")) }
        val msg = message
        if (msg != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                msg,
                fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.liveResults(),
            )
        }
    }

    val parsed = preview
    if (parsed != null) {
        val exportedText = remember(parsed.exportedAtMs) {
            SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.US)
                .format(Date(parsed.exportedAtMs))
        }
        NeoDialog(
            onDismissRequest = { preview = null },
            title = { Text("Pratinjau Impor Cadangan") },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Diekspor: $exportedText" +
                            (parsed.appVersion?.let { " • Opt Mobileku v$it" } ?: "") +
                            (parsed.deviceLabel?.let { "\nDari perangkat: $it" } ?: "") +
                            "\n\nIsi berkas:\n" +
                            "• Catatan nilai asal: ${parsed.snapshot.length()} entri\n" +
                            "• Profil per aplikasi: ${parsed.profiles.length()} aplikasi\n" +
                            "• Keadaan asal profil: ${parsed.profileSnapshots.length()} aplikasi\n" +
                            "• Jurnal perubahan: " +
                            (parsed.journal?.optJSONArray("entries")?.length()?.let {
                                "$it entri"
                            } ?: "tidak ada di berkas format lama — jurnal lokal dipertahankan") +
                            "\n• Pembatasan per aplikasi: " +
                            (parsed.appRestrictions?.length()?.let { "$it aplikasi" }
                                ?: "tidak ada di berkas format lama — data lokal dipertahankan") +
                            "\n\n" +
                            (if (previewCurrent.first < 0) {
                                "Data lokal saat ini rusak/terkarantina dan akan " +
                                    "DIGANTI seluruhnya oleh isi berkas ini " +
                                    "(impor ini juga jalan pemulihannya). "
                            } else {
                                "Data saat ini di HP ini (" +
                                    "${previewCurrent.first} catatan nilai asal, " +
                                    "${previewCurrent.second} profil, " +
                                    "${previewCurrent.third} keadaan asal profil) akan DIGANTI " +
                                    "seluruhnya oleh isi berkas ini. "
                            }) +
                            "Pengaturan HP tidak langsung berubah; " +
                            "penerapan tetap aksi terpisah sesudah impor." +
                            "\n\nEntri catatan yang akan diimpor " +
                            "(kunci = nilai asal; inilah yang kelak ditulis " +
                            "Pulihkan Semua):\n" +
                            parsed.snapshot.keys().asSequence().sorted()
                                .joinToString("\n") { id ->
                                    "• $id = " + if (parsed.snapshot.isNull(id)) {
                                        "(tidak ada — Pulihkan menghapus kunci ini)"
                                    } else {
                                        parsed.snapshot.optString(id)
                                    }
                                } +
                            if (parsed.risky.isNotEmpty()) {
                                "\n\nPerhatian — ${parsed.risky.size} entri berisiko " +
                                    "butuh persetujuan eksplisitmu (kunci tak dikenal/" +
                                    "vendor atau penghapusan kunci):\n" +
                                    parsed.risky.joinToString("\n") { "• $it" }
                            } else {
                                ""
                            } +
                            if (parsed.rejected.isNotEmpty()) {
                                "\n\nPerhatian: ${parsed.rejected.size} entri dilewati pagar " +
                                    "validasi dan tidak akan diimpor:\n" +
                                    parsed.rejected.take(10)
                                        .joinToString("\n") { "• $it" } +
                                    if (parsed.rejected.size > 10) {
                                        "\n• …dan ${parsed.rejected.size - 10} lainnya"
                                    } else {
                                        ""
                                    }
                            } else {
                                ""
                            },
                        fontSize = 13.sp, lineHeight = 18.sp,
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
                                "Impor selesai: ${parsed.snapshot.length()} entri " +
                                    "catatan nilai asal, ${parsed.profiles.length()} profil, " +
                                    "${parsed.profileSnapshots.length()} keadaan asal profil" +
                                    (parsed.journal?.optJSONArray("entries")?.length()?.let {
                                        ", $it entri jurnal"
                                    } ?: "") +
                                    (parsed.appRestrictions?.length()?.let {
                                        ", $it pembatasan per aplikasi"
                                    } ?: "") +
                                    " dipulihkan sebagai data. Pengaturan belum diterapkan — " +
                                    "pakai Pulihkan Semua di Beranda atau profil di tab " +
                                    "Aplikasi bila mau menerapkannya."
                                )
                            if (error == null) onAfterImport()
                        }
                    },
                ) {
                    Text(
                        if (parsed.risky.isNotEmpty()) {
                            "Ya, Impor Termasuk ${parsed.risky.size} Entri Berisiko"
                        } else {
                            "Ya, Impor Data Ini"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { preview = null }) { Text("Batal") }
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
    sb.append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        sb.append("\nRAM total: ${formatBytes(mi.totalMem)}")
    }
    runCatching {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        sb.append("\nPenyimpanan: ${formatBytes(free)} bebas dari ${formatBytes(total)}")
    }
    runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) {
            sb.append("\nBaterai: ${level * 100 / scale}%")
        }
    }
    return sb.toString()
}

private fun boolText(v: Boolean?): String = when (v) {
    true -> "Aktif"
    false -> "Mati"
    null -> "belum terbaca"
}
