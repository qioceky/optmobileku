package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Diagnosa baterai & Doze BACA-SAJA (v0.8): menampilkan keadaan
 * sekarang agar user memutuskan berdasarkan data, bukan tebakan.
 * Tidak mengubah apa pun, tidak mengklaim hemat sekian persen.
 *
 * Sumber: sticky intent baterai Android (tanpa Shizuku) untuk
 * level/status/kesehatan/suhu/tegangan, plus `dumpsys deviceidle`
 * dan `dumpsys deviceidle whitelist` lewat Shizuku untuk keadaan
 * Doze + jumlah whitelist. Parsing konservatif: pola tidak ketemu /
 * output terpotong = "tidak diketahui", bukan angka karangan.
 * Ringkasan bucket standby dicoba dari `dumpsys usagestats` hanya
 * bila formatnya terbaca jelas untuk cukup banyak aplikasi dan
 * output tidak terpotong; selain itu tidak diketahui.
 */
object BatteryDiag {

    data class Diagnosis(
        /** Baris siap tampil: label -> nilai (nilai bisa "tidak diketahui"). */
        val lines: List<Pair<String, String>>,
        /** True bila bagian Doze terbaca lewat Shizuku. */
        val dozeReadable: Boolean,
    )

    private val UNKNOWN: String get() = L10n.s(R.string.batt_tidak_diketahui_5f2c41)

    suspend fun load(context: Context): Diagnosis = withContext(Dispatchers.IO) {
        val lines = mutableListOf<Pair<String, String>>()
        lines += batteryLines(context)
        var dozeReadable = false
        if (ShizukuCtl.isReady()) {
            val (dozeLines, readable) = dozeLines()
            lines += dozeLines
            dozeReadable = readable
            lines += standbySummaryLine()
        } else {
            lines += L10n.s(R.string.batt_keadaan_doze_adb63e) to L10n.s(R.string.batt_shizuku_belum_siap_fe819e, UNKNOWN)
            lines += L10n.s(R.string.batt_pengecualian_doze_2b5dda) to L10n.s(R.string.batt_shizuku_belum_siap_fe819e, UNKNOWN)
            lines += L10n.s(R.string.appmgr_batasan_latar_5f08c1) to L10n.s(R.string.batt_shizuku_belum_siap_fe819e, UNKNOWN)
        }
        Diagnosis(lines, dozeReadable)
    }

    private fun batteryLines(context: Context): List<Pair<String, String>> {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return listOf(L10n.s(R.string.batt_baterai_a162f9) to UNKNOWN)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else UNKNOWN
        val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> L10n.s(R.string.batt_mengisi_daya_bd51fa)
            BatteryManager.BATTERY_STATUS_DISCHARGING -> L10n.s(R.string.batt_memakai_baterai_13c31b)
            BatteryManager.BATTERY_STATUS_FULL -> L10n.s(R.string.batt_penuh_3b4ddb)
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> L10n.s(R.string.batt_tidak_mengisi_daya_bd4da8)
            else -> UNKNOWN
        }
        val plugged = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> L10n.s(R.string.batt_adaptor_ac_10a576)
            BatteryManager.BATTERY_PLUGGED_USB -> L10n.s(R.string.batt_usb_7aca5e)
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> L10n.s(R.string.batt_nirkabel_e038b7)
            0 -> L10n.s(R.string.batt_tidak_terhubung_charger_402339)
            else -> UNKNOWN
        }
        val health = when (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> L10n.s(R.string.batt_baik_8e0597)
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> L10n.s(R.string.batt_terlalu_panas_8dd98e)
            BatteryManager.BATTERY_HEALTH_DEAD -> L10n.s(R.string.batt_mati_rusak_6a4d39)
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> L10n.s(R.string.batt_tegangan_berlebih_5a2aff)
            BatteryManager.BATTERY_HEALTH_COLD -> L10n.s(R.string.batt_terlalu_dingin_fdf860)
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> L10n.s(R.string.batt_gangguan_tidak_spesifik_7c7d3b)
            else -> UNKNOWN
        }
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val temperature = if (tempTenths != Int.MIN_VALUE) {
            String.format(L10n.locale(), "%.1f °C", tempTenths / 10.0)
        } else {
            UNKNOWN
        }
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val voltage = if (voltageMv > 0) "$voltageMv mV" else UNKNOWN
        return listOf(
            L10n.s(R.string.batt_level_baterai_5cc216) to percent,
            L10n.s(R.string.batt_status_ec53a8) to status,
            L10n.s(R.string.batt_charger_b728d9) to plugged,
            L10n.s(R.string.batt_kesehatan_baterai_aa966e) to health,
            L10n.s(R.string.batt_suhu_baterai_008c90) to temperature,
            L10n.s(R.string.batt_tegangan_260d5f) to voltage,
        )
    }

    private fun shellArgv(vararg argv: String): ShizukuCtl.ShellResult? =
        ShizukuCtl.execArgvBlocking(argv.toList(), ShizukuCtl.TIMEOUT_LONG_MS)

    /** Keadaan Doze dari dumpsys deviceidle; parsing pola persis. */
    private fun dozeLines(): Pair<List<Pair<String, String>>, Boolean> {
        val dump = shellArgv("dumpsys", "deviceidle")?.takeIf { it.ok }
        val out = dump?.output.orEmpty()
        fun field(name: String): String? =
            Regex("\\b$name=([A-Za-z0-9_]+)").find(out)?.groupValues?.get(1)
        val deepState = field("mState")
        val lightState = field("mLightState")
        val forceIdle = field("mForceIdle")
        val readable = deepState != null
        val dozeText = when {
            deepState == null -> UNKNOWN
            else -> buildString {
                append(deepState)
                if (lightState != null) append(" (light: $lightState)")
                if (forceIdle == "true") append(L10n.s(R.string.batt_force_idle_aktif_93cd05))
            }
        }
        // Jumlah whitelist dari perintah whitelist khusus (format
        // baris "system-excidle,<pkg>" / "user,<pkg>" / "<pkg>").
        val wl = shellArgv("dumpsys", "deviceidle", "whitelist")?.takeIf { it.ok }
        val whitelistText = when {
            wl == null -> UNKNOWN
            wl.truncated -> L10n.s(R.string.batt_daftar_terpotong_c8d653, UNKNOWN)
            else -> {
                val entries = wl.output.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it.contains('.') }
                    .map { it.substringAfterLast(',') }
                    .filter { AppManager.isValidPackage(it) }
                    .distinct()
                L10n.plural(R.plurals.doze_exempt_count, entries.size, entries.size)
            }
        }
        return listOf(
            L10n.s(R.string.batt_keadaan_doze_adb63e) to dozeText,
            L10n.s(R.string.batt_pengecualian_doze_2b5dda) to whitelistText,
        ) to readable
    }

    /**
     * Ringkasan bucket standby, hanya bila dumpsys usagestats memuat
     * pasangan package+bucket yang jelas untuk >= 5 aplikasi dan
     * output utuh. Format dumpsys berbeda antar versi/OEM — ragu
     * berarti tidak diketahui, bukan hitungan menyesatkan.
     */
    private fun standbySummaryLine(): Pair<String, String> {
        val dump = shellArgv("dumpsys", "usagestats")?.takeIf { it.ok }
            ?: return L10n.s(R.string.appmgr_batasan_latar_5f08c1) to UNKNOWN
        if (dump.truncated) return L10n.s(R.string.appmgr_batasan_latar_5f08c1) to L10n.s(R.string.batt_data_terpotong_f09b42, UNKNOWN)
        val pattern = Regex("package=([A-Za-z][A-Za-z0-9_.]*)[^\\n]*?bucket=(\\d+)")
        val byPackage = linkedMapOf<String, Int>()
        for (match in pattern.findAll(dump.output)) {
            val pkg = match.groupValues[1]
            val code = match.groupValues[2].toIntOrNull() ?: continue
            if (AppManager.isValidPackage(pkg) && code in setOf(10, 20, 30, 40, 45, 50)) {
                byPackage[pkg] = code
            }
        }
        if (byPackage.size < 5) return L10n.s(R.string.appmgr_batasan_latar_5f08c1) to UNKNOWN
        val counts = byPackage.values.groupingBy { it }.eachCount()
        val labels = listOf(
            10 to L10n.s(R.string.appmgr_aktif_81c335), 20 to L10n.s(R.string.batt_sering_c1a6dd), 30 to L10n.s(R.string.appmgr_kadang_cd701d),
            40 to L10n.s(R.string.appmgr_jarang_93857d), 45 to L10n.s(R.string.appmgr_dibatasi_ce5c23), 50 to L10n.s(R.string.appmgr_tidak_pernah_a2dd61),
        )
        val summary = labels.mapNotNull { (code, label) ->
            counts[code]?.let { "$label $it" }
        }.joinToString(" • ")
        return L10n.s(R.string.appmgr_batasan_latar_5f08c1) to L10n.s(R.string.batt_dari_aplikasi_terbaca_93c4e9, summary, byPackage.size)
    }
}
