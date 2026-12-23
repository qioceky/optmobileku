package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import id.optmobileku.core.Optimizer
import id.optmobileku.core.TempSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Seksi Sesi Sementara di Beranda (v1.4.0): pilih preset + durasi,
 * mulai, hitung mundur, akhiri sekarang. Keadaan sesi dibaca dari
 * catatan persisten TempSession (bukan state UI), jadi restart
 * aplikasi tidak menghilangkan sesi yang berjalan.
 *
 * Aksi mutasi lewat [onAction] milik Beranda (busy + daftar hasil
 * yang sama seperti preset/Pulihkan). Pemulihan otomatis saat
 * batas waktu tercapai selagi Beranda terbuka, dan saat Shizuku
 * baru siap sesudah sesi kedaluwarsa, dicoba sekali per batas
 * waktu dari sini; jalur alarm/buka-aplikasi di TempSession
 * menutup keadaan aplikasi tertutup.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TempSessionSection(
    context: Context,
    ready: Boolean,
    busy: String?,
    onAction: (String, suspend () -> List<Optimizer.TweakResult>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loadState by remember {
        mutableStateOf<TempSession.LoadState>(TempSession.LoadState.None)
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Percobaan pulih otomatis hanya sekali per batas waktu dari
    // layar ini; gagal = tombol Pulihkan sekarang + alarm coba-lagi.
    var autoAttemptedDeadline by rememberSaveable { mutableLongStateOf(0L) }

    fun reload() {
        scope.launch {
            loadState = withContext(Dispatchers.IO) { TempSession.load(context) }
            nowMs = System.currentTimeMillis()
        }
    }

    // Muat awal + sesudah setiap aksi Beranda selesai (busy -> null):
    // mulai/akhiri sesi mengubah catatan di disk.
    LaunchedEffect(busy) {
        if (busy == null) reload()
    }

    val session = (loadState as? TempSession.LoadState.Active)?.session
    val expired = session != null &&
        TempSession.phaseAt(session.deadlineMs, nowMs) == TempSession.Phase.EXPIRED

    // Hitung mundur 1 detik hanya selama sesi berjalan; berhenti
    // sendiri saat sesi hilang/kedaluwarsa agar tidak membakar
    // recomposition di Beranda yang diam.
    LaunchedEffect(session?.deadlineMs, expired) {
        if (session == null || expired) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= session.deadlineMs) break
            delay(1000L)
        }
        nowMs = System.currentTimeMillis()
    }

    // Batas waktu tercapai (atau Shizuku baru siap sesudahnya)
    // selagi layar terbuka: pulihkan otomatis sekali.
    LaunchedEffect(expired, ready, busy, session?.deadlineMs) {
        if (expired && ready && busy == null && session != null &&
            autoAttemptedDeadline != session.deadlineMs
        ) {
            autoAttemptedDeadline = session.deadlineMs
            onAction(L10n.s(R.string.f1_title)) {
                TempSession.restore(context, quietIfNone = true)
            }
        }
    }

    NeoSectionTitle(L10n.s(R.string.f1_title), icon = OptIcons.Clock)
    Spacer(Modifier.height(OptSpace.sm))

    when {
        loadState is TempSession.LoadState.Corrupt -> {
            NeoCard(fill = WarnFill, emphasis = true) {
                NeoSubTitle(OptIcons.Warning, L10n.s(R.string.f1_corrupt_title))
                Text(
                    L10n.s(R.string.f1_corrupt_desc),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(OptSpace.md))
                NeoButton(
                    L10n.s(R.string.f1_corrupt_clear),
                    fill = CardSurface,
                    icon = OptIcons.Trash,
                    enabled = busy == null,
                ) {
                    onAction(L10n.s(R.string.f1_corrupt_clear)) {
                        TempSession.clearCorrupt(context)
                    }
                }
            }
        }
        session != null && expired -> {
            NeoCard(fill = WarnFill, emphasis = true) {
                NeoSubTitle(OptIcons.Warning, L10n.s(R.string.f1_waiting_title))
                Text(
                    L10n.s(R.string.f1_waiting_desc, session.preset.label),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(OptSpace.md))
                NeoButton(
                    L10n.s(R.string.f1_restore_now),
                    fill = OptYellow,
                    icon = OptIcons.Undo,
                    enabled = ready && busy == null,
                ) {
                    onAction(L10n.s(R.string.f1_restore_now)) {
                        TempSession.restore(context)
                    }
                }
            }
        }
        session != null -> {
            val remaining = TempSession.remainingMs(session.deadlineMs, nowMs)
            val endsAt = SimpleDateFormat("HH:mm", L10n.locale())
                .format(Date(session.deadlineMs))
            NeoCard(fill = SuccessFill, emphasis = true) {
                NeoSubTitle(
                    OptIcons.Clock,
                    L10n.s(R.string.f1_active_title, session.preset.label),
                )
                Text(
                    TempSession.formatCountdown(remaining),
                    fontWeight = FontWeight.Bold,
                    fontSize = OptType.display,
                    lineHeight = 30.sp,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .semantics {
                            contentDescription = L10n.s(
                                R.string.f1_remaining,
                                TempSession.formatCountdown(remaining),
                            )
                        },
                )
                Text(
                    L10n.s(R.string.f1_ends_at, endsAt),
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(OptSpace.md))
                NeoButton(
                    L10n.s(R.string.f1_end_now),
                    fill = OptYellow,
                    icon = OptIcons.Undo,
                    enabled = ready && busy == null,
                ) {
                    onAction(L10n.s(R.string.f1_end_now)) {
                        TempSession.restore(context)
                    }
                }
                if (!ready) {
                    Text(
                        L10n.s(R.string.f1_end_needs_shizuku, endsAt),
                        color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        else -> {
            var presetName by rememberSaveable {
                mutableStateOf(Optimizer.Preset.SEIMBANG.name)
            }
            var durationMinutes by rememberSaveable { mutableStateOf(60) }
            val selectedPreset = Optimizer.Preset.entries
                .firstOrNull { it.name == presetName } ?: Optimizer.Preset.SEIMBANG
            NeoCard {
                Text(
                    L10n.s(R.string.f1_desc),
                    fontSize = OptType.body, lineHeight = 19.sp,
                )
                Spacer(Modifier.height(OptSpace.md))
                Text(
                    L10n.s(R.string.f1_preset_label),
                    fontWeight = FontWeight.Bold,
                    fontSize = OptType.secondary,
                )
                Spacer(Modifier.height(OptSpace.xs))
                // Chip mengalir membungkus di layar sempit/font besar,
                // tidak memaksa tiga kolom yang labelnya terpotong.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NeoChip(
                        L10n.s(R.string.app_hemat_dad4fb),
                        selected = selectedPreset == Optimizer.Preset.HEMAT,
                        icon = OptIcons.Battery,
                        enabled = busy == null,
                    ) { presetName = Optimizer.Preset.HEMAT.name }
                    NeoChip(
                        L10n.s(R.string.opt_seimbang_7ab892),
                        selected = selectedPreset == Optimizer.Preset.SEIMBANG,
                        icon = OptIcons.Sliders,
                        enabled = busy == null,
                    ) { presetName = Optimizer.Preset.SEIMBANG.name }
                    NeoChip(
                        L10n.s(R.string.feat_performa_9f10aa),
                        selected = selectedPreset == Optimizer.Preset.PERFORMA,
                        icon = OptIcons.BoltFilled,
                        enabled = busy == null,
                    ) { presetName = Optimizer.Preset.PERFORMA.name }
                }
                Spacer(Modifier.height(OptSpace.sm))
                Text(
                    L10n.s(R.string.f1_duration_label),
                    fontWeight = FontWeight.Bold,
                    fontSize = OptType.secondary,
                )
                Spacer(Modifier.height(OptSpace.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TempSession.DURATIONS_MINUTES.forEach { minutes ->
                        NeoChip(
                            L10n.s(R.string.f1_minutes, minutes),
                            modifier = Modifier.weight(1f),
                            selected = durationMinutes == minutes,
                            icon = OptIcons.Clock,
                            enabled = busy == null,
                        ) { durationMinutes = minutes }
                    }
                }
                Spacer(Modifier.height(OptSpace.md))
                NeoButton(
                    L10n.s(R.string.f1_start),
                    fill = OptYellow,
                    icon = OptIcons.Play,
                    enabled = ready && busy == null,
                ) {
                    onAction(
                        L10n.s(
                            R.string.f1_journal_start,
                            selectedPreset.label, durationMinutes,
                        ),
                    ) {
                        TempSession.start(context, selectedPreset, durationMinutes)
                    }
                }
                Text(
                    if (ready) {
                        L10n.s(R.string.f1_start_note)
                    } else {
                        L10n.s(R.string.f1_not_ready)
                    },
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                SessionNotificationPermission(context)
            }
        }
    }
}

/**
 * Izin notifikasi existing diminta kontekstual di sini (pola sama
 * seperti pengingat restart di Info): tanpa izin sesi tetap jalan,
 * hanya notifikasi statusnya yang absen.
 */
@Composable
private fun SessionNotificationPermission(context: Context) {
    if (Build.VERSION.SDK_INT < 33) return
    var granted by remember(context) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { result -> granted = result }
    if (granted) return
    Spacer(Modifier.height(OptSpace.sm))
    NeoButton(
        L10n.s(R.string.f1_notif_permission),
        fill = CardSurface,
        icon = OptIcons.Bell,
    ) {
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
