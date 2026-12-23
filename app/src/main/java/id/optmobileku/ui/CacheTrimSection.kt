package id.optmobileku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.L10n
import id.optmobileku.R
import id.optmobileku.core.AppManager
import id.optmobileku.core.CacheTrim
import id.optmobileku.core.Optimizer
import kotlinx.coroutines.launch

/**
 * Seksi "Pangkas cache terpilih" di tab Aplikasi (v1.4.0 jalur 4).
 * Penempatan: akordeon di atas daftar aplikasi — daftar cache
 * memang milik tab ini, dan akordeon tertutup tidak memakan ruang
 * daftar. Isi terbuka punya guliran sendiri berbatas tinggi agar
 * daftar aplikasi di bawahnya tetap terjangkau di layar sempit.
 *
 * Keadaan bertahan antar tab (pola AppsSession): pilihan dan hasil
 * ukur ulang tidak hilang hanya karena user pindah tab sebentar.
 * Kunci busy bersama tab: [busy] true menonaktifkan centang dan
 * tombol pangkas; eksekusi lewat [runAction] existing tab agar
 * kartu hasil + penyegaran daftar + onAfterAction ikut pola lama.
 */
private object CacheTrimSession {
    val expanded = mutableStateOf(false)
    val load = mutableStateOf<CacheTrim.LoadResult?>(null)
    val loading = mutableStateOf(false)
    val selected = mutableStateOf<Set<String>>(emptySet())
    val report = mutableStateOf<CacheTrim.Report?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CacheTrimSection(
    ready: Boolean,
    busy: Boolean,
    runAction: (String, suspend () -> List<Optimizer.TweakResult>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by CacheTrimSession.expanded
    var load by CacheTrimSession.load
    var loading by CacheTrimSession.loading
    var selected by CacheTrimSession.selected
    var report by CacheTrimSession.report
    var confirmTrim by remember { mutableStateOf(false) }

    fun reload(clearReport: Boolean) {
        if (loading) return
        loading = true
        if (clearReport) report = null
        scope.launch {
            val result = CacheTrim.load(context)
            load = result
            if (result is CacheTrim.LoadResult.Ok) {
                // Pilihan yang aplikasinya sudah tidak tampil dibuang,
                // bukan dipertahankan sebagai pilihan hantu.
                val shown = result.rows.map { it.pkg }.toSet()
                selected = selected.intersect(shown)
            } else {
                selected = emptySet()
            }
            loading = false
        }
    }

    // Muat pertama hanya saat seksi dibuka: tab Aplikasi tidak
    // membayar query statistik semua aplikasi untuk fitur tertutup.
    LaunchedEffect(expanded) {
        if (expanded && load == null && !loading) reload(clearReport = false)
    }

    NeoAccordion(
        title = L10n.s(R.string.f4_title),
        expanded = expanded,
        icon = OptIcons.Trash,
        onToggle = { expanded = !expanded },
    ) {
        Text(
            L10n.s(R.string.f4_desc),
            color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(OptSpace.md))

        val current = load
        when {
            // Belum pernah dimuat = sedang memuat, bukan gagal.
            current == null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeoSpinner()
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(
                        L10n.s(R.string.f4_loading),
                        color = Muted, fontSize = OptType.body,
                        modifier = Modifier.liveResults(),
                    )
                }
            }
            current is CacheTrim.LoadResult.NoAccess -> {
                NeoCard(fill = WarnFill) {
                    Text(
                        L10n.s(R.string.f4_no_access_title),
                        fontWeight = FontWeight.Bold, fontSize = OptType.title,
                    )
                    Text(
                        L10n.s(R.string.f4_no_access_desc),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(OptSpace.md))
                    NeoButton(
                        L10n.s(R.string.f4_open_access),
                        icon = OptIcons.LockOpen,
                        fill = OptYellow,
                        enabled = !busy,
                    ) { AppManager.openUsageAccessSettings(context) }
                    Spacer(Modifier.height(OptSpace.sm))
                    NeoButton(
                        L10n.s(R.string.f4_reload),
                        icon = OptIcons.Refresh,
                        fill = CardSurface,
                        enabled = !busy && !loading,
                        busy = loading,
                    ) { reload(clearReport = true) }
                }
            }
            current is CacheTrim.LoadResult.Failed -> {
                NeoEmptyState(
                    icon = OptIcons.Warning,
                    title = L10n.s(R.string.f4_load_failed),
                    desc = L10n.s(R.string.f4_desc),
                    actionLabel = L10n.s(R.string.f4_reload),
                    actionEnabled = !busy && !loading,
                ) { reload(clearReport = true) }
            }
            current is CacheTrim.LoadResult.Ok && current.rows.isEmpty() -> {
                NeoEmptyState(
                    icon = OptIcons.Check,
                    title = L10n.s(R.string.f4_empty_title),
                    desc = L10n.s(R.string.f4_empty_desc),
                    actionLabel = L10n.s(R.string.f4_reload),
                    actionEnabled = !busy && !loading,
                ) { reload(clearReport = true) }
            }
            current is CacheTrim.LoadResult.Ok -> {
                val rows = current.rows
                val shown = rows.take(CacheTrim.MAX_SHOWN)
                val selectedRows = rows.filter { it.pkg in selected }
                val selectedTotal = CacheTrim.totalSelected(rows, selected)
                val markedSelected = selectedRows.any {
                    it.protectedReason != null || it.recentlyUsed
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        L10n.s(R.string.f4_total_cache, formatBytes(current.totalBytes)),
                        fontWeight = FontWeight.Bold, fontSize = OptType.body,
                        modifier = Modifier.weight(1f),
                    )
                    NeoButton(
                        L10n.s(R.string.f4_reload),
                        icon = OptIcons.Refresh,
                        fill = CardSurface,
                        fillWidth = false,
                        enabled = !busy && !loading,
                        busy = loading,
                    ) { reload(clearReport = true) }
                }
                if (rows.size > shown.size) {
                    Text(
                        L10n.s(R.string.f4_more_not_shown, rows.size - shown.size),
                        color = Muted, fontSize = OptType.caption,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.height(OptSpace.sm))
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NeoButton(
                        L10n.s(R.string.f4_select_all),
                        icon = OptIcons.Check,
                        fill = CardSurface,
                        enabled = !busy && !loading,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { selected = CacheTrim.selectAllShown(rows) }
                    NeoButton(
                        L10n.s(R.string.f4_clear_selection),
                        icon = OptIcons.Xmark,
                        fill = CardSurface,
                        enabled = !busy && selected.isNotEmpty(),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { selected = emptySet() }
                }
                Text(
                    L10n.s(R.string.f4_select_all_note),
                    color = Muted, fontSize = OptType.caption, lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(OptSpace.sm))

                NeoCard(compact = true) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        shown.forEachIndexed { index, row ->
                            if (index > 0) NeoDivider()
                            CacheTrimRow(
                                row = row,
                                checked = row.pkg in selected,
                                enabled = !busy && !loading,
                            ) { selected = CacheTrim.toggle(selected, row.pkg) }
                        }
                    }
                }
                Spacer(Modifier.height(OptSpace.sm))
                Text(
                    L10n.s(
                        R.string.f4_selected_total,
                        selected.size, formatBytes(selectedTotal),
                    ) + " • " + L10n.s(R.string.f4_limit_note, CacheTrim.MAX_SELECT),
                    fontWeight = FontWeight.SemiBold, fontSize = OptType.body,
                    modifier = Modifier.liveResults(),
                )
                Spacer(Modifier.height(OptSpace.sm))
                NeoButton(
                    L10n.s(R.string.f4_trim_button, selected.size),
                    icon = OptIcons.Trash,
                    fill = OptYellow,
                    enabled = ready && !busy && !loading && selected.isNotEmpty(),
                ) { confirmTrim = true }
                if (!ready) {
                    Text(
                        L10n.s(R.string.f4_need_shizuku),
                        color = Muted, fontSize = OptType.secondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                if (confirmTrim) {
                    NeoDialog(
                        onDismissRequest = { confirmTrim = false },
                        title = {
                            Text(
                                L10n.s(R.string.f4_confirm_title, selected.size),
                                fontWeight = FontWeight.Bold,
                            )
                        },
                        text = {
                            Column {
                                Text(
                                    L10n.s(
                                        R.string.f4_confirm_body,
                                        formatBytes(selectedTotal),
                                    ),
                                    fontSize = OptType.body, lineHeight = 19.sp,
                                )
                                if (markedSelected) {
                                    Spacer(Modifier.height(OptSpace.sm))
                                    Text(
                                        L10n.s(R.string.f4_confirm_marked),
                                        fontSize = OptType.body, lineHeight = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ErrorText,
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            NeoDialogButton(
                                primary = true,
                                danger = true,
                                enabled = ready && !busy && selectedRows.isNotEmpty(),
                                onClick = {
                                    confirmTrim = false
                                    val targets = selectedRows
                                    runAction(L10n.s(R.string.f4_title)) {
                                        val result = CacheTrim.trim(context, targets)
                                        report = result.report
                                        selected = emptySet()
                                        // Ukur ulang daftar sesudah batch:
                                        // angka tampil berikutnya nyata,
                                        // bukan sisa pratinjau.
                                        val refreshed = CacheTrim.load(context)
                                        load = refreshed
                                        result.results
                                    }
                                },
                            ) {
                                Text(
                                    L10n.s(R.string.f4_confirm_yes),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        },
                        dismissButton = {
                            NeoDialogButton(onClick = { confirmTrim = false }) {
                                Text(L10n.s(R.string.f4_cancel))
                            }
                        },
                    )
                }
            }
        }

        val lastReport = report
        if (lastReport != null && lastReport.outcomes.isNotEmpty()) {
            Spacer(Modifier.height(OptSpace.md))
            NeoCard(
                fill = if (lastReport.failedCount == 0) SuccessFill else WarnFill,
                emphasis = true,
                modifier = Modifier.liveResults(),
            ) {
                Text(
                    CacheTrim.freedText(lastReport.freedBytes),
                    fontWeight = FontWeight.Bold, fontSize = OptType.title,
                    lineHeight = 20.sp,
                )
                Text(
                    L10n.s(
                        R.string.f4_result_summary,
                        lastReport.clearedCount, lastReport.failedCount,
                    ),
                    color = Muted, fontSize = OptType.secondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(OptSpace.sm))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    lastReport.outcomes.forEach { outcome ->
                        Row(
                            Modifier.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            FaIcon(
                                if (outcome.cleared) OptIcons.Check else OptIcons.Warning,
                                contentDescription = null,
                                tint = Ink, size = 16.dp,
                                modifier = Modifier.padding(top = 2.dp)
                                    .clearAndSetSemantics { },
                            )
                            Spacer(Modifier.width(OptSpace.sm))
                            Text(
                                outcomeText(outcome),
                                fontSize = OptType.secondary, lineHeight = 17.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Satu baris hasil: label + sebelum → sesudah terukur, atau alasan gagal. */
private fun outcomeText(outcome: CacheTrim.Outcome): String {
    if (!outcome.cleared) return "${outcome.label} — ${outcome.detail}"
    val before = outcome.beforeBytes?.let { formatBytes(it) }
        ?: L10n.s(R.string.f4_outcome_size_unknown)
    val after = outcome.afterBytes?.let { formatBytes(it) }
        ?: L10n.s(R.string.f4_outcome_size_unknown)
    return "${outcome.label}: $before → $after"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheTrimRow(
    row: CacheTrim.Row,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val badges = buildList {
        if (row.protectedReason != null) {
            add(L10n.s(R.string.f4_badge_protected) to NeutralFill)
        }
        if (row.recentlyUsed) {
            add(L10n.s(R.string.f4_badge_active) to WarnFill)
        }
    }
    val cd = L10n.s(R.string.f4_row_cd, row.label, formatBytes(row.cacheBytes)) +
        badges.joinToString("") { ", ${it.first}" }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(OptRadius.control))
            .background(if (checked) SelectedFill else CardSurface)
            .semantics(mergeDescendants = true) { contentDescription = cd }
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
            ) { onToggle() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (checked) OptYellow else CardSurface)
                .border(1.5.dp, LineStrong, RoundedCornerShape(8.dp))
                .clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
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
        Column(Modifier.weight(1f)) {
            Text(
                row.label,
                fontWeight = FontWeight.Bold, fontSize = OptType.body,
                lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.pkg,
                color = Muted, fontSize = 11.5.sp, lineHeight = 15.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (badges.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    badges.forEach { (label, fill) -> NeoBadge(label, fill) }
                }
            }
        }
        Spacer(Modifier.width(OptSpace.sm))
        Text(
            formatBytes(row.cacheBytes),
            fontWeight = FontWeight.Bold, fontSize = OptType.body,
            maxLines = 1,
        )
    }
}
