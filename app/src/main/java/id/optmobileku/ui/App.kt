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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import id.optmobileku.core.BatteryDiag
import id.optmobileku.core.Optimizer
import id.optmobileku.data.BackupEnvelope
import id.optmobileku.data.CrashLogger
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Tujuan navigasi utama. Enum (bukan indeks Int) agar tombol seperti
 * "Lihat Panduan" tidak bisa lagi salah membuka tab lain.
 */
private enum class Tab(val label: String, val glyph: String) {
    Beranda("Beranda", "⌂"),
    Optimasi("Optimasi", "⚡"),
    Aplikasi("Aplikasi", "▦"),
    Rahasia("Rahasia", "🔍"),
    Terminal("Terminal", ">_"),
    Log("Log", "☰"),
    Info("Info", "ⓘ"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptMobilekuApp() {
    OptMobilekuTheme {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        var tab by rememberSaveable { mutableStateOf(Tab.Beranda) }
        var showMore by rememberSaveable { mutableStateOf(false) }
        val sheetState = rememberModalBottomSheetState()
        var shizukuState by remember { mutableStateOf(ShizukuCtl.state(context)) }
        var current by remember { mutableStateOf<Optimizer.CurrentState?>(null) }
        var presetLabel by remember { mutableStateOf(OptStore.getPreset(context)) }
        var hasSnapshot by remember { mutableStateOf(OptStore.hasSnapshot(context)) }
        var busy by remember { mutableStateOf<String?>(null) }
        var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
        var logLines by remember { mutableStateOf(OptStore.readLog(context)) }
        var execLines by remember { mutableStateOf(OptStore.readExecLog(context)) }
        var snapshotNotice by remember { mutableStateOf(OptStore.snapshotNotice(context)) }
        var showNewSnapshotConfirm by remember { mutableStateOf(false) }
        var showRestoreConfirm by remember { mutableStateOf(false) }
        var showDexoptConfirm by remember { mutableStateOf(false) }
        var netBusy by remember { mutableStateOf<String?>(null) }
        // Posisi scroll per tab gulir: pindah tab tidak mewarisi offset
        // tab sebelumnya dan tidak hilang saat activity dibuat ulang.
        val berandaScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
        val optimasiScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
        val infoScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }

        fun reloadLocal() {
            presetLabel = OptStore.getPreset(context)
            hasSnapshot = OptStore.hasSnapshot(context)
            snapshotNotice = OptStore.snapshotNotice(context)
            logLines = OptStore.readLog(context)
            execLines = OptStore.readExecLog(context)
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

        LaunchedEffect(Unit) { refreshShizuku() }

        fun doAction(name: String, block: suspend () -> List<Optimizer.TweakResult>) {
            if (busy != null) return
            busy = name
            scope.launch {
                results = runCatching { block() }.getOrElse {
                    listOf(Optimizer.TweakResult(name, false, "Error: ${it.message}"))
                }
                busy = null
                if (ShizukuCtl.isReady()) current = Optimizer.readCurrentState()
                reloadLocal()
                // Segarkan tile Quick Settings (subtitle preset) sesudah aksi.
                PresetTileService.requestRefresh(context)
            }
        }

        // Back dari tab selain Beranda kembali ke Beranda dulu,
        // tidak langsung keluar aplikasi.
        BackHandler(enabled = tab != Tab.Beranda && !showMore) { tab = Tab.Beranda }

        val hasCrash = remember(tab, logLines) { CrashLogger.read(context) != null }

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
            // Header tetap (di luar scroll) bebas status bar/cutout.
            Row(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(OptYellow)
                        .border(2.5.dp, Ink, RoundedCornerShape(9.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                        .clearAndSetSemantics { }
                ) { Text("⚡", fontSize = 18.sp) }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Opt Mobileku",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "v${BuildConfig.VERSION_NAME}",
                    color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                )
            }
            Box(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(2.5.dp)
                    .background(Ink)
                    .clearAndSetSemantics { }
            )

            // Area konten: keyboard tidak menutupi textfield di tab
            // mana pun (Terminal, pencarian, DNS, nilai Rahasia).
            Box(
                Modifier
                    .weight(1f)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .imePadding()
            ) {
                val scrollState = when (tab) {
                    Tab.Beranda -> berandaScroll
                    Tab.Optimasi -> optimasiScroll
                    Tab.Info -> infoScroll
                    else -> null
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (scrollState != null) Modifier.verticalScroll(scrollState)
                            else Modifier
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp)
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
                                OptStore.clearSnapshotNotice(context)
                                reloadLocal()
                            },
                            onStartNewSnapshot = { showNewSnapshotConfirm = true },
                            busy = busy,
                            results = results,
                            onRefreshShizuku = { refreshShizuku() },
                            onRequestPermission = { ShizukuCtl.requestPermission() },
                            onInstallShizuku = { ShizukuCtl.openInStore(context) },
                            onGoInfo = { tab = Tab.Info },
                            onPreset = { preset ->
                                doAction("Preset ${preset.label}") {
                                    Optimizer.applyPreset(context, preset)
                                }
                            },
                            onRestore = { showRestoreConfirm = true },
                        )
                        Tab.Optimasi -> OptimasiTab(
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
                            onCopyText = { copyToClipboard(context, "optmobileku-kunci", it) },
                            onAfterAction = { reloadLocal() },
                        )
                        Tab.Terminal -> TerminalTab(
                            ready = shizukuState == ShizukuCtl.State.READY,
                        )
                        Tab.Log -> LogTab(
                            logLines = logLines,
                            execLines = execLines,
                            onCopyLog = {
                                val combined = buildString {
                                    append("=== LOG PERUBAHAN ===\n")
                                    append(logLines.joinToString("\n"))
                                    append("\n\n=== LOG EKSEKUSI (perintah + exit + output, rahasia tersamar) ===\n")
                                    append(execLines.joinToString("\n"))
                                }
                                copyToClipboard(
                                    context, "optmobileku-log",
                                    OptStore.redactSecrets(combined),
                                    sensitive = true,
                                )
                            },
                            onClearLog = {
                                OptStore.clearLog(context)
                                reloadLocal()
                            },
                            onCopyCrash = {
                                CrashLogger.read(context)?.let {
                                    copyToClipboard(
                                        context, "optmobileku-crash",
                                        OptStore.redactSecrets(it),
                                        sensitive = true,
                                    )
                                }
                            },
                            hasCrash = hasCrash,
                        )
                        Tab.Info -> InfoTab(onAfterImport = { reloadLocal() })
                    }
                    if (scrollState != null) Spacer(Modifier.height(8.dp))
                }
            }

            // Strip status dekat tab bar: umpan balik aksi terlihat
            // tanpa scroll ke kartu Hasil di ujung daftar.
            val stripBusy = busy ?: netBusy
            if (stripBusy != null || results.isNotEmpty()) {
                val counted = results.filter { !it.info }
                val okCount = counted.count { it.success }
                val failCount = counted.size - okCount
                Row(
                    Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                stripBusy != null -> OptBlue
                                failCount > 0 -> ErrorFill
                                else -> SuccessFill
                            }
                        )
                        .border(2.5.dp, Ink, RoundedCornerShape(10.dp))
                        .liveResults()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (stripBusy != null) {
                            "⏳ Sedang menjalankan: $stripBusy…"
                        } else {
                            "Hasil terakhir: $okCount berhasil, $failCount gagal — " +
                                "rincian di kartu Hasil."
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (stripBusy == null) {
                        TextButton(
                            onClick = { results = emptyList() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Tutup", fontWeight = FontWeight.Black) }
                    }
                }
            }

            // Tab bar: 4 tujuan utama + Lainnya (Rahasia/Log/Info).
            // 7 item lama hanya ~40x32dp di layar 360dp; 5 item memberi
            // target >= 56dp dan label terbaca di font-scale besar.
            Row(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val primary = listOf(Tab.Beranda, Tab.Optimasi, Tab.Aplikasi, Tab.Terminal)
                primary.forEach { t ->
                    TabBarItem(
                        label = t.label,
                        glyph = t.glyph,
                        selected = tab == t,
                        contentDescription = "Tab ${t.label}",
                        modifier = Modifier.weight(1f),
                    ) { tab = t }
                }
                val inMore = tab == Tab.Rahasia || tab == Tab.Log || tab == Tab.Info
                TabBarItem(
                    label = if (inMore) tab.label else "Lainnya",
                    glyph = "⋯",
                    selected = inMore,
                    contentDescription = if (inMore) {
                        "Tab Lainnya, saat ini ${tab.label}. Ketuk untuk Rahasia, Log, Info"
                    } else {
                        "Tab Lainnya: Rahasia, Log, Info"
                    },
                    badge = hasCrash && tab != Tab.Log,
                    modifier = Modifier.weight(1f),
                ) { showMore = true }
            }
        }

        if (showMore) {
            ModalBottomSheet(
                onDismissRequest = { showMore = false },
                sheetState = sheetState,
                containerColor = Paper,
            ) {
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp)
                ) {
                    NeoSectionTitle("LAINNYA")
                    Spacer(Modifier.height(8.dp))
                    val moreTabs = listOf(
                        Tab.Rahasia to "Kunci setting & menu tersembunyi",
                        Tab.Log to "Log perubahan, eksekusi, dan crash",
                        Tab.Info to "Panduan Shizuku per merek & batas jujur",
                    )
                    moreTabs.forEach { (t, desc) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (tab == t) OptYellow else Color.White)
                                .border(2.5.dp, Ink, RoundedCornerShape(12.dp))
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "Tab ${t.label}. $desc"
                                }
                                .selectable(selected = tab == t, role = Role.Tab) {
                                    tab = t
                                    showMore = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                t.glyph,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .width(36.dp)
                                    .clearAndSetSemantics { },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(t.label, fontWeight = FontWeight.Black, fontSize = 15.sp)
                                Text(desc, color = Muted, fontSize = 12.5.sp)
                                if (t == Tab.Log && hasCrash) {
                                    Text(
                                        "Ada log crash terakhir",
                                        color = ErrorText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            if (tab == t) {
                                Text(
                                    "✓",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    modifier = Modifier.clearAndSetSemantics { },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        if (showRestoreConfirm) {
            AlertDialog(
                onDismissRequest = { showRestoreConfirm = false },
                title = { Text("Pulihkan Semua?", fontWeight = FontWeight.Black) },
                text = {
                    Text(
                        "Setting yang punya snapshot (animasi, baterai, DNS Pribadi, scan WiFi, font, " +
                            "refresh, kunci tersembunyi, penghemat data, wm density/size) dikembalikan " +
                            "ke nilai asalnya. Di luar cakupan: profil per aplikasi (lepas lewat tab " +
                            "Aplikasi), pangkas cache & optimasi ART (tidak bisa dibatalkan), dan " +
                            "aplikasi yang dinonaktifkan/dicopot (pulihkan lewat tab Aplikasi). " +
                            "Hasil per butir ditampilkan apa adanya bila ada yang gagal."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showRestoreConfirm = false
                        doAction("Pulihkan Semua") { Optimizer.restoreAll(context) }
                    }) { Text("Ya, Pulihkan", fontWeight = FontWeight.Black) }
                },
                dismissButton = {
                    TextButton(onClick = { showRestoreConfirm = false }) { Text("Batal") }
                }
            )
        }

        if (showNewSnapshotConfirm) {
            AlertDialog(
                onDismissRequest = { showNewSnapshotConfirm = false },
                title = { Text("Mulai Snapshot Baru?", fontWeight = FontWeight.Black) },
                text = {
                    Text(
                        "Snapshot lama rusak dan sudah dikarantina untuk diagnosis; jalan pulang " +
                            "ke nilai asal lama tidak tersedia lagi. Mulai snapshot baru berarti " +
                            "keadaan HP saat ini jadi titik asal berikutnya. Lanjutkan hanya bila " +
                            "kamu sadar konsekuensinya."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showNewSnapshotConfirm = false
                        OptStore.startNewSnapshotAfterCorruption(context)
                        reloadLocal()
                    }) { Text("Ya, Mulai Baru", fontWeight = FontWeight.Black) }
                },
                dismissButton = {
                    TextButton(onClick = { showNewSnapshotConfirm = false }) { Text("Batal") }
                }
            )
        }

        if (showDexoptConfirm) {
            AlertDialog(
                onDismissRequest = { showDexoptConfirm = false },
                title = { Text("Optimasi Aplikasi (ART)?", fontWeight = FontWeight.Black) },
                text = {
                    Text("Android akan mengompilasi ulang aplikasi di latar. HP bisa terasa sibuk/hangat selama beberapa menit — itu normal dan berhenti sendiri. Lanjutkan?")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDexoptConfirm = false
                        doAction("Optimasi ART") { listOf(Optimizer.runBgDexopt(context)) }
                    }) { Text("Jalankan", fontWeight = FontWeight.Black) }
                },
                dismissButton = {
                    TextButton(onClick = { showDexoptConfirm = false }) { Text("Batal") }
                }
            )
        }
    }
}

@Composable
private fun TabBarItem(
    label: String,
    glyph: String,
    selected: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) OptYellow else Color.White)
            .border(2.5.dp, Ink, RoundedCornerShape(10.dp))
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            }
            .selectable(selected = selected, role = Role.Tab) { onClick() }
    ) {
        Column(
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 2.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                glyph,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 18.sp,
                modifier = Modifier.clearAndSetSemantics { },
            )
            Text(
                label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(OptRed)
                    .border(2.dp, Ink, CircleShape)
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
) {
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
    }
}

// ---------------- Beranda ----------------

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
    onGoInfo: () -> Unit,
    onPreset: (Optimizer.Preset) -> Unit,
    onRestore: () -> Unit,
) {
    // Kartu Shizuku
    val (dotOn, title, desc) = when (shizukuState) {
        ShizukuCtl.State.READY -> Triple(true, "Shizuku Siap ✓", "Optimasi bisa dijalankan. Semua penulisan diverifikasi baca-balik.")
        ShizukuCtl.State.NOT_INSTALLED -> Triple(false, "Shizuku Belum Terpasang", "Opt Mobileku butuh aplikasi Shizuku untuk optimasi tanpa root.")
        ShizukuCtl.State.NOT_RUNNING -> Triple(false, "Shizuku Belum Jalan", "Aktifkan Shizuku dulu lewat Wireless Debugging (lihat tab Info), lalu kembali ke sini.")
        ShizukuCtl.State.DENIED -> Triple(null, "Izin Shizuku Belum Diberikan", "Ketuk tombol di bawah dan setujui dialog izin Shizuku.")
        ShizukuCtl.State.NOT_BOUND -> Triple(null, "Menghubungkan ke Shizuku…", "Sedang menyambungkan service shell. Bila lama, ketuk Segarkan.")
    }
    NeoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(dotOn)
            Text("  $title", fontWeight = FontWeight.Black, fontSize = 16.sp)
        }
        Text(desc, color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(9.dp))
        when (shizukuState) {
            ShizukuCtl.State.NOT_INSTALLED -> NeoButton("Pasang Shizuku", fill = OptYellow) { onInstallShizuku() }
            ShizukuCtl.State.NOT_RUNNING -> NeoButton("Lihat Panduan", fill = Color.White) { onGoInfo() }
            ShizukuCtl.State.DENIED -> NeoButton("Minta Izin Shizuku", fill = OptYellow) { onRequestPermission() }
            else -> NeoButton("Segarkan Status", fill = Color.White) { onRefreshShizuku() }
        }
    }
    Spacer(Modifier.height(11.dp))

    // Pemberitahuan integritas snapshot (korup terkarantina / pulih dari .bak)
    if (snapshotNotice != null) {
        NeoCard(fill = WarnFill) {
            Text(
                if (snapshotNotice.blocked) "⚠️ Snapshot Rusak — Perubahan Diblokir"
                else "⚠️ Snapshot Dipulihkan dari Cadangan",
                fontWeight = FontWeight.Black, fontSize = 15.sp,
            )
            Text(
                snapshotNotice.text,
                color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 5.dp),
            )
            Spacer(Modifier.height(9.dp))
            if (snapshotNotice.blocked) {
                NeoButton("Mulai Snapshot Baru", fill = OptRed, textColor = Ink) {
                    onStartNewSnapshot()
                }
            } else {
                NeoButton("Tutup Pemberitahuan", fill = Color.White) { onDismissSnapshotNotice() }
            }
        }
        Spacer(Modifier.height(11.dp))
    }

    // Kartu perangkat
    NeoCard {
        Text(deviceTitle(), fontWeight = FontWeight.Black, fontSize = 15.sp)
        Text(deviceInfo(context), color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
        if (current != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Animasi saat ini: ${current.animationScale ?: "bawaan (1.0)"} • " +
                    "Penghemat: ${boolText(current.powerSaverOn)} • Adaptif: ${boolText(current.adaptiveBatteryOn)}",
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
            )
        } else if (shizukuState == ShizukuCtl.State.READY) {
            Text("Membaca setting saat ini…", color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
    Spacer(Modifier.height(11.dp))

    // Diagnosa baterai & Doze baca-saja (v0.8): dimuat atas ketukan,
    // bukan otomatis, agar membuka Beranda tidak menjalankan dumpsys.
    val diagScope = rememberCoroutineScope()
    var diagnosis by remember { mutableStateOf<BatteryDiag.Diagnosis?>(null) }
    var diagBusy by remember { mutableStateOf(false) }
    NeoCard {
        NeoSectionTitle("DIAGNOSA BATERAI & DOZE")
        Text(
            "Diagnosa baca-saja — tidak mengubah apa pun dan tidak mengklaim " +
                "hemat sekian persen. Nilai yang tidak terbaca ditampilkan " +
                "\"tidak diketahui\".",
            color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 3.dp),
        )
        val diag = diagnosis
        if (diag != null) {
            Spacer(Modifier.height(7.dp))
            Text(
                diag.lines.joinToString("\n") { "${it.first}: ${it.second}" },
                fontSize = 13.sp, lineHeight = 18.sp,
            )
            if (!diag.dozeReadable) {
                Text(
                    "Bagian Doze butuh Shizuku siap agar terbaca.",
                    color = Muted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        NeoButton(
            text = when {
                diagBusy -> "Memuat Diagnosa…"
                diag == null -> "Muat Diagnosa"
                else -> "↻ Muat Ulang Diagnosa"
            },
            fill = Color.White,
            enabled = !diagBusy && busy == null,
        ) {
            diagBusy = true
            diagScope.launch {
                diagnosis = runCatching { BatteryDiag.load(context) }.getOrNull()
                diagBusy = false
            }
        }
    }
    Spacer(Modifier.height(11.dp))

    NeoSectionTitle("PRESET 1-TAP")
    Text(
        "Preset aktif: $presetLabel",
        color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp)
    )
    val ready = shizukuState == ShizukuCtl.State.READY
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        PresetButton(
            "🔋\nHemat", Modifier.weight(1f), ready && busy == null,
            active = presetLabel.startsWith(Optimizer.Preset.HEMAT.label),
        ) { onPreset(Optimizer.Preset.HEMAT) }
        PresetButton(
            "⚖️\nSeimbang", Modifier.weight(1f), ready && busy == null,
            active = presetLabel.startsWith(Optimizer.Preset.SEIMBANG.label),
        ) { onPreset(Optimizer.Preset.SEIMBANG) }
        PresetButton(
            "🎮\nPerforma", Modifier.weight(1f), ready && busy == null,
            active = presetLabel.startsWith(Optimizer.Preset.PERFORMA.label),
        ) { onPreset(Optimizer.Preset.PERFORMA) }
    }
    if (!ready) {
        Text(
            "Preset aktif setelah Shizuku siap. Tanpa Shizuku, aplikasi ini mode lihat saja.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
        )
    }
    Spacer(Modifier.height(12.dp))

    ResultsCard(busy = busy, results = results)

    NeoButton(
        text = if (hasSnapshot) "↩️  Pulihkan Semua ke Awal" else "Belum Ada yang Diubah",
        fill = if (hasSnapshot) OptRed else Color.White,
        textColor = if (hasSnapshot) Ink else Muted,
        enabled = hasSnapshot && busy == null,
    ) { onRestore() }
    if (hasSnapshot) {
        Text(
            "Snapshot nilai asal tersimpan. Pulihkan Semua mencakup setting bersnapshot " +
                "(termasuk DNS, penghemat data, wm, kunci tersembunyi); profil aplikasi, " +
                "pangkas cache, dan dexopt di luar cakupannya.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun PresetButton(
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(modifier = modifier.padding(end = 4.dp, bottom = 4.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .offset(x = 4.dp, y = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Ink)
                .clearAndSetSemantics { }
        )
        val spoken = spokenLabel(label)?.let {
            if (active) "Preset $it, aktif" else "Preset $it"
        }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        active -> OptYellow
                        enabled -> Color.White
                        else -> DisabledFillSoft
                    }
                )
                .border(2.5.dp, Ink, RoundedCornerShape(12.dp))
                .then(
                    if (spoken != null) {
                        Modifier.semantics(mergeDescendants = true) {
                            contentDescription = spoken
                        }
                    } else {
                        Modifier
                    }
                )
                .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                    onClick()
                }
                .padding(horizontal = 6.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (active) "✓ $label" else label,
                fontWeight = FontWeight.Black,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = if (enabled || active) Ink else DisabledText,
            )
        }
    }
}

@Composable
fun ResultsCard(busy: String?, results: List<Optimizer.TweakResult>) {
    if (busy != null) {
        NeoCard(fill = OptBlue, modifier = Modifier.liveResults()) {
            Text("⏳ Sedang menjalankan: $busy…", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
        }
        Spacer(Modifier.height(11.dp))
        return
    }
    if (results.isEmpty()) return
    NeoCard(
        fill = if (results.filter { !it.info }.all { it.success }) SuccessFill else ErrorFill,
        modifier = Modifier.liveResults(),
    ) {
        Text("Hasil terakhir:", fontWeight = FontWeight.Black, fontSize = 13.5.sp)
        results.forEach { r ->
            Text(
                "${if (r.info) "ℹ" else if (r.success) "✓" else "✕"} ${r.name} — ${r.detail}",
                fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
    Spacer(Modifier.height(11.dp))
}

// ---------------- Optimasi ----------------

@Composable
private fun OptimasiTab(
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
    if (!ready) {
        NeoCard(fill = WarnFill) {
            Text("Mode lihat saja", fontWeight = FontWeight.Black, fontSize = 15.sp)
            Text(
                "Aktifkan Shizuku dulu (tab Beranda / Info) — tanpa Shizuku, tombol optimasi sengaja dimatikan daripada pura-pura jalan.",
                color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp)
            )
        }
        Spacer(Modifier.height(11.dp))
    }

    // Hasil di atas: terlihat tanpa scroll ke ujung daftar panjang.
    ResultsCard(busy = busy, results = results)

    NeoSectionTitle("KELANCARAN")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text("Skala Animasi", fontWeight = FontWeight.Black, fontSize = 15.sp)
        Text(
            "Jendela + transisi + animator sekaligus. Saat ini: ${current?.animationScale ?: "bawaan (1.0)"}",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp)
        )
        Spacer(Modifier.height(9.dp))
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
    }
    Spacer(Modifier.height(11.dp))

    NeoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Optimasi Aplikasi (ART)", fontWeight = FontWeight.Black, fontSize = 15.sp)
                Text(
                    "Kompilasi ulang semua aplikasi pakai profil (bg-dexopt) — jalan di latar, HP sibuk beberapa menit.",
                    color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp)
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        NeoButton("▶ Jalankan bg-dexopt", enabled = ready && busy == null) { onDexopt() }
    }
    Spacer(Modifier.height(11.dp))

    NeoCard {
        Text("Pangkas Cache", fontWeight = FontWeight.Black, fontSize = 15.sp)
        Text(
            "Bersihkan cache SEMUA aplikasi sekaligus. Hanya cache — data aplikasi tidak disentuh.",
            color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp)
        )
        Spacer(Modifier.height(9.dp))
        NeoButton("Bersihkan Cache", fill = Color.White, enabled = ready && busy == null) { onTrim() }
    }
    Spacer(Modifier.height(12.dp))

    NeoSectionTitle("BATERAI")
    Spacer(Modifier.height(7.dp))
    ToggleCard(
        title = "Penghemat Baterai",
        desc = "Mode hemat daya sistem (cmd power set-mode).",
        on = current?.powerSaverOn,
        enabled = ready && busy == null,
    ) { onPowerSaver(it) }
    Spacer(Modifier.height(11.dp))
    ToggleCard(
        title = "Baterai Adaptif",
        desc = "Android membatasi aplikasi yang jarang dipakai secara otomatis.",
        on = current?.adaptiveBatteryOn,
        enabled = ready && busy == null,
    ) { onAdaptive(it) }

    NetDisplaySection(ready = ready, onAfterAction = onAfterAction, onBusyChange = onNetBusy)
}

@Composable
private fun ToggleCard(
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    NeoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Black, fontSize = 15.sp)
                Text(desc, color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp))
                Text(
                    when (on) {
                        true -> "Status: ON ✓"
                        false -> "Status: OFF"
                        null -> "Status: belum terbaca"
                    },
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)
                )
            }
            NeoSwitchPill(title = title, on = on, enabled = enabled, onChange = onChange)
        }
    }
}

// ---------------- Log ----------------

@Composable
private fun LogTab(
    logLines: List<String>,
    execLines: List<String>,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit,
    onCopyCrash: () -> Unit,
    hasCrash: Boolean,
) {
    val anyLog = logLines.isNotEmpty() || execLines.isNotEmpty()
    val context = LocalContext.current

    // ---- Ekspor log ke file (v0.5) ----
    var pendingExport by remember { mutableStateOf<String?>(null) }
    // Aksi log yang menunggu pratinjau+peringatan: simpan/bagikan/salin.
    var pendingLogAction by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri != null && text != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            }
        }
    }
    fun exportFileName(): String =
        "optmobileku-log-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".txt"
    fun shareLogFile() {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            // Ekspor lama tidak menumpuk di cache: hapus sebelum menulis baru.
            dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
            val f = File(dir, exportFileName())
            f.writeText(OptStore.buildExportText(context))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, f.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Bagikan log"))
        }
    }

    // ---- Ringkasan hitungan (v0.5) ----
    val okCount = logLines.count { it.contains("✓") }
    val failCount = logLines.count { it.contains("GAGAL") }

    // LazyColumn: log ratusan baris tidak dikomposisi sekaligus, dan
    // tombol aksi berada di atas (tidak terkubur sesudah seluruh log).
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item { NeoSectionTitle("RINGKASAN") }
        item {
            NeoCard {
                Text(
                    "✓ Perubahan berhasil tercatat: $okCount\n" +
                        "✗ Gagal: $failCount\n" +
                        "Total: ${logLines.size} baris log perubahan • " +
                        "${execLines.size} baris log eksekusi",
                    fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
        }
        item {
            NeoButton("💾 Ekspor Log — Simpan sebagai File", fill = OptYellow, enabled = anyLog) {
                pendingLogAction = "simpan"
            }
        }
        item {
            NeoButton("📤 Ekspor Log — Bagikan File", fill = Color.White, enabled = anyLog) {
                pendingLogAction = "bagikan"
            }
        }
        item {
            NeoButton("📋 Salin Log (Perubahan + Eksekusi)", fill = Color.White, enabled = anyLog) {
                pendingLogAction = "salin"
            }
        }
        item {
            NeoButton("🗑️ Hapus Log", fill = Color.White, enabled = anyLog) {
                showClearConfirm = true
            }
        }
        if (hasCrash) {
            item {
                NeoButton("📋 Salin Log Crash Terakhir", fill = OptRed, textColor = Ink) {
                    onCopyCrash()
                }
            }
        }
        item {
            Spacer(Modifier.height(5.dp))
            NeoSectionTitle("LOG PERUBAHAN")
        }
        if (logLines.isEmpty()) {
            item {
                NeoCard {
                    Text("Belum ada perubahan tercatat.", color = Muted, fontSize = 13.sp)
                }
            }
        } else {
            items(logLines.asReversed()) { line ->
                SelectionContainer {
                    Text(line, fontSize = 12.5.sp, lineHeight = 17.sp)
                }
            }
        }
        item {
            Spacer(Modifier.height(5.dp))
            NeoSectionTitle("LOG EKSEKUSI — PERINTAH + OUTPUT")
            Spacer(Modifier.height(7.dp))
            NeoCard {
                Text(
                    "Setiap perintah shell yang dijalankan aplikasi: perintahnya ($), " +
                        "kode exit (0 = sukses), durasi, dan outputnya — dengan pola rahasia " +
                        "(token/password/cookie/kunci) tersamar otomatis saat dicatat. Output sangat " +
                        "panjang dipotong dengan penanda. exit=TIDAK-JALAN berarti Shizuku belum siap. " +
                        "Redaksi pola bukan jaminan mutlak: periksa pratinjau sebelum membagikan.",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
            }
        }
        if (execLines.isEmpty()) {
            item {
                NeoCard {
                    Text("Belum ada eksekusi tercatat.", color = Muted, fontSize = 13.sp)
                }
            }
        } else {
            items(execLines.asReversed()) { line ->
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
        item { Spacer(Modifier.height(4.dp)) }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Hapus Semua Log?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "Log perubahan dan log eksekusi dihapus permanen dari HP ini " +
                        "dan tidak bisa dibatalkan. Snapshot Pulihkan Semua tidak ikut terhapus."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearLog()
                }) { Text("Ya, Hapus", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Batal") }
            },
        )
    }

    // Pratinjau + peringatan sebelum log keluar dari aplikasi.
    val logAction = pendingLogAction
    if (logAction != null) {
        val preview = remember(logAction, logLines, execLines) {
            OptStore.buildExportText(context)
        }
        AlertDialog(
            onDismissRequest = { pendingLogAction = null },
            title = { Text("Periksa Log Sebelum Keluar", fontWeight = FontWeight.Black) },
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .padding(9.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                preview.take(3000) +
                                    if (preview.length > 3000) {
                                        "\n…(pratinjau dipotong; total ${preview.length} karakter)"
                                    } else {
                                        ""
                                    },
                                color = ConsoleFg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingLogAction = null
                    when (logAction) {
                        "simpan" -> {
                            pendingExport = preview
                            saveLauncher.launch(exportFileName())
                        }
                        "bagikan" -> shareLogFile()
                        else -> onCopyLog()
                    }
                }) {
                    Text(
                        when (logAction) {
                            "simpan" -> "Ya, Simpan"
                            "bagikan" -> "Ya, Bagikan"
                            else -> "Ya, Salin"
                        },
                        fontWeight = FontWeight.Black,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLogAction = null }) { Text("Batal") }
            },
        )
    }
}

// ---------------- Info ----------------

@Composable
private fun InfoTab(onAfterImport: () -> Unit = {}) {
    val context = LocalContext.current

    // Panduan paling atas: pengguna baru datang untuk ini.
    NeoSectionTitle("PANDUAN SHIZUKU")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "Prasyarat: aplikasi Shizuku terpasang, dan HP + WiFi yang sama untuk " +
                "pairing. Wireless debugging butuh Android 11 ke atas; Android 8–10 " +
                "hanya bisa start Shizuku lewat PC (ADB) atau root. Sesudah HP " +
                "restart, Shizuku tanpa root mati dan harus distart ulang — itu " +
                "batas Shizuku, bukan kerusakan aplikasi ini.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Langkah umum:\n" +
                "1. Pasang aplikasi Shizuku (Play Store / GitHub RikkaApps).\n" +
                "2. Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk " +
                "Nomor bentukan 7 kali.\n" +
                "3. Di Opsi Pengembang, nyalakan Debugging nirkabel (Wireless " +
                "debugging), lalu buka \"Pasangkan perangkat dengan kode pasangan\".\n" +
                "4. Buka Shizuku > \"Start via Wireless debugging\" > Pairing, " +
                "masukkan kode 6 digit yang muncul.\n" +
                "5. Ketuk \"Start\" di Shizuku sampai statusnya running.\n" +
                "6. Kembali ke Opt Mobileku (tab Beranda) > Minta Izin > setujui.\n" +
                "7. Bila Shizuku sering mati sendiri, setel baterai Shizuku ke " +
                "\"Tanpa batasan\" dan kunci Shizuku di layar aplikasi terakhir.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))

    NeoSectionTitle("CATATAN PER MEREK")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "Infinix / Tecno / itel (XOS/HiOS) — teruji di Infinix HOT 60 Pro:\n" +
                "Pengaturan > Sistem > Opsi pengembang > Debugging nirkabel. Di " +
                "sebagian XOS menunya di Pengaturan tambahan. Kunci refresh vendor " +
                "tran_* hanya ditulis di merek ini (atau bila kuncinya sudah ada).",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(9.dp))
    NeoCard {
        Text(
            "Xiaomi / Redmi / POCO (HyperOS/MIUI) — belum teruji di merek ini:\n" +
                "Selain Debugging nirkabel, sebagian HyperOS meminta \"USB " +
                "debugging (Security settings)\" dinyalakan juga (kadang butuh " +
                "masuk akun Mi). Setel baterai Shizuku \"Tanpa batasan\" agar " +
                "tidak dimatikan penghemat baterai HyperOS.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(9.dp))
    NeoCard {
        Text(
            "Samsung (One UI) — belum teruji di merek ini:\n" +
                "Opsi pengembang > Wireless debugging > Pair device with pairing " +
                "code. Bila pairing selalu ditolak, periksa Auto Blocker di " +
                "Pengaturan > Keamanan dan privasi — matikan sementara saat pairing.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(9.dp))
    NeoCard {
        Text(
            "Oppo / Realme / OnePlus (ColorOS) — belum teruji di merek ini:\n" +
                "Opsi pengembang > Wireless debugging. Bila ada opsi \"Disable " +
                "permission monitoring\" / pemantauan izin, nyalakan opsi itu agar " +
                "izin Shizuku tidak dicabut sistem. Izinkan Shizuku berjalan di latar.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(9.dp))
    NeoCard {
        Text(
            "Vivo / iQOO (Funtouch/OriginOS) — belum teruji di merek ini:\n" +
                "Opsi pengembang > Wireless debugging. Izinkan autostart dan " +
                "aktivitas latar untuk Shizuku (Pengaturan baterai / iManager), " +
                "kalau tidak Shizuku cepat dimatikan sistem.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(9.dp))
    NeoCard {
        Text(
            "Pixel / AOSP — belum teruji di merek ini:\n" +
                "Jalur standar langkah umum di atas, tanpa langkah tambahan.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))

    NeoSectionTitle("CAKUPAN & PRASYARAT")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "• Hanya profil utama (user 0): daftar aplikasi, aksi aplikasi, dan " +
                "setting yang diubah semuanya menyasar user 0. Profil kerja, " +
                "Private Space, Secure Folder, ruang kedua, dan aplikasi kloning " +
                "di luar sasaran — aplikasi ini tidak mengubah apa pun di sana.\n" +
                "• Pulihkan Semua mencakup setting yang punya snapshot (animasi, " +
                "baterai, DNS Pribadi, scan WiFi, font, refresh, kunci tersembunyi, " +
                "penghemat data, wm density/size). Di luar cakupannya: profil per " +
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
                "• Data lokal (snapshot/log) tidak ikut backup Android: ganti HP " +
                "atau copot aplikasi berarti snapshot hilang — ekspor cadangan " +
                "berkas di bawah sebelum itu terjadi.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))

    NeoSectionTitle("TAB RAHASIA")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "Tab Rahasia (di menu Lainnya) memindai fitur tersembunyi HP kamu: kunci setting di luar Pengaturan " +
                "(disaring dari system/secure/global) dan menu rahasia aplikasi. Mengubah nilai kunci " +
                "selalu disnapshot dulu dan ikut Pulihkan Semua. Sebagian kunci hanyalah cerminan sistem " +
                "yang akan ditimpa lagi oleh HP — hasil baca-balik di tab itu akan mengatakannya terus terang.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))
    NeoSectionTitle("TILE QUICK SETTINGS")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "Ganti preset tanpa membuka aplikasi: tarik panel notifikasi dua kali → " +
                "ikon pensil (edit) → cari tile \"Preset Opt Mobileku\" → tambahkan. " +
                "Ketuk tile untuk memutar Hemat → Seimbang → Performa. " +
                "Tile hanya bekerja bila Shizuku sedang jalan; bila belum, ketukan membuka aplikasi ini.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))
    NeoSectionTitle("CADANGAN SNAPSHOT & PROFIL")
    Spacer(Modifier.height(7.dp))
    BackupCard(onAfterImport = onAfterImport)
    Spacer(Modifier.height(11.dp))
    NeoCard {
        Text(
            "Salin snapshot saja (JSON) untuk diagnosis cepat. Untuk cadangan " +
                "yang bisa dipulihkan, pakai ekspor berkas di atas — salinan " +
                "clipboard ini tidak memuat profil aplikasi.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(9.dp))
        NeoButton("📋 Salin Snapshot (JSON)", fill = Color.White) {
            copyToClipboard(
                context, "optmobileku-snapshot",
                OptStore.exportSnapshotJson(context),
                sensitive = true,
            )
        }
    }
    Spacer(Modifier.height(11.dp))
    NeoSectionTitle("BATAS JUJUR")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "• Shizuku = hak shell/ADB, BUKAN root. Aplikasi ini tidak bisa (dan tidak mengklaim bisa) mengubah governor CPU/GPU, kernel, atau \"FPS unlock\".\n" +
                "• Tidak ada \"RAM booster\" yang menutup aplikasi berulang-ulang — itu justru membuat HP lebih lambat.\n" +
                "• Setiap penulisan setting dibaca-balik. Bila HP kamu mengabaikan sebuah setting, aplikasi ini bilang terus terang, bukan pura-pura berhasil.\n" +
                "• Perubahan setting bersnapshot bisa dibatalkan lewat Pulihkan Semua di Beranda; profil aplikasi dilepas lewat tab Aplikasi, pangkas cache/dexopt tidak bisa dibatalkan.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))
    NeoSectionTitle("RIWAYAT VERSI")
    Spacer(Modifier.height(7.dp))
    NeoCard {
        Text(
            "v0.1: fondasi Shizuku + preset + animasi/baterai/ART/cache + snapshot & pulihkan.\n" +
                "v0.2: manajemen aplikasi & bloatware — tab Aplikasi (bucket standby, Doze, background, suspend, nonaktifkan/copot reversibel + daftar lindung).\n" +
                "v0.3: tampilan & jaringan — DNS pribadi, penghemat data, scan WiFi, font, refresh rate eksperimental, wm density/size + reset; perbaikan refresh Transsion dan Log Eksekusi rinci menyusul di v0.3.1–v0.3.3.\n" +
                "v0.4: profil per aplikasi — Mode Game / Mode Tidur di tab Aplikasi + ekspor snapshot JSON di tab Info.\n" +
                "v0.5: Ekspor Log ke file + ringkasan hitungan di tab Log + Tile Quick Settings.\n" +
                "v0.6: tab Rahasia — pemindai fitur tersembunyi: kunci setting + menu tersembunyi.\n" +
                "v0.7: tab Terminal — konsol shell via Shizuku (uid 2000).\n" +
                "v0.8: fondasi snapshot diperkuat (tulis atomik + cadangan + karantina " +
                "korup, pulihkan jujur per butir, perintah internal argv, daftar lindung " +
                "di lapisan inti, Terminal lebih aman, tampilan + panduan per merek) dan " +
                "fitur baru: ekspor/impor cadangan snapshot+profil ke berkas, ukuran " +
                "aplikasi + sortir, compile speed-profile per aplikasi, diagnosa " +
                "baterai/Doze baca-saja, pulihkan massal tercopot, label \"Umum dicopot\".",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    Spacer(Modifier.height(11.dp))
    NeoCard(fill = OptBlue) {
        Text(
            "Opt Mobileku v${BuildConfig.VERSION_NAME} • Tanpa iklan, tanpa internet, tanpa analytics. Semua data hanya di HP ini.",
            fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold
        )
    }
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
                runCatching {
                    val text = pendingFile().readText()
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("stream kosong")
                    pendingFile().delete()
                }.isSuccess
            }
            message = if (ok) {
                "Cadangan tersimpan ke berkas pilihanmu. Simpan di tempat aman: " +
                    "berkas ini berisi daftar aplikasi berprofil dan nilai asal " +
                    "setting HP ini." + (note?.let { "\n$it" } ?: "")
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
            "Ekspor snapshot nilai asal + profil per aplikasi + snapshot trio " +
                "ke satu berkas JSON berversi dengan checksum, agar jalan " +
                "pulang tidak hilang saat aplikasi dicopot atau ganti HP. " +
                "Berkas berisi daftar aplikasi berprofil dan nilai asal " +
                "setting — simpan seperti data pribadi, jangan dibagikan " +
                "sembarangan.\n\n" +
                "Impor memvalidasi berkas secara ketat dan menampilkan " +
                "pratinjau dulu. Impor hanya memulihkan data snapshot/profil; " +
                "setting TIDAK langsung diterapkan — sesudah impor, pakai " +
                "Pulihkan Semua / Lepas Profil / Terapkan Ulang Semua Profil " +
                "bila memang mau menerapkannya.",
            fontSize = 13.sp, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(9.dp))
        NeoButton(
            "💾 Ekspor Cadangan ke Berkas",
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
            "📂 Impor Cadangan dari Berkas",
            fill = Color.White,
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
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Pratinjau Impor Cadangan", fontWeight = FontWeight.Black) },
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
                            "• Snapshot nilai asal: ${parsed.snapshot.length()} entri\n" +
                            "• Profil per aplikasi: ${parsed.profiles.length()} aplikasi\n" +
                            "• Snapshot trio profil: ${parsed.profileSnapshots.length()} aplikasi\n\n" +
                            (if (previewCurrent.first < 0) {
                                "Data lokal saat ini rusak/terkarantina dan akan " +
                                    "DIGANTI seluruhnya oleh isi berkas ini " +
                                    "(impor ini juga jalan pemulihannya). "
                            } else {
                                "Data saat ini di HP ini (" +
                                    "${previewCurrent.first} snapshot, " +
                                    "${previewCurrent.second} profil, " +
                                    "${previewCurrent.third} trio) akan DIGANTI " +
                                    "seluruhnya oleh isi berkas ini. "
                            }) +
                            "Setting HP tidak langsung berubah; " +
                            "penerapan tetap aksi terpisah sesudah impor." +
                            if (parsed.rejected.isNotEmpty()) {
                                "\n\n⚠ ${parsed.rejected.size} entri dilewati pagar " +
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
                TextButton(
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
                                )
                            }
                            busy = false
                            preview = null
                            message = error ?: (
                                "Impor selesai: ${parsed.snapshot.length()} entri " +
                                    "snapshot, ${parsed.profiles.length()} profil, " +
                                    "${parsed.profileSnapshots.length()} snapshot trio " +
                                    "dipulihkan sebagai data. Setting belum diterapkan — " +
                                    "pakai Pulihkan Semua di Beranda atau profil di tab " +
                                    "Aplikasi bila mau menerapkannya."
                                )
                            if (error == null) onAfterImport()
                        }
                    },
                ) { Text("Ya, Impor Data Ini", fontWeight = FontWeight.Black) }
            },
            dismissButton = {
                TextButton(onClick = { preview = null }) { Text("Batal") }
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
    true -> "ON"
    false -> "OFF"
    null -> "?"
}
