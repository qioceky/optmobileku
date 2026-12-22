package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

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
        lines += L10n.s(R.string.term_terminal_opt_mobileku_shell_0eb30e)
        lines += L10n.s(R.string.term_perintah_tercatat_di_log_dc0b65)
        lines += L10n.s(R.string.term_contoh_getprop_ro_product_a29b28)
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
            t = t.take(20_000) + L10n.s(R.string.term_output_dipotong_di_tampilan_6bbfe0, text.length)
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
                    lines += L10n.s(R.string.term_shizuku_belum_siap_perintah_5ab250)
                } else {
                    pushOutput(r.output)
                    if (r.truncated) lines += L10n.s(R.string.term_output_truncated)
                    if (r.cancelled) lines += L10n.s(R.string.term_stopped_user)
                    if (r.timedOut) lines += L10n.s(R.string.term_timeout)
                    if (r.binderDead) lines += L10n.s(R.string.term_shizuku_disconnected)
                    lines += when (r.exitCode) {
                        -996 -> L10n.s(R.string.term_exit_stopped)
                        -998 -> L10n.s(R.string.term_exit_timeout)
                        -997 -> L10n.s(R.string.term_exit_refused)
                        -999, -1 -> L10n.s(R.string.term_exit_failed, r.exitCode)
                        else -> "[exit ${r.exitCode}]"
                    }
                }
            } catch (e: CancellationException) {
                lines += L10n.s(R.string.term_stopped)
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
                lines += L10n.s(R.string.term_gagal_menghentikan_service_tidak_599065)
            }
        }
    }

    var showHelp by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        // Kepala ringkas: konsol yang jadi bintang, penjelasan terlipat.
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L10n.s(R.string.term_terminal_shell_865fbd), fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
                Text(
                    L10n.s(R.string.term_shell_shizuku_uid_2000_027b50),
                    color = Muted, fontSize = 12.5.sp, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            NeoButton(
                if (showHelp) L10n.s(R.string.app_tutup_348c43) else L10n.s(R.string.term_bantuan_dc20b1),
                modifier = Modifier.width(104.dp),
                fill = CardSurface,
            ) { showHelp = !showHelp }
        }
        if (showHelp) {
            Spacer(Modifier.height(12.dp))
            NeoCard {
                Text(
                    L10n.s(R.string.term_jalankan_perintah_shell_android_057cda),
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
            }
        }
        if (!ready) {
            Spacer(Modifier.height(12.dp))
            NeoBanner(
                L10n.s(R.string.term_shizuku_belum_siap_terminal_96cf27),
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
            NeoStatusChip(L10n.s(R.string.term_shell_28d568), fill = OptYellow)
            Spacer(Modifier.width(8.dp))
            Text(
                if (running) {
                    L10n.s(R.string.term_menjalankan_cb8290, TermSession.runningCmd.value?.take(40) ?: "perintah")
                } else {
                    L10n.plural(R.plurals.terminal_history_count, history.size, history.size)
                },
                color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { onCopyText(lines.joinToString("\n")) },
                enabled = lines.isNotEmpty(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(L10n.s(R.string.term_salin_output_29f7ee), fontWeight = FontWeight.SemiBold) }
            TextButton(
                onClick = { lines.clear() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(L10n.s(R.string.term_bersihkan_392de0), fontWeight = FontWeight.SemiBold) }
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
                contentDescription = L10n.s(R.string.term_perintah_sebelumnya_9accf5),
                enabled = history.isNotEmpty() && !running,
            ) {
                if (history.isNotEmpty()) {
                    histIdx = if (histIdx == -1) history.lastIndex else maxOf(0, histIdx - 1)
                    input = history[histIdx]
                }
            }
            NeoIconButton(
                icon = OptIcons.ChevronDown,
                contentDescription = L10n.s(R.string.term_perintah_berikutnya_9dfaee),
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
                placeholder = { Text(L10n.s(R.string.term_perintah_shell_98d5de), fontSize = 13.sp) },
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
                NeoButton(L10n.s(R.string.term_berhenti_87b93e), modifier = modifier, fill = OptRed) {
                    stopRunning()
                }
            } else {
                NeoButton(
                    L10n.s(R.string.term_kirim_fe3191), modifier = modifier,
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
        val strongOk = !verdict.strong || typed.trim() == L10n.s(R.string.term_jalankan_490da9)
        NeoDialog(
            onDismissRequest = { pendingDanger = null },
            title = {
                Text(
                    if (verdict.strong) L10n.s(R.string.term_perintah_sangat_destruktif_0cac3d) else L10n.s(R.string.term_perintah_berpotensi_destruktif_ced1db),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(L10n.s(R.string.term_akibat_yang_terdeteksi_f9363d), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    verdict.reasons.forEach { reason ->
                        Text("• $reason", fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(L10n.s(R.string.term_perintah_lengkap_527554), fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
                            L10n.s(R.string.term_ini_tidak_bisa_dibatalkan_d4459c),
                            fontSize = 12.5.sp, color = Muted,
                        )
                        NeoTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            placeholder = { Text(L10n.s(R.string.term_jalankan_490da9)) },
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
                ) { Text(L10n.s(R.string.app_ya_jalankan_7396ae), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingDanger = null }) {
                    Text(L10n.s(R.string.app_batal_fa7c8f), fontWeight = FontWeight.Bold)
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
            title = { Text(L10n.s(R.string.term_tempelan_baris_b7cf62, pasteLines.size)) },
            text = {
                Column(
                    Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        L10n.s(R.string.term_teks_yang_ditempel_berisi_df0d72),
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
                    }) { Text(L10n.s(R.string.term_jalankan_berurutan_27332e), fontWeight = FontWeight.Bold) }
                    NeoDialogButton(primary = true, onClick = {
                        pendingPaste = null
                        input = pasteLines.joinToString(" && ")
                    }) { Text(L10n.s(R.string.term_gabung_ke_input_c5c1f4), fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingPaste = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            }
        )
    }
}

private val QUICK_COMMANDS = listOf(
    L10n.s(R.string.term_info_perangkat_91ef3f) to "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.build.version.release",
    L10n.s(R.string.batt_baterai_a162f9) to "dumpsys battery",
    L10n.s(R.string.term_proses_teratas_afbda5) to "top -n 1 -m 15",
    L10n.s(R.string.term_penyimpanan_9a083a) to "df -h /data",
    L10n.s(R.string.term_aplikasi_user_148d0e) to "pm list packages -3",
    L10n.s(R.string.opt_refresh_rate_a91761) to "settings get system peak_refresh_rate; settings get system tran_refresh_mode",
    L10n.s(R.string.app_jaringan_8bc2eb) to "ip addr show wlan0",
    L10n.s(R.string.term_log_sistem_akhir_d89410) to "logcat -d -t 100",
)
