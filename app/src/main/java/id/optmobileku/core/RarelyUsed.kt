package id.optmobileku.core

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Rekomendasi "jarang dipakai" dari standby bucket Android sendiri
 * digabung ukuran APK/data/cache yang sudah bisa dibaca aplikasi.
 *
 * Prinsip jujurnya:
 * - Bucket yang tidak terbaca = tidak diketahui, BUKAN jarang dipakai.
 * - Aplikasi terlindungi (daftar lindung dinamis + peran kritis/
 *   bawaan: dialer, SMS, launcher, keyboard, aksesibilitas, dst.)
 *   tidak pernah masuk daftar rekomendasi.
 * - Tidak ada terapkan-otomatis dan tidak ada centang bawaan; modul
 *   ini hanya menilai dan mengurutkan. Aksi tetap lewat fungsi
 *   [AppManager] yang sudah ada dengan pagar/konfirmasinya sendiri.
 * - Jarang dibuka bukan bukti tidak penting (perbankan, darurat,
 *   autentikator memang jarang dibuka) — peringatan itu urusan UI,
 *   dan alasan tiap baris (bucket + ukuran) selalu ditampilkan.
 */
object RarelyUsed {

    /**
     * Standby bucket Android (UsageStatsManager.STANDBY_BUCKET_*).
     * Kode yang tidak dikenal di sini diperlakukan tidak diketahui,
     * bukan ditebak artinya.
     */
    enum class Bucket(val code: Int, val shellName: String) {
        EXEMPTED(5, "exempted"),
        ACTIVE(10, "active"),
        WORKING_SET(20, "working_set"),
        FREQUENT(30, "frequent"),
        RARE(40, "rare"),
        RESTRICTED(45, "restricted"),
        NEVER(50, "never"),
        ;

        /** Kandidat rekomendasi: rare / restricted / never saja. */
        val isCandidate: Boolean
            get() = this == RARE || this == RESTRICTED || this == NEVER

        /** Makin besar makin jarang: never > restricted > rare. */
        val severity: Int
            get() = when (this) {
                NEVER -> 3
                RESTRICTED -> 2
                RARE -> 1
                else -> 0
            }
    }

    fun bucketFromCode(code: Int?): Bucket? =
        Bucket.entries.firstOrNull { it.code == code }

    /**
     * Parse keluaran `am get-standby-bucket`: baris pertama harus
     * kode bucket yang dikenal. Keluaran lain (error, nama bucket,
     * kode asing) = null = tidak diketahui.
     */
    fun parseBucketOutput(output: String?): Bucket? {
        val first = output?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?: return null
        return bucketFromCode(first.toIntOrNull())
    }

    /** Aksi per aplikasi yang boleh ditawarkan dari daftar ini. */
    enum class Action { SLEEP, FREEZE, TRIM_CACHE, UNINSTALL_USER0 }

    /**
     * Satu aplikasi yang dinilai. [bucketCode] null = tidak terbaca.
     * Ukuran null = tidak diketahui (mis. akses penggunaan mati),
     * bukan nol.
     */
    data class Input(
        val pkg: String,
        val label: String,
        val isSystem: Boolean,
        val enabled: Boolean,
        val installedForUser0: Boolean,
        val protectedReason: String?,
        val tier: AppManager.RiskTier,
        val bucketCode: Int?,
        val apkBytes: Long?,
        val dataBytes: Long?,
        val cacheBytes: Long?,
        /** Profil tersimpan saat ini ("GAME"/"TIDUR"/null). */
        val profile: String?,
    )

    data class Recommendation(
        val input: Input,
        val bucket: Bucket,
        /** Jumlah ukuran yang benar-benar diketahui; null = semua tidak diketahui. */
        val knownBytes: Long?,
        val actions: List<Action>,
    ) {
        val pkg: String get() = input.pkg
        val label: String get() = input.label
    }

    data class Evaluation(
        val recommendations: List<Recommendation>,
        /** Bucket tidak terbaca/tidak dikenal: tidak dihitung jarang. */
        val unknownCount: Int,
        /** Terlindungi/tier terkunci: dilewati, tidak direkomendasikan. */
        val protectedSkippedCount: Int,
        /** Aplikasi yang benar-benar dinilai bucket-nya. */
        val assessedCount: Int,
    )

    /**
     * Nilai + urutkan kandidat. Urutan: bucket paling jarang dulu
     * (never, restricted, rare), lalu ukuran diketahui terbesar,
     * lalu nama — stabil dan bisa dijelaskan dari alasan per baris.
     *
     * [protectionUncertain] = deteksi peran kritis gagal, daftar
     * lindung mungkin tidak lengkap: hanya pangkas cache yang
     * ditawarkan (aksi membatasi/menghapus ditahan di sini juga,
     * di luar pagar inti [AppManager] yang fail-closed sendiri).
     */
    fun evaluate(
        inputs: List<Input>,
        protectionUncertain: Boolean = false,
    ): Evaluation {
        var unknown = 0
        var protectedSkipped = 0
        var assessed = 0
        val out = mutableListOf<Recommendation>()
        for (input in inputs) {
            // Sudah tercopot/nonaktif: tidak ada yang perlu
            // direkomendasikan, dan bukan pula "jarang dipakai".
            if (!input.installedForUser0 || !input.enabled) continue
            if (input.protectedReason != null ||
                input.tier == AppManager.RiskTier.TERKUNCI
            ) {
                protectedSkipped++
                continue
            }
            assessed++
            val bucket = bucketFromCode(input.bucketCode)
            if (bucket == null) {
                unknown++
                continue
            }
            if (!bucket.isCandidate) continue
            val actions = buildList {
                if (!protectionUncertain) {
                    // Profil Tidur yang sudah aktif tidak ditawarkan ulang.
                    if (input.profile != AppManager.PROFILE_TIDUR) {
                        add(Action.SLEEP)
                    }
                    add(Action.FREEZE)
                }
                add(Action.TRIM_CACHE)
                // Copot user 0 hanya masuk akal (dan hanya diterima
                // inti) untuk aplikasi sistem yang bisa dipulihkan.
                if (!protectionUncertain && input.isSystem) {
                    add(Action.UNINSTALL_USER0)
                }
            }
            val known = listOfNotNull(
                input.apkBytes, input.dataBytes, input.cacheBytes,
            ).takeIf { it.isNotEmpty() }?.sum()
            out += Recommendation(input, bucket, known, actions)
        }
        val sorted = out.sortedWith(
            compareByDescending<Recommendation> { it.bucket.severity }
                .thenByDescending { it.knownBytes ?: -1L }
                .thenBy { it.label.lowercase() }
                .thenBy { it.pkg },
        )
        return Evaluation(sorted, unknown, protectedSkipped, assessed)
    }

    data class ScanResult(
        val evaluation: Evaluation,
        /** Entri segar per package untuk membuka detail/aksi UI. */
        val entries: Map<String, AppManager.AppEntry>,
        val usageAccessGranted: Boolean,
        /** Semua bucket gagal terbaca padahal ada yang dinilai. */
        val allUnknown: Boolean,
    )

    /**
     * Pindai bucket aplikasi yang layak dinilai, satu per satu lewat
     * pembaca bucket [AppManager] yang sudah ada (jalur shell yang
     * sama dengan detail aplikasi). Aplikasi terlindungi/terkunci,
     * tercopot, dan nonaktif tidak dibaca bucket-nya sama sekali —
     * menghemat panggilan shell dan tidak pernah direkomendasikan.
     * Ukuran data/cache hanya dibaca untuk kandidat, lewat
     * [AppManager.loadAppSize] yang sudah ada.
     *
     * Bisa dibatalkan di tengah; hasil sebagian tidak pernah
     * dikembalikan seolah lengkap (pembatalan diteruskan).
     */
    suspend fun scan(
        context: Context,
        apps: List<AppManager.AppEntry>,
        profiles: Map<String, String>,
        protectionUncertain: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanResult = withContext(Dispatchers.IO) {
        val eligible = apps.filter {
            it.installedForUser0 && it.enabled &&
                it.protectedReason == null &&
                it.riskTier != AppManager.RiskTier.TERKUNCI
        }
        val protectedSkipped = apps.count {
            it.installedForUser0 && it.enabled &&
                (it.protectedReason != null ||
                    it.riskTier == AppManager.RiskTier.TERKUNCI)
        }
        val inputs = mutableListOf<Input>()
        eligible.forEachIndexed { index, entry ->
            currentCoroutineContext().ensureActive()
            val bucket = bucketFromCode(
                AppManager.readStandbyBucketCode(entry.pkg),
            )
            // Ukuran data/cache hanya untuk kandidat: membaca
            // statistik semua aplikasi membuang waktu tanpa guna.
            val size = if (bucket?.isCandidate == true) {
                try {
                    AppManager.loadAppSize(context, entry.pkg)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            inputs += Input(
                pkg = entry.pkg,
                label = entry.label,
                isSystem = entry.isSystem,
                enabled = entry.enabled,
                installedForUser0 = entry.installedForUser0,
                protectedReason = entry.protectedReason,
                tier = entry.riskTier,
                bucketCode = bucket?.code,
                apkBytes = size?.apkBytes ?: entry.apkSizeBytes,
                dataBytes = size?.dataBytes,
                cacheBytes = size?.cacheBytes,
                profile = profiles[entry.pkg],
            )
            onProgress(index + 1, eligible.size)
        }
        val base = evaluate(inputs, protectionUncertain)
        // Yang terlindungi tidak ikut dinilai di atas; hitungannya
        // ditambahkan agar UI jujur soal berapa yang dilewati.
        val evaluation = base.copy(
            protectedSkippedCount =
                base.protectedSkippedCount + protectedSkipped,
        )
        ScanResult(
            evaluation = evaluation,
            entries = apps.associateBy { it.pkg },
            usageAccessGranted = AppManager.hasUsageAccess(context),
            allUnknown = evaluation.assessedCount > 0 &&
                evaluation.unknownCount == evaluation.assessedCount,
        )
    }
}
