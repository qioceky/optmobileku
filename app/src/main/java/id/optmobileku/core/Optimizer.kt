package id.optmobileku.core

import android.content.Context
import android.os.Build
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Mesin optimasi Opt Mobileku.
 *
 * Prinsip yang tidak bisa ditawar (dari RANCANGAN.md):
 * 1. Setiap penulisan setting WAJIB dibaca-balik (read-back). Berhasil
 *    tulis saja tidak cukup — sebagian HP/OEM diam-diam mengabaikan kunci.
 * 2. Sebelum kunci disentuh pertama kali, nilai asalnya masuk snapshot
 *    agar tombol "Pulihkan Semua" selalu punya jalan pulang. Gagal
 *    membaca nilai asal BUKAN berarti nilai asal tidak ada: perubahan
 *    dibatalkan (fail-closed), snapshot tidak dicatat dari tebakan.
 * 3. Setiap aksi tercatat di log lokal.
 * 4. Perintah internal selalu argv (tanpa shell): nilai data tidak
 *    pernah ditafsirkan sebagai perintah. Shell bebas hanya Terminal.
 * 5. Aksi mutasi diserialisasi (ShizukuCtl.serialized) agar preset UI,
 *    tile, dan tab lain tidak saling menyela.
 *
 * Semua fungsi suspend dan berjalan di Dispatchers.IO karena panggilan
 * binder Shizuku bersifat memblokir.
 */
object Optimizer {

    data class TweakResult(
        val name: String,
        val success: Boolean,
        val detail: String,
        /** Baris keterangan cakupan, bukan keberhasilan/kegagalan aksi. */
        val info: Boolean = false,
    )

    // Kunci setting yang dilacak snapshot. ID snapshot = "<namespace>/<key>".
    private data class TrackedKey(val namespace: String, val key: String) {
        val id: String get() = "$namespace/$key"
    }

    private val ANIM_KEYS = listOf(
        TrackedKey("global", "window_animation_scale"),
        TrackedKey("global", "transition_animation_scale"),
        TrackedKey("global", "animator_duration_scale"),
    )
    private val ADAPTIVE_KEY = TrackedKey("global", "adaptive_battery_management_enabled")
    private val LOW_POWER_KEY = TrackedKey("global", "low_power")
    private val LOW_POWER_STICKY_KEY = TrackedKey("global", "low_power_sticky")

    // v0.3 — jaringan & tampilan (semua ikut snapshot & Pulihkan Semua)
    private val DNS_MODE_KEY = TrackedKey("global", "private_dns_mode")
    private val DNS_HOST_KEY = TrackedKey("global", "private_dns_specifier")
    private val WIFI_SCAN_KEY = TrackedKey("global", "wifi_scan_always_enabled")
    private val FONT_SCALE_KEY = TrackedKey("system", "font_scale")
    private val PEAK_HZ_KEY = TrackedKey("system", "peak_refresh_rate")
    private val MIN_HZ_KEY = TrackedKey("system", "min_refresh_rate")

    // v0.3.1 — kunci vendor Transsion (Infinix/Tecno/itel, XOS/HiOS).
    // Di HP Transsion, layanan refresh bawaan memakai kunci tran_* ini
    // sebagai master; peak_refresh_rate generik ditimpa/dibuang (uji
    // lapangan v0.3.0 di Infinix user: ditolak, tetap lock 60Hz).
    private val TRAN_MODE_KEY = TrackedKey("system", "tran_refresh_mode")
    private val TRAN_LAST_KEY = TrackedKey("system", "last_tran_refresh_mode_in_refresh_setting")
    private val TRAN_TRANSFORM_KEY = TrackedKey("system", "tran_transform_refresh_mode_in_refresh_setting")
    private val TRAN_RECOVERY_KEY = TrackedKey("system", "tran_need_recovery_refresh_mode")
    private val TRAN_KEYS = listOf(TRAN_MODE_KEY, TRAN_LAST_KEY, TRAN_TRANSFORM_KEY, TRAN_RECOVERY_KEY)

    // v1.0.0 — paket kenyamanan layar & notifikasi. Kunci standar
    // AOSP, rentang nilai sama dengan pagar tab Rahasia; ikut
    // snapshot + Pulihkan Semua + jurnal seperti kunci terlacak lain.
    private val COMFORT_KEYS_TRACKED = FeatureLogic.COMFORT_KEYS.map {
        TrackedKey(it.namespace, it.key)
    }

    private val TRANSSION_BRANDS = setOf("infinix", "tecno", "itel", "transsion")

    /** True bila produsen/brand perangkat adalah Transsion. */
    fun isTranssionDevice(): Boolean =
        Build.MANUFACTURER.lowercase() in TRANSSION_BRANDS ||
            Build.BRAND.lowercase() in TRANSSION_BRANDS

    // ---------- Gerbang kemampuan versi Android ----------
    // minSdk 26 (Android 8), tetapi sebagian fitur baru ada di versi
    // lebih baru. Menulis kuncinya di Android lama terbaca-balik
    // (Settings provider menerima kunci apa pun) padahal fiturnya
    // tidak bekerja = sukses palsu. Di bawah versi minimumnya fitur
    // DILEWATI berstatus info, bukan sukses/gagal.
    const val MIN_API_PRIVATE_DNS = 28 // Android 9
    const val MIN_API_ADAPTIVE_BATTERY = 28 // Android 9

    /** Hasil "tidak didukung versi Android ini — dilewati" (info). */
    fun unsupportedResult(name: String, feature: String, minApi: Int): TweakResult =
        TweakResult(
            name, true,
            "Dilewati: $feature butuh Android ${minApi - 19} (API $minApi) ke atas; " +
                "HP ini Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                "jadi kuncinya tidak ditulis agar tidak mengaku berhasil padahal " +
                "fiturnya belum ada.",
            info = true,
        )

    /** Petunjuk versi untuk kegagalan perintah yang mungkin belum ada. */
    private fun versionHint(): String =
        if (Build.VERSION.SDK_INT < 29) {
            " (HP ini Android ${Build.VERSION.RELEASE}: sebagian perintah sistem " +
                "belum tersedia di versi ini — itu bisa jadi sebab penolakannya)"
        } else {
            ""
        }

    /**
     * Gerbang kunci vendor tran_*: hanya boleh ditulis/dihapus bila
     * perangkat Transsion ATAU kunci tran_refresh_mode memang sudah
     * ada sebelum disentuh. Di merek lain Settings provider menerima
     * kunci asing apa pun dari shell, jadi menulisnya = sukses palsu
     * (terbaca balik tapi tidak berpengaruh) + mengotori HP user.
     * Gagal membaca keberadaan kunci = tidak menulis (fail-closed).
     * Mengembalikan alasan yang bisa ditampilkan ke user.
     */
    private fun tranGate(): Pair<Boolean, String> {
        if (isTranssionDevice()) return true to "perangkat Transsion"
        return when (readSetting(TRAN_MODE_KEY.namespace, TRAN_MODE_KEY.key)) {
            is SettingRead.Present -> true to "kunci tran_refresh_mode sudah ada di HP ini"
            SettingRead.Absent -> false to
                "HP ini bukan Transsion (Infinix/Tecno/itel) dan kunci tran_refresh_mode " +
                "tidak ada — kunci vendor tran_* dilewati, tidak ditulis"
            is SettingRead.Failed -> false to
                "keberadaan kunci tran_refresh_mode tidak terbaca — kunci vendor tran_* " +
                "dilewati agar tidak menulis kunci asing"
        }
    }

    private fun tranSkippedResult(reason: String): TweakResult = TweakResult(
        "Refresh rate vendor (tran_*)", true,
        "Dilewati: $reason. Hanya jalur generik Android yang dipakai; " +
            "jalur vendor merek ini belum didukung.",
        info = true,
    )

    // Urutan pulihkan penting: host DNS sebelum mode DNS (mode hostname
    // strict tidak boleh sesaat menunjuk host yang belum dipulihkan),
    // low_power sebelum sticky-nya.
    private val ALL_TRACKED = ANIM_KEYS + ADAPTIVE_KEY + LOW_POWER_KEY + LOW_POWER_STICKY_KEY +
        listOf(DNS_HOST_KEY, DNS_MODE_KEY, WIFI_SCAN_KEY, FONT_SCALE_KEY, PEAK_HZ_KEY, MIN_HZ_KEY) +
        COMFORT_KEYS_TRACKED + TRAN_KEYS

    // Snapshot non-settings (bukan kunci settings): status netpolicy & wm.
    const val SNAP_NETPOLICY = "special/netpolicy_restrict"
    const val SNAP_WM_DENSITY = "special/wm_density"
    const val SNAP_WM_SIZE = "special/wm_size"

    private val SPECIAL_IDS = setOf(SNAP_NETPOLICY, SNAP_WM_DENSITY, SNAP_WM_SIZE)

    /** Id snapshot kunci terlacak aplikasi (untuk pratinjau impor). */
    val trackedSnapshotIds: Set<String> get() = ALL_TRACKED.map { it.id }.toSet()

    // ---------- Validasi ----------

    private val NAMESPACES = setOf("system", "secure", "global")
    private val KEY_REGEX = Regex("^[A-Za-z0-9_.\\-]+$")
    private val DNS_LABEL_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val DNS_MODES = setOf("off", "opportunistic", "hostname")

    fun isValidSettingKey(namespace: String, key: String): Boolean =
        namespace in NAMESPACES && KEY_REGEX.matches(key)

    /**
     * Normalisasi + validasi hostname DNS Pribadi (DoT). Mengembalikan
     * hostname bersih huruf kecil, atau null bila tidak sah: spasi,
     * karakter shell, port, path, underscore, IP literal, label kosong
     * semuanya ditolak. Tidak ada hostname bawaan dari aplikasi.
     */
    fun normalizeDnsHostname(raw: String): String? {
        var host = raw.trim().lowercase()
        host = host.removePrefix("https://").removePrefix("http://")
        host = host.trimEnd('/').trimEnd('.')
        if (host.isEmpty() || host.length > 253) return null
        if (host.any { it.isWhitespace() || it in ";|&$`\\\"'()<>:/@#?*[]{}!~" }) return null
        val labels = host.split(".")
        if (labels.size < 2) return null
        if (labels.any { !DNS_LABEL_REGEX.matches(it) }) return null
        // IP literal bukan hostname DoT yang sah untuk kolom ini.
        if (labels.all { it.all { c -> c.isDigit() } }) return null
        if (labels.last().all { it.isDigit() }) return null
        return host
    }

    fun isValidDnsHostname(raw: String): Boolean = normalizeDnsHostname(raw) != null

    // ---------- Util shell (argv) ----------

    private fun shellArgv(
        vararg argv: String,
        timeoutMs: Int = ShizukuCtl.TIMEOUT_INTERNAL_MS,
    ): ShizukuCtl.ShellResult? = ShizukuCtl.execArgvBlocking(argv.toList(), timeoutMs)

    /** Hasil baca satu setting: tiga keadaan yang tidak boleh dicampur. */
    sealed class SettingRead {
        data class Present(val value: String) : SettingRead()
        object Absent : SettingRead()
        data class Failed(val reason: String) : SettingRead()
    }

    /**
     * Baca satu setting. Absent HANYA bila perintah sukses dan output
     * persis "null"; Shizuku mati/gagal/timeout/output kosong = Failed.
     */
    fun readSetting(namespace: String, key: String): SettingRead {
        if (!isValidSettingKey(namespace, key)) {
            return SettingRead.Failed("namespace/kunci tidak sah: $namespace/$key")
        }
        val r = shellArgv("settings", "--user", "0", "get", namespace, key)
            ?: return SettingRead.Failed("Shizuku belum siap/terputus")
        if (!r.ok) return SettingRead.Failed("settings get gagal (exit ${r.exitCode})")
        if (r.truncated) return SettingRead.Failed("output settings get terpotong")
        val v = r.output.trim()
        return when {
            v == "null" -> SettingRead.Absent
            v.isEmpty() -> SettingRead.Failed("output settings get kosong")
            else -> SettingRead.Present(v)
        }
    }

    /** Baca untuk tampilan UI saja. Null = tidak ada ATAU gagal baca. */
    fun readSettingRaw(namespace: String, key: String): String? =
        (readSetting(namespace, key) as? SettingRead.Present)?.value

    fun valuesEqual(expected: String, actual: String?): Boolean {
        if (actual == null) return false
        val e = expected.toFloatOrNull()
        val a = actual.toFloatOrNull()
        return if (e != null && a != null) e == a else expected.equals(actual, ignoreCase = true)
    }

    // ---------- Baca keadaan saat ini (untuk UI) ----------

    data class CurrentState(
        val animationScale: String?,
        val powerSaverOn: Boolean?,
        val adaptiveBatteryOn: Boolean?,
    )

    suspend fun readCurrentState(): CurrentState = withContext(Dispatchers.IO) {
        val anim = readSettingRaw("global", "window_animation_scale")
        val lowPower = readSettingRaw("global", "low_power")
        val adaptive = readSettingRaw("global", "adaptive_battery_management_enabled")
        CurrentState(
            animationScale = anim,
            powerSaverOn = lowPower?.let { it == "1" },
            adaptiveBatteryOn = adaptive?.let { it == "1" },
        )
    }

    // ---------- Snapshot sebelum ubah (fail-closed) ----------

    /**
     * Pastikan nilai asal [tracked] tercatat terverifikasi. False =
     * asal tidak terbaca/snapshot gagal: pemanggil WAJIB membatalkan
     * perubahan kunci ini.
     */
    private fun snapshotKey(context: Context, tracked: TrackedKey): Boolean {
        when (OptStore.snapshotLookup(context, tracked.id)) {
            is OptStore.SnapshotLookup.Present -> return true
            is OptStore.SnapshotLookup.Unavailable -> return false
            OptStore.SnapshotLookup.Missing -> Unit
        }
        val original = when (val read = readSetting(tracked.namespace, tracked.key)) {
            is SettingRead.Present -> read.value
            SettingRead.Absent -> null
            is SettingRead.Failed -> return false
        }
        return OptStore.snapshotOnce(context, tracked.id, original) !=
            OptStore.SnapshotWrite.FAILED
    }

    /** Preflight: snapshot semua kunci dulu; satu gagal = tidak ada yang diubah. */
    private fun snapshotKeys(context: Context, keys: List<TrackedKey>): TrackedKey? =
        keys.firstOrNull { !snapshotKey(context, it) }

    private fun snapshotFailedResult(name: String): TweakResult = TweakResult(
        name, false,
        "Dibatalkan: nilai asal tidak terbaca atau snapshot gagal disimpan — " +
            "tidak ada pengaturan yang diubah (dibatalkan demi keamanan). Periksa Shizuku lalu coba lagi.",
    )

    /** Tulis setting + snapshot + read-back. Mengembalikan hasil terverifikasi. */
    private fun writeSettingVerified(
        context: Context,
        tracked: TrackedKey,
        value: String,
        displayName: String,
    ): TweakResult {
        if (value.isEmpty() || value.any { it.isISOControl() }) {
            return TweakResult(displayName, false, "Nilai tidak sah, ditolak sebelum perintah jalan")
        }
        if (tracked == DNS_HOST_KEY && !isValidDnsHostname(value)) {
            return TweakResult(displayName, false, "Hostname DNS tidak sah: '$value' — ditolak")
        }
        if (tracked == DNS_MODE_KEY && value !in DNS_MODES) {
            return TweakResult(displayName, false, "Mode DNS tidak dikenal: '$value' — ditolak")
        }
        if (!snapshotKey(context, tracked)) return snapshotFailedResult(displayName)
        // Nilai tepat sebelum aksi ini untuk jurnal urungkan. Gagal
        // baca tidak membatalkan tulisan (snapshot asal tetap ada),
        // tapi entri jurnalnya jujur tidak bisa diurungkan.
        val (beforeKnown, beforeValue) = when (val before = readSetting(tracked.namespace, tracked.key)) {
            is SettingRead.Present -> true to before.value
            SettingRead.Absent -> true to null
            is SettingRead.Failed -> false to null
        }
        val put = shellArgv("settings", "--user", "0", "put", tracked.namespace, tracked.key, value)
            ?: return TweakResult(displayName, false, "Shizuku belum siap/terputus — tidak terverifikasi")
        if (!put.ok) {
            OptStore.addLog(context, "$displayName GAGAL ditulis (exit ${put.exitCode})")
            return TweakResult(displayName, false, "Perintah ditolak HP (exit ${put.exitCode})")
        }
        return when (val back = readSetting(tracked.namespace, tracked.key)) {
            is SettingRead.Present -> if (valuesEqual(value, back.value)) {
                OptStore.addLog(context, "$displayName → $value ✓ terverifikasi")
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.SETTING, displayName,
                    tracked.id, beforeValue, beforeKnown, back.value,
                )
                TweakResult(displayName, true, "Diterapkan ✓ (terbaca balik: ${back.value})")
            } else {
                OptStore.addLog(context, "$displayName → $value DITOLAK (terbaca balik: ${back.value})")
                TweakResult(displayName, false, "HP mengabaikan — terbaca balik: ${back.value}")
            }
            SettingRead.Absent -> {
                OptStore.addLog(context, "$displayName → $value DITOLAK (terbaca balik: tidak ada)")
                TweakResult(displayName, false, "HP mengabaikan — terbaca balik: tidak ada")
            }
            is SettingRead.Failed -> TweakResult(
                displayName, false,
                "Terkirim tapi verifikasi gagal (${back.reason}) — belum terverifikasi",
            )
        }
    }

    /** Hapus setting + snapshot + verifikasi benar-benar tidak ada. */
    private fun deleteSettingVerified(
        context: Context,
        tracked: TrackedKey,
        displayName: String,
    ): TweakResult {
        if (!snapshotKey(context, tracked)) return snapshotFailedResult(displayName)
        val (beforeKnown, beforeValue) = when (val before = readSetting(tracked.namespace, tracked.key)) {
            is SettingRead.Present -> true to before.value
            SettingRead.Absent -> true to null
            is SettingRead.Failed -> false to null
        }
        val del = shellArgv("settings", "--user", "0", "delete", tracked.namespace, tracked.key)
            ?: return TweakResult(displayName, false, "Shizuku belum siap/terputus — tidak terverifikasi")
        if (!del.ok) {
            return TweakResult(displayName, false, "Perintah hapus ditolak HP (exit ${del.exitCode})")
        }
        return when (val back = readSetting(tracked.namespace, tracked.key)) {
            SettingRead.Absent -> {
                OptStore.addLog(context, "$displayName ✓ terhapus, terbaca balik tidak ada")
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.SETTING, displayName,
                    tracked.id, beforeValue, beforeKnown, null,
                )
                TweakResult(displayName, true, "Terhapus — kembali bawaan ✓")
            }
            is SettingRead.Present ->
                TweakResult(displayName, false, "Masih terbaca: ${back.value}")
            is SettingRead.Failed -> TweakResult(
                displayName, false,
                "Baca-balik gagal (${back.reason}) — belum terverifikasi",
            )
        }
    }

    // ---------- Tweak individual ----------

    suspend fun setAnimationScale(context: Context, scale: String): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, "Skala animasi $scale") {
            withContext(Dispatchers.IO) {
                val parsed = scale.toFloatOrNull()
                if (parsed == null || parsed < 0f || parsed > 2f) {
                    return@withContext listOf(
                        TweakResult("Skala animasi", false, "Nilai skala tidak sah: '$scale'"),
                    )
                }
                snapshotKeys(context, ANIM_KEYS)?.let {
                    return@withContext listOf(snapshotFailedResult("Skala animasi (${it.key})"))
                }
                ANIM_KEYS.map { key ->
                    writeSettingVerified(context, key, scale, "Animasi ${key.key}")
                }
            }
            }
        }

    suspend fun setAdaptiveBattery(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < MIN_API_ADAPTIVE_BATTERY) {
                    return@withContext unsupportedResult(
                        "Baterai adaptif", "Baterai adaptif", MIN_API_ADAPTIVE_BATTERY,
                    )
                }
                val result = writeSettingVerified(
                    context, ADAPTIVE_KEY, if (on) "1" else "0",
                    "Baterai adaptif ${if (on) "Aktif" else "Mati"}",
                )
                // Fitur adaptif juga digerbang app_standby_enabled; setting
                // ON saja bukan bukti fitur aktif. Baca saja, jangan tulis.
                if (result.success && on) {
                    val gate = readSetting("global", "app_standby_enabled")
                    if (gate is SettingRead.Present && gate.value == "0") {
                        return@withContext result.copy(
                            detail = result.detail +
                                " — catatan: app_standby_enabled=0 di HP ini, fitur adaptif " +
                                "mungkin ditahan sistem",
                        )
                    }
                }
                result
            }
        }

    suspend fun setPowerSaver(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) { setPowerSaverLocked(context, on) }
        }

    private fun setPowerSaverLocked(context: Context, on: Boolean): TweakResult {
        snapshotKeys(context, listOf(LOW_POWER_KEY, LOW_POWER_STICKY_KEY))?.let {
            return snapshotFailedResult("Penghemat baterai (${it.key})")
        }
        val (beforeKnown, beforeValue) = when (val before = readSetting("global", "low_power")) {
            is SettingRead.Present -> true to before.value
            SettingRead.Absent -> true to null
            is SettingRead.Failed -> false to null
        }
        // Cara resmi: cmd power set-mode (bukan tulis low_power mentah).
        val r = shellArgv("cmd", "power", "set-mode", if (on) "1" else "0")
            ?: return TweakResult("Penghemat baterai", false, "Shizuku belum siap/terputus")
        if (!r.ok) {
            OptStore.addLog(context, "Penghemat baterai GAGAL (exit ${r.exitCode})")
            return TweakResult(
                "Penghemat baterai", false,
                "Perintah ditolak HP (exit ${r.exitCode})" + versionHint(),
            )
        }
        val expected = if (on) "1" else "0"
        return when (val back = readSetting("global", "low_power")) {
            is SettingRead.Present -> if (valuesEqual(expected, back.value)) {
                OptStore.addLog(context, "Penghemat baterai → ${if (on) "Aktif" else "Mati"} ✓ terverifikasi")
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.LOW_POWER,
                    "Penghemat baterai ${if (on) "Aktif" else "Mati"}",
                    "global/low_power", beforeValue, beforeKnown, back.value,
                )
                TweakResult("Penghemat baterai", true, "Diterapkan ✓ (low_power=${back.value})")
            } else {
                OptStore.addLog(context, "Penghemat baterai → ${if (on) "Aktif" else "Mati"} DITOLAK (low_power=${back.value})")
                TweakResult("Penghemat baterai", false, "Terverifikasi: low_power=${back.value}")
            }
            SettingRead.Absent ->
                TweakResult("Penghemat baterai", false, "Terverifikasi: low_power tidak ada — belum terverifikasi")
            is SettingRead.Failed ->
                TweakResult("Penghemat baterai", false, "Baca-balik gagal (${back.reason}) — belum terverifikasi")
        }
    }

    /** Pangkas cache semua aplikasi. Irreversibel; di luar cakupan Pulihkan Semua. */
    suspend fun trimCaches(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val r = shellArgv("pm", "trim-caches", "999999999999", timeoutMs = ShizukuCtl.TIMEOUT_LONG_MS)
                ?: return@withContext TweakResult("Pangkas cache", false, "Shizuku belum siap/terputus")
            if (r.ok) {
                OptStore.addLog(context, "Pangkas cache semua aplikasi: perintah selesai (jumlah bebas tidak dilaporkan Android)")
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.TRIM_CACHES,
                    "Pangkas cache semua aplikasi", "semua aplikasi",
                    null, false, null, undoable = false,
                )
                TweakResult(
                    "Pangkas cache", true,
                    "Perintah selesai ✓ — Android tidak melaporkan berapa ruang yang bebas; " +
                        "cache yang terpangkas tidak bisa dipulihkan",
                )
            } else {
                OptStore.addLog(context, "Pangkas cache GAGAL (exit ${r.exitCode}): ${r.output.take(120)}")
                TweakResult(
                    "Pangkas cache", false,
                    if (r.timedOut) {
                        "Timeout — pemangkasan mungkin masih berjalan/selesai sebagian, tidak terverifikasi"
                    } else {
                        "Gagal (exit ${r.exitCode})"
                    },
                )
            }
        }
    }

    /**
     * Optimasi ART (bg-dexopt) dijalankan sebagai proses latar di sisi
     * shell — job-nya bisa makan menit dan tidak boleh menahan binder.
     * Sukses di sini = job berhasil DIPICU, bukan selesai; di luar
     * cakupan Pulihkan Semua. Perintah konstan tanpa interpolasi nilai.
     */
    private val dexoptTriggering = java.util.concurrent.atomic.AtomicBoolean(false)

    suspend fun runBgDexopt(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            if (!dexoptTriggering.compareAndSet(false, true)) {
                return@withContext TweakResult(
                    "Optimasi aplikasi (ART)", false,
                    "Pemicu optimasi ART sebelumnya masih berjalan — tunggu selesai, " +
                        "job tidak ditumpuk.",
                )
            }
            try {
                runBgDexoptLocked(context)
            } finally {
                dexoptTriggering.set(false)
            }
        }
    }

    private fun runBgDexoptLocked(context: Context): TweakResult {
        val stamp = System.currentTimeMillis()
        val cmd = "nohup cmd package bg-dexopt-job " +
            ">/data/local/tmp/optmobileku-dexopt-$stamp.log 2>&1 & echo dipicu"
        val r = ShizukuCtl.execBlocking(cmd, ShizukuCtl.TIMEOUT_INTERNAL_MS)
            ?: return TweakResult("Optimasi aplikasi (ART)", false, "Shizuku belum siap/terputus")
        return if (r.ok && r.output.contains("dipicu")) {
            OptStore.addLog(context, "Optimasi ART (bg-dexopt) dipicu di latar (selesainya tidak terverifikasi)")
            TweakResult(
                "Optimasi aplikasi (ART)", true,
                "Dipicu di latar ✓ — selesai/gagalnya job tidak terverifikasi dari sini; " +
                    "HP mungkin sibuk beberapa menit",
            )
        } else {
            OptStore.addLog(context, "Optimasi ART GAGAL dipicu (exit ${r.exitCode})")
            TweakResult("Optimasi aplikasi (ART)", false, "Gagal dipicu (exit ${r.exitCode})")
        }
    }

    // ---------- Preset ----------

    enum class Preset(val label: String) {
        HEMAT("Hemat Baterai"),
        SEIMBANG("Seimbang"),
        PERFORMA("Performa / Game"),
    }

    suspend fun applyPreset(context: Context, preset: Preset): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, "Preset ${preset.label}") {
            // Preflight snapshot SEMUA kunci preset sebelum menulis apa
            // pun: satu asal tak terbaca = preset batal utuh, bukan
            // setengah jalan dengan snapshot teracuni.
            val presetKeys = ANIM_KEYS + LOW_POWER_KEY + LOW_POWER_STICKY_KEY +
                if (Build.VERSION.SDK_INT >= MIN_API_ADAPTIVE_BATTERY) {
                    listOf(ADAPTIVE_KEY)
                } else {
                    emptyList()
                }
            val preflightFailed = withContext(Dispatchers.IO) {
                snapshotKeys(context, presetKeys)
            }
            if (preflightFailed != null) {
                val result = listOf(snapshotFailedResult("Preset ${preset.label} (${preflightFailed.key})"))
                OptStore.addLog(context, "Preset ${preset.label} DIBATALKAN: snapshot ${preflightFailed.id} gagal")
                return@group result
            }
            val results = mutableListOf<TweakResult>()
            when (preset) {
                Preset.HEMAT -> {
                    results += setAnimationScale(context, "0.5")
                    results += setPowerSaver(context, true)
                    results += setAdaptiveBattery(context, true)
                }
                Preset.SEIMBANG -> {
                    results += setAnimationScale(context, "0.5")
                    results += setPowerSaver(context, false)
                    results += setAdaptiveBattery(context, true)
                }
                Preset.PERFORMA -> {
                    results += setAnimationScale(context, "0")
                    results += setPowerSaver(context, false)
                    results += setAdaptiveBattery(context, false)
                }
            }
            // Butir info (dilewati karena versi Android) berarti preset
            // tidak utuh diterapkan — labelnya jujur "(sebagian)".
            if (results.all { it.success && !it.info }) {
                OptStore.setPreset(context, preset.label)
            } else {
                OptStore.setPreset(context, preset.label + " (sebagian)")
            }
            OptStore.addLog(context, "Preset ${preset.label} diterapkan: ${results.count { it.success }}/${results.size} berhasil")
            if (results.any { it.success && !it.info }) {
                OptStore.setLastPresetKey(context, preset.name)
            }
            results
            }
        }

    // ---------- Pulihkan ----------

    private class RestoreAction(
        val name: String,
        val mutating: Boolean = true,
        val run: () -> TweakResult,
    )

    /**
     * Kembalikan kunci terlacak + kunci tersembunyi + item spesial ke
     * nilai snapshot asal. Kunci yang tadinya tidak ada dihapus lagi
     * (terverifikasi Absent). Snapshot TIDAK dihapus (bisa pulihkan
     * berulang). Cakupan dinyatakan eksplisit di hasil: profil per
     * aplikasi, pangkas cache, dan dexopt di luar cakupan tombol ini.
     * Kegagalan/putusnya Shizuku di tengah dilaporkan per butir —
     * tidak ada sukses palsu.
     */
    suspend fun restoreAll(context: Context): List<TweakResult> = ShizukuCtl.serialized {
        // Pulihkan bukan aksi baru di jurnal: entri lama sesudah ini
        // akan berkonflik jujur bila dicoba diurungkan.
        ChangeJournal.suppressed {
            withContext(Dispatchers.IO) { restoreAllLocked(context) }
        }
    }

    private fun restoreAllLocked(context: Context): List<TweakResult> {
        OptStore.snapshotNotice(context)?.takeIf { it.blocked }?.let { notice ->
            return listOf(
                TweakResult("Pulihkan Semua", false, notice.text),
            ) + restoreScopeInfo()
        }
        val snapJson = OptStore.readSnapshot(context)

        // Satu pemilik per kunci: entri kanonis menang; entri lama
        // hidden: hanya dipakai bila kanonis belum ada. Konflik nilai
        // dilaporkan, nilai lama tidak diterapkan diam-diam.
        val entries = linkedMapOf<String, String?>()
        val conflicts = mutableListOf<Triple<String, String?, String?>>()
        val allIds = snapJson.keys().asSequence().toList()
        for (id in allIds.filter { OptStore.canonicalSnapshotId(it) == it }) {
            entries[id] = if (snapJson.isNull(id)) null else snapJson.optString(id)
        }
        for (id in allIds.filter { OptStore.canonicalSnapshotId(it) != it }) {
            val canonical = OptStore.canonicalSnapshotId(id)
            val value = if (snapJson.isNull(id)) null else snapJson.optString(id)
            if (!entries.containsKey(canonical)) {
                entries[canonical] = value
            } else if (entries[canonical] != value) {
                conflicts += Triple(canonical, entries[canonical], value)
            }
        }

        val actions = mutableListOf<RestoreAction>()
        val skipped = mutableListOf<String>()

        for (tracked in ALL_TRACKED) {
            if (!entries.containsKey(tracked.id)) {
                skipped += tracked.id
                continue
            }
            val original = entries[tracked.id]
            actions += RestoreAction("Pulihkan ${tracked.key}") {
                when {
                    (tracked == DNS_MODE_KEY || tracked == DNS_HOST_KEY) &&
                        Build.VERSION.SDK_INT < MIN_API_PRIVATE_DNS ->
                        unsupportedResult(
                            "Pulihkan ${tracked.key}", "DNS Pribadi", MIN_API_PRIVATE_DNS,
                        )
                    tracked == ADAPTIVE_KEY &&
                        Build.VERSION.SDK_INT < MIN_API_ADAPTIVE_BATTERY ->
                        unsupportedResult(
                            "Pulihkan ${tracked.key}", "Baterai adaptif",
                            MIN_API_ADAPTIVE_BATTERY,
                        )
                    // Gerbang tran_* saat pulihkan: nilai asal non-null
                    // berarti kunci memang ada sejak awal, jadi menulis
                    // balik sah. Asal null + kunci kini tidak ada =
                    // tidak ada yang perlu dilakukan, jangan menyentuh
                    // kunci vendor di merek lain. Asal null + kunci kini
                    // ada = sisa tulisan aplikasi ini, hapus (bersih-
                    // bersih ke keadaan asal).
                    tracked in TRAN_KEYS && original == null &&
                        readSetting(tracked.namespace, tracked.key) is SettingRead.Absent ->
                        TweakResult(
                            "Pulihkan ${tracked.key}", true,
                            "Dilewati: kunci vendor tidak ada dan nilai asalnya memang " +
                                "tidak ada — tidak disentuh",
                            info = true,
                        )
                    tracked == LOW_POWER_KEY -> restoreLowPower(context, original)
                    tracked == DNS_MODE_KEY -> restoreDnsMode(context, original, entries)
                    else -> restoreSetting(
                        context, tracked.namespace, tracked.key, original,
                        "Pulihkan ${tracked.key}",
                    )
                }
            }
        }

        // Item non-settings (netpolicy & wm).
        if (entries.containsKey(SNAP_NETPOLICY)) {
            val original = entries[SNAP_NETPOLICY]
            actions += RestoreAction("Pulihkan penghemat data") {
                restoreNetpolicy(context, original)
            }
        } else {
            skipped += SNAP_NETPOLICY
        }
        if (entries.containsKey(SNAP_WM_DENSITY)) {
            val original = entries[SNAP_WM_DENSITY]
            actions += RestoreAction("Pulihkan kepadatan layar") {
                restoreWmDensity(context, original)
            }
        } else {
            skipped += SNAP_WM_DENSITY
        }
        if (entries.containsKey(SNAP_WM_SIZE)) {
            val original = entries[SNAP_WM_SIZE]
            actions += RestoreAction("Pulihkan ukuran layar") {
                restoreWmSize(context, original)
            }
        } else {
            skipped += SNAP_WM_SIZE
        }

        // Pembatasan per aplikasi (v1.0.0): data latar per aplikasi,
        // WAKE_LOCK, Game Mode, izin privasi kembali ke keadaan asal
        // tercatat. Aplikasi yang sudah tidak terpasang dilewati
        // berstatus info; yang kini terlindungi dan arah pulihnya
        // membatasi lagi dilewati berstatus gagal jujur.
        val (restrictions, restrictionsCorrupt) =
            id.optmobileku.data.RestrictionStore.loadAll(context)
        if (restrictionsCorrupt) {
            actions += RestoreAction("Pulihkan pembatasan per aplikasi", mutating = false) {
                TweakResult(
                    "Pulihkan pembatasan per aplikasi", false,
                    "Data keadaan asal pembatasan per aplikasi rusak/terkarantina — " +
                        "bagian ini tidak bisa dipulihkan otomatis",
                )
            }
        }
        for ((pkg, original) in restrictions.toSortedMap()) {
            if (original.isEmpty) continue
            actions += RestoreAction("Pulihkan pembatasan $pkg") {
                AppManager.restoreRestrictions(context, pkg, original)
            }
        }

        // Kunci tersembunyi / generik lain dari snapshot.
        val trackedIds = ALL_TRACKED.map { it.id }.toSet()
        for ((id, original) in entries.toSortedMap()) {
            if (id in trackedIds || id in SPECIAL_IDS) continue
            val slash = id.indexOf('/')
            val ns = if (slash > 0) id.substring(0, slash) else ""
            val key = if (slash > 0) id.substring(slash + 1) else ""
            if (!isValidSettingKey(ns, key)) {
                actions += RestoreAction("Pulihkan $id", mutating = false) {
                    TweakResult(
                        "Pulihkan $id", false,
                        "Entri snapshot tidak dikenal/tidak sah — dilewati, tidak dieksekusi",
                    )
                }
            } else if (HiddenScanner.isProtectedKey(key)) {
                // Denylist pagar Rahasia berlaku juga saat pulihkan:
                // entri kunci terlindungi (mis. dari berkas impor) tidak
                // pernah ditulis/dihapus dari aplikasi ini.
                actions += RestoreAction("Pulihkan $id", mutating = false) {
                    TweakResult(
                        "Pulihkan $id", false,
                        "Kunci terlindungi pagar Rahasia — dilewati, tidak dieksekusi",
                    )
                }
            } else if ((key.startsWith("tran_") || "_tran_" in key) && original == null) {
                // Kunci vendor dari snapshot tab Rahasia: asal tidak ada
                // dan kini pun tidak ada = dilewati, tidak disentuh.
                // Bila kini ada, restoreSetting menghapusnya kembali
                // ke keadaan asal (bersih-bersih tulisan aplikasi ini).
                actions += RestoreAction("Pulihkan (tersembunyi) $key") {
                    if (readSetting(ns, key) is SettingRead.Absent) {
                        TweakResult(
                            "Pulihkan (tersembunyi) $key", true,
                            "Dilewati: kunci vendor tidak ada dan nilai asalnya memang " +
                                "tidak ada — tidak disentuh",
                            info = true,
                        )
                    } else {
                        restoreSetting(context, ns, key, original, "Pulihkan (tersembunyi) $key")
                    }
                }
            } else {
                actions += RestoreAction("Pulihkan (tersembunyi) $key") {
                    restoreSetting(context, ns, key, original, "Pulihkan (tersembunyi) $key")
                }
            }
        }

        for ((canonical, applied, legacy) in conflicts) {
            actions += RestoreAction("Konflik snapshot lama $canonical", mutating = false) {
                TweakResult(
                    "Konflik snapshot lama $canonical", false,
                    "Dua catatan asal berbeda dari versi lama (kanonis: ${applied ?: "tidak ada"}; " +
                        "tab Rahasia lama: ${legacy ?: "tidak ada"}). Yang kanonis diterapkan; " +
                        "periksa nilai ini manual di Pengaturan bila hasil akhirnya tidak seperti asal.",
                )
            }
        }

        if (actions.none { it.mutating }) {
            return listOf(
                TweakResult(
                    "Pulihkan Semua", false,
                    "Tidak ada snapshot yang bisa dipulihkan — belum ada pengaturan yang diubah aplikasi ini",
                ),
            ) + restoreScopeInfo()
        }

        val results = mutableListOf<TweakResult>()
        for (action in actions) {
            if (action.mutating && !ShizukuCtl.isReady()) {
                // Shizuku mati/terputus: butir ini dan seterusnya tidak
                // dijalankan dan TIDAK mengaku sukses.
                results += TweakResult(
                    action.name, false,
                    "Tidak dijalankan — Shizuku belum siap/terputus di tengah Pulihkan Semua",
                )
                continue
            }
            results += runCatching { action.run() }.getOrElse {
                TweakResult(action.name, false, "Gagal tak terduga — tidak terverifikasi; rincian teknis ada di Log")
            }
        }

        if (skipped.isNotEmpty()) {
            results += TweakResult(
                "Dilewati (tanpa snapshot)", true,
                "Belum pernah diubah aplikasi ini, tidak disentuh: ${skipped.joinToString(", ")}",
                info = true,
            )
        }
        results += restoreScopeInfo()

        val mutatingResults = results.filter { !it.info }
        if (mutatingResults.isNotEmpty() && mutatingResults.all { it.success }) {
            OptStore.setPreset(context, "Belum ada (sudah dipulihkan)")
        } else if (mutatingResults.any { it.success }) {
            OptStore.setPreset(context, "Sebagian dipulihkan")
        }
        OptStore.addLog(
            context,
            "Pulihkan Semua: ${mutatingResults.count { it.success }}/${mutatingResults.size} butir kembali ke asal",
        )
        return results
    }

    /** Cakupan Pulihkan Semua, dinyatakan eksplisit di setiap hasil. */
    private fun restoreScopeInfo(): List<TweakResult> = listOf(
        TweakResult(
            "Cakupan Pulihkan Semua", true,
            "Yang dipulihkan: pengaturan terlacak (animasi, baterai, DNS Pribadi, pemindaian Wi-Fi, " +
                "font, refresh, kenyamanan layar & notifikasi, kunci tersembunyi), penghemat data " +
                "(netpolicy global + per aplikasi), WAKE_LOCK, Game Mode, izin privasi, dan wm " +
                "kepadatan/ukuran layar — hanya yang nilai asalnya tercatat. Di luar cakupan tombol ini: " +
                "profil per aplikasi (batasan latar/Doze/data latar — lepas lewat tab Aplikasi), " +
                "pangkas/bersihkan cache dan optimasi ART/dexopt (tidak bisa dibatalkan), serta " +
                "aplikasi yang dibekukan/dinonaktifkan/dicopot (pulihkan lewat tab Aplikasi " +
                "atau Urungkan di tab Log).",
            info = true,
        ),
    )

    /**
     * Pulihkan satu kunci setting ke [original] (null = hapus),
     * terverifikasi. Nilai snapshot divalidasi ULANG dengan pagar yang
     * sama seperti jalur tulis biasa, apa pun sumber snapshotnya
     * (lokal, impor berkas, atau suntingan manual): kunci terlindungi
     * tidak pernah disentuh, kunci dikenal wajib dalam rentang wajar,
     * saklar 0/1 tetap 0/1, hostname/mode DNS sah, kunci vendor merek
     * lain tidak diciptakan, dan nilai generik hanya angka/boolean
     * dalam batas ekstrem yang sama dengan tab Rahasia.
     */
    private fun restoreSetting(
        context: Context,
        namespace: String,
        key: String,
        original: String?,
        displayName: String,
    ): TweakResult {
        if (!isValidSettingKey(namespace, key)) {
            return TweakResult(displayName, false, "Namespace/kunci tidak sah — tidak dieksekusi")
        }
        if (HiddenScanner.isProtectedKey(key)) {
            return TweakResult(
                displayName, false,
                "Kunci terlindungi pagar Rahasia — dilewati, tidak dieksekusi",
            )
        }
        if (original != null && (original.length > 512 ||
                original.any { it.isISOControl() })
        ) {
            return TweakResult(
                displayName, false,
                "Nilai asal terlalu panjang/mengandung karakter kontrol — tidak dieksekusi",
            )
        }
        if (namespace == "global" && key == "private_dns_specifier" &&
            original != null && !isValidDnsHostname(original)
        ) {
            return TweakResult(
                displayName, false,
                "Hostname asal di snapshot tidak sah ('$original') — tidak diterapkan agar internet tidak putus",
            )
        }
        if (namespace == "global" && key == "private_dns_mode" &&
            original != null && original !in DNS_MODES
        ) {
            return TweakResult(
                displayName, false,
                "Mode DNS asal di snapshot tidak dikenal ('$original') — tidak diterapkan",
            )
        }
        val isDnsKey = namespace == "global" &&
            key in setOf("private_dns_specifier", "private_dns_mode")
        if (original != null && !isDnsKey) {
            // Pagar rentang/tipe tab Rahasia, dinilai terhadap nilai
            // yang terbaca sekarang (tipe/saklar tidak boleh berubah
            // diam-diam lewat snapshot). needsExtraConfirm di sini
            // bukan penolakan: kunci tak dikenal memang hanya masuk
            // snapshot lewat konfirmasi ekstra tab Rahasia atau
            // pratinjau impor yang menyebut kunci+nilai ini; yang
            // ditolak keras adalah nilai di luar pagar (allowed=false).
            val current = when (val read = readSetting(namespace, key)) {
                is SettingRead.Present -> read.value
                else -> null
            }
            val verdict = HiddenScanner.validateValue(key, current, original)
            if (!verdict.allowed) {
                return TweakResult(
                    displayName, false,
                    "Nilai asal di snapshot ditolak pagar nilai: ${verdict.reason} " +
                        "Tidak ada yang ditulis untuk kunci ini.",
                )
            }
            // Kunci vendor merek lain yang kini tidak ada tidak
            // diciptakan kembali dari snapshot (mis. hasil impor dari
            // HP merek lain).
            val vendor = HiddenScanner.vendorGroupOfKey(key)
            if (vendor != null && vendor.first != HiddenScanner.deviceVendorGroup() &&
                readSetting(namespace, key) is SettingRead.Absent
            ) {
                return TweakResult(
                    displayName, true,
                    "Dilewati: kunci vendor ${vendor.second} tidak ada di HP ini " +
                        "dan tidak diciptakan dari snapshot.",
                    info = true,
                )
            }
        }
        val cmd = if (original == null) {
            shellArgv("settings", "--user", "0", "delete", namespace, key)
        } else {
            shellArgv("settings", "--user", "0", "put", namespace, key, original)
        } ?: return TweakResult(displayName, false, "Shizuku terputus — tidak terverifikasi")
        if (!cmd.ok) {
            return TweakResult(displayName, false, "Perintah ditolak HP (exit ${cmd.exitCode})")
        }
        return when (val back = readSetting(namespace, key)) {
            SettingRead.Absent -> if (original == null) {
                TweakResult(displayName, true, "Kembali tidak ada (asal) ✓")
            } else {
                TweakResult(displayName, false, "Gagal — terbaca balik tidak ada")
            }
            is SettingRead.Present -> if (original != null && valuesEqual(original, back.value)) {
                TweakResult(displayName, true, "Kembali ke asal ($original) ✓")
            } else {
                TweakResult(displayName, false, "Gagal — terbaca balik ${back.value}")
            }
            is SettingRead.Failed ->
                TweakResult(displayName, false, "Baca-balik gagal (${back.reason}) — tidak terverifikasi")
        }
    }

    private fun restoreLowPower(context: Context, original: String?): TweakResult {
        val name = "Pulihkan penghemat baterai"
        if (original != null && original != "0" && original != "1") {
            return TweakResult(name, false, "Nilai asal low_power tidak sah ('$original') — tidak dieksekusi")
        }
        val on = original == "1"
        val r = shellArgv("cmd", "power", "set-mode", if (on) "1" else "0")
            ?: return TweakResult(name, false, "Shizuku terputus — tidak terverifikasi")
        if (!r.ok) return TweakResult(name, false, "Perintah ditolak HP (exit ${r.exitCode})")
        if (original == null) {
            // Asal memang tidak ada kunci: sesudah set-mode 0, hapus
            // kuncinya agar keadaan persis seperti semula.
            val del = shellArgv("settings", "--user", "0", "delete", "global", "low_power")
                ?: return TweakResult(name, false, "Shizuku terputus saat menghapus low_power")
            if (!del.ok) return TweakResult(name, false, "Hapus low_power ditolak (exit ${del.exitCode})")
            return when (val back = readSetting("global", "low_power")) {
                SettingRead.Absent -> TweakResult(name, true, "Kembali tidak ada (asal), penghemat mati ✓")
                is SettingRead.Present ->
                    TweakResult(name, false, "Penghemat mati tapi low_power masih terbaca ${back.value}")
                is SettingRead.Failed ->
                    TweakResult(name, false, "Baca-balik gagal (${back.reason}) — tidak terverifikasi")
            }
        }
        return when (val back = readSetting("global", "low_power")) {
            is SettingRead.Present -> if (valuesEqual(original, back.value)) {
                TweakResult(name, true, "Kembali ke asal (${back.value}) ✓")
            } else {
                TweakResult(name, false, "Gagal — terbaca balik ${back.value}")
            }
            SettingRead.Absent -> TweakResult(name, false, "Gagal — low_power terbaca tidak ada")
            is SettingRead.Failed ->
                TweakResult(name, false, "Baca-balik gagal (${back.reason}) — tidak terverifikasi")
        }
    }

    private fun restoreDnsMode(
        context: Context,
        original: String?,
        entries: Map<String, String?>,
    ): TweakResult {
        val name = "Pulihkan private_dns_mode"
        if (original != null && original !in DNS_MODES) {
            return TweakResult(name, false, "Mode DNS asal tidak dikenal ('$original') — tidak diterapkan")
        }
        if (original == "hostname") {
            // Host sudah dipulihkan sebelum mode (urutan ALL_TRACKED).
            // Mode strict hanya boleh kembali bila host efektif sah;
            // kalau tidak, jatuh ke Otomatis agar internet tidak putus.
            val effectiveHost = if (entries.containsKey(DNS_HOST_KEY.id)) {
                entries[DNS_HOST_KEY.id]
            } else {
                readSettingRaw("global", "private_dns_specifier")
            }
            if (effectiveHost == null || !isValidDnsHostname(effectiveHost)) {
                val fallback = restoreSetting(context, "global", "private_dns_mode", "opportunistic", name)
                return TweakResult(
                    name, false,
                    "Mode asal Hostname tidak diterapkan karena hostname asal tidak ada/tidak sah; " +
                        "mode diatur ke Otomatis agar internet tidak putus" +
                        if (fallback.success) " ✓" else " (fallback pun gagal: ${fallback.detail})",
                )
            }
        }
        return restoreSetting(context, "global", "private_dns_mode", original, name)
    }

    private fun restoreNetpolicy(context: Context, original: String?): TweakResult {
        val name = "Pulihkan penghemat data"
        if (original != "true" && original != "false") {
            return TweakResult(name, false, "Snapshot netpolicy tidak sah ('$original') — tidak dieksekusi")
        }
        val on = original == "true"
        val r = shellArgv("cmd", "netpolicy", "set", "restrict-background", on.toString())
            ?: return TweakResult(name, false, "Shizuku terputus — tidak terverifikasi")
        if (!r.ok) return TweakResult(name, false, "Perintah ditolak HP (exit ${r.exitCode})")
        val back = readRestrictBackground()
        return if (back == on) {
            TweakResult(name, true, "Kembali ke asal (${if (on) "Aktif" else "Mati"}) ✓")
        } else {
            TweakResult(
                name, false,
                "Baca-balik ${back?.toString() ?: "tidak tersedia"} — tidak terverifikasi",
            )
        }
    }

    private fun restoreWmDensity(context: Context, original: String?): TweakResult {
        val name = "Pulihkan kepadatan layar"
        if (original != null && !Regex("^\\d{2,4}$").matches(original)) {
            return TweakResult(name, false, "Snapshot density tidak sah ('$original') — tidak dieksekusi")
        }
        // Nilai asal ekstrem (mis. dari berkas impor HP lain) tidak
        // diterapkan buta: di luar 75–125% fisik bisa membuat UI
        // tidak terbaca termasuk tombol pulihnya sendiri.
        if (original != null) {
            val physical = readWmDensityState().physical?.toIntOrNull()
            val target = original.toIntOrNull()
            if (physical != null && target != null &&
                (target < physical * 75 / 100 || target > physical * 125 / 100)
            ) {
                return TweakResult(
                    name, false,
                    "Snapshot density $original dpi di luar jepitan aman 75–125% " +
                        "dari fisik $physical dpi — tidak diterapkan. " +
                        "Atur manual di seksi wm bila memang mau.",
                )
            }
        }
        val r = if (original == null) {
            shellArgv("wm", "density", "reset")
        } else {
            shellArgv("wm", "density", original)
        } ?: return TweakResult(name, false, "Shizuku terputus — tidak terverifikasi")
        if (!r.ok) return TweakResult(name, false, "Perintah ditolak HP (exit ${r.exitCode})")
        val read = readWmDensityState()
        return if (read.readable && read.override == original) {
            TweakResult(name, true, "Kembali ke asal (${original ?: "bawaan"}) ✓")
        } else {
            TweakResult(
                name, false,
                "Terverifikasi: override=${read.override ?: "tidak ada"}" +
                    if (read.readable) "" else " (bacaan wm gagal)",
            )
        }
    }

    private fun restoreWmSize(context: Context, original: String?): TweakResult {
        val name = "Pulihkan ukuran layar"
        if (original != null && !Regex("^\\d{3,5}x\\d{3,5}$").matches(original)) {
            return TweakResult(name, false, "Snapshot size tidak sah ('$original') — tidak dieksekusi")
        }
        if (original != null) {
            val phys = readWmSizeState().physical?.split("x")
                ?.map { it.trim().toIntOrNull() }
            val tgt = original.split("x").map { it.trim().toIntOrNull() }
            if (phys != null && phys.size == 2 && tgt.size == 2 &&
                phys.all { it != null } && tgt.all { it != null }
            ) {
                val tooSmall = tgt[0]!! < phys[0]!! * 70 / 100 ||
                    tgt[1]!! < phys[1]!! * 70 / 100
                val tooBig = tgt[0]!! > phys[0]!! * 110 / 100 ||
                    tgt[1]!! > phys[1]!! * 110 / 100
                if (tooSmall || tooBig) {
                    return TweakResult(
                        name, false,
                        "Snapshot ukuran $original di luar jepitan aman 70–110% " +
                            "dari fisik ${phys[0]}x${phys[1]} — tidak diterapkan. " +
                            "Atur manual di seksi wm bila memang mau.",
                    )
                }
            }
        }
        val r = if (original == null) {
            shellArgv("wm", "size", "reset")
        } else {
            shellArgv("wm", "size", original)
        } ?: return TweakResult(name, false, "Shizuku terputus — tidak terverifikasi")
        if (!r.ok) return TweakResult(name, false, "Perintah ditolak HP (exit ${r.exitCode})")
        val read = readWmSizeState()
        return if (read.readable && read.override == original) {
            TweakResult(name, true, "Kembali ke asal (${original ?: "bawaan"}) ✓")
        } else {
            TweakResult(
                name, false,
                "Terverifikasi: override=${read.override ?: "tidak ada"}" +
                    if (read.readable) "" else " (bacaan wm gagal)",
            )
        }
    }

    // ================= v0.3 — Jaringan & Tampilan =================

    data class NetDisplayState(
        val dnsMode: String?,
        val dnsHost: String?,
        val restrictBackground: Boolean?,
        val wifiScanAlways: Boolean?,
        val fontScale: String?,
        val peakHz: String?,
        val minHz: String?,
        val tranRefreshMode: String?,
        val isTranssion: Boolean,
        val densityPhysical: String?,
        val densityOverride: String?,
        val sizePhysical: String?,
        val sizeOverride: String?,
    )

    suspend fun readNetDisplayState(): NetDisplayState = withContext(Dispatchers.IO) {
        val density = readWmDensityState()
        val size = readWmSizeState()
        NetDisplayState(
            dnsMode = readSettingRaw("global", "private_dns_mode"),
            dnsHost = readSettingRaw("global", "private_dns_specifier"),
            restrictBackground = readRestrictBackground(),
            wifiScanAlways = readSettingRaw("global", "wifi_scan_always_enabled")?.let { it == "1" },
            fontScale = readSettingRaw("system", "font_scale"),
            peakHz = readSettingRaw("system", "peak_refresh_rate"),
            minHz = readSettingRaw("system", "min_refresh_rate"),
            tranRefreshMode = readSettingRaw("system", "tran_refresh_mode"),
            isTranssion = isTranssionDevice(),
            densityPhysical = density.physical,
            densityOverride = density.override,
            sizePhysical = size.physical,
            sizeOverride = size.override,
        )
    }

    /**
     * Baca status penghemat data global. Null = tidak terbaca di HP ini
     * (bukan berarti OFF). Parser ketat: hanya format status global yang
     * dikenal, bukan baris kebijakan per-UID dari dumpsys.
     */
    fun readRestrictBackground(): Boolean? {
        shellArgv("cmd", "netpolicy", "get", "restrict-background")
            ?.takeIf { it.ok }?.output?.let { out ->
                parseRestrictBackground(out)?.let { return it }
            }
        val dump = shellArgv(
            "dumpsys", "netpolicy",
            timeoutMs = ShizukuCtl.TIMEOUT_LONG_MS,
        )?.takeIf { it.ok }?.output ?: return null
        return parseRestrictBackground(dump)
    }

    private fun parseRestrictBackground(text: String): Boolean? {
        val trimmed = text.trim().lowercase()
        when (trimmed) {
            "true", "enabled" -> return true
            "false", "disabled" -> return false
        }
        val match = Regex(
            "restrict[\\s_-]*background[^:\\n]*:\\s*(true|false|enabled|disabled)",
            RegexOption.IGNORE_CASE,
        ).find(text) ?: return null
        return when (match.groupValues[1].lowercase()) {
            "true", "enabled" -> true
            else -> false
        }
    }

    suspend fun setPrivateDnsMode(context: Context, mode: String, label: String): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < MIN_API_PRIVATE_DNS) {
                    return@withContext unsupportedResult(
                        "DNS Pribadi mode $label", "DNS Pribadi", MIN_API_PRIVATE_DNS,
                    )
                }
                if (mode !in DNS_MODES) {
                    return@withContext TweakResult(
                        "DNS Pribadi mode $label", false, "Mode DNS tidak dikenal: '$mode'",
                    )
                }
                if (mode == "hostname") {
                    // Mode strict tanpa hostname sah = internet tampak
                    // mati. Cegah sebelum menulis apa pun.
                    val host = readSetting("global", "private_dns_specifier")
                    val valid = host is SettingRead.Present && isValidDnsHostname(host.value)
                    if (!valid) {
                        return@withContext TweakResult(
                            "DNS Pribadi mode Hostname", false,
                            "Dibatalkan: belum ada hostname DNS yang sah tersimpan. " +
                                "Isi hostname dulu lalu Terapkan Hostname DNS — mode Hostname " +
                                "tanpa hostname membuat internet tampak mati.",
                        )
                    }
                }
                writeSettingVerified(context, DNS_MODE_KEY, mode, "DNS Pribadi mode $label")
            }
        }

    suspend fun setPrivateDnsHost(context: Context, host: String): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, "DNS Pribadi hostname") {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < MIN_API_PRIVATE_DNS) {
                    return@withContext listOf(
                        unsupportedResult(
                            "DNS Pribadi host", "DNS Pribadi", MIN_API_PRIVATE_DNS,
                        ),
                    )
                }
                val clean = normalizeDnsHostname(host)
                    ?: return@withContext listOf(
                        TweakResult(
                            "DNS Pribadi host", false,
                            "Hostname tidak sah: '${host.trim()}'. Pakai nama host saja " +
                                "(mis. dns.contoh.com) tanpa spasi, port, path, atau karakter shell. " +
                                "Tidak ada yang diubah.",
                        ),
                    )
                // Host+mode satu unit: snapshot keduanya dulu, catat
                // keadaan sebelum aksi untuk rollback bila mode gagal.
                snapshotKeys(context, listOf(DNS_HOST_KEY, DNS_MODE_KEY))?.let {
                    return@withContext listOf(snapshotFailedResult("DNS Pribadi (${it.key})"))
                }
                val hostBefore = readSetting("global", "private_dns_specifier")
                val modeBefore = readSetting("global", "private_dns_mode")
                if (hostBefore is SettingRead.Failed || modeBefore is SettingRead.Failed) {
                    return@withContext listOf(
                        TweakResult(
                            "DNS Pribadi host", false,
                            "Dibatalkan: keadaan DNS saat ini tidak terbaca — tidak ada yang diubah",
                        ),
                    )
                }
                val hostResult = writeSettingVerified(context, DNS_HOST_KEY, clean, "DNS Pribadi host")
                if (!hostResult.success) return@withContext listOf(hostResult)
                val modeResult = writeSettingVerified(
                    context, DNS_MODE_KEY, "hostname", "DNS Pribadi mode Hostname",
                )
                if (modeResult.success) {
                    return@withContext listOf(
                        hostResult,
                        modeResult.copy(
                            detail = modeResult.detail +
                                " — bila hostname ini salah/tidak mendukung DNS-over-TLS, internet " +
                                "tampak mati; pulihkan dari sini atau Pengaturan > DNS Pribadi",
                        ),
                    )
                }
                // Rollback host ke sebelum aksi agar tidak tertinggal
                // host baru dengan mode lama yang membingungkan.
                val rollback = when (hostBefore) {
                    is SettingRead.Present ->
                        restoreSetting(context, "global", "private_dns_specifier", hostBefore.value, "Rollback host DNS")
                    SettingRead.Absent ->
                        restoreSetting(context, "global", "private_dns_specifier", null, "Rollback host DNS")
                    is SettingRead.Failed ->
                        TweakResult("Rollback host DNS", false, "Keadaan awal tidak terbaca")
                }
                listOf(hostResult, modeResult, rollback)
            }
            }
        }

    suspend fun setWifiScanAlways(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                writeSettingVerified(
                    context, WIFI_SCAN_KEY, if (on) "1" else "0",
                    "Pemindaian Wi-Fi selalu aktif ${if (on) "Aktif" else "Mati"}",
                )
            }
        }

    suspend fun setRestrictBackground(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                // Snapshot wajib sebelum ubah: status awal tak terbaca
                // dan belum ada snapshot = batal, jangan terapkan buta.
                when (OptStore.snapshotLookup(context, SNAP_NETPOLICY)) {
                    is OptStore.SnapshotLookup.Unavailable ->
                        return@withContext snapshotFailedResult("Penghemat data")
                    is OptStore.SnapshotLookup.Present -> Unit
                    OptStore.SnapshotLookup.Missing -> {
                        val before = readRestrictBackground()
                            ?: return@withContext TweakResult(
                                "Penghemat data", false,
                                "Dibatalkan: status awal penghemat data tidak terbaca di HP ini, " +
                                    "jadi tidak bisa disnapshot untuk dipulihkan — tidak ada yang diubah",
                            )
                        if (OptStore.snapshotOnce(context, SNAP_NETPOLICY, before.toString()) ==
                            OptStore.SnapshotWrite.FAILED
                        ) {
                            return@withContext snapshotFailedResult("Penghemat data")
                        }
                    }
                }
                val beforeValue = readRestrictBackground()
                val r = shellArgv("cmd", "netpolicy", "set", "restrict-background", on.toString())
                    ?: return@withContext TweakResult("Penghemat data", false, "Shizuku belum siap/terputus")
                if (!r.ok) {
                    return@withContext TweakResult(
                        "Penghemat data", false, "Perintah ditolak HP (exit ${r.exitCode})",
                    )
                }
                when (val back = readRestrictBackground()) {
                    on -> {
                        OptStore.addLog(context, "Penghemat data → ${if (on) "Aktif" else "Mati"} ✓ terverifikasi")
                        ChangeJournal.record(
                            context, FeatureLogic.JournalKind.NETPOLICY_GLOBAL,
                            "Penghemat data ${if (on) "Aktif" else "Mati"}",
                            SNAP_NETPOLICY,
                            beforeValue?.toString(), beforeValue != null, on.toString(),
                        )
                        TweakResult("Penghemat data", true, "Diterapkan ✓ (terbaca balik)")
                    }
                    null -> {
                        OptStore.addLog(context, "Penghemat data → ${if (on) "Aktif" else "Mati"} terkirim, verifikasi tidak tersedia")
                        TweakResult(
                            "Penghemat data", false,
                            "Perintah terkirim tapi status tidak bisa dibaca balik di HP ini — " +
                                "belum terverifikasi, cek di Pengaturan > Jaringan",
                        )
                    }
                    else -> {
                        OptStore.addLog(context, "Penghemat data → ${if (on) "Aktif" else "Mati"} DITOLAK (terbaca balik $back)")
                        TweakResult("Penghemat data", false, "Hasil verifikasi tidak cocok: $back")
                    }
                }
            }
        }

    suspend fun setFontScale(context: Context, scale: String): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                val parsed = scale.toFloatOrNull()
                if (parsed == null || parsed < 0.85f || parsed > 1.3f) {
                    return@withContext TweakResult(
                        "Skala font", false, "Nilai skala font di luar rentang aman 0.85–1.3: '$scale'",
                    )
                }
                writeSettingVerified(context, FONT_SCALE_KEY, scale, "Skala font $scale")
            }
        }

    /**
     * Refresh rate EKSPERIMENTAL (v0.3.1): tulis jalur generik AOSP
     * (peak format desimal, mis. "120.0") dan — HANYA di perangkat
     * Transsion / bila kuncinya sudah ada — jalur vendor tran_*
     * bernilai Hz bulat. Di merek lain tran_* dilewati dan dilaporkan
     * dilewati (bukan sukses palsu). Hasil per kunci dilaporkan apa
     * adanya lewat read-back.
     */
    suspend fun setPeakRefreshRate(context: Context, hz: String): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, "Refresh rate ${hz}Hz") {
            withContext(Dispatchers.IO) {
                val parsed = hz.toIntOrNull()
                if (parsed == null || parsed !in 30..240) {
                    return@withContext listOf(
                        TweakResult("Refresh rate", false, "Nilai Hz tidak sah: '$hz'"),
                    )
                }
                val (tranAllowed, tranReason) = tranGate()
                val keysToSnapshot =
                    if (tranAllowed) listOf(PEAK_HZ_KEY) + TRAN_KEYS else listOf(PEAK_HZ_KEY)
                snapshotKeys(context, keysToSnapshot)?.let {
                    return@withContext listOf(snapshotFailedResult("Refresh rate (${it.key})"))
                }
                val results = mutableListOf<TweakResult>()
                results += writeSettingVerified(context, PEAK_HZ_KEY, "$hz.0", "Refresh rate puncak (generik) ${hz}Hz")
                if (tranAllowed) {
                    for (key in TRAN_KEYS) {
                        results += writeSettingVerified(context, key, hz, "Refresh rate XOS ${key.key}")
                    }
                } else {
                    OptStore.addLog(context, "Refresh rate vendor tran_* DILEWATI: $tranReason")
                    results += tranSkippedResult(tranReason)
                }
                results
            }
            }
        }

    /**
     * Lepas kunci refresh kembali ke bawaan. tran_* hanya disentuh
     * bila gerbang vendor lolos (Transsion / kunci sudah ada — mis.
     * sisa tulisan versi lama di merek lain tetap bisa dibersihkan);
     * selain itu dilewati dan dilaporkan dilewati.
     */
    suspend fun clearPeakRefreshRate(context: Context): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, "Lepas kunci refresh rate") {
            withContext(Dispatchers.IO) {
                val (tranAllowed, tranReason) = tranGate()
                val results = mutableListOf<TweakResult>()
                results += deleteSettingVerified(context, PEAK_HZ_KEY, "Lepas ${PEAK_HZ_KEY.key}")
                if (tranAllowed) {
                    for (key in TRAN_KEYS) {
                        results += deleteSettingVerified(context, key, "Lepas ${key.key}")
                    }
                } else {
                    results += tranSkippedResult(tranReason)
                }
                results
            }
            }
        }

    /**
     * Diagnosis refresh rate: tulis semua kunci settings yang mengandung
     * "refresh"/"tran_"/"preferred" dari ketiga namespace + baris
     * dumpsys display soal refresh/preferred/mode aktif ke Log aplikasi.
     * Pipeline dumpsys adalah perintah konstan tanpa interpolasi nilai.
     */
    suspend fun diagnoseRefreshRate(context: Context): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val sb = StringBuilder("=== Diagnosis refresh rate ===")
        for (ns in listOf("system", "secure", "global")) {
            val r = shellArgv("settings", "--user", "0", "list", ns, timeoutMs = ShizukuCtl.TIMEOUT_LONG_MS)
            val out = r?.takeIf { it.ok }?.output.orEmpty()
            val hits = out.lines().filter { line ->
                val low = line.lowercase()
                ("refresh" in low || "tran_" in low || "preferred" in low) && line.isNotBlank()
            }
            sb.append("\n-- $ns (${hits.size} kunci) --")
            if (r == null || !r.ok) sb.append("\n(gagal membaca namespace ini)")
            if (r?.truncated == true) sb.append("\n(output terpotong di batas service; daftar mungkin tidak lengkap)")
            if (hits.isEmpty()) sb.append("\n(tidak ada)")
            hits.forEach { sb.append("\n$it") }
        }
        val disp = ShizukuCtl.execBlocking(
            "dumpsys display | grep -iE 'refresh|preferred|baseMode|activeMode|desiredDisplay' | head -40",
            ShizukuCtl.TIMEOUT_LONG_MS,
        )?.takeIf { it.ok }?.output.orEmpty()
        sb.append("\n-- dumpsys display (refresh/preferred/mode) --")
        if (disp.isBlank()) {
            // Format dumpsys beda antar OEM: kosong di sini berarti
            // pola tidak dikenali, BUKAN refresh tidak ada.
            sb.append(
                "\n(format dumpsys display di HP ini tidak dikenali pola diagnosis — " +
                    "bukan bukti refresh tidak ada; sumber: dumpsys display, " +
                    "kepercayaan: rendah untuk merek ini)",
            )
        } else {
            sb.append("\n").append(disp.trim())
        }
        OptStore.addLog(context, sb.toString())
        TweakResult(
            "Diagnosis refresh rate", true,
            "Ditulis ke tab Log ✓ — buka tab Log, Salin Log, kirim ke Qandy bila refresh masih ditolak",
        )
    } }

    /** Paksa refresh tetap: min = peak. Matikan = hapus kunci min. */
    suspend fun setForceConstantRefresh(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                if (!on) {
                    return@withContext deleteSettingVerified(
                        context, MIN_HZ_KEY, "Paksa refresh tetap",
                    ).let {
                        if (it.success) it.copy(detail = "Dimatikan ✓") else it
                    }
                }
                if (!snapshotKey(context, MIN_HZ_KEY)) {
                    return@withContext snapshotFailedResult("Paksa refresh tetap")
                }
                val peak = readSetting("system", "peak_refresh_rate")
                if (peak !is SettingRead.Present) {
                    return@withContext TweakResult(
                        "Paksa refresh tetap", false,
                        "Atur dulu refresh rate puncak di atas — nilai min diambil darinya",
                    )
                }
                writeSettingVerified(context, MIN_HZ_KEY, peak.value, "Refresh rate minimum ${peak.value} Hz")
            }
        }

    // ---------- wm density / size ----------

    /** Bacaan wm: [readable] false = gagal baca (bukan "tidak ada override"). */
    data class WmRead(val physical: String?, val override: String?, val readable: Boolean)

    fun readWmDensityState(): WmRead = readWmState("density", "Physical density:", "Override density:")
    fun readWmSizeState(): WmRead = readWmState("size", "Physical size:", "Override size:")

    private fun readWmState(kind: String, physicalPrefix: String, overridePrefix: String): WmRead {
        val r = shellArgv("wm", kind) ?: return WmRead(null, null, readable = false)
        if (!r.ok) return WmRead(null, null, readable = false)
        var physical: String? = null
        var override: String? = null
        for (line in r.output.lines()) {
            val t = line.trim()
            if (t.startsWith(physicalPrefix)) physical = t.removePrefix(physicalPrefix).trim()
            if (t.startsWith(overridePrefix)) override = t.removePrefix(overridePrefix).trim()
        }
        // Tanpa baris fisik, bacaan tidak bisa dipercaya membedakan
        // "override tidak ada" dari "gagal baca".
        return WmRead(physical, override, readable = physical != null)
    }

    /** (physical, override) dari `wm density` — untuk tampilan saja. */
    fun readWmDensity(): Pair<String?, String?> =
        readWmDensityState().let { it.physical to it.override }

    /** (physical, override) dari `wm size` — untuk tampilan saja. */
    fun readWmSize(): Pair<String?, String?> =
        readWmSizeState().let { it.physical to it.override }

    private fun snapshotWm(context: Context, id: String, read: WmRead): Boolean {
        when (OptStore.snapshotLookup(context, id)) {
            is OptStore.SnapshotLookup.Present -> return true
            is OptStore.SnapshotLookup.Unavailable -> return false
            OptStore.SnapshotLookup.Missing -> Unit
        }
        if (!read.readable) return false
        return OptStore.snapshotOnce(context, id, read.override) != OptStore.SnapshotWrite.FAILED
    }

    suspend fun setWmDensity(context: Context, dpi: Int): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            if (dpi !in 100..1200) {
                return@withContext TweakResult(
                    "Kepadatan layar", false, "Nilai dpi di luar rentang aman 100–1200: $dpi",
                )
            }
            val before = readWmDensityState()
            // Jepitan relatif ke fisik perangkat ini: 75–125%. Di luar
            // itu UI bisa tidak terbaca/terketuk, termasuk tombol
            // Reset/Pulihkan itu sendiri.
            val physical = before.physical?.toIntOrNull()
            if (physical == null) {
                return@withContext TweakResult(
                    "Kepadatan layar", false,
                    "Dibatalkan: kepadatan fisik tidak terbaca, jadi jepitan aman " +
                        "tidak bisa dihitung — tidak ada yang diubah (dibatalkan demi keamanan)",
                )
            }
            if (dpi < physical * 75 / 100 || dpi > physical * 125 / 100) {
                return@withContext TweakResult(
                    "Kepadatan layar", false,
                    "Nilai $dpi dpi di luar jepitan aman 75–125% dari fisik " +
                        "$physical dpi (${physical * 75 / 100}–${physical * 125 / 100}) — ditolak",
                )
            }
            if (!snapshotWm(context, SNAP_WM_DENSITY, before)) {
                return@withContext snapshotFailedResult("Kepadatan layar")
            }
            val r = shellArgv("wm", "density", dpi.toString())
                ?: return@withContext TweakResult("Kepadatan layar", false, "Shizuku belum siap/terputus")
            val back = readWmDensityState()
            val ok = r.ok && back.readable && back.override == dpi.toString()
            OptStore.addLog(context, "Kepadatan layar → $dpi ${if (ok) "✓" else "DITOLAK (override=${back.override})"}")
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_DENSITY,
                    "Kepadatan layar $dpi dpi", SNAP_WM_DENSITY,
                    before.override, before.readable, dpi.toString(),
                )
            }
            TweakResult(
                "Kepadatan layar", ok,
                if (ok) "Diterapkan ✓ (override $dpi dpi)"
                else "Terverifikasi: override=${back.override ?: "tidak ada"}" +
                    if (back.readable) "" else " (bacaan wm gagal — belum terverifikasi)",
            )
        }
    }

    suspend fun resetWmDensity(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val beforeReset = readWmDensityState()
            if (!snapshotWm(context, SNAP_WM_DENSITY, beforeReset)) {
                return@withContext snapshotFailedResult("Kepadatan layar")
            }
            val r = shellArgv("wm", "density", "reset")
                ?: return@withContext TweakResult("Kepadatan layar", false, "Shizuku belum siap/terputus")
            val back = readWmDensityState()
            val ok = r.ok && back.readable && back.override == null
            OptStore.addLog(context, "Kepadatan layar direset ${if (ok) "✓" else "(override masih ${back.override})"}")
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_DENSITY,
                    "Kepadatan layar direset", SNAP_WM_DENSITY,
                    beforeReset.override, beforeReset.readable, null,
                )
            }
            TweakResult(
                "Kepadatan layar", ok,
                if (ok) "Kembali ke bawaan ✓"
                else "Override masih terbaca: ${back.override}" +
                    if (back.readable) "" else " (bacaan wm gagal — belum terverifikasi)",
            )
        }
    }

    suspend fun setWmSizePercent(context: Context, percent: Int): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            if (percent !in 70..100) {
                return@withContext TweakResult(
                    "Ukuran layar", false,
                    "Persen ukuran di luar rentang aman 70–100: $percent " +
                        "(di bawah 70% UI bisa tidak terketuk)",
                )
            }
            val before = readWmSizeState()
            if (!snapshotWm(context, SNAP_WM_SIZE, before)) {
                return@withContext snapshotFailedResult("Ukuran layar")
            }
            val parts = before.physical?.split("x")?.map { it.trim().toIntOrNull() }
            if (parts == null || parts.size != 2 || parts.any { it == null }) {
                return@withContext TweakResult("Ukuran layar", false, "Ukuran fisik layar tidak terbaca di HP ini")
            }
            val w = parts[0]!! * percent / 100
            val h = parts[1]!! * percent / 100
            val target = "${w}x${h}"
            val r = shellArgv("wm", "size", target)
                ?: return@withContext TweakResult("Ukuran layar", false, "Shizuku belum siap/terputus")
            val back = readWmSizeState()
            val ok = r.ok && back.readable && back.override == target
            OptStore.addLog(context, "Ukuran layar → $target ($percent%) ${if (ok) "✓" else "DITOLAK (override=${back.override})"}")
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_SIZE,
                    "Ukuran layar $target", SNAP_WM_SIZE,
                    before.override, before.readable, target,
                )
            }
            TweakResult(
                "Ukuran layar", ok,
                if (ok) "Diterapkan ✓ ($target)"
                else "Terverifikasi: override=${back.override ?: "tidak ada"}" +
                    if (back.readable) "" else " (bacaan wm gagal — belum terverifikasi)",
            )
        }
    }

    /**
     * Kembalikan wm density ke override sebelum aksi (null = bawaan).
     * Dipakai revert otomatis UI bila user tidak mengonfirmasi
     * tampilan baru dalam batas waktu. Jepitan aman yang sama dengan
     * Pulihkan berlaku; pemanggil boleh jatuh ke reset bila ditolak.
     */
    suspend fun revertWmDensity(context: Context, override: Int?): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                restoreWmDensity(context, override?.toString())
            }
        }

    /** Kembalikan wm size ke override sebelum aksi (null = bawaan). */
    suspend fun revertWmSize(context: Context, override: String?): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) { restoreWmSize(context, override) }
        }

    suspend fun resetWmSize(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val beforeReset = readWmSizeState()
            if (!snapshotWm(context, SNAP_WM_SIZE, beforeReset)) {
                return@withContext snapshotFailedResult("Ukuran layar")
            }
            val r = shellArgv("wm", "size", "reset")
                ?: return@withContext TweakResult("Ukuran layar", false, "Shizuku belum siap/terputus")
            val back = readWmSizeState()
            val ok = r.ok && back.readable && back.override == null
            OptStore.addLog(context, "Ukuran layar direset ${if (ok) "✓" else "(override masih ${back.override})"}")
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_SIZE,
                    "Ukuran layar direset", SNAP_WM_SIZE,
                    beforeReset.override, beforeReset.readable, null,
                )
            }
            TweakResult(
                "Ukuran layar", ok,
                if (ok) "Kembali ke bawaan ✓"
                else "Override masih terbaca: ${back.override}" +
                    if (back.readable) "" else " (bacaan wm gagal — belum terverifikasi)",
            )
        }
    }

    // ---------- Paket kenyamanan layar & notifikasi (v1.0.0) ----------

    data class ComfortState(
        val screenOffTimeout: String?,
        val stayOnWhilePlugged: Boolean?,
        val headsUpEnabled: Boolean?,
        val rotationEnabled: Boolean?,
        val adaptiveBrightness: Boolean?,
    )

    suspend fun readComfortState(): ComfortState = withContext(Dispatchers.IO) {
        fun boolOf(key: FeatureLogic.ComfortKey): Boolean? =
            readSettingRaw(key.namespace, key.key)?.let { it != "0" }
        ComfortState(
            screenOffTimeout = readSettingRaw(
                FeatureLogic.COMFORT_SCREEN_OFF.namespace,
                FeatureLogic.COMFORT_SCREEN_OFF.key,
            ),
            stayOnWhilePlugged = boolOf(FeatureLogic.COMFORT_STAY_ON),
            headsUpEnabled = boolOf(FeatureLogic.COMFORT_HEADS_UP),
            rotationEnabled = boolOf(FeatureLogic.COMFORT_ROTATION),
            adaptiveBrightness = boolOf(FeatureLogic.COMFORT_BRIGHTNESS_MODE),
        )
    }

    /**
     * Tulis satu kunci kenyamanan lewat jalur terlacak yang sama
     * (snapshot + read-back + jurnal + Pulihkan Semua). Nilai di luar
     * pagar rentang tab Rahasia ditolak sebelum perintah jalan.
     */
    suspend fun setComfortValue(
        context: Context,
        key: FeatureLogic.ComfortKey,
        value: String,
    ): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            if (key !in FeatureLogic.COMFORT_KEYS ||
                !FeatureLogic.comfortValueAllowed(key, value)
            ) {
                return@withContext TweakResult(
                    key.label, false,
                    "Nilai '$value' di luar rentang aman kunci ini — ditolak, tidak ada yang diubah",
                )
            }
            val tracked = TrackedKey(key.namespace, key.key)
            val display = when (key) {
                FeatureLogic.COMFORT_SCREEN_OFF ->
                    "Batas waktu layar ${FeatureLogic.screenOffLabel(value)}"
                FeatureLogic.COMFORT_STAY_ON ->
                    "Tetap menyala saat dicas ${if (value == "0") "Mati" else "Aktif"}"
                else -> "${key.label} ${if (value == "1") "Aktif" else "Mati"}"
            }
            writeSettingVerified(context, tracked, value, display)
        }
    }

    // ---------- Urungkan (dipakai ChangeJournal) ----------

    /** Tulis kembali satu kunci setting ke nilai sebelum aksi jurnal. */
    fun undoSetting(
        context: Context,
        namespace: String,
        key: String,
        before: String?,
        displayName: String,
    ): TweakResult {
        // Kunci DNS: urutan host sebelum mode dijaga pemanggil
        // kelompok (anak diurungkan terbalik: mode dulu baru host —
        // mode strict sesaat menunjuk host baru yang sah, aman).
        if (namespace == "global" && key == "private_dns_mode" && before == "hostname") {
            val host = readSettingRaw("global", "private_dns_specifier")
            if (host == null || !isValidDnsHostname(host)) {
                return TweakResult(
                    displayName, false,
                    "Mode Hostname tidak dikembalikan karena hostname saat ini " +
                        "tidak ada/tidak sah — internet bisa tampak mati. " +
                        "Atur hostname dulu di seksi Jaringan.",
                )
            }
        }
        return restoreSetting(context, namespace, key, before, displayName)
    }

    fun undoLowPower(context: Context, before: String?): TweakResult =
        restoreLowPower(context, before)

    fun undoNetpolicyGlobal(context: Context, before: String?): TweakResult =
        restoreNetpolicy(context, before)

    fun undoWmDensity(context: Context, before: String?): TweakResult =
        restoreWmDensity(context, before)

    fun undoWmSize(context: Context, before: String?): TweakResult =
        restoreWmSize(context, before)

    // ---------- Terapkan ulang sesudah restart (v1.0.0) ----------

    /**
     * Terapkan ulang preset terakhir + semua profil tersimpan sesudah
     * HP restart dan Shizuku hidup lagi. Hanya atas ketukan user
     * (tidak pernah diam-diam), snapshot asal tidak ditimpa
     * (snapshot-once), hasil per butir. Pengaturan sistem sebenarnya
     * tersimpan melewati restart; ini memastikan keadaan sesuai
     * catatan terakhir aplikasi, bukan mengklaim semuanya hilang.
     */
    suspend fun reapplyAfterBoot(context: Context): List<TweakResult> =
        ShizukuCtl.serialized {
            val results = mutableListOf<TweakResult>()
            val presetKey = OptStore.getLastPresetKey(context)
            val preset = Preset.entries.firstOrNull { it.name == presetKey }
            if (preset != null) {
                results += applyPreset(context, preset)
            } else {
                results += TweakResult(
                    "Preset terakhir", true,
                    "Belum ada preset tercatat untuk diterapkan ulang",
                    info = true,
                )
            }
            val profiles = OptStore.getAllAppProfiles(context)
            if (profiles.isNotEmpty()) {
                results += AppManager.applyAllProfiles(context)
            } else {
                results += TweakResult(
                    "Profil aplikasi", true,
                    "Belum ada profil aplikasi tersimpan",
                    info = true,
                )
            }
            OptStore.setBootPending(context, false)
            OptStore.addLog(
                context,
                "Terapkan ulang sesudah restart: " +
                    "${results.count { it.success && !it.info }}/" +
                    "${results.count { !it.info }} butir berhasil",
            )
            results
        }
}
