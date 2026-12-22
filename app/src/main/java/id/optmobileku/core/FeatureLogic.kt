package id.optmobileku.core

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

    enum class BatchAction(val label: String) {
        BEKUKAN("Bekukan"),
        BATASI_DATA_LATAR("Batasi Data Latar"),
        COPOT("Copot dari Profil Utama"),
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
                    "Dilindungi${c.protectedReason?.let { ": $it" } ?: ""} — tidak bisa dipilih"
                !c.installedForUser0 ->
                    "Sudah tercopot dari profil utama"
                action == BatchAction.COPOT && !c.isSystem ->
                    "Bukan aplikasi sistem — copot dari sini tidak bisa dipulihkan"
                executable.size >= MAX_BATCH ->
                    "Melewati batas $MAX_BATCH aplikasi per batch"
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
        const val CACHE_CLEAR = "cache_clear"
        const val TRIM_CACHES = "trim_caches"

        val ALL = setOf(
            GROUP, SETTING, LOW_POWER, NETPOLICY_GLOBAL, WM_DENSITY, WM_SIZE,
            APP_SUSPEND, APP_ENABLED, APP_INSTALLED, APP_BACKGROUND,
            APP_BUCKET, APP_DOZE, APP_WAKELOCK, APP_NETPOLICY,
            APP_GAME_MODE, APP_PERMISSION, CACHE_CLEAR, TRIM_CACHES,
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
        if (entry.isGroup) return "${entry.children.size} perubahan dalam satu aksi"
        fun show(v: String?, known: Boolean): String = when {
            !known -> "tidak tercatat"
            v == null -> "(tidak ada)"
            v == "true" -> "aktif/ya"
            v == "false" -> "mati/tidak"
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
        "standard" -> "Standar"
        "performance" -> "Performa"
        "battery" -> "Hemat Baterai"
        "custom" -> "Kustom"
        "unsupported" -> "Tidak didukung sistem"
        null -> "tidak diketahui"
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
        "allow" -> "Diizinkan"
        "ignore" -> "Diabaikan (dibatasi)"
        "deny" -> "Ditolak"
        "default" -> "Bawaan sistem"
        "foreground" -> "Hanya saat di depan"
        null -> "tidak diketahui"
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

    val COMFORT_SCREEN_OFF = ComfortKey("system", "screen_off_timeout", "Batas waktu layar")
    val COMFORT_STAY_ON = ComfortKey("global", "stay_on_while_plugged_in", "Tetap menyala saat dicas")
    val COMFORT_HEADS_UP = ComfortKey("global", "heads_up_notifications_enabled", "Notifikasi melayang (heads-up)")
    val COMFORT_ROTATION = ComfortKey("system", "accelerometer_rotation", "Rotasi otomatis")
    val COMFORT_BRIGHTNESS_MODE = ComfortKey("system", "screen_brightness_mode", "Kecerahan adaptif")

    val COMFORT_KEYS = listOf(
        COMFORT_SCREEN_OFF, COMFORT_STAY_ON, COMFORT_HEADS_UP,
        COMFORT_ROTATION, COMFORT_BRIGHTNESS_MODE,
    )

    /** Pilihan batas waktu layar (ms -> label), dalam rentang pagar Rahasia. */
    val SCREEN_OFF_CHOICES: List<Pair<Int, String>> = listOf(
        15_000 to "15 detik",
        30_000 to "30 detik",
        60_000 to "1 menit",
        120_000 to "2 menit",
        300_000 to "5 menit",
        600_000 to "10 menit",
    )

    fun screenOffLabel(ms: String?): String {
        val value = ms?.toIntOrNull() ?: return "tidak diketahui"
        SCREEN_OFF_CHOICES.firstOrNull { it.first == value }?.let { return it.second }
        return when {
            value < 60_000 -> "${value / 1000} detik"
            value % 60_000 == 0 -> "${value / 60_000} menit"
            else -> "${value / 1000} detik"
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
    val DNS_PRESETS: List<Pair<String, String>> = listOf(
        "Google" to "dns.google",
        "Cloudflare" to "one.one.one.one",
    )

    // ---------- Izin privasi per aplikasi ----------

    data class PrivacyPermission(val permission: String, val label: String)

    /**
     * Izin runtime sensitif yang ditawarkan untuk dicabut. Hanya
     * izin berbahaya (runtime) yang benar-benar terberi ke aplikasi
     * yang ditampilkan; izin signature/sistem tidak disentuh.
     */
    val PRIVACY_PERMISSIONS: List<PrivacyPermission> = listOf(
        PrivacyPermission("android.permission.CAMERA", "Kamera"),
        PrivacyPermission("android.permission.RECORD_AUDIO", "Mikrofon"),
        PrivacyPermission("android.permission.ACCESS_FINE_LOCATION", "Lokasi persis"),
        PrivacyPermission("android.permission.ACCESS_COARSE_LOCATION", "Lokasi perkiraan"),
        PrivacyPermission("android.permission.ACCESS_BACKGROUND_LOCATION", "Lokasi latar belakang"),
        PrivacyPermission("android.permission.READ_CONTACTS", "Kontak"),
        PrivacyPermission("android.permission.READ_CALL_LOG", "Riwayat panggilan"),
        PrivacyPermission("android.permission.READ_SMS", "Baca SMS"),
        PrivacyPermission("android.permission.SEND_SMS", "Kirim SMS"),
        PrivacyPermission("android.permission.READ_PHONE_STATE", "Status telepon"),
        PrivacyPermission("android.permission.BODY_SENSORS", "Sensor tubuh"),
        PrivacyPermission("android.permission.ACTIVITY_RECOGNITION", "Aktivitas fisik"),
        PrivacyPermission("android.permission.READ_MEDIA_IMAGES", "Foto & gambar"),
        PrivacyPermission("android.permission.READ_MEDIA_VIDEO", "Video"),
        PrivacyPermission("android.permission.READ_MEDIA_AUDIO", "Audio"),
        PrivacyPermission("android.permission.POST_NOTIFICATIONS", "Notifikasi"),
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
                examples[pkg] = if (wakeup) "alarm membangunkan HP" else "alarm terjadwal"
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
            if (pkg !in examples) examples[pkg] = "job latar terjadwal"
        }
        return topHits(counts, examples, limit)
    }

    /** True bila teks memuat nama paket yang masuk akal (untuk contoh mentah). */
    fun looksLikePackage(text: String): Boolean = PACKAGE_IN_TEXT.containsMatchIn(text)
}
