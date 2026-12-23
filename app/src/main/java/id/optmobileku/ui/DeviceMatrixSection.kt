package id.optmobileku.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import id.optmobileku.L10n
import id.optmobileku.R
import id.optmobileku.core.DeviceMatrix
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bagian "Kemampuan HP ini" di tab Info: matriks kompatibilitas
 * hasil probe baca-saja ([DeviceMatrix]) + ekspor laporan teredaksi.
 *
 * Hasil hanya hidup di memori komposisi ini (bukan rememberSaveable,
 * bukan disk): tiap lipatan dibuka dan tiap status Shizuku berubah
 * selagi terbuka, probe dijalankan ulang. Ekspor selalu lewat
 * pratinjau teks persis yang akan keluar, lalu share sheet atau
 * simpan berkas (SAF) — pola yang sama dengan ekspor Log.
 */
@Composable
fun DeviceMatrixSection(
    ready: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var matrix by remember { mutableStateOf<DeviceMatrix.Matrix?>(null) }
    var probing by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }

    fun runProbe() {
        if (probing) return
        probing = true
        scope.launch {
            matrix = DeviceMatrix.probe(context)
            probing = false
        }
    }

    // Probe ulang tiap dibuka; status Shizuku berubah selagi terbuka
    // (baru siap / baru mati) juga memprobe ulang agar butir
    // bergantung-Shizuku tidak basi.
    LaunchedEffect(expanded, ready) {
        if (expanded) runProbe()
    }

    // ---- Ekspor: pratinjau dulu, baru share sheet / SAF ----
    var pendingAction by remember { mutableStateOf<String?>(null) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var pendingSaveText by remember { mutableStateOf<String?>(null) }

    fun exportFileName(): String =
        "optmobileku-compat-" +
            SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".txt"

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val text = pendingSaveText
        pendingSaveText = null
        if (uri != null && text != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)
                            ?.use { it.write(text.toByteArray()) }
                        true
                    }.getOrDefault(false)
                }
                exportFailed = !ok
            }
        }
    }

    fun shareReport(text: String) {
        scope.launch {
            val intent = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                    val file = File(dir, exportFileName())
                    file.writeText(text)
                    val uri = FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", file,
                    )
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, file.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }.getOrNull()
            }
            exportFailed = intent == null ||
                runCatching {
                    context.startActivity(
                        Intent.createChooser(intent, L10n.s(R.string.f5_share_chooser)),
                    )
                }.isFailure
        }
    }

    fun requestExport(action: String) {
        val current = matrix ?: return
        exportFailed = false
        scope.launch {
            // Teks pratinjau = teks yang diekspor, dibangun sekali.
            previewText = withContext(Dispatchers.IO) { DeviceMatrix.buildReport(current) }
            pendingAction = action
        }
    }

    NeoAccordion(
        title = L10n.s(R.string.f5_title),
        icon = OptIcons.Gauge,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        NeoCard {
            Text(
                L10n.s(R.string.f5_desc),
                color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(OptSpace.md))

            val current = matrix
            if (current == null) {
                Text(
                    if (probing) L10n.s(R.string.f5_checking) else L10n.s(R.string.f5_not_checked),
                    fontSize = OptType.body, lineHeight = 18.sp,
                    modifier = Modifier.liveResults(),
                )
            } else {
                Text(
                    L10n.s(
                        R.string.f5_summary,
                        current.count(DeviceMatrix.Verdict.SUPPORTED),
                        current.count(DeviceMatrix.Verdict.UNSUPPORTED),
                        current.count(DeviceMatrix.Verdict.UNKNOWN),
                    ),
                    fontWeight = FontWeight.Bold, fontSize = OptType.body, lineHeight = 18.sp,
                    modifier = Modifier.liveResults(),
                )
                Text(
                    L10n.s(
                        R.string.f5_last_checked,
                        SimpleDateFormat("HH:mm", L10n.locale())
                            .format(Date(current.probedAtMs)),
                    ),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(OptSpace.md))
                current.items.forEachIndexed { index, item ->
                    if (index > 0) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoDivider()
                        Spacer(Modifier.height(OptSpace.md))
                    }
                    DeviceMatrixRow(item)
                }
            }

            Spacer(Modifier.height(OptSpace.lg))
            NeoButton(
                text = if (current == null) {
                    L10n.s(R.string.f5_check_now)
                } else {
                    L10n.s(R.string.f5_check_again)
                },
                fill = OptYellow,
                icon = OptIcons.Refresh,
                busy = probing,
            ) { runProbe() }

            if (current != null) {
                Spacer(Modifier.height(OptSpace.sm))
                // Layar sempit / font besar: tombol ekspor bertumpuk
                // agar label tidak terpotong.
                if (optWideFont()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeoButton(
                            L10n.s(R.string.f5_share_report),
                            fill = CardSurface, icon = OptIcons.Share, enabled = !probing,
                        ) { requestExport("share") }
                        NeoButton(
                            L10n.s(R.string.f5_save_report),
                            fill = CardSurface, icon = OptIcons.Save, enabled = !probing,
                        ) { requestExport("save") }
                    }
                } else {
                    Row(
                        Modifier.height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NeoButton(
                            L10n.s(R.string.f5_share_report),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            fill = CardSurface, icon = OptIcons.Share, enabled = !probing,
                        ) { requestExport("share") }
                        NeoButton(
                            L10n.s(R.string.f5_save_report),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            fill = CardSurface, icon = OptIcons.Save, enabled = !probing,
                        ) { requestExport("save") }
                    }
                }
            }
            if (exportFailed) {
                Text(
                    L10n.s(R.string.f5_export_failed),
                    color = ErrorText, fontSize = OptType.body, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp).liveResults(),
                )
            }
        }
    }

    val action = pendingAction
    val preview = previewText
    if (action != null && preview != null) {
        NeoDialog(
            onDismissRequest = {
                pendingAction = null
                previewText = null
            },
            title = { Text(L10n.s(R.string.f5_preview_title)) },
            text = {
                Column {
                    Text(
                        L10n.s(R.string.f5_preview_note),
                        fontSize = OptType.body, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(OptSpace.sm))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(OptRadius.iconBox))
                            .background(ConsoleBg)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                preview,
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
                    onClick = {
                        pendingAction = null
                        previewText = null
                        if (action == "save") {
                            pendingSaveText = preview
                            saveLauncher.launch(exportFileName())
                        } else {
                            shareReport(preview)
                        }
                    },
                ) {
                    Text(
                        if (action == "save") {
                            L10n.s(R.string.f5_save_report)
                        } else {
                            L10n.s(R.string.f5_share_report)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = {
                    pendingAction = null
                    previewText = null
                }) { Text(L10n.s(R.string.app_batal_fa7c8f)) }
            },
        )
    }
}

/**
 * Satu baris matriks: ikon kotak seragam, judul + rincian, badge
 * verdict di bawah rincian agar label panjang ("Tidak diketahui")
 * tidak menyempitkan kolom teks di layar sempit.
 */
@Composable
private fun DeviceMatrixRow(item: DeviceMatrix.ProbeItem) {
    Row(verticalAlignment = Alignment.Top) {
        NeoIconBox(iconFor(item.id))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                L10n.s(item.titleRes),
                fontWeight = FontWeight.Bold, fontSize = OptType.body, lineHeight = 18.sp,
            )
            Text(
                item.detail,
                color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(6.dp))
            NeoBadge(
                text = DeviceMatrix.verdictLabel(item.verdict),
                fill = when (item.verdict) {
                    DeviceMatrix.Verdict.SUPPORTED -> SuccessFill
                    DeviceMatrix.Verdict.UNSUPPORTED -> NeutralFill
                    DeviceMatrix.Verdict.UNKNOWN -> WarnFill
                },
            )
        }
    }
}

private fun iconFor(id: String): String = when (id) {
    "device" -> OptIcons.Info
    "shizuku" -> OptIcons.Shield
    "game" -> OptIcons.Gamepad
    "appops" -> OptIcons.Key
    "cache_only" -> OptIcons.Database
    "netpolicy" -> OptIcons.Wifi
    "standby" -> OptIcons.Moon
    "vendor_keys" -> OptIcons.Wrench
    "display" -> OptIcons.Display
    "usage_access" -> OptIcons.Activity
    else -> OptIcons.Info
}
