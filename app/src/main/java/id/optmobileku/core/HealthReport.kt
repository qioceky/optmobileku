package id.optmobileku.core

import android.content.Context
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Laporan kesehatan baca-saja (v1.0.0): aplikasi mana yang menahan
 * wakelock, menjadwalkan alarm, dan job latar — dari dumpsys power/
 * alarm/jobscheduler lewat Shizuku.
 *
 * Murni baca, tidak mengubah apa pun, tidak mengklaim hemat sekian
 * persen. Parsing toleran (FeatureLogic): pola tidak ketemu di merek
 * ini = daftar kosong jujur + contoh mentah terpotong tersamar,
 * bukan angka karangan dan bukan crash.
 */
object HealthReport {

    data class Section(
        val title: String,
        val explanation: String,
        val hits: List<FeatureLogic.HealthHit>,
        /** True bila dumpsys terbaca; false = Shizuku belum siap/gagal. */
        val readable: Boolean,
        /** Output terpotong batas service: daftar mungkin tidak lengkap. */
        val truncated: Boolean,
        /** Contoh mentah terpotong+tersamar bila pola tidak dikenali. */
        val rawExcerpt: String?,
    )

    data class Report(
        val sections: List<Section>,
        val shizukuReady: Boolean,
    )

    private fun shellArgv(vararg argv: String): ShizukuCtl.ShellResult? =
        ShizukuCtl.execArgvBlocking(argv.toList(), ShizukuCtl.TIMEOUT_LONG_MS)

    suspend fun load(context: Context): Report = withContext(Dispatchers.IO) {
        if (!ShizukuCtl.isReady()) {
            return@withContext Report(emptyList(), shizukuReady = false)
        }
        val sections = listOf(
            section(
                context,
                title = "Wakelock Aktif — Menahan HP Tetap Bangun",
                explanation = "Aplikasi di sini sedang menahan HP agar tidak tidur. " +
                    "Sesekali itu normal (musik, navigasi, unduhan); yang terus " +
                    "menahan tanpa alasan jelas bisa dibatasi lewat tab Aplikasi " +
                    "> WAKE_LOCK atau Mode Tidur.",
                dump = shellArgv("dumpsys", "power"),
                parse = { FeatureLogic.parseWakelocks(it) },
                emptyText = "Tidak ada wakelock aplikasi yang terbaca aktif saat ini.",
            ),
            section(
                context,
                title = "Alarm Terjadwal",
                explanation = "Alarm membangunkan aplikasi pada waktunya (pengingat, " +
                    "sinkronisasi). Jumlah besar dari satu aplikasi layak dicurigai, " +
                    "tapi alarm saja bukan bukti boros baterai.",
                dump = shellArgv("dumpsys", "alarm"),
                parse = { FeatureLogic.parseAlarms(it) },
                emptyText = "Tidak ada alarm aplikasi yang terbaca terjadwal.",
            ),
            section(
                context,
                title = "Job Latar Terjadwal",
                explanation = "Job adalah pekerjaan latar yang dijadwalkan ke Android " +
                    "(unggah, sinkronisasi, pembersihan). Android sendiri yang " +
                    "mengatur kapan job jalan, biasanya berkelompok agar hemat.",
                dump = shellArgv("dumpsys", "jobscheduler"),
                parse = { FeatureLogic.parseJobs(it) },
                emptyText = "Tidak ada job aplikasi yang terbaca terjadwal.",
            ),
        )
        Report(sections, shizukuReady = true)
    }

    private fun section(
        context: Context,
        title: String,
        explanation: String,
        dump: ShizukuCtl.ShellResult?,
        parse: (String) -> List<FeatureLogic.HealthHit>,
        emptyText: String,
    ): Section {
        if (dump == null || !dump.ok) {
            return Section(
                title, explanation, emptyList(),
                readable = false, truncated = false, rawExcerpt = null,
            )
        }
        val hits = parse(dump.output)
        // Pola tidak dikenali padahal output ada: tampilkan contoh
        // mentah terpotong + tersamar agar jujur, bukan kosong palsu.
        val excerpt = if (hits.isEmpty() && dump.output.isNotBlank()) {
            OptStore.redactSecrets(dump.output.trim().take(600)) +
                "\n…(contoh mentah terpotong; format dumpsys HP ini tidak " +
                "dikenali pola laporan — $emptyText Itu bukan bukti tidak ada apa-apa.)"
        } else {
            null
        }
        return Section(
            title = title,
            explanation = explanation,
            hits = hits,
            readable = true,
            truncated = dump.truncated,
            rawExcerpt = excerpt,
        )
    }
}
