package id.optmobileku.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.CommandGuard
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Seluruh state sesi terminal disimpan di luar komposisi: konsol,
 * draf input, status berjalan, riwayat, dan dialog yang menunggu
 * tidak hilang saat user berpindah tab, dan eksekusi berjalan di
 * scope sesi (bukan scope komposisi tab) sehingga hasil perintah
 * panjang tetap masuk konsol walau tab ditinggal.
 */
private object TermSession {
    val lines = mutableStateListOf<String>()
    var welcomed = false
    val input = mutableStateOf("")
    val running = mutableStateOf(false)
    val runningCmd = mutableStateOf<String?>(null)
    val history = mutableStateOf<List<String>>(emptyList())
    val histIdx = mutableStateOf(-1)
    val pendingDanger = mutableStateOf<Pair<String, CommandGuard.Verdict>?>(null)
    val pendingPaste = mutableStateOf<String?>(null)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var job: Job? = null
    var appContext: Context? = null
}

/** Status perintah berjalan untuk badge navbar/sheet Lainnya. */
val terminalRunningState: androidx.compose.runtime.State<Boolean>
    get() = TermSession.running

/**
 * Tab Terminal (v0.7): konsol shell lewat Shizuku (uid shell 2000,
 * BUKAN root). Perintah dicatat di Log Eksekusi dengan redaksi
 * rahasia; riwayat persisten juga tersamar.
 *
 * Batas jujur: perintah berjalan satu kali lalu selesai (bukan sesi
 * interaktif); perintah yang tidak kunjung selesai dipotong service
 * di 120 detik, atau dihentikan tombol Berhenti. Pakai bentuk
 * sekali-jalan: `top -n 1`, `ping -c 3`, `logcat -d`.
 * Perintah destruktif dinilai klasifikator token dan meminta
 * konfirmasi berisi akibat spesifiknya.
 */
@Composable
fun TerminalTab(ready: Boolean, onCopyText: (String) -> Unit = {}) {
    val context = LocalContext.current
    TermSession.appContext = context.applicationContext
    val lines = TermSession.lines
    var input by TermSession.input
    var running by TermSession.running
    var history by TermSession.history
    var histIdx by TermSession.histIdx
    var pendingDanger by TermSession.pendingDanger
    var pendingPaste by TermSession.pendingPaste
    val listState = rememberLazyListState()

    if (!TermSession.welcomed) {
        TermSession.welcomed = true
        lines += "Terminal Opt Mobileku — shell via Shizuku (uid 2000, bukan root)."
        lines += "Perintah tercatat di Log Eksekusi dengan rahasia tersamar."
        lines += "Contoh: getprop ro.product.model • dumpsys battery • top -n 1"
    }
    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { OptStore.readTermHistory(context) }
    }
    // Auto-scroll: penambahan kecil dianimasikan, loncatan besar
    // (output panjang / cap memotong) langsung ke bawah tanpa animasi.
    var prevLineCount by remember { mutableStateOf(0) }
    LaunchedEffect(lines.size, lines.lastOrNull()) {
        if (lines.isNotEmpty()) {
            val delta = lines.size - prevLineCount
            if (delta in 1..10) {
                listState.animateScrollToItem(lines.size - 1)
            } else {
                listState.scrollToItem(lines.size - 1)
            }
        }
        prevLineCount = lines.size
    }

    fun trimConsole() {
        // Sekali potong, bukan removeAt(0) berulang yang menggeser array.
        val excess = lines.size - 500
        if (excess > 0) lines.subList(0, excess).clear()
    }

    fun pushOutput(text: String) {
        var t = text
        if (t.length > 20_000) {
            t = t.take(20_000) + "\n…(output dipotong di tampilan — total ${text.length} karakter)"
        }
        if (t.isNotBlank()) lines.addAll(t.lines())
        trimConsole()
    }

    fun execute(cmdRaw: String, confirmed: Boolean = false) {
        val cmd = cmdRaw.trim()
        if (cmd.isEmpty() || running) return
        if (!confirmed) {
            val verdict = CommandGuard.classify(cmd)
            if (verdict.needsConfirm) {
                pendingDanger = cmd to verdict
                return
            }
        }
        val ctx = TermSession.appContext ?: context.applicationContext
        running = true
        TermSession.runningCmd.value = cmd
        input = ""
        histIdx = -1
        lines += "$ $cmd"
        trimConsole()
        TermSession.job = TermSession.scope.launch {
            try {
                // Riwayat persisten ditulis+dibaca di IO, bukan main.
                history = withContext(Dispatchers.IO) {
                    OptStore.addTermHistory(ctx, cmd)
                    OptStore.readTermHistory(ctx)
                }
                // Serialisasi aksi yang sama dengan preset/Pulihkan:
                // Terminal tidak menyela mutasi internal di tengah.
                val r = ShizukuCtl.execTerminalSerialized(cmd)
                if (r == null) {
                    lines += "(Shizuku belum siap — perintah tidak jalan)"
                } else {
                    pushOutput(r.output)
                    if (r.truncated) lines += "[output dipotong di batas service 256 KB]"
                    if (r.cancelled) lines += "[dihentikan user — pohon proses dimatikan service]"
                    if (r.timedOut) lines += "[timeout 120 detik — proses dan anaknya dimatikan service]"
                    if (r.binderDead) lines += "[Shizuku terputus di tengah perintah — hasil tidak pasti]"
                    lines += when (r.exitCode) {
                        -996 -> "[exit -996: dihentikan user]"
                        -998 -> "[exit -998: dipotong timeout]"
                        -997 -> "[exit -997: ditolak service (kosong/terlalu panjang)]"
                        -999, -1 -> "[exit ${r.exitCode}: gagal menjalankan]"
                        else -> "[exit ${r.exitCode}]"
                    }
                }
            } catch (e: CancellationException) {
                lines += "[dihentikan user]"
                throw e
            } finally {
                running = false
                TermSession.runningCmd.value = null
                TermSession.job = null
            }
        }
    }

    fun stopRunning() {
        if (!running) return
        TermSession.scope.launch {
            val killed = withContext(Dispatchers.IO) { ShizukuCtl.cancelTerminal() }
            if (killed) {
                // Service membunuh pohon proses; execBlocking kembali
                // dengan exit -996 dan hasil tetap masuk konsol. Job
                // tidak dibatalkan paksa agar output parsial tidak hilang.
                lines += "[meminta service menghentikan perintah…]"
            } else {
                lines += "(gagal menghentikan — service tidak menemukan prosesnya; " +
                    "perintah tetap jalan sampai selesai/timeout 120 detik)"
            }
        }
    }

    var showHelp by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        // Kepala ringkas: konsol yang jadi bintang, penjelasan terlipat.
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Terminal Shell", fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
                Text(
                    "Shell Shizuku (uid 2000, bukan root) • sekali-jalan, bukan sesi interaktif",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            NeoButton(
                if (showHelp) "Tutup" else "Bantuan",
                modifier = Modifier.width(104.dp),
                fill = CardSurface,
            ) { showHelp = !showHelp }
        }
        if (showHelp) {
            Spacer(Modifier.height(12.dp))
            NeoCard {
                Text(
                    "Jalankan perintah shell Android lewat Shizuku. Bukan sesi interaktif: perintah " +
                        "yang menggantung dipotong di 120 detik — pakai bentuk sekali-jalan " +
                        "(top -n 1, ping -c 3, logcat -d). Perintah destruktif meminta konfirmasi " +
                        "berisi akibatnya; rahasia di perintah/output tersamar di log & riwayat.",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
            }
        }
        if (!ready) {
            Spacer(Modifier.height(12.dp))
            NeoBanner(
                "Shizuku belum siap — terminal hanya bisa dipakai setelah Shizuku tersambung (tab Beranda).",
            )
        }
        Spacer(Modifier.height(12.dp))

        // Perintah cepat: ketuk untuk mengisi kotak input.
        NeoChipScrollRow(fadeColor = Paper) {
            QUICK_COMMANDS.forEach { (label, cmd) ->
                NeoChip(label = label) { input = cmd }
            }
        }
        Spacer(Modifier.height(12.dp))

        // Baris alat tipis di kepala konsol.
        Row(verticalAlignment = Alignment.CenterVertically) {
            NeoStatusChip("SHELL", fill = OptYellow)
            Spacer(Modifier.width(8.dp))
            Text(
                if (running) {
                    "Menjalankan: ${TermSession.runningCmd.value?.take(40) ?: "perintah"}…"
                } else {
                    "${history.size} perintah di riwayat"
                },
                color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { onCopyText(lines.joinToString("\n")) },
                enabled = lines.isNotEmpty(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Salin Output", fontWeight = FontWeight.SemiBold) }
            TextButton(
                onClick = { lines.clear() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Bersihkan", fontWeight = FontWeight.SemiBold) }
        }

        // Konsol dominan: mengisi sisa layar, menyusut saat keyboard
        // tampil (imePadding di root), input tetap terlihat. Isi bisa
        // diseleksi/disalin; baris exit diumumkan TalkBack.
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ConsoleBg)
                .border(1.5.dp, LineStrong, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            SelectionContainer {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(lines) { _, line ->
                        val color = when {
                            line.startsWith("$ ") -> ConsoleAccent
                            line.startsWith("[exit") -> ConsoleDim
                            line.startsWith("(") -> ConsoleError
                            else -> ConsoleFg
                        }
                        Text(
                            line,
                            color = color,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (line.startsWith("$ ")) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Normal
                            },
                            modifier = Modifier
                                .padding(vertical = 1.dp)
                                .then(
                                    if (line.startsWith("[exit")) {
                                        Modifier.semantics {
                                            liveRegion = LiveRegionMode.Polite
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // Input dua tingkat di layar sempit/font besar: kolom perintah
        // selebar layar di atas, riwayat + Kirim/Berhenti di bawahnya,
        // agar perintah panjang tetap terbaca saat diketik. Di layar
        // lebar satu baris seperti sebelumnya.
        val narrowInput = LocalConfiguration.current.screenWidthDp < 480 ||
            LocalDensity.current.fontScale >= 1.3f
        @Composable
        fun HistoryButtons() {
            NeoIconButton(
                icon = OptIcons.ChevronUp,
                contentDescription = "Perintah sebelumnya",
                enabled = history.isNotEmpty() && !running,
            ) {
                if (history.isNotEmpty()) {
                    histIdx = if (histIdx == -1) history.lastIndex else maxOf(0, histIdx - 1)
                    input = history[histIdx]
                }
            }
            NeoIconButton(
                icon = OptIcons.ChevronDown,
                contentDescription = "Perintah berikutnya",
                enabled = history.isNotEmpty() && !running,
            ) {
                if (history.isNotEmpty() && histIdx != -1) {
                    histIdx = minOf(history.lastIndex, histIdx + 1)
                    input = history[histIdx]
                }
            }
        }
        @Composable
        fun CommandField(modifier: Modifier) {
            NeoTextField(
                value = input,
                onValueChange = { new ->
                    // Tempel multi-baris tidak diratakan diam-diam:
                    // pratinjau dulu, user memilih cara menjalankannya.
                    if (new.contains('\n')) {
                        pendingPaste = new
                    } else {
                        input = new
                    }
                },
                placeholder = { Text("Perintah shell…", fontSize = 13.sp) },
                singleLine = true,
                enabled = ready && !running,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { execute(input) }),
                modifier = modifier,
            )
        }
        @Composable
        fun SendButton(modifier: Modifier) {
            if (running) {
                NeoButton("Berhenti", modifier = modifier, fill = OptRed) {
                    stopRunning()
                }
            } else {
                NeoButton(
                    "Kirim", modifier = modifier,
                    enabled = ready && input.isNotBlank(),
                ) { execute(input) }
            }
        }
        if (narrowInput) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CommandField(Modifier.fillMaxWidth())
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HistoryButtons()
                    SendButton(Modifier.weight(1f))
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryButtons()
                CommandField(Modifier.weight(1f))
                SendButton(Modifier.width(96.dp))
            }
        }
    }

    // ---------- Konfirmasi perintah destruktif ----------
    val danger = pendingDanger
    if (danger != null) {
        val (cmd, verdict) = danger
        var typed by remember(cmd) { mutableStateOf("") }
        val strongOk = !verdict.strong || typed.trim() == "JALANKAN"
        NeoDialog(
            onDismissRequest = { pendingDanger = null },
            title = {
                Text(
                    if (verdict.strong) "Perintah sangat destruktif" else "Perintah berpotensi destruktif",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("Akibat yang terdeteksi:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    verdict.reasons.forEach { reason ->
                        Text("• $reason", fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Perintah lengkap:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(9.dp)
                    ) {
                        Text(
                            cmd,
                            color = ConsoleFg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                        )
                    }
                    if (verdict.strong) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Ini tidak bisa dibatalkan. Ketik JALANKAN untuk mengaktifkan tombolnya.",
                            fontSize = 12.5.sp, color = Muted,
                        )
                        NeoTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            placeholder = { Text("JALANKAN") },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(primary = true, 
                    enabled = strongOk,
                    onClick = {
                        pendingDanger = null
                        execute(cmd, confirmed = true)
                    },
                ) { Text("Ya, Jalankan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingDanger = null }) {
                    Text("Batal", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // ---------- Pratinjau tempel multi-baris ----------
    val paste = pendingPaste
    if (paste != null) {
        val pasteLines = paste.lines().map { it.trim() }.filter { it.isNotEmpty() }
        NeoDialog(
            onDismissRequest = { pendingPaste = null },
            title = { Text("Tempelan ${pasteLines.size} baris") },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        "Teks yang ditempel berisi beberapa baris perintah. " +
                            "Tidak ada yang dijalankan sebelum kamu memilih:",
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(9.dp)
                    ) {
                        Text(
                            paste,
                            color = ConsoleFg,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeoDialogButton(primary = true, onClick = {
                        pendingPaste = null
                        execute(pasteLines.joinToString("; "))
                    }) { Text("Jalankan Berurutan (;)", fontWeight = FontWeight.Bold) }
                    NeoDialogButton(primary = true, onClick = {
                        pendingPaste = null
                        input = pasteLines.joinToString(" && ")
                    }) { Text("Gabung ke Input (&&)", fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingPaste = null }) { Text("Batal") }
            }
        )
    }
}

private val QUICK_COMMANDS = listOf(
    "Info perangkat" to "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.build.version.release",
    "Baterai" to "dumpsys battery",
    "Proses teratas" to "top -n 1 -m 15",
    "Penyimpanan" to "df -h /data",
    "Aplikasi user" to "pm list packages -3",
    "Refresh rate" to "settings get system peak_refresh_rate; settings get system tran_refresh_mode",
    "Jaringan" to "ip addr show wlan0",
    "Log sistem (akhir)" to "logcat -d -t 100",
)
