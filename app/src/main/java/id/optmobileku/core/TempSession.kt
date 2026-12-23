package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.MainActivity
import id.optmobileku.R

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.coroutines.resume

/**
 * Sesi sementara auto-pulih (v1.4.0).
 *
 * Preset existing (Hemat/Seimbang/Performa) diterapkan berjangka
 * 30/60/120 menit, lalu nilai PRA-SESI dikembalikan otomatis.
 *
 * Pengaman inti:
 * - Nilai pra-sesi disimpan di berkas sesi TERPISAH
 *   (temp_session.json); snapshot asal Pulihkan Semua tidak pernah
 *   ditimpa fitur ini. Dua lapis jalan pulang yang berbeda.
 * - Preflight semua kunci preset sebelum menulis apa pun: satu asal
 *   tak terbaca / di luar rentang pulih aman = sesi batal utuh,
 *   tidak ada yang diubah.
 * - Catatan sesi (preset, batas waktu epoch, nilai pra-sesi, label
 *   preset sebelumnya) ditulis ke disk SEBELUM preset diterapkan,
 *   jadi restart aplikasi/HP tidak menghilangkan jalan pulang.
 * - Pulih hanya diklaim sesudah baca-balik terverifikasi per kunci
 *   (Optimizer.undoSetting/undoLowPower). Bila Shizuku mati saat
 *   jatuh tempo, sesi berstatus "menunggu dipulihkan" — tidak
 *   pernah ditampilkan selesai sebelum benar-benar pulih.
 * - Sesi tidak menumpuk: sesi baru hanya sesudah sesi lama pulih
 *   (atau catatan rusaknya dihapus user secara eksplisit).
 *
 * Penjadwalan jujur: AlarmManager.setAndAllowWhileIdle TANPA izin
 * exact-alarm baru. Alarm inexact bisa digeser sistem beberapa
 * menit (Doze/OEM); yang dijamin bukan ketepatan detik, melainkan
 * sesi tidak hilang: alarm + penerima restart + cek saat aplikasi
 * dibuka + alarm coba-lagi berkala selama menunggu Shizuku.
 */
object TempSession {

    val DURATIONS_MINUTES = listOf(30, 60, 120)

    private const val STORE_FILE = "temp_session.json"
    private const val STORE_VERSION = 1
    private const val CHANNEL_ID = "sesi_sementara"
    private const val NOTIFICATION_ID = 1401
    private const val ALARM_REQUEST_CODE = 1401
    private const val RETRY_DELAY_MS = 10 * 60 * 1000L
    private const val BIND_WAIT_MS = 20_000L

    // Kunci persis yang disentuh Optimizer.applyPreset. Urutan =
    // urutan pulih: animasi, penghemat (cmd power), sticky-nya,
    // lalu baterai adaptif.
    private val ANIM_IDS = listOf(
        "global/window_animation_scale",
        "global/transition_animation_scale",
        "global/animator_duration_scale",
    )
    private const val LOW_POWER_ID = "global/low_power"
    private const val LOW_POWER_STICKY_ID = "global/low_power_sticky"
    private const val ADAPTIVE_ID = "global/adaptive_battery_management_enabled"

    /** Semua id kunci yang sah di catatan sesi (allowlist pulih). */
    val SESSION_KEY_IDS: List<String> =
        ANIM_IDS + LOW_POWER_ID + LOW_POWER_STICKY_ID + ADAPTIVE_ID

    private val REQUIRED_KEY_IDS: List<String> =
        ANIM_IDS + LOW_POWER_ID + LOW_POWER_STICKY_ID

    /** Kunci yang ditangkap untuk sesi baru di versi Android ini. */
    private fun captureKeyIds(): List<String> =
        if (Build.VERSION.SDK_INT >= Optimizer.MIN_API_ADAPTIVE_BATTERY) {
            SESSION_KEY_IDS
        } else {
            REQUIRED_KEY_IDS
        }

    data class Session(
        val preset: Optimizer.Preset,
        val durationMinutes: Int,
        val startedAtMs: Long,
        val deadlineMs: Long,
        /** Nilai pra-sesi per id kunci; null = kunci tadinya tidak ada. */
        val preValues: Map<String, String?>,
        val priorPresetState: OptStore.PresetState,
        val priorPresetPartial: Boolean,
        val priorLastPresetKey: String?,
    )

    sealed class LoadState {
        object None : LoadState()
        data class Active(val session: Session) : LoadState()
        object Corrupt : LoadState()
    }

    enum class Phase { RUNNING, EXPIRED }

    // ---------- Logika murni (diuji unit test) ----------

    fun isValidDuration(minutes: Int): Boolean = minutes in DURATIONS_MINUTES

    fun deadlineFor(startedAtMs: Long, durationMinutes: Int): Long =
        startedAtMs + durationMinutes * 60_000L

    fun remainingMs(deadlineMs: Long, nowMs: Long): Long =
        (deadlineMs - nowMs).coerceAtLeast(0L)

    fun phaseAt(deadlineMs: Long, nowMs: Long): Phase =
        if (nowMs >= deadlineMs) Phase.EXPIRED else Phase.RUNNING

    /** Hitung mundur "59:59" / "1:59:59"; sisa dibulatkan ke atas. */
    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    /**
     * Nilai pra-sesi sah untuk dipulihkan nanti. Dinilai saat
     * preflight (sebelum sesi dimulai) agar sesi tidak pernah
     * dimulai dalam keadaan yang jalan pulangnya sudah pasti
     * ditolak pagar pulih: skala animasi 0..10 (rentang opsi
     * pengembang), saklar persis 0/1, atau tidak ada (null).
     */
    fun isValidPreValue(keyId: String, value: String?): Boolean {
        if (keyId !in SESSION_KEY_IDS) return false
        if (value == null) return true
        return if (keyId in ANIM_IDS) {
            val parsed = value.toFloatOrNull()
            parsed != null && parsed.isFinite() && parsed in 0f..10f
        } else {
            value == "0" || value == "1"
        }
    }

    // ---------- Penyimpanan catatan sesi ----------

    private val storeLock = Any()

    private fun storeFile(context: Context) = File(context.filesDir, STORE_FILE)

    fun load(context: Context): LoadState = synchronized(storeLock) {
        val file = storeFile(context)
        if (!file.exists()) return LoadState.None
        val text = runCatching { file.readText() }.getOrNull()
            ?: return LoadState.Corrupt
        val session = parseSession(text) ?: return LoadState.Corrupt
        LoadState.Active(session)
    }

    private fun parseSession(text: String): Session? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optInt("version", -1) != STORE_VERSION) return null
        val preset = Optimizer.Preset.entries
            .firstOrNull { it.name == json.optString("preset") } ?: return null
        val duration = json.optInt("durationMinutes", -1)
        if (!isValidDuration(duration)) return null
        val startedAt = json.optLong("startedAtMs", -1L)
        val deadline = json.optLong("deadlineMs", -1L)
        if (startedAt <= 0L || deadline <= startedAt) return null
        if (deadline - startedAt != duration * 60_000L) return null
        val preJson = json.optJSONObject("preValues") ?: return null
        val preValues = linkedMapOf<String, String?>()
        val keys = preJson.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            if (id !in SESSION_KEY_IDS) return null
            val value = if (preJson.isNull(id)) {
                null
            } else {
                preJson.opt(id) as? String ?: return null
            }
            if (!isValidPreValue(id, value)) return null
            preValues[id] = value
        }
        // Kunci wajib harus lengkap; kunci adaptif boleh absen
        // (sesi dimulai di Android < 9, lalu HP di-update).
        if (!preValues.keys.containsAll(REQUIRED_KEY_IDS)) return null
        val priorState = OptStore.PresetState.entries
            .firstOrNull { it.name == json.optString("priorPresetState") }
            ?: OptStore.PresetState.NONE
        val priorLast = if (json.isNull("priorLastPresetKey")) {
            null
        } else {
            json.optString("priorLastPresetKey")
                .takeIf { key -> Optimizer.Preset.entries.any { it.name == key } }
        }
        return Session(
            preset = preset,
            durationMinutes = duration,
            startedAtMs = startedAt,
            deadlineMs = deadline,
            preValues = preValues,
            priorPresetState = priorState,
            priorPresetPartial = json.optBoolean("priorPresetPartial", false),
            priorLastPresetKey = priorLast,
        )
    }

    private fun sessionToJson(session: Session): JSONObject {
        val pre = JSONObject()
        for ((id, value) in session.preValues) {
            pre.put(id, value ?: JSONObject.NULL)
        }
        return JSONObject()
            .put("version", STORE_VERSION)
            .put("preset", session.preset.name)
            .put("durationMinutes", session.durationMinutes)
            .put("startedAtMs", session.startedAtMs)
            .put("deadlineMs", session.deadlineMs)
            .put("preValues", pre)
            .put("priorPresetState", session.priorPresetState.name)
            .put("priorPresetPartial", session.priorPresetPartial)
            .put("priorLastPresetKey", session.priorLastPresetKey ?: JSONObject.NULL)
    }

    /** Tulis atomik + baca-balik; false = catatan tidak terverifikasi. */
    private fun save(context: Context, session: Session): Boolean =
        synchronized(storeLock) {
            val file = storeFile(context)
            val tmp = File(context.filesDir, "$STORE_FILE.tmp")
            val written = runCatching {
                tmp.writeText(sessionToJson(session).toString())
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                } else {
                    true
                }
            }.getOrDefault(false)
            if (!written) return false
            val reread = runCatching { parseSession(file.readText()) }.getOrNull()
            reread != null && reread.deadlineMs == session.deadlineMs &&
                reread.preset == session.preset
        }

    private fun clearRecord(context: Context): Boolean = synchronized(storeLock) {
        val file = storeFile(context)
        runCatching { File(context.filesDir, "$STORE_FILE.tmp").delete() }
        if (!file.exists()) return true
        runCatching { file.delete() }.getOrDefault(false) && !file.exists()
    }

    private fun timeText(epochMs: Long): String =
        SimpleDateFormat("HH:mm", L10n.locale()).format(Date(epochMs))

    // ---------- Mulai sesi ----------

    /**
     * Mulai sesi preset berjangka. Urutan pengaman: preflight baca
     * semua nilai pra-sesi -> tulis catatan sesi ke disk -> jadwal
     * alarm -> terapkan preset (jurnal satu grup). Gagal di langkah
     * mana pun sebelum preset diterapkan = tidak ada yang berubah.
     */
    suspend fun start(
        context: Context,
        preset: Optimizer.Preset,
        durationMinutes: Int,
    ): List<TweakResult> = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) { startLocked(context, preset, durationMinutes) }
    }

    private suspend fun startLocked(
        context: Context,
        preset: Optimizer.Preset,
        durationMinutes: Int,
    ): List<TweakResult> {
        val name = L10n.s(R.string.f1_title)
        if (!isValidDuration(durationMinutes)) {
            return listOf(TweakResult(name, false, L10n.s(R.string.f1_duration_invalid)))
        }
        when (load(context)) {
            is LoadState.Active ->
                return listOf(TweakResult(name, false, L10n.s(R.string.f1_already_active)))
            LoadState.Corrupt ->
                return listOf(TweakResult(name, false, L10n.s(R.string.f1_corrupt_desc)))
            LoadState.None -> Unit
        }
        if (!ShizukuCtl.isReady()) {
            return listOf(TweakResult(name, false, L10n.s(R.string.f1_not_ready)))
        }
        // Preflight: baca SEMUA nilai pra-sesi sebelum menulis apa
        // pun. Satu gagal/tak sah = batal utuh.
        val preValues = linkedMapOf<String, String?>()
        for (id in captureKeyIds()) {
            val slash = id.indexOf('/')
            when (val read = Optimizer.readSetting(
                id.substring(0, slash), id.substring(slash + 1),
            )) {
                is Optimizer.SettingRead.Present -> {
                    if (!isValidPreValue(id, read.value)) {
                        OptStore.addLog(
                            context,
                            L10n.s(R.string.f1_preflight_invalid, id, read.value),
                        )
                        return listOf(
                            TweakResult(
                                name, false,
                                L10n.s(R.string.f1_preflight_invalid, id, read.value),
                            ),
                        )
                    }
                    preValues[id] = read.value
                }
                Optimizer.SettingRead.Absent -> preValues[id] = null
                is Optimizer.SettingRead.Failed -> {
                    OptStore.addLog(context, L10n.s(R.string.f1_preflight_failed, id))
                    return listOf(
                        TweakResult(
                            name, false,
                            L10n.s(R.string.f1_preflight_failed, id),
                        ),
                    )
                }
            }
        }
        val (priorState, priorPartial) = OptStore.getPresetState(context)
        val startedAt = System.currentTimeMillis()
        val session = Session(
            preset = preset,
            durationMinutes = durationMinutes,
            startedAtMs = startedAt,
            deadlineMs = deadlineFor(startedAt, durationMinutes),
            preValues = preValues,
            priorPresetState = priorState,
            priorPresetPartial = priorPartial,
            priorLastPresetKey = OptStore.getLastPresetKey(context),
        )
        if (!save(context, session)) {
            return listOf(TweakResult(name, false, L10n.s(R.string.f1_store_failed)))
        }
        scheduleAlarm(context, session.deadlineMs)
        notifyActive(context, session)
        val results = ChangeJournal.group(
            context,
            L10n.s(R.string.f1_journal_start, preset.label, durationMinutes),
        ) {
            Optimizer.applyPreset(context, preset)
        }
        if (results.none { it.success && !it.info }) {
            // Preset gagal total: kembalikan nilai pra-sesi sekarang
            // juga (tulisan bisa saja sempat masuk tapi baca-balik
            // gagal). Catatan hanya dibuang bila rollback terverifikasi;
            // bila tidak, sesi tetap tercatat dan alarm memulihkannya.
            val rollback = restoreValuesLocked(context, session)
            return if (rollback.all { it.success }) {
                clearRecord(context)
                cancelAlarm(context)
                cancelNotification(context)
                OptStore.setPresetState(
                    context, session.priorPresetState, session.priorPresetPartial,
                )
                OptStore.setLastPresetKey(context, session.priorLastPresetKey)
                OptStore.addLog(context, L10n.s(R.string.f1_apply_failed))
                results + TweakResult(name, false, L10n.s(R.string.f1_apply_failed))
            } else {
                OptStore.addLog(context, L10n.s(R.string.f1_restore_partial))
                results + rollback +
                    TweakResult(name, false, L10n.s(R.string.f1_restore_partial))
            }
        }
        OptStore.addLog(
            context,
            L10n.s(R.string.f1_started, timeText(session.deadlineMs)) +
                " (" + preset.label + ")",
        )
        return results + TweakResult(
            name, true,
            L10n.s(R.string.f1_started, timeText(session.deadlineMs)),
            info = true,
        )
    }

    // ---------- Pulihkan sesi ----------

    /**
     * Akhiri/pulihkan sesi sekarang (manual, alarm, atau cek buka
     * aplikasi). Sukses hanya sesudah baca-balik tiap kunci;
     * kegagalan mempertahankan catatan sesi untuk dicoba lagi.
     * [quietIfNone] untuk jalur otomatis agar tidak menampilkan
     * hasil "tidak ada sesi" sesudah jalur lain memulihkannya.
     */
    suspend fun restore(
        context: Context,
        quietIfNone: Boolean = false,
    ): List<TweakResult> = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) { restoreLocked(context, quietIfNone) }
    }

    private suspend fun restoreLocked(
        context: Context,
        quietIfNone: Boolean,
    ): List<TweakResult> {
        val name = L10n.s(R.string.f1_title)
        val session = when (val state = load(context)) {
            LoadState.None -> return if (quietIfNone) {
                emptyList()
            } else {
                listOf(TweakResult(name, true, L10n.s(R.string.f1_no_session), info = true))
            }
            LoadState.Corrupt ->
                return listOf(TweakResult(name, false, L10n.s(R.string.f1_corrupt_desc)))
            is LoadState.Active -> state.session
        }
        if (!ShizukuCtl.isReady()) {
            // Belum pulih dan tidak diklaim pulih. Bila sudah jatuh
            // tempo, status menunggu + alarm coba-lagi berkala.
            if (phaseAt(session.deadlineMs, System.currentTimeMillis()) == Phase.EXPIRED) {
                notifyWaiting(context, session)
                scheduleAlarm(context, System.currentTimeMillis() + RETRY_DELAY_MS)
            }
            OptStore.addLog(context, L10n.s(R.string.f1_restore_needs_shizuku))
            return listOf(
                TweakResult(name, false, L10n.s(R.string.f1_restore_needs_shizuku)),
            )
        }
        // Pulih bukan aksi jurnal baru (pola Pulihkan Semua).
        val results = ChangeJournal.suppressed {
            restoreValuesLocked(context, session)
        }
        return finishRestore(context, session, results)
    }

    /** Tulis kembali nilai pra-sesi per kunci, terverifikasi. */
    private fun restoreValuesLocked(
        context: Context,
        session: Session,
    ): List<TweakResult> {
        val results = mutableListOf<TweakResult>()
        for (id in SESSION_KEY_IDS) {
            if (!session.preValues.containsKey(id)) continue
            val pre = session.preValues[id]
            results += runCatching {
                if (id == LOW_POWER_ID) {
                    Optimizer.undoLowPower(context, pre)
                } else {
                    val slash = id.indexOf('/')
                    Optimizer.undoSetting(
                        context,
                        id.substring(0, slash),
                        id.substring(slash + 1),
                        pre,
                        L10n.s(R.string.opt_pulihkan_f47ec3, id.substring(slash + 1)),
                    )
                }
            }.getOrElse {
                TweakResult(
                    L10n.s(R.string.opt_pulihkan_f47ec3, id), false,
                    L10n.s(R.string.f1_restore_partial),
                )
            }
        }
        return results
    }

    private fun finishRestore(
        context: Context,
        session: Session,
        results: List<TweakResult>,
    ): List<TweakResult> {
        val name = L10n.s(R.string.f1_title)
        if (!results.all { it.success }) {
            // Catatan dipertahankan: sesi tetap "menunggu dipulihkan"
            // sesudah batas waktu, atau tetap berjalan sebelum itu.
            if (phaseAt(session.deadlineMs, System.currentTimeMillis()) == Phase.EXPIRED) {
                notifyWaiting(context, session)
                scheduleAlarm(context, System.currentTimeMillis() + RETRY_DELAY_MS)
            }
            OptStore.addLog(context, L10n.s(R.string.f1_restore_partial))
            return results + TweakResult(
                name, false, L10n.s(R.string.f1_restore_partial), info = true,
            )
        }
        // Label preset kembali ke keadaan sebelum sesi: nilai yang
        // kini berlaku adalah nilai pra-sesi, bukan preset sesi.
        OptStore.setPresetState(
            context, session.priorPresetState, session.priorPresetPartial,
        )
        OptStore.setLastPresetKey(context, session.priorLastPresetKey)
        cancelAlarm(context)
        val cleared = clearRecord(context)
        notifyRestored(context, session)
        OptStore.addLog(context, L10n.s(R.string.f1_restored_detail))
        return if (cleared) {
            results + TweakResult(
                name, true, L10n.s(R.string.f1_restored_detail), info = true,
            )
        } else {
            // Nilai pulih terverifikasi, catatan bandel: cek buka
            // aplikasi berikutnya memulihkan ulang (idempoten) dan
            // mencoba menghapus lagi.
            results + TweakResult(
                name, false, L10n.s(R.string.f1_clear_failed), info = true,
            )
        }
    }

    /** Hapus catatan rusak atas keputusan eksplisit user. */
    suspend fun clearCorrupt(context: Context): List<TweakResult> =
        withContext(Dispatchers.IO) {
            val name = L10n.s(R.string.f1_title)
            if (load(context) !is LoadState.Corrupt) {
                return@withContext listOf(
                    TweakResult(name, true, L10n.s(R.string.f1_no_session), info = true),
                )
            }
            val cleared = clearRecord(context)
            if (cleared) {
                cancelAlarm(context)
                cancelNotification(context)
                OptStore.addLog(context, L10n.s(R.string.f1_corrupt_cleared))
            }
            listOf(
                TweakResult(
                    name, cleared,
                    L10n.s(
                        if (cleared) R.string.f1_corrupt_cleared
                        else R.string.f1_clear_failed,
                    ),
                ),
            )
        }

    // ---------- Pemicu otomatis ----------

    /**
     * Cek saat aplikasi dibuka: sesi kedaluwarsa dipulihkan bila
     * Shizuku siap; bila belum, status menunggu ditampilkan dan
     * alarm coba-lagi dipasang. Sesi berjalan: alarm dipastikan
     * terpasang lagi (mis. sesudah aplikasi di-force-stop, yang
     * menghapus alarm sistem).
     */
    suspend fun checkOnAppOpen(context: Context) {
        val session = (load(context) as? LoadState.Active)?.session ?: return
        if (phaseAt(session.deadlineMs, System.currentTimeMillis()) == Phase.RUNNING) {
            scheduleAlarm(context, session.deadlineMs)
            notifyActive(context, session)
            return
        }
        if (ShizukuCtl.isReady()) {
            restore(context, quietIfNone = true)
        } else {
            notifyWaiting(context, session)
            scheduleAlarm(context, System.currentTimeMillis() + RETRY_DELAY_MS)
        }
    }

    /**
     * Sesudah restart HP (dari BootReceiver): alarm sistem hilang
     * saat restart, jadi jadwalkan ulang; sesi yang batasnya lewat
     * selama HP mati ditandai menunggu (Shizuku tanpa root mati
     * sesudah restart, pemulihan menunggu Shizuku jalan lagi).
     */
    fun onBoot(context: Context) {
        val session = (load(context) as? LoadState.Active)?.session ?: return
        if (phaseAt(session.deadlineMs, System.currentTimeMillis()) == Phase.RUNNING) {
            scheduleAlarm(context, session.deadlineMs)
            notifyActive(context, session)
        } else {
            notifyWaiting(context, session)
            scheduleAlarm(context, System.currentTimeMillis() + RETRY_DELAY_MS)
            OptStore.addLog(context, L10n.s(R.string.f1_restore_needs_shizuku))
        }
    }

    /**
     * Alarm jatuh tempo / coba-lagi. Proses aplikasi bisa baru
     * bangun di sini, jadi beri Shizuku kesempatan bind (termasuk
     * jalur fallback) sebelum menyimpulkan belum siap.
     */
    suspend fun onAlarm(context: Context) {
        val session = (load(context) as? LoadState.Active)?.session ?: return
        if (phaseAt(session.deadlineMs, System.currentTimeMillis()) == Phase.RUNNING) {
            scheduleAlarm(context, session.deadlineMs)
            return
        }
        if (!ShizukuCtl.isReady()) {
            withTimeoutOrNull(BIND_WAIT_MS) {
                suspendCancellableCoroutine { cont ->
                    ShizukuCtl.ensureBound(context) { _, _ ->
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        restore(context, quietIfNone = true)
    }

    // ---------- Alarm ----------

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, TempSessionReceiver::class.java)
                .setAction("id.optmobileku.action.TEMP_SESSION_DUE"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Alarm inexact yang boleh membangunkan dari Doze, tanpa izin
     * exact-alarm baru. Sistem boleh menggesernya beberapa menit;
     * ketepatan detik tidak dijanjikan ke user.
     */
    fun scheduleAlarm(context: Context, triggerAtMs: Long) {
        val manager = context.getSystemService(Context.ALARM_SERVICE)
            as? AlarmManager ?: return
        runCatching {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, triggerAtMs, alarmPendingIntent(context),
            )
        }
    }

    fun cancelAlarm(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE)
            as? AlarmManager ?: return
        runCatching { manager.cancel(alarmPendingIntent(context)) }
    }

    // ---------- Notifikasi status sesi ----------

    private fun notifyActive(context: Context, session: Session) {
        notify(
            context,
            title = L10n.s(R.string.f1_active_title, session.preset.label),
            text = L10n.s(
                R.string.f1_notif_active_text,
                session.preset.label, timeText(session.deadlineMs),
            ),
            ongoing = true,
        )
    }

    private fun notifyWaiting(context: Context, session: Session) {
        notify(
            context,
            title = L10n.s(R.string.f1_waiting_title),
            text = L10n.s(R.string.f1_notif_waiting_text, session.preset.label),
            ongoing = true,
        )
    }

    private fun notifyRestored(context: Context, session: Session) {
        notify(
            context,
            title = L10n.s(R.string.f1_notif_restored_title),
            text = L10n.s(R.string.f1_notif_restored_text, session.preset.label),
            ongoing = false,
        )
    }

    private fun notify(
        context: Context,
        title: String,
        text: String,
        ongoing: Boolean,
    ) {
        // Izin notifikasi existing (POST_NOTIFICATIONS); tanpa izin,
        // kartu sesi di Beranda tetap sumber statusnya.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                L10n.s(R.string.f1_title),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = L10n.s(R.string.f1_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        val openIntent = PendingIntent.getActivity(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_preset)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(NOTIFICATION_ID, notification)
        }
    }

    private fun cancelNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }
}

/**
 * Penerima alarm sesi sementara. Eksplisit (exported=false di
 * manifest): hanya alarm aplikasi sendiri yang bisa memicunya.
 * Pekerjaan pemulihan berjalan di IO lewat goAsync; batas waktu
 * siaran latar Android tetap berlaku, jadi kegagalan di sini
 * bukan akhir — catatan sesi persisten dan jalur cek berikutnya
 * (alarm coba-lagi / buka aplikasi / restart) melanjutkan.
 */
class TempSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        L10n.init(context)
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                TempSession.onAlarm(appContext)
            } finally {
                pending.finish()
            }
        }
    }
}
