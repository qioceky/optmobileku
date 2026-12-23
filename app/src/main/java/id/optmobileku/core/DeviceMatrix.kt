package id.optmobileku.core

import android.app.AppOpsManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Process
import android.view.Display
import id.optmobileku.BuildConfig
import id.optmobileku.L10n
import id.optmobileku.R
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Matriks kompatibilitas perangkat: probe BACA-SAJA kemampuan HP ini.
 *
 * Tiga keadaan jujur dan tidak boleh dicampur:
 * - [Verdict.SUPPORTED]: probe menjawab dan bentuk jawabannya dikenal.
 * - [Verdict.UNSUPPORTED]: bukti positif tidak ada (perintah tidak
 *   disediakan HP, bantuan pm bersih tanpa --cache-only, kunci vendor
 *   terbaca tidak ada, versi Android di bawah gerbang fitur).
 * - [Verdict.UNKNOWN]: probe tidak bisa menjawab (Shizuku belum siap,
 *   timeout, binder mati, output terpotong/format asing). Gagal probe
 *   BUKAN bukti fitur tidak ada.
 *
 * Probe tidak menulis apa pun: perintahnya hanya membaca keadaan
 * aplikasi ini sendiri (bukan daftar aplikasi), membaca bantuan pm,
 * dan membaca keberadaan kunci vendor lewat [Optimizer.readSetting]
 * (gerbang tran_* yang sama dengan jalur refresh). Hasil tidak
 * disimpan ke disk sebagai kebenaran permanen; pemanggil memprobe
 * ulang tiap bagian dibuka / tombol periksa ulang ditekan, jadi
 * sesudah update sistem hasilnya segar.
 *
 * Laporan ekspor hanya memuat butir matriks ini (merek/model/Android,
 * status Shizuku, verdict + rincian terkurasi). Output mentah probe
 * tidak pernah ikut — daftar netpolicy misalnya memuat UID aplikasi
 * lain dan hanya verdict-nya yang dilaporkan. Seluruh teks tetap
 * dilewatkan [OptStore.redactSecrets] sebelum keluar.
 */
object DeviceMatrix {

    enum class Verdict { SUPPORTED, UNSUPPORTED, UNKNOWN }

    data class ProbeItem(
        val id: String,
        val titleRes: Int,
        val verdict: Verdict,
        val detail: String,
    )

    data class Matrix(
        val items: List<ProbeItem>,
        val probedAtMs: Long,
    ) {
        fun count(verdict: Verdict): Int = items.count { it.verdict == verdict }
    }

    // Kunci vendor yang sama dengan gerbang tran_* di Optimizer:
    // keberadaannya saja yang dilaporkan, nilainya tidak ikut.
    private val TRAN_KEYS = listOf(
        "tran_refresh_mode",
        "last_tran_refresh_mode_in_refresh_setting",
        "tran_transform_refresh_mode_in_refresh_setting",
        "tran_need_recovery_refresh_mode",
    )

    private const val MIN_API_GAME_MODE = 31 // Android 12, gerbang readGameMode existing
    private const val MIN_API_STANDBY_BUCKET = 28 // Android 9, gerbang standby existing

    // ---------- Parser murni (unit test JVM) ----------

    private val UNKNOWN_COMMAND_MARKERS = listOf(
        "unknown command",
        "can't find service",
        "cannot find service",
        "no shell command implementation",
        "unknown option",
        "not supported",
    )

    /**
     * Klasifikasi satu hasil probe perintah. [recognized] berarti
     * pemanggil berhasil mengenali bentuk jawaban yang diharapkan.
     * [cleanAnswerMeansUnsupported] hanya untuk probe bantuan
     * (`pm help`): bantuan yang terbaca utuh tanpa penanda fitur
     * adalah bukti positif fitur tidak ada; untuk probe lain jawaban
     * bersih berformat asing tetap tidak diketahui.
     */
    fun classifyProbe(
        exitCode: Int?,
        output: String,
        truncated: Boolean,
        timedOut: Boolean,
        binderDead: Boolean,
        recognized: Boolean,
        cleanAnswerMeansUnsupported: Boolean = false,
    ): Verdict {
        if (exitCode == null) return Verdict.UNKNOWN
        if (timedOut || binderDead) return Verdict.UNKNOWN
        if (recognized) return Verdict.SUPPORTED
        val lower = output.lowercase()
        if (UNKNOWN_COMMAND_MARKERS.any { it in lower }) return Verdict.UNSUPPORTED
        if (cleanAnswerMeansUnsupported && exitCode == 0 && !truncated && output.isNotBlank()) {
            return Verdict.UNSUPPORTED
        }
        return Verdict.UNKNOWN
    }

    /** Kode standby bucket dari baris pertama output; null = format asing. */
    fun parseStandbyBucket(output: String): Int? =
        output.lines().firstOrNull { it.isNotBlank() }?.trim()?.toIntOrNull()
            ?.takeIf { it in 0..60 }

    /** Satu kunci vendor terbukti ada = didukung; semua terbaca tidak ada = tidak; sisanya tidak diketahui. */
    fun classifyVendorKeys(present: Int, absent: Int, failed: Int): Verdict = when {
        present > 0 -> Verdict.SUPPORTED
        failed == 0 && absent > 0 -> Verdict.UNSUPPORTED
        else -> Verdict.UNKNOWN
    }

    fun classifyUsageAccess(granted: Boolean?): Verdict = when (granted) {
        true -> Verdict.SUPPORTED
        false -> Verdict.UNSUPPORTED
        null -> Verdict.UNKNOWN
    }

    /** Daftar Hz bulat unik terurut, mis. "60, 90, 120". Kosong = tidak ada yang dilaporkan. */
    fun formatRates(rates: List<Float>): String =
        rates.map { it.roundToInt() }.filter { it > 0 }.distinct().sorted()
            .joinToString(", ")

    /**
     * Susun teks laporan dari bagian yang sudah terkurasi. Murni agar
     * bentuk laporan teruji tanpa Context; redaksi diterapkan
     * pemanggil ([buildReport]) atas hasil fungsi ini.
     */
    fun formatReport(
        title: String,
        meta: List<String>,
        rows: List<Triple<String, String, String>>,
        note: String,
    ): String = buildString {
        appendLine(title)
        meta.forEach { appendLine(it) }
        appendLine()
        rows.forEach { (label, verdict, detail) ->
            appendLine("- $label: $verdict — $detail")
        }
        appendLine()
        append(note)
    }

    // ---------- Probe ----------

    private fun shell(vararg argv: String): ShizukuCtl.ShellResult? =
        ShizukuCtl.execArgvBlocking(argv.toList())

    private fun classify(
        result: ShizukuCtl.ShellResult?,
        recognized: Boolean,
        cleanAnswerMeansUnsupported: Boolean = false,
    ): Verdict = classifyProbe(
        exitCode = result?.exitCode,
        output = result?.output.orEmpty(),
        truncated = result?.truncated == true,
        timedOut = result?.timedOut == true,
        binderDead = result?.binderDead == true,
        recognized = recognized,
        cleanAnswerMeansUnsupported = cleanAnswerMeansUnsupported,
    )

    private fun verdictDetail(verdict: Verdict, supportedDetail: String): String = when (verdict) {
        Verdict.SUPPORTED -> supportedDetail
        Verdict.UNSUPPORTED -> L10n.s(R.string.f5_detail_command_missing)
        Verdict.UNKNOWN -> L10n.s(R.string.f5_detail_probe_failed)
    }

    private fun unknownNoShizuku(id: String, titleRes: Int): ProbeItem =
        ProbeItem(id, titleRes, Verdict.UNKNOWN, L10n.s(R.string.f5_detail_probe_no_shizuku))

    /** Jalankan semua probe baca-saja. Aman dipanggil berulang; tidak menyimpan apa pun. */
    suspend fun probe(context: Context): Matrix = withContext(Dispatchers.IO) {
        val own = context.packageName
        val items = mutableListOf<ProbeItem>()

        items += ProbeItem(
            "device", R.string.f5_item_device, Verdict.SUPPORTED,
            L10n.s(
                R.string.f5_detail_device,
                Build.MANUFACTURER, Build.MODEL,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
            ),
        )

        val state = ShizukuCtl.state(context)
        val ready = state == ShizukuCtl.State.READY
        items += ProbeItem(
            "shizuku", R.string.f5_item_shizuku,
            if (ready) Verdict.SUPPORTED else Verdict.UNKNOWN,
            when {
                ready && ShizukuCtl.mode == ShizukuCtl.Mode.USER_SERVICE ->
                    L10n.s(R.string.f5_shizuku_ready_user_service)
                ready && ShizukuCtl.mode == ShizukuCtl.Mode.FALLBACK ->
                    L10n.s(R.string.f5_shizuku_ready_direct)
                ready -> L10n.s(R.string.f5_shizuku_ready)
                state == ShizukuCtl.State.NOT_INSTALLED ->
                    L10n.s(R.string.f5_shizuku_not_installed)
                state == ShizukuCtl.State.NOT_RUNNING ->
                    L10n.s(R.string.f5_shizuku_not_running)
                state == ShizukuCtl.State.DENIED ->
                    L10n.s(R.string.f5_shizuku_denied)
                else -> L10n.s(R.string.f5_shizuku_not_bound)
            },
        )

        // Game Mode: baca mode aplikasi ini saja.
        items += when {
            Build.VERSION.SDK_INT < MIN_API_GAME_MODE -> ProbeItem(
                "game", R.string.f5_item_game, Verdict.UNSUPPORTED,
                L10n.s(R.string.f5_detail_needs_android, MIN_API_GAME_MODE - 19),
            )
            !ready -> unknownNoShizuku("game", R.string.f5_item_game)
            else -> {
                val r = shell("cmd", "game", "list-modes", "--user", "0", own)
                val mode = r?.takeIf { it.ok && !it.truncated }
                    ?.let { FeatureLogic.parseGameMode(it.output, own) }
                val verdict = classify(r, recognized = mode != null)
                ProbeItem(
                    "game", R.string.f5_item_game, verdict,
                    verdictDetail(
                        verdict,
                        L10n.s(R.string.f5_detail_game_mode, FeatureLogic.gameModeLabel(mode)),
                    ),
                )
            }
        }

        // AppOps: baca mode WAKE_LOCK aplikasi ini saja.
        items += if (!ready) {
            unknownNoShizuku("appops", R.string.f5_item_appops)
        } else {
            val r = shell("cmd", "appops", "get", "--user", "0", own, "WAKE_LOCK")
            val mode = r?.takeIf { it.ok && !it.truncated }
                ?.let { FeatureLogic.parseAppOpMode(it.output, "WAKE_LOCK") }
            val verdict = classify(r, recognized = mode != null)
            ProbeItem(
                "appops", R.string.f5_item_appops, verdict,
                verdictDetail(
                    verdict,
                    L10n.s(R.string.f5_detail_appops_mode, FeatureLogic.appOpModeLabel(mode)),
                ),
            )
        }

        // Cache-only: dari teks bantuan pm, seperti probe existing,
        // tapi segar tiap kali dan gagal baca = tidak diketahui.
        items += if (!ready) {
            unknownNoShizuku("cache_only", R.string.f5_item_cache_only)
        } else {
            val r = shell("pm", "help")
            val recognized = r != null && r.ok && FeatureLogic.pmSupportsCacheOnly(r.output)
            val verdict = classify(r, recognized, cleanAnswerMeansUnsupported = true)
            ProbeItem(
                "cache_only", R.string.f5_item_cache_only, verdict,
                when (verdict) {
                    Verdict.SUPPORTED -> L10n.s(R.string.f5_detail_cache_supported)
                    Verdict.UNSUPPORTED -> L10n.s(R.string.f5_detail_cache_missing)
                    Verdict.UNKNOWN -> L10n.s(R.string.f5_detail_probe_failed)
                },
            )
        }

        // Netpolicy: daftarnya memuat UID aplikasi lain; yang
        // dilaporkan hanya terbaca/tidaknya, isinya dibuang.
        items += if (!ready) {
            unknownNoShizuku("netpolicy", R.string.f5_item_netpolicy)
        } else {
            val r = shell("cmd", "netpolicy", "list", "restrict-background-blacklist")
            val recognized = r != null && r.ok && !r.truncated &&
                FeatureLogic.parseNetpolicyBlacklist(r.output) != null
            val verdict = classify(r, recognized)
            ProbeItem(
                "netpolicy", R.string.f5_item_netpolicy, verdict,
                verdictDetail(verdict, L10n.s(R.string.f5_detail_netpolicy_ok)),
            )
        }

        // Standby bucket aplikasi ini saja.
        items += when {
            Build.VERSION.SDK_INT < MIN_API_STANDBY_BUCKET -> ProbeItem(
                "standby", R.string.f5_item_standby, Verdict.UNSUPPORTED,
                L10n.s(R.string.f5_detail_needs_android, MIN_API_STANDBY_BUCKET - 19),
            )
            !ready -> unknownNoShizuku("standby", R.string.f5_item_standby)
            else -> {
                val r = shell("am", "get-standby-bucket", "--user", "0", own)
                val code = r?.takeIf { it.ok && !it.truncated }
                    ?.let { parseStandbyBucket(it.output) }
                val verdict = classify(r, recognized = code != null)
                ProbeItem(
                    "standby", R.string.f5_item_standby, verdict,
                    verdictDetail(
                        verdict,
                        L10n.s(R.string.f5_detail_standby_code, code ?: 0),
                    ),
                )
            }
        }

        // Kunci vendor tran_*: keberadaan saja, nilai tidak dilaporkan.
        items += if (!ready) {
            unknownNoShizuku("vendor_keys", R.string.f5_item_vendor_keys)
        } else {
            val present = mutableListOf<String>()
            val failed = mutableListOf<String>()
            var absent = 0
            for (key in TRAN_KEYS) {
                when (Optimizer.readSetting("system", key)) {
                    is Optimizer.SettingRead.Present -> present += key
                    Optimizer.SettingRead.Absent -> absent++
                    is Optimizer.SettingRead.Failed -> failed += key
                }
            }
            val verdict = classifyVendorKeys(present.size, absent, failed.size)
            ProbeItem(
                "vendor_keys", R.string.f5_item_vendor_keys, verdict,
                when (verdict) {
                    Verdict.SUPPORTED ->
                        L10n.s(R.string.f5_detail_vendor_present, present.joinToString(", "))
                    Verdict.UNSUPPORTED -> L10n.s(R.string.f5_detail_vendor_absent)
                    Verdict.UNKNOWN ->
                        L10n.s(R.string.f5_detail_vendor_partial, failed.joinToString(", "))
                },
            )
        }

        items += displayItem(context)
        items += usageAccessItem(context)

        Matrix(items, System.currentTimeMillis())
    }

    /** Mode refresh yang dilaporkan display; lokal, tanpa Shizuku. */
    private fun displayItem(context: Context): ProbeItem {
        val display = runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull()
        val rates = runCatching {
            display?.supportedModes?.map { it.refreshRate }.orEmpty()
        }.getOrDefault(emptyList())
        val formatted = formatRates(rates)
        if (formatted.isEmpty()) {
            return ProbeItem(
                "display", R.string.f5_item_display, Verdict.UNKNOWN,
                L10n.s(R.string.f5_detail_display_unknown),
            )
        }
        val active = runCatching { display?.mode?.refreshRate }.getOrNull()
            ?.roundToInt()?.takeIf { it > 0 }
        return ProbeItem(
            "display", R.string.f5_item_display, Verdict.SUPPORTED,
            if (active != null) {
                L10n.s(R.string.f5_detail_display, formatted, active.toString())
            } else {
                L10n.s(R.string.f5_detail_display_no_active, formatted)
            },
        )
    }

    /**
     * Akses statistik penggunaan untuk aplikasi ini. Cermin cek
     * AppManager.hasUsageAccess, tapi tiga keadaan: gagal membaca
     * keadaan akses tidak disamarkan jadi "belum diberikan".
     */
    private fun usageAccessItem(context: Context): ProbeItem {
        val granted: Boolean? = runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return@runCatching null
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
        val verdict = classifyUsageAccess(granted)
        return ProbeItem(
            "usage_access", R.string.f5_item_usage_access, verdict,
            when (verdict) {
                Verdict.SUPPORTED -> L10n.s(R.string.f5_detail_usage_granted)
                Verdict.UNSUPPORTED -> L10n.s(R.string.f5_detail_usage_not_granted)
                Verdict.UNKNOWN -> L10n.s(R.string.f5_detail_usage_unknown)
            },
        )
    }

    fun verdictLabel(verdict: Verdict): String = L10n.s(
        when (verdict) {
            Verdict.SUPPORTED -> R.string.f5_supported
            Verdict.UNSUPPORTED -> R.string.f5_unsupported
            Verdict.UNKNOWN -> R.string.f5_unknown
        },
    )

    /**
     * Teks laporan teredaksi siap pratinjau/ekspor. Hanya butir
     * matriks; tanpa daftar aplikasi, snapshot, atau nilai pribadi.
     */
    fun buildReport(matrix: Matrix): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", L10n.locale())
            .format(Date(matrix.probedAtMs))
        val text = formatReport(
            title = L10n.s(R.string.f5_report_title),
            meta = listOf(
                L10n.s(R.string.f5_report_app, BuildConfig.VERSION_NAME),
                L10n.s(R.string.f5_report_generated, stamp),
            ),
            rows = matrix.items.map {
                Triple(L10n.s(it.titleRes), verdictLabel(it.verdict), it.detail)
            },
            note = L10n.s(R.string.f5_report_note),
        )
        return OptStore.redactSecrets(text)
    }
}
