package id.optmobileku.core

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.os.storage.StorageManager
import id.optmobileku.L10n
import id.optmobileku.R
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pangkas cache terpilih (v1.4.0 jalur 4): daftar aplikasi terurut
 * cache terbesar, user mencentang sebagian, batch
 * `pm clear --cache-only` hanya untuk yang dipilih, lalu ukuran
 * diukur ULANG dan ruang yang benar-benar kembali dilaporkan —
 * bukan angka pratinjau.
 *
 * Ukuran cache dari StorageStatsManager jalur existing
 * ([AppManager.loadAppSize]/[AppManager.hasUsageAccess]): tanpa
 * akses penggunaan tidak ada daftar dan tidak ada tebakan.
 * Eksekusi memakai [AppManager.clearAppCache] existing apa adanya
 * (probe supportsCacheOnly + jurnal CACHE_CLEAR ireversibel per
 * aplikasi), dibungkus satu grup jurnal untuk seluruh batch.
 * Cache tidak bisa dipulihkan: tidak ada snapshot palsu.
 */
object CacheTrim {

    /** Batas satu batch: cukup besar untuk bersih-bersih, cukup kecil untuk terukur. */
    const val MAX_SELECT = 50

    /** Baris yang ditampilkan; sisanya disebut jumlahnya, bukan disembunyikan diam-diam. */
    const val MAX_SHOWN = 30

    data class Row(
        val pkg: String,
        val label: String,
        val cacheBytes: Long,
        /** Alasan daftar lindung, atau null. Penanda saja: cache tetap bisa dipilih manual. */
        val protectedReason: String?,
        /** Baru dipakai <24 jam (lastTimeUsed); false juga bila tidak terbaca. */
        val recentlyUsed: Boolean,
    )

    data class Outcome(
        val pkg: String,
        val label: String,
        val cleared: Boolean,
        /** Ukuran cache terukur sesaat sebelum batch; null = tidak terbaca. */
        val beforeBytes: Long?,
        /** Ukuran cache terukur sesudah pangkas; null = gagal/tidak terbaca. */
        val afterBytes: Long?,
        val detail: String,
    )

    data class Report(
        val outcomes: List<Outcome>,
        /**
         * Selisih terukur sebelum-sesudah (net) dari aplikasi yang
         * berhasil dipangkas DAN kedua ukurannya terbaca. Null =
         * tidak ada satu pun yang terukur; jangan ganti pratinjau.
         */
        val freedBytes: Long?,
        val measuredCount: Int,
    ) {
        val clearedCount: Int get() = outcomes.count { it.cleared }
        val failedCount: Int get() = outcomes.size - clearedCount
    }

    data class TrimResult(
        val report: Report,
        /** Ringkasan + kegagalan per aplikasi untuk kartu hasil existing. */
        val results: List<TweakResult>,
    )

    sealed class LoadResult {
        /** Akses penggunaan belum diberikan: daftar tidak bisa dibuat jujur. */
        object NoAccess : LoadResult()
        data class Ok(val rows: List<Row>, val totalBytes: Long) : LoadResult()
        object Failed : LoadResult()
    }

    // ---------- Logika murni (teruji unit) ----------

    /** Cache terbesar dulu; seri diurut label lalu package agar stabil. */
    fun sortRows(rows: List<Row>): List<Row> = rows.sortedWith(
        compareByDescending<Row> { it.cacheBytes }
            .thenBy { it.label.lowercase() }
            .thenBy { it.pkg },
    )

    fun totalSelected(rows: List<Row>, selected: Set<String>): Long =
        rows.filter { it.pkg in selected }.sumOf { it.cacheBytes }

    /**
     * Pilihan "pilih semua tampil": hanya baris tampil, melewati
     * aplikasi terlindungi dan yang baru dipakai (keduanya tetap
     * bisa dicentang manual), dibatasi [MAX_SELECT].
     */
    fun selectAllShown(rows: List<Row>): Set<String> =
        rows.take(MAX_SHOWN)
            .filter { it.protectedReason == null && !it.recentlyUsed }
            .take(MAX_SELECT)
            .map { it.pkg }
            .toSet()

    /** Centang/lepas satu package; pilihan penuh tidak bertambah diam-diam. */
    fun toggle(selected: Set<String>, pkg: String): Set<String> = when {
        pkg in selected -> selected - pkg
        selected.size >= MAX_SELECT -> selected
        else -> selected + pkg
    }

    /**
     * Ruang kembali terukur: jumlah selisih sebelum-sesudah hanya
     * dari aplikasi yang berhasil DAN terukur dua-duanya. Net apa
     * adanya (bisa kecil/negatif bila aplikasi langsung membuat
     * cache baru); null bila tidak ada yang terukur.
     */
    fun freedBytes(outcomes: List<Outcome>): Long? {
        val measured = outcomes.filter {
            it.cleared && it.beforeBytes != null && it.afterBytes != null
        }
        if (measured.isEmpty()) return null
        return measured.sumOf { it.beforeBytes!! - it.afterBytes!! }
    }

    // ---------- Muat daftar ----------

    suspend fun load(context: Context): LoadResult = withContext(Dispatchers.IO) {
        if (!AppManager.hasUsageAccess(context)) return@withContext LoadResult.NoAccess
        val apps = (AppManager.loadAppsResult(context) as? AppManager.LoadAppsResult.Ok)
            ?.apps ?: return@withContext LoadResult.Failed
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE)
            as? StorageStatsManager ?: return@withContext LoadResult.Failed
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as? UsageStatsManager
        val activePkgs = recentlyUsedPackages(usm)
        val rows = apps.filter { it.installedForUser0 }.mapNotNull { entry ->
            // Satu aplikasi gagal dibaca tidak menjatuhkan daftar;
            // ia absen, bukan tampil dengan angka karangan.
            val cache = runCatching {
                ssm.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT, entry.pkg, Process.myUserHandle(),
                ).cacheBytes
            }.getOrNull() ?: return@mapNotNull null
            if (cache <= 0L) return@mapNotNull null
            Row(
                pkg = entry.pkg,
                label = entry.label,
                cacheBytes = cache,
                protectedReason = entry.protectedReason,
                recentlyUsed = entry.pkg in activePkgs,
            )
        }
        LoadResult.Ok(sortRows(rows), rows.sumOf { it.cacheBytes })
    }

    /**
     * Package yang baru dipakai (<24 jam) dari UsageStatsManager
     * lokal, sekali baca untuk semua aplikasi. Bucket standby per
     * package tidak tersedia di API publik (hanya bucket aplikasi
     * sendiri), jadi penanda jujurnya "baru dipakai" dari
     * lastTimeUsed — bukan klaim bucket active. Gagal baca =
     * kosong (tidak ditandai), bukan ditebak. Penanda saja, tidak
     * pernah memblokir pilihan.
     */
    private fun recentlyUsedPackages(usm: UsageStatsManager?): Set<String> {
        if (usm == null) return emptySet()
        val now = System.currentTimeMillis()
        return runCatching {
            usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - 2 * DAY_MS,
                now,
            ).filter { it.lastTimeUsed >= now - DAY_MS }
                .map { it.packageName }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    // ---------- Eksekusi batch ----------

    /**
     * Pangkas cache baris terpilih. Urutan gerbang penting:
     * kesiapan Shizuku diperiksa SEBELUM probe cache-only, karena
     * probe existing menyimpan hasil bacaan bantuan pm — memprobe
     * saat Shizuku mati akan mengunci "tidak didukung" palsu.
     */
    suspend fun trim(context: Context, selectedRows: List<Row>): TrimResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                val rows = selectedRows.distinctBy { it.pkg }.take(MAX_SELECT)
                if (rows.isEmpty()) {
                    return@withContext TrimResult(
                        Report(emptyList(), null, 0),
                        listOf(
                            TweakResult(
                                L10n.s(R.string.f4_title), true,
                                L10n.s(R.string.f4_empty_desc), info = true,
                            ),
                        ),
                    )
                }
                if (!ShizukuCtl.isReady()) {
                    return@withContext blocked(rows, L10n.s(R.string.f4_not_ready), info = false)
                }
                if (!AppManager.supportsCacheOnly()) {
                    // Android lama hanya punya clear data penuh yang
                    // destruktif; tidak pernah dipakai sebagai ganti.
                    return@withContext blocked(rows, L10n.s(R.string.f4_unsupported), info = true)
                }
                // Ukur sebelum sesaat sebelum batch (bukan angka
                // pratinjau lama) agar selisihnya jujur.
                val before = rows.associate { row ->
                    row.pkg to AppManager.loadAppSize(context, row.pkg).cacheBytes
                }
                val outcomes = mutableListOf<Outcome>()
                ChangeJournal.group(
                    context,
                    L10n.s(R.string.f4_journal_group, rows.size),
                ) {
                    for (row in rows) {
                        if (!ShizukuCtl.isReady()) {
                            outcomes += Outcome(
                                row.pkg, row.label, false,
                                before[row.pkg], null,
                                L10n.s(R.string.f4_not_ready),
                            )
                            continue
                        }
                        val result = runCatching {
                            AppManager.clearAppCache(context, row.pkg)
                        }.getOrElse {
                            TweakResult(
                                row.label, false,
                                L10n.s(R.string.f4_unexpected),
                            )
                        }
                        // Dilewati (info) bukan keberhasilan pangkas.
                        val cleared = result.success && !result.info
                        val after = if (cleared) {
                            AppManager.loadAppSize(context, row.pkg).cacheBytes
                        } else {
                            null
                        }
                        outcomes += Outcome(
                            row.pkg, row.label, cleared,
                            before[row.pkg], after, result.detail,
                        )
                    }
                }
                val freed = freedBytes(outcomes)
                val measured = outcomes.count {
                    it.cleared && it.beforeBytes != null && it.afterBytes != null
                }
                val report = Report(outcomes, freed, measured)
                OptStore.addLog(
                    context,
                    L10n.s(
                        R.string.f4_log_summary,
                        report.clearedCount, report.failedCount,
                        freed?.let { formatBytesCore(it) }
                            ?: L10n.s(R.string.f4_outcome_size_unknown),
                    ),
                )
                val summary = TweakResult(
                    name = L10n.s(R.string.f4_title),
                    success = report.failedCount == 0,
                    detail = L10n.s(
                        R.string.f4_result_summary,
                        report.clearedCount, report.failedCount,
                    ) + " • " + freedText(freed),
                )
                val failures = outcomes.filter { !it.cleared }.map { outcome ->
                    TweakResult(outcome.label, false, outcome.detail)
                }
                TrimResult(report, listOf(summary) + failures)
            }
        }

    /** Seluruh batch tertahan gerbang: tidak ada yang dipangkas, tanpa jurnal. */
    private fun blocked(rows: List<Row>, detail: String, info: Boolean): TrimResult {
        val outcomes = rows.map { row ->
            Outcome(row.pkg, row.label, false, row.cacheBytes, null, detail)
        }
        return TrimResult(
            Report(outcomes, null, 0),
            listOf(TweakResult(L10n.s(R.string.f4_title), info, detail, info = info)),
        )
    }

    /** Teks ruang kembali terukur; net <= 0 dinyatakan apa adanya. */
    fun freedText(freed: Long?): String = when {
        freed == null -> L10n.s(R.string.f4_result_none_measured)
        freed <= 0L -> L10n.s(R.string.f4_result_freed, formatBytesCore(0L))
        else -> L10n.s(R.string.f4_result_freed, formatBytesCore(freed))
    }

    // Format byte lapisan core (UI punya formatBytes sendiri di Theme).
    private fun formatBytesCore(bytes: Long): String = when {
        bytes >= 1_073_741_824L ->
            String.format(L10n.locale(), "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L ->
            String.format(L10n.locale(), "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L ->
            String.format(L10n.locale(), "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
