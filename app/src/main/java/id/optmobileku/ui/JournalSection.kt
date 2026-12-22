package id.optmobileku.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.ChangeJournal
import id.optmobileku.core.FeatureLogic
import id.optmobileku.core.Optimizer
import id.optmobileku.data.JournalStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jurnal perubahan + Urungkan (v1.0.0) di tab Log.
 *
 * Setiap aksi mutasi terverifikasi tercatat satu entri (preset/
 * profil/batch = satu entri berkelompok). Urungkan menulis kembali
 * nilai sebelum aksi itu; bila nilai sekarang sudah berubah lagi,
 * muncul peringatan konflik dan tidak ada yang ditimpa diam-diam.
 * Entri tier Tinggi yang arah urungkannya membatasi lagi wajib
 * ketik RISIKO, sama seperti aksi asalnya.
 */
@Composable
fun JournalSection(
    ready: Boolean,
    onAfterAction: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<FeatureLogic.JournalEntry>>(emptyList()) }
    var corrupt by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Optimizer.TweakResult>>(emptyList()) }
    var conflict by remember { mutableStateOf<Pair<String, String>?>(null) }
    var typedRisk by remember { mutableStateOf("") }
    var pendingUndo by remember { mutableStateOf<FeatureLogic.JournalEntry?>(null) }

    fun reload() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { ChangeJournal.load(context) }
            entries = result.entries
            corrupt = result.corrupt
            loaded = true
        }
    }

    LaunchedEffect(Unit) { reload() }

    fun needsTyped(entry: FeatureLogic.JournalEntry): Boolean =
        entry.tier == FeatureLogic.TIER_TINGGI ||
            entry.children.any { it.tier == FeatureLogic.TIER_TINGGI }

    fun runUndo(entry: FeatureLogic.JournalEntry, force: Boolean, confirmed: Boolean) {
        if (busy != null) return
        busy = "Urungkan ${entry.label}"
        scope.launch {
            try {
                when (val outcome = ChangeJournal.undo(
                    context, entry.id, force = force, confirmedHighRisk = confirmed,
                )) {
                    is ChangeJournal.UndoOutcome.Done -> results = outcome.results
                    is ChangeJournal.UndoOutcome.Failed -> results = outcome.results
                    is ChangeJournal.UndoOutcome.Conflict ->
                        conflict = outcome.entryId to outcome.detail
                }
            } catch (e: CancellationException) {
                busy = null
                throw e
            } catch (e: Exception) {
                results = listOf(
                    Optimizer.TweakResult(
                        "Urungkan ${entry.label}", false,
                        "Gagal tak terduga — tidak ada yang diklaim berhasil. " +
                            "Coba lagi; rincian teknis ada di Log.",
                    ),
                )
            }
            busy = null
            reload()
            onAfterAction()
        }
    }

    fun startUndo(entry: FeatureLogic.JournalEntry) {
        if (needsTyped(entry)) {
            typedRisk = ""
            pendingUndo = entry
        } else {
            runUndo(entry, force = false, confirmed = false)
        }
    }

    Column {
        NeoCard {
            Text("Jurnal Perubahan", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                "Setiap perubahan terverifikasi tercatat di sini (maks " +
                    "${JournalStore.MAX_ENTRIES} entri terakhir; yang tertua " +
                    "dibuang). Urungkan membatalkan satu aksi itu saja — " +
                    "beda dengan Pulihkan Semua yang mengembalikan semuanya " +
                    "ke nilai asal. Bila nilai sudah berubah lagi sesudah " +
                    "aksi itu, urungkan memperingatkan dulu, tidak menimpa " +
                    "diam-diam. Bersihkan cache tercatat tapi tidak bisa " +
                    "diurungkan.",
                color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            val last = entries.lastOrNull { it.undoable && !it.undone }
            Spacer(Modifier.height(12.dp))
            NeoButton(
                text = when {
                    last == null -> "Belum Ada Aksi untuk Diurungkan"
                    else -> "Urungkan Aksi Terakhir: ${last.label}"
                },
                fill = OptYellow,
                enabled = ready && busy == null && last != null,
            ) { last?.let { startUndo(it) } }
            if (!ready) {
                Text(
                    "Urungkan butuh Shizuku siap.",
                    color = Muted, fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        ResultsCard(busy = busy, results = results)
        when {
            corrupt -> NeoCard(fill = ErrorFill) {
                Text(
                    "Jurnal Rusak — Urungkan Tidak Tersedia",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
                Text(
                    "Berkas jurnal rusak dan sudah dikarantina; riwayat " +
                        "urungkan tidak bisa dibaca. Pulihkan Semua di Beranda " +
                        "tetap jalan pulang utama dan tidak terpengaruh.",
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            !loaded -> Text("Memuat jurnal…", color = Muted, fontSize = 13.sp)
            entries.isEmpty() -> NeoEmptyState(
                title = "Jurnal masih kosong",
                desc = "Jalankan preset di Beranda atau ubah aplikasi di tab " +
                    "Aplikasi — setiap perubahan terverifikasi tercatat di sini " +
                    "dan bisa diurungkan satu per satu.",
            )
            else -> {
                entries.asReversed().forEach { entry ->
                    JournalEntryCard(
                        entry = entry,
                        enabled = ready && busy == null,
                        onUndo = { startUndo(entry) },
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    val pending = pendingUndo
    if (pending != null) {
        NeoDialog(
            onDismissRequest = { pendingUndo = null },
            title = { Text("Risiko Tinggi — Urungkan ${pending.label}") },
            text = {
                Column {
                    Text(
                        "Entri ini menyentuh aplikasi risiko tinggi dan " +
                            "mengurungkannya membatasi lagi. Ketik RISIKO " +
                            "untuk melanjutkan.",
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
                NeoDialogButton(
                    primary = true, danger = true,
                    enabled = typedRisk.trim() == "RISIKO",
                    onClick = {
                        pendingUndo = null
                        typedRisk = ""
                        runUndo(pending, force = false, confirmed = true)
                    },
                ) { Text("Ya, Urungkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingUndo = null }) { Text("Batal") }
            },
        )
    }

    val conflictState = conflict
    if (conflictState != null) {
        val entry = entries.firstOrNull { it.id == conflictState.first }
        NeoDialog(
            onDismissRequest = { conflict = null },
            title = { Text("Nilai Sudah Berubah Lagi") },
            text = { Text(conflictState.second, fontSize = 13.sp, lineHeight = 18.sp) },
            confirmButton = {
                NeoDialogButton(
                    primary = true, danger = true,
                    enabled = entry != null,
                    onClick = {
                        conflict = null
                        entry?.let {
                            runUndo(
                                it,
                                force = true,
                                confirmed = needsTyped(it),
                            )
                        }
                    },
                ) { Text("Tetap Urungkan", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { conflict = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun JournalEntryCard(
    entry: FeatureLogic.JournalEntry,
    enabled: Boolean,
    onUndo: () -> Unit,
) {
    val stamp = remember(entry.timeMs) {
        SimpleDateFormat("dd-MM HH:mm", Locale.US).format(Date(entry.timeMs))
    }
    NeoCard(
        fill = when {
            entry.undone -> NeutralFill
            !entry.undoable -> WarnFill
            else -> CardSurface
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entry.label, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
                Text(
                    "$stamp • ${FeatureLogic.journalSummary(entry)}" +
                        when {
                            entry.undone -> " • sudah diurungkan"
                            !entry.undoable -> " • tidak bisa diurungkan"
                            else -> ""
                        },
                    color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (entry.isGroup) {
                    Text(
                        entry.children.joinToString("\n") { child ->
                            "• ${child.label}: ${FeatureLogic.journalSummary(child)}" +
                                if (child.undone) " (sudah diurungkan)" else ""
                        },
                        color = Muted, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            if (entry.undoable && !entry.undone) {
                Spacer(Modifier.width(12.dp))
                NeoButton(
                    "Urungkan",
                    fill = OptYellow,
                    enabled = enabled,
                    modifier = Modifier.width(120.dp),
                ) { onUndo() }
            }
        }
    }
}
