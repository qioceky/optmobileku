package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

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
                title = L10n.s(R.string.health_wakelock_aktif_menahan_hp_c32942),
                explanation = L10n.s(R.string.health_aplikasi_di_sini_sedang_dc1d29),
                dump = shellArgv("dumpsys", "power"),
                parse = { FeatureLogic.parseWakelocks(it) },
                emptyText = L10n.s(R.string.health_tidak_ada_wakelock_aplikasi_1ed8fb),
            ),
            section(
                context,
                title = L10n.s(R.string.health_alarm_terjadwal_92d7bc),
                explanation = L10n.s(R.string.health_alarm_membangunkan_aplikasi_pada_db7288),
                dump = shellArgv("dumpsys", "alarm"),
                parse = { FeatureLogic.parseAlarms(it) },
                emptyText = L10n.s(R.string.health_tidak_ada_alarm_aplikasi_dcd174),
            ),
            section(
                context,
                title = L10n.s(R.string.health_job_latar_terjadwal_bfdec7),
                explanation = L10n.s(R.string.health_job_adalah_pekerjaan_latar_7e7818),
                dump = shellArgv("dumpsys", "jobscheduler"),
                parse = { FeatureLogic.parseJobs(it) },
                emptyText = L10n.s(R.string.health_tidak_ada_job_aplikasi_2c8891),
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
                L10n.s(R.string.health_contoh_mentah_terpotong_format_c95fdc, emptyText)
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
