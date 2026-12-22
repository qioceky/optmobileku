package id.optmobileku.core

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

    private const val UNKNOWN = "tidak diketahui"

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
            lines += "Keadaan Doze" to "$UNKNOWN (Shizuku belum siap)"
            lines += "Pengecualian Doze" to "$UNKNOWN (Shizuku belum siap)"
            lines += "Batasan latar" to "$UNKNOWN (Shizuku belum siap)"
        }
        Diagnosis(lines, dozeReadable)
    }

    private fun batteryLines(context: Context): List<Pair<String, String>> {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return listOf("Baterai" to UNKNOWN)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else UNKNOWN
        val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Mengisi daya"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Memakai baterai"
            BatteryManager.BATTERY_STATUS_FULL -> "Penuh"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Tidak mengisi daya"
            else -> UNKNOWN
        }
        val plugged = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Adaptor (AC)"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Nirkabel"
            0 -> "Tidak terhubung charger"
            else -> UNKNOWN
        }
        val health = when (intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Baik"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Terlalu panas"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Mati/rusak"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Tegangan berlebih"
            BatteryManager.BATTERY_HEALTH_COLD -> "Terlalu dingin"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Gangguan tidak spesifik"
            else -> UNKNOWN
        }
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val temperature = if (tempTenths != Int.MIN_VALUE) {
            String.format(java.util.Locale.US, "%.1f °C", tempTenths / 10.0)
        } else {
            UNKNOWN
        }
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val voltage = if (voltageMv > 0) "$voltageMv mV" else UNKNOWN
        return listOf(
            "Level baterai" to percent,
            "Status" to status,
            "Charger" to plugged,
            "Kesehatan baterai" to health,
            "Suhu baterai" to temperature,
            "Tegangan" to voltage,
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
                if (forceIdle == "true") append(" — force-idle aktif")
            }
        }
        // Jumlah whitelist dari perintah whitelist khusus (format
        // baris "system-excidle,<pkg>" / "user,<pkg>" / "<pkg>").
        val wl = shellArgv("dumpsys", "deviceidle", "whitelist")?.takeIf { it.ok }
        val whitelistText = when {
            wl == null -> UNKNOWN
            wl.truncated -> "$UNKNOWN (daftar terpotong)"
            else -> {
                val entries = wl.output.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it.contains('.') }
                    .map { it.substringAfterLast(',') }
                    .filter { AppManager.isValidPackage(it) }
                    .distinct()
                "${entries.size} aplikasi bebas Doze"
            }
        }
        return listOf(
            "Keadaan Doze" to dozeText,
            "Pengecualian Doze" to whitelistText,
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
            ?: return "Batasan latar" to UNKNOWN
        if (dump.truncated) return "Batasan latar" to "$UNKNOWN (data terpotong)"
        val pattern = Regex("package=([A-Za-z][A-Za-z0-9_.]*)[^\\n]*?bucket=(\\d+)")
        val byPackage = linkedMapOf<String, Int>()
        for (match in pattern.findAll(dump.output)) {
            val pkg = match.groupValues[1]
            val code = match.groupValues[2].toIntOrNull() ?: continue
            if (AppManager.isValidPackage(pkg) && code in setOf(10, 20, 30, 40, 45, 50)) {
                byPackage[pkg] = code
            }
        }
        if (byPackage.size < 5) return "Batasan latar" to UNKNOWN
        val counts = byPackage.values.groupingBy { it }.eachCount()
        val labels = listOf(
            10 to "Aktif", 20 to "Sering", 30 to "Kadang",
            40 to "Jarang", 45 to "Dibatasi", 50 to "Tidak pernah",
        )
        val summary = labels.mapNotNull { (code, label) ->
            counts[code]?.let { "$label $it" }
        }.joinToString(" • ")
        return "Batasan latar" to "$summary (dari ${byPackage.size} aplikasi terbaca)"
    }
}
