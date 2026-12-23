package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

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
    var confirmUndo by remember { mutableStateOf<FeatureLogic.JournalEntry?>(null) }
    var visibleCount by remember { mutableStateOf(20) }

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
        busy = L10n.s(R.string.journal_urungkan_dc95e3, entry.label)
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
                        L10n.s(R.string.journal_urungkan_dc95e3, entry.label), false,
                        L10n.s(R.string.app_gagal_tak_terduga_tidak_d1384a),
                    ),
                )
            }
            busy = null
            reload()
            onAfterAction()
        }
    }

    // Kind yang arah urungkannya membatasi/mencopot/mengubah setting:
    // wajib konfirmasi menyebut kind+target, bukan hanya label —
    // label entri hasil impor bisa berbohong soal targetnya.
    fun needsConfirm(entry: FeatureLogic.JournalEntry): Boolean {
        val destructive = setOf(
            FeatureLogic.JournalKind.APP_INSTALLED,
            FeatureLogic.JournalKind.APP_SUSPEND,
            FeatureLogic.JournalKind.APP_ENABLED,
            FeatureLogic.JournalKind.APP_PERMISSION,
            FeatureLogic.JournalKind.APP_SPECIAL_OP,
            FeatureLogic.JournalKind.SETTING,
        )
        return entry.kind in destructive || entry.children.any { it.kind in destructive }
    }

    fun kindTargetLines(entry: FeatureLogic.JournalEntry): String =
        (if (entry.isGroup) entry.children else listOf(entry))
            .joinToString("\n") { "• ${it.kind} • ${it.target}" }

    fun startUndo(entry: FeatureLogic.JournalEntry) {
        when {
            needsTyped(entry) -> {
                typedRisk = ""
                pendingUndo = entry
            }
            needsConfirm(entry) -> confirmUndo = entry
            else -> runUndo(entry, force = false, confirmed = false)
        }
    }

    Column {
        NeoCard {
            NeoSubTitle(OptIcons.History, L10n.s(R.string.journal_jurnal_perubahan_f55561))
            Text(
                L10n.s(R.string.journal_setiap_perubahan_terverifikasi_tercatat_90d7c2, JournalStore.MAX_ENTRIES),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            val last = entries.lastOrNull { it.undoable && !it.undone }
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(
                text = when {
                    last == null -> L10n.s(R.string.journal_belum_ada_aksi_untuk_a64e34)
                    else -> L10n.s(R.string.journal_urungkan_aksi_terakhir_a92ff8, last.label)
                },
                icon = OptIcons.Undo,
                fill = OptYellow,
                enabled = ready && busy == null && last != null,
            ) { last?.let { startUndo(it) } }
            if (!ready) {
                Text(
                    L10n.s(R.string.journal_urungkan_butuh_shizuku_siap_2fd8e3),
                    color = Muted, fontSize = OptType.secondary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(OptSpace.md))
        ResultsCard(busy = busy, results = results)
        when {
            corrupt -> NeoCard(fill = ErrorFill) {
                Text(
                    L10n.s(R.string.journal_jurnal_rusak_urungkan_tidak_179f4b),
                    fontWeight = FontWeight.Bold, fontSize = OptType.title,
                )
                Text(
                    L10n.s(R.string.journal_berkas_jurnal_rusak_dan_f95af8),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            !loaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                NeoSpinner()
                Spacer(Modifier.width(OptSpace.sm))
                Text(L10n.s(R.string.journal_memuat_jurnal_f3d977), color = Muted, fontSize = OptType.body, modifier = Modifier.liveResults())
            }
            entries.isEmpty() -> NeoEmptyState(
                icon = OptIcons.History,
                title = L10n.s(R.string.journal_jurnal_masih_kosong_107f7c),
                desc = L10n.s(R.string.journal_jalankan_preset_di_beranda_7e0543),
            )
            else -> {
                entries.asReversed().take(visibleCount).forEach { entry ->
                    JournalEntryCard(
                        entry = entry,
                        enabled = ready && busy == null,
                        onUndo = { startUndo(entry) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (entries.size > visibleCount) {
                    NeoButton(
                        text = "+ ${entries.size - visibleCount}",
                        icon = OptIcons.History,
                        fill = CardSurface,
                    ) { visibleCount += 20 }
                }
            }
        }
    }

    val confirmEntry = confirmUndo
    if (confirmEntry != null) {
        NeoDialog(
            onDismissRequest = { confirmUndo = null },
            title = { Text(L10n.s(R.string.ui_undo_confirm_title, confirmEntry.label)) },
            text = {
                Text(
                    L10n.s(R.string.ui_undo_confirm_body, kindTargetLines(confirmEntry)),
                    fontSize = OptType.body, lineHeight = 18.sp,
                )
            },
            confirmButton = {
                NeoDialogButton(
                    primary = true, danger = true,
                    onClick = {
                        confirmUndo = null
                        runUndo(confirmEntry, force = false, confirmed = false)
                    },
                ) { Text(L10n.s(R.string.journal_ya_urungkan_8edd22), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { confirmUndo = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    val pending = pendingUndo
    if (pending != null) {
        NeoDialog(
            onDismissRequest = { pendingUndo = null },
            title = { Text(L10n.s(R.string.journal_risiko_tinggi_urungkan_7f4fb6, pending.label)) },
            text = {
                Column {
                    Text(
                        L10n.s(R.string.journal_entri_ini_menyentuh_aplikasi_333ce3) +
                            "\n" + kindTargetLines(pending),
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
                NeoDialogButton(
                    primary = true, danger = true,
                    enabled = typedRisk.trim() == L10n.s(R.string.apps_risiko_c23d5a),
                    onClick = {
                        pendingUndo = null
                        typedRisk = ""
                        runUndo(pending, force = false, confirmed = true)
                    },
                ) { Text(L10n.s(R.string.journal_ya_urungkan_8edd22), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pendingUndo = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }

    val conflictState = conflict
    if (conflictState != null) {
        val entry = entries.firstOrNull { it.id == conflictState.first }
        NeoDialog(
            onDismissRequest = { conflict = null },
            title = { Text(L10n.s(R.string.journal_nilai_sudah_berubah_lagi_220b50)) },
            text = { Text(conflictState.second, fontSize = OptType.body, lineHeight = 18.sp) },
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
                ) { Text(L10n.s(R.string.journal_tetap_urungkan_0dc860), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                NeoDialogButton(onClick = { conflict = null }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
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
        SimpleDateFormat("dd-MM HH:mm", L10n.locale()).format(Date(entry.timeMs))
    }
    NeoCard(
        compact = true,
        fill = when {
            entry.undone -> NeutralFill
            !entry.undoable -> WarnFill
            else -> CardSurface
        },
    ) {
        Column {
            Column {
                Text(entry.label, fontWeight = FontWeight.Bold, fontSize = OptType.bodyLarge, lineHeight = 20.sp)
                // Kind+target selalu tampil: label saja bisa menipu
                // (entri hasil impor), target adalah fakta aksinya.
                Text(
                    if (entry.isGroup) {
                        entry.children.joinToString("\n") { "• ${it.kind} • ${it.target}" }
                    } else {
                        "${entry.kind} • ${entry.target}"
                    },
                    color = Muted, fontSize = OptType.caption, lineHeight = 15.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    "$stamp • ${FeatureLogic.journalSummary(entry)}" +
                        when {
                            entry.undone -> L10n.s(R.string.journal_undone_suffix)
                            !entry.undoable -> L10n.s(R.string.journal_not_undoable_suffix)
                            else -> ""
                        },
                    color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (entry.isGroup) {
                    Text(
                        entry.children.joinToString("\n") { child ->
                            "• ${child.label}: ${FeatureLogic.journalSummary(child)}" +
                                if (child.undone) L10n.s(R.string.journal_undone_paren) else ""
                        },
                        color = Muted, fontSize = OptType.caption, lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (entry.undoable && !entry.undone) {
                Spacer(Modifier.height(OptSpace.md))
                NeoButton(
                    L10n.s(R.string.journal_urungkan_692062),
                    icon = OptIcons.Undo,
                    fill = OptYellow,
                    enabled = enabled,
                ) { onUndo() }
            }
        }
    }
}
