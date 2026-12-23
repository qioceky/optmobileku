package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

/**
 * Logika murni fitur gelombang v1.0.0 (batch multi-pilih, jurnal +
 * urungkan, probe netpolicy/Game Mode/AppOps, laporan kesehatan,
 * paket kenyamanan, preset DNS, izin privasi).
 *
 * Berkas ini SENGAJA tanpa impor Android: semua keputusan yang bisa
 * salah diam-diam (tier batch, konflik urungkan, parsing output shell
 * yang beda antar versi/OEM) diuji unit test dengan contoh format
 * nyata. Parser bersifat toleran tapi jujur: pola tidak ketemu =
 * null/kosong (tidak diketahui), bukan angka karangan.
 */
object FeatureLogic {

    // ---------- Kesetaraan nilai ----------

    /** "0.5" == "0.50", "1" == "1.0"; selain itu banding teks persis. */
    fun valuesMatch(a: String?, b: String?): Boolean {
        if (a == null || b == null) return a == b
        val fa = a.toFloatOrNull()
        val fb = b.toFloatOrNull()
        return if (fa != null && fb != null) fa == fb else a.equals(b, ignoreCase = true)
    }

    // ---------- Batch multi-pilih ----------

    enum class BatchAction(val labelRes: Int) {
        BEKUKAN(R.string.feat_bekukan_d030fe),
        BATASI_DATA_LATAR(R.string.feat_batasi_data_latar_b8aa0d),
        COPOT(R.string.feat_copot_dari_profil_utama_a8795d),
        ;

        val label: String get() = L10n.s(labelRes)
    }

    /** Tier sebagai teks agar logika murni tidak bergantung enum UI/core lain. */
    const val TIER_TERKUNCI = "TERKUNCI"
    const val TIER_TINGGI = "TINGGI"
    const val TIER_SEDANG = "SEDANG"
    const val TIER_AMAN = "AMAN"

    data class BatchCandidate(
        val pkg: String,
        val label: String,
        val tier: String,
        val isSystem: Boolean,
        val installedForUser0: Boolean,
        val protectedReason: String?,
    )

    data class BatchRejection(val candidate: BatchCandidate, val reason: String)

    data class BatchPlan(
        val action: BatchAction,
        val executable: List<BatchCandidate>,
        val rejected: List<BatchRejection>,
        /** Ada aplikasi tier Tinggi di daftar jalan: wajib ketik RISIKO. */
        val needsTypedConfirm: Boolean,
    ) {
        fun countByTier(tier: String): Int = executable.count { it.tier == tier }
    }

    /** Batas satu batch: cukup untuk debloat belasan, tidak liar. */
    const val MAX_BATCH = 100

    /**
     * Rencana batch dari pilihan user. Aturan yang tidak bisa ditawar:
     * tier Terkunci / aplikasi terlindungi TIDAK PERNAH masuk daftar
     * jalan (ditolak otomatis dengan alasan), copot hanya aplikasi
     * sistem yang terpasang (yang lain tidak bisa dipulihkan dari
     * APK sistem), aplikasi tercopot tidak dibekukan/dibatasi, dan
     * tier Tinggi mewajibkan konfirmasi ketik. Duplikat dibersihkan,
     * urutan pilihan dipertahankan.
     */
    fun planBatch(candidates: List<BatchCandidate>, action: BatchAction): BatchPlan {
        val executable = mutableListOf<BatchCandidate>()
        val rejected = mutableListOf<BatchRejection>()
        val seen = mutableSetOf<String>()
        for (c in candidates) {
            if (!seen.add(c.pkg)) continue
            val reason = when {
                c.tier == TIER_TERKUNCI || c.protectedReason != null ->
                    L10n.s(R.string.feat_dilindungi_tidak_bisa_dipilih_06b880, c.protectedReason?.let { ": $it" } ?: "")
                !c.installedForUser0 ->
                    L10n.s(R.string.feat_sudah_tercopot_dari_profil_a978bc)
                action == BatchAction.COPOT && !c.isSystem ->
                    L10n.s(R.string.feat_bukan_aplikasi_sistem_copot_bd51f0)
                executable.size >= MAX_BATCH ->
                    L10n.s(R.string.feat_melewati_batas_aplikasi_per_4fb8dd, MAX_BATCH)
                else -> null
            }
            if (reason != null) rejected += BatchRejection(c, reason) else executable += c
        }
        return BatchPlan(
            action = action,
            executable = executable,
            rejected = rejected,
            needsTypedConfirm = executable.any { it.tier == TIER_TINGGI },
        )
    }

    // ---------- Jurnal perubahan + urungkan ----------

    /**
     * Satu entri jurnal. [before]/[after] dikodekan teks: nilai
     * setting apa adanya (null = kunci tadinya tidak ada), boolean
     * "true"/"false", kode bucket, mode AppOps/Game Mode. [beforeKnown]
     * false = nilai sebelum aksi tidak terbaca, jadi urungkan ditolak
     * jujur (bukan menebak). Entri kelompok (preset/profil/batch)
     * punya [children] dan diurungkan sebagai satu kesatuan.
     */
    data class JournalEntry(
        val id: String,
        val timeMs: Long,
        val kind: String,
        val label: String,
        val target: String,
        val before: String?,
        val beforeKnown: Boolean,
        val after: String?,
        val undoable: Boolean = true,
        val undone: Boolean = false,
        /** Tier risiko aplikasi target (untuk konfirmasi ketik saat urungkan membatasi lagi). */
        val tier: String? = null,
        /** Data tambahan per kind, mis. nama izin untuk app_permission. */
        val extra: String? = null,
        val children: List<JournalEntry> = emptyList(),
    ) {
        val isGroup: Boolean get() = children.isNotEmpty()
    }

    object JournalKind {
        const val GROUP = "group"
        const val SETTING = "setting"
        const val LOW_POWER = "low_power"
        const val NETPOLICY_GLOBAL = "netpolicy_global"
        const val WM_DENSITY = "wm_density"
        const val WM_SIZE = "wm_size"
        const val APP_SUSPEND = "app_suspend"
        const val APP_ENABLED = "app_enabled"
        const val APP_INSTALLED = "app_installed"
        const val APP_BACKGROUND = "app_background"
        const val APP_BUCKET = "app_bucket"
        const val APP_DOZE = "app_doze"
        const val APP_WAKELOCK = "app_wakelock"
        const val APP_NETPOLICY = "app_netpolicy"
        const val APP_GAME_MODE = "app_game_mode"
        const val APP_PERMISSION = "app_permission"
        const val APP_SPECIAL_OP = "app_special_op"
        const val CACHE_CLEAR = "cache_clear"
        const val TRIM_CACHES = "trim_caches"

        val ALL = setOf(
            GROUP, SETTING, LOW_POWER, NETPOLICY_GLOBAL, WM_DENSITY, WM_SIZE,
            APP_SUSPEND, APP_ENABLED, APP_INSTALLED, APP_BACKGROUND,
            APP_BUCKET, APP_DOZE, APP_WAKELOCK, APP_NETPOLICY,
            APP_GAME_MODE, APP_PERMISSION, APP_SPECIAL_OP, CACHE_CLEAR, TRIM_CACHES,
        )
    }

    sealed class UndoDecision {
        object Proceed : UndoDecision()
        object AlreadyUndone : UndoDecision()
        object NotUndoable : UndoDecision()
        object BeforeUnknown : UndoDecision()

        /** Nilai sekarang sudah berubah lagi sesudah aksi ini. */
        data class Conflict(val current: String?) : UndoDecision()
    }

    /**
     * Keputusan urungkan satu entri daun. [current] = nilai terbaca
     * sekarang (null = tidak ada), [currentKnown] false = gagal baca
     * (konflik tidak bisa dibuktikan; pemanggil tetap boleh jalan
     * hanya atas konfirmasi eksplisit user — di sini dianggap
     * konflik agar tidak menimpa diam-diam).
     */
    fun undoDecision(
        entry: JournalEntry,
        current: String?,
        currentKnown: Boolean,
    ): UndoDecision = when {
        entry.undone -> UndoDecision.AlreadyUndone
        !entry.undoable -> UndoDecision.NotUndoable
        !entry.beforeKnown -> UndoDecision.BeforeUnknown
        !currentKnown -> UndoDecision.Conflict(null)
        !valuesMatch(current, entry.after) -> UndoDecision.Conflict(current)
        else -> UndoDecision.Proceed
    }

    /** Ringkasan sebelum → sesudah untuk tampilan jurnal. */
    fun journalSummary(entry: JournalEntry): String {
        if (entry.isGroup) return L10n.plural(R.plurals.journal_changes_count, entry.children.size, entry.children.size)
        fun show(v: String?, known: Boolean): String = when {
            !known -> L10n.s(R.string.feat_tidak_tercatat_9c912f)
            v == null -> L10n.s(R.string.feat_tidak_ada_92ac0d)
            v == "true" -> L10n.s(R.string.feat_aktif_ya_66f1af)
            v == "false" -> L10n.s(R.string.feat_mati_tidak_fb77b3)
            else -> v
        }
        return "${show(entry.before, entry.beforeKnown)} → ${show(entry.after, true)}"
    }

    // ---------- Probe netpolicy per aplikasi ----------

    /**
     * Parse daftar hitam restrict-background dari output
     * `cmd netpolicy list restrict-background-blacklist` atau baris
     * blacklist di `dumpsys netpolicy`. Format beda antar versi:
     * "10123 10456", "Blacklist: [10123, 10456]",
     * "Restrict background blacklist UIDs: [10123]".
     * Null = format tidak dikenali / perintah tidak dikenal (fitur
     * harus digerbang mati, bukan tampil tapi bohong). Himpunan
     * kosong hanya dari output yang memang menyatakan kosong.
     */
    fun parseNetpolicyBlacklist(output: String): Set<Int>? {
        val text = output.trim()
        if (text.isEmpty()) return emptySet()
        val lower = text.lowercase()
        if ("unknown" in lower || "error" in lower || "exception" in lower ||
            "usage:" in lower || "not found" in lower
        ) {
            return null
        }
        // Dari dumpsys: hanya baris yang menyebut blacklist.
        val lines = text.lines()
        val blacklistLines = lines.filter { "blacklist" in it.lowercase() }
        val source = when {
            blacklistLines.isNotEmpty() -> blacklistLines.joinToString("\n")
            lines.size == 1 -> text
            else -> return null
        }
        if (source.contains("[]") || source.endsWith(":")) return emptySet()
        // UID aplikasi Android >= 10000; angka kecil (versi, hitungan)
        // bukan UID dan tidak boleh ikut terbaca sebagai anggota.
        val uids = Regex("\\b\\d{5,}\\b").findAll(source)
            .mapNotNull { it.value.toIntOrNull() }
            .filter { it >= 10_000 }
            .toSet()
        // Baris blacklist tanpa UID dan tanpa penanda kosong yang
        // jelas = format asing, jangan mengaku kosong.
        if (uids.isEmpty() && blacklistLines.isNotEmpty() &&
            !source.contains("[]") && !lower.contains("empty")
        ) {
            val afterColon = source.substringAfter(':', "").trim()
            if (afterColon != "[]") return null
        }
        return uids
    }

    // ---------- Probe Game Mode resmi ----------

    val GAME_MODES = listOf("standard", "performance", "battery")

    /**
     * Parse mode Game Mode satu paket dari `cmd game list-modes`.
     * Format yang dikenal: "com.pkg: performance",
     * "com.pkg: mode=2", "com.pkg: PERFORMANCE (2)".
     * Kode AOSP: 0 unsupported, 1 standard, 2 performance,
     * 3 battery, 4 custom. Null = tidak terbaca/tidak dikenal.
     */
    fun parseGameMode(output: String, pkg: String): String? {
        val lower = output.lowercase()
        if ("unknown" in lower || "error" in lower || "exception" in lower) return null
        val line = output.lines().firstOrNull { it.contains(pkg) } ?: return null
        val tail = line.substringAfter(pkg).lowercase()
        for (mode in GAME_MODES + listOf("custom", "unsupported")) {
            if (Regex("\\b$mode\\b").containsMatchIn(tail)) return mode
        }
        val code = Regex("mode\\s*[=:]\\s*(\\d)").find(tail)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("\\((\\d)\\)").find(tail)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex(":\\s*(\\d)\\s*$").find(tail.trim())?.groupValues?.get(1)?.toIntOrNull()
        return when (code) {
            0 -> "unsupported"
            1 -> "standard"
            2 -> "performance"
            3 -> "battery"
            4 -> "custom"
            else -> null
        }
    }

    fun gameModeLabel(mode: String?): String = when (mode) {
        "standard" -> L10n.s(R.string.feat_standar_0663ea)
        "performance" -> L10n.s(R.string.feat_performa_9f10aa)
        "battery" -> L10n.s(R.string.feat_hemat_baterai_cffeef)
        "custom" -> L10n.s(R.string.feat_kustom_4aec91)
        "unsupported" -> L10n.s(R.string.feat_tidak_didukung_sistem_518a13)
        null -> L10n.s(R.string.batt_tidak_diketahui_5f2c41)
        else -> mode
    }

    // ---------- Probe AppOps ----------

    /**
     * Parse mode satu AppOps dari `cmd appops get --user 0 <pkg> <OP>`.
     * "No operations." = belum pernah diatur ("default").
     * "WAKE_LOCK: ignore" / "WAKE_LOCK: ignore; time=..." -> "ignore".
     * Null = output tidak dikenali (status tidak diketahui).
     */
    fun parseAppOpMode(output: String, op: String): String? {
        val text = output.trim()
        if (text.isEmpty()) return null
        if (text.contains("No operations", ignoreCase = true)) return "default"
        val lower = text.lowercase()
        if ("unknown" in lower || "error" in lower || "exception" in lower) return null
        val line = text.lines().firstOrNull {
            it.trim().startsWith(op, ignoreCase = true)
        } ?: return null
        val after = line.substringAfter(':', "").trim().lowercase()
        val mode = after.split(';', ' ', '\t').firstOrNull()?.trim()
        return mode?.takeIf { it in setOf("allow", "ignore", "deny", "default", "foreground") }
    }

    fun appOpModeLabel(mode: String?): String = when (mode) {
        "allow" -> L10n.s(R.string.feat_diizinkan_00b803)
        "ignore" -> L10n.s(R.string.feat_diabaikan_dibatasi_aa945d)
        "deny" -> L10n.s(R.string.feat_ditolak_a91692)
        "default" -> L10n.s(R.string.feat_bawaan_sistem_7aa3ae)
        "foreground" -> L10n.s(R.string.feat_hanya_saat_di_depan_661792)
        null -> L10n.s(R.string.batt_tidak_diketahui_5f2c41)
        else -> mode
    }

    // ---------- Probe cache per aplikasi ----------

    /** True bila teks bantuan `pm` menyebut --cache-only. */
    fun pmSupportsCacheOnly(helpOutput: String): Boolean =
        helpOutput.contains("--cache-only")

    // ---------- Paket kenyamanan layar & notifikasi ----------

    data class ComfortKey(
        val namespace: String,
        val key: String,
        val label: String,
    ) {
        val id: String get() = "$namespace/$key"
    }

    val COMFORT_SCREEN_OFF get() = ComfortKey("system", "screen_off_timeout", L10n.s(R.string.feat_batas_waktu_layar_2b2fd0))
    val COMFORT_STAY_ON get() = ComfortKey("global", "stay_on_while_plugged_in", L10n.s(R.string.feat_tetap_menyala_saat_dicas_bcc05a))
    val COMFORT_HEADS_UP get() = ComfortKey("global", "heads_up_notifications_enabled", L10n.s(R.string.feat_notifikasi_melayang_heads_up_8184ed))
    val COMFORT_ROTATION get() = ComfortKey("system", "accelerometer_rotation", L10n.s(R.string.feat_rotasi_otomatis_6973e5))
    val COMFORT_BRIGHTNESS_MODE get() = ComfortKey("system", "screen_brightness_mode", L10n.s(R.string.feat_kecerahan_adaptif_32c034))

    val COMFORT_KEYS get() = listOf(
        COMFORT_SCREEN_OFF, COMFORT_STAY_ON, COMFORT_HEADS_UP,
        COMFORT_ROTATION, COMFORT_BRIGHTNESS_MODE,
    )

    /** Pilihan batas waktu layar (ms -> label), dalam rentang pagar Rahasia. */
    val SCREEN_OFF_CHOICES: List<Pair<Int, String>> get() = listOf(
        15_000 to L10n.s(R.string.feat_15_detik_b3764f),
        30_000 to L10n.s(R.string.feat_30_detik_5455a1),
        60_000 to L10n.s(R.string.feat_1_menit_72a038),
        120_000 to L10n.s(R.string.feat_2_menit_2ea9a6),
        300_000 to L10n.s(R.string.feat_5_menit_48097b),
        600_000 to L10n.s(R.string.feat_10_menit_1dcc39),
    )

    fun screenOffLabel(ms: String?): String {
        val value = ms?.toIntOrNull() ?: return L10n.s(R.string.batt_tidak_diketahui_5f2c41)
        SCREEN_OFF_CHOICES.firstOrNull { it.first == value }?.let { return it.second }
        return when {
            value < 60_000 -> L10n.s(R.string.feat_detik_f0432e, value / 1000)
            value % 60_000 == 0 -> L10n.s(R.string.feat_menit_162cec, value / 60_000)
            else -> L10n.s(R.string.feat_detik_f0432e, value / 1000)
        }
    }

    /**
     * Nilai sah untuk kunci kenyamanan, atau null bila di luar pagar.
     * Rentang sama dengan pagar tab Rahasia (screen_off_timeout
     * 5.000–3.600.000, stay_on 0–7, saklar 0/1).
     */
    fun comfortValueAllowed(key: ComfortKey, value: String): Boolean {
        val num = value.toLongOrNull() ?: return false
        return when (key) {
            COMFORT_SCREEN_OFF -> num in 5_000..3_600_000
            COMFORT_STAY_ON -> num in 0..7
            else -> num == 0L || num == 1L
        }
    }

    // ---------- Preset DNS netral ----------

    /**
     * Preset DNS Pribadi netral (tanpa penyaring iklan/konten —
     * keputusan user: hostname penyaring tidak dijadikan bawaan).
     * Label -> hostname; tetap lewat validasi hostname yang sama.
     */
    val DNS_PRESETS: List<Pair<String, String>> get() = listOf(
        L10n.s(R.string.feat_google_8b36e9) to "dns.google",
        L10n.s(R.string.feat_cloudflare_3f0717) to "one.one.one.one",
    )

    // ---------- Izin privasi per aplikasi ----------

    data class PrivacyPermission(val permission: String, val label: String)

    /**
     * Izin runtime sensitif yang ditawarkan untuk dicabut. Hanya
     * izin berbahaya (runtime) yang benar-benar terberi ke aplikasi
     * yang ditampilkan; izin signature/sistem tidak disentuh.
     */
    val PRIVACY_PERMISSIONS: List<PrivacyPermission> get() = listOf(
        PrivacyPermission("android.permission.CAMERA", L10n.s(R.string.feat_kamera_cdb58b)),
        PrivacyPermission("android.permission.RECORD_AUDIO", L10n.s(R.string.feat_mikrofon_6d7ffa)),
        PrivacyPermission("android.permission.ACCESS_FINE_LOCATION", L10n.s(R.string.feat_lokasi_persis_6004ae)),
        PrivacyPermission("android.permission.ACCESS_COARSE_LOCATION", L10n.s(R.string.feat_lokasi_perkiraan_fd082e)),
        PrivacyPermission("android.permission.ACCESS_BACKGROUND_LOCATION", L10n.s(R.string.feat_lokasi_latar_belakang_0193be)),
        PrivacyPermission("android.permission.READ_CONTACTS", L10n.s(R.string.feat_kontak_71df17)),
        PrivacyPermission("android.permission.READ_CALL_LOG", L10n.s(R.string.feat_riwayat_panggilan_cf5546)),
        PrivacyPermission("android.permission.READ_SMS", L10n.s(R.string.feat_baca_sms_3c7a71)),
        PrivacyPermission("android.permission.SEND_SMS", L10n.s(R.string.feat_kirim_sms_6e3c55)),
        PrivacyPermission("android.permission.READ_PHONE_STATE", L10n.s(R.string.feat_status_telepon_1c0339)),
        PrivacyPermission("android.permission.BODY_SENSORS", L10n.s(R.string.feat_sensor_tubuh_c8f847)),
        PrivacyPermission("android.permission.ACTIVITY_RECOGNITION", L10n.s(R.string.feat_aktivitas_fisik_3bb803)),
        PrivacyPermission("android.permission.READ_MEDIA_IMAGES", L10n.s(R.string.feat_foto_gambar_f56762)),
        PrivacyPermission("android.permission.READ_MEDIA_VIDEO", L10n.s(R.string.feat_video_34e2d1)),
        PrivacyPermission("android.permission.READ_MEDIA_AUDIO", L10n.s(R.string.feat_audio_b22f04)),
        PrivacyPermission("android.permission.POST_NOTIFICATIONS", L10n.s(R.string.feat_notifikasi_f8c0d2)),
    )

    fun privacyPermissionLabel(permission: String): String? =
        PRIVACY_PERMISSIONS.firstOrNull { it.permission == permission }?.label

    fun isPrivacyPermission(permission: String): Boolean =
        PRIVACY_PERMISSIONS.any { it.permission == permission }

    // ---------- Laporan kesehatan (parsing dumpsys) ----------

    /** Satu baris laporan: package + jumlah temuan + contoh rincian. */
    data class HealthHit(val pkg: String, val count: Int, val example: String?)

    private val PACKAGE_IN_TEXT =
        Regex("\\b[a-z][a-z0-9_]*(\\.[a-z0-9_]+){1,}\\b")

    private fun topHits(
        counts: Map<String, Int>,
        examples: Map<String, String>,
        limit: Int,
    ): List<HealthHit> = counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(limit)
        .map { HealthHit(it.key, it.value, examples[it.key]) }

    /**
     * Wakelock aktif dari `dumpsys power`. Baris yang dikenal:
     * "PARTIAL_WAKE_LOCK 'tag' ACQ=... (uid=10123 pid=.. ws=WorkSource{10123 com.pkg})"
     * dan bentuk lama dengan WorkSource tanpa uid di depan paket.
     * Package diambil dari WorkSource; tanpa itu baris dilewati
     * (tidak menebak pemilik wakelock).
     */
    fun parseWakelocks(dumpsysPower: String, limit: Int = 10): List<HealthHit> {
        val counts = mutableMapOf<String, Int>()
        val examples = mutableMapOf<String, String>()
        val wsRegex = Regex("WorkSource\\{[^}]*?\\b([a-z][a-z0-9_]*(?:\\.[a-z0-9_]+)+)\\b")
        val tagRegex = Regex("'([^']{1,80})'")
        for (line in dumpsysPower.lines()) {
            if (!line.contains("WAKE_LOCK")) continue
            val pkg = wsRegex.find(line)?.groupValues?.get(1) ?: continue
            counts[pkg] = (counts[pkg] ?: 0) + 1
            if (pkg !in examples) {
                tagRegex.find(line)?.groupValues?.get(1)?.let { examples[pkg] = it }
            }
        }
        return topHits(counts, examples, limit)
    }

    /**
     * Alarm terjadwal dari `dumpsys alarm`. Tag bentuk
     * "*walarm*:com.pkg/..." / "*alarm*:com.pkg/..." adalah sumber
     * paling stabil antar versi; tanpa tag itu baris dilewati.
     */
    fun parseAlarms(dumpsysAlarm: String, limit: Int = 10): List<HealthHit> {
        val counts = mutableMapOf<String, Int>()
        val examples = mutableMapOf<String, String>()
        val tagRegex = Regex(
            "\\*(?:walarm|alarm)\\*:([a-z][a-z0-9_]*(?:\\.[a-z0-9_]+)+)",
        )
        for (line in dumpsysAlarm.lines()) {
            val pkg = tagRegex.find(line)?.groupValues?.get(1) ?: continue
            counts[pkg] = (counts[pkg] ?: 0) + 1
            if (pkg !in examples) {
                val wakeup = line.contains("WAKEUP", ignoreCase = true)
                examples[pkg] = if (wakeup) L10n.s(R.string.feat_alarm_membangunkan_hp_ff6a96) else "alarm terjadwal"
            }
        }
        return topHits(counts, examples, limit)
    }

    /**
     * Job terjadwal dari `dumpsys jobscheduler`. Bentuk yang dikenal:
     * "JOB #u0a123/456: com.pkg/.Service" dan
     * "JobInfo{... com.pkg/com.pkg.Service}". Package diambil dari
     * komponen layanan; baris tanpa komponen dilewati.
     */
    fun parseJobs(dumpsysJobs: String, limit: Int = 10): List<HealthHit> {
        val counts = mutableMapOf<String, Int>()
        val examples = mutableMapOf<String, String>()
        val componentRegex = Regex(
            "\\b([a-z][a-z0-9_]*(?:\\.[a-z0-9_]+)+)/\\.?[A-Za-z][A-Za-z0-9_.$]*",
        )
        for (line in dumpsysJobs.lines()) {
            val trimmed = line.trim()
            val isJobLine = trimmed.startsWith("JOB #") ||
                trimmed.contains("JobInfo{") ||
                trimmed.startsWith("Job #")
            if (!isJobLine) continue
            val pkg = componentRegex.find(line)?.groupValues?.get(1) ?: continue
            counts[pkg] = (counts[pkg] ?: 0) + 1
            if (pkg !in examples) examples[pkg] = L10n.s(R.string.feat_job_latar_terjadwal_0c7973)
        }
        return topHits(counts, examples, limit)
    }

    /** True bila teks memuat nama paket yang masuk akal (untuk contoh mentah). */
    fun looksLikePackage(text: String): Boolean = PACKAGE_IN_TEXT.containsMatchIn(text)
}
