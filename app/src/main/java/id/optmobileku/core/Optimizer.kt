package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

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
            L10n.s(R.string.opt_dilewati_butuh_android_api_5866a1, feature, minApi - 19, minApi, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
            info = true,
        )

    /** Petunjuk versi untuk kegagalan perintah yang mungkin belum ada. */
    private fun versionHint(): String =
        if (Build.VERSION.SDK_INT < 29) {
            L10n.s(R.string.opt_hp_ini_android_sebagian_a42aa3, Build.VERSION.RELEASE)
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
        if (isTranssionDevice()) return true to L10n.s(R.string.opt_perangkat_transsion_6521b7)
        return when (readSetting(TRAN_MODE_KEY.namespace, TRAN_MODE_KEY.key)) {
            is SettingRead.Present -> true to L10n.s(R.string.opt_kunci_tran_refresh_mode_bca554)
            SettingRead.Absent -> false to
                L10n.s(R.string.opt_hp_ini_bukan_transsion_33feab)
            is SettingRead.Failed -> false to
                L10n.s(R.string.opt_keberadaan_kunci_tran_refresh_27b155)
        }
    }

    private fun tranSkippedResult(reason: String): TweakResult = TweakResult(
        L10n.s(R.string.opt_refresh_rate_vendor_tran_75962d), true,
        L10n.s(R.string.opt_dilewati_hanya_jalur_generik_b2ca93, reason),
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
            return SettingRead.Failed(L10n.s(R.string.opt_namespace_kunci_tidak_sah_e709bc, namespace, key))
        }
        val r = shellArgv("settings", "--user", "0", "get", namespace, key)
            ?: return SettingRead.Failed(L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
        if (!r.ok) return SettingRead.Failed(L10n.s(R.string.opt_settings_get_failed, r.exitCode))
        if (r.truncated) return SettingRead.Failed(L10n.s(R.string.opt_output_settings_get_terpotong_271aee))
        val v = r.output.trim()
        return when {
            v == "null" -> SettingRead.Absent
            v.isEmpty() -> SettingRead.Failed(L10n.s(R.string.opt_output_settings_get_kosong_f9bf9b))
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
        L10n.s(R.string.opt_dibatalkan_nilai_asal_tidak_df334b),
    )

    /** Tulis setting + snapshot + read-back. Mengembalikan hasil terverifikasi. */
    private fun writeSettingVerified(
        context: Context,
        tracked: TrackedKey,
        value: String,
        displayName: String,
    ): TweakResult {
        if (value.isEmpty() || value.any { it.isISOControl() }) {
            return TweakResult(displayName, false, L10n.s(R.string.opt_nilai_tidak_sah_ditolak_50124c))
        }
        if (tracked == DNS_HOST_KEY && !isValidDnsHostname(value)) {
            return TweakResult(displayName, false, L10n.s(R.string.opt_hostname_dns_tidak_sah_f0b155, value))
        }
        if (tracked == DNS_MODE_KEY && value !in DNS_MODES) {
            return TweakResult(displayName, false, L10n.s(R.string.opt_mode_dns_tidak_dikenal_a69252, value))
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
            ?: return TweakResult(displayName, false, L10n.s(R.string.opt_shizuku_belum_siap_terputus_94a798))
        if (!put.ok) {
            OptStore.addLog(context, L10n.s(R.string.opt_gagal_ditulis_exit_6ea43d, displayName, put.exitCode))
            return TweakResult(displayName, false, L10n.s(R.string.scan_perintah_ditolak_hp_exit_41cd48, put.exitCode))
        }
        return when (val back = readSetting(tracked.namespace, tracked.key)) {
            is SettingRead.Present -> if (valuesEqual(value, back.value)) {
                OptStore.addLog(context, L10n.s(R.string.opt_terverifikasi_56fc56, displayName, value))
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.SETTING, displayName,
                    tracked.id, beforeValue, beforeKnown, back.value,
                )
                TweakResult(displayName, true, L10n.s(R.string.opt_diterapkan_terbaca_balik_a0a122, back.value))
            } else {
                OptStore.addLog(context, L10n.s(R.string.opt_ditolak_terbaca_balik_972d77, displayName, value, back.value))
                TweakResult(displayName, false, L10n.s(R.string.opt_hp_mengabaikan_terbaca_balik_f45cad, back.value))
            }
            SettingRead.Absent -> {
                OptStore.addLog(context, L10n.s(R.string.opt_ditolak_terbaca_balik_tidak_a21451, displayName, value))
                TweakResult(displayName, false, L10n.s(R.string.opt_hp_mengabaikan_terbaca_balik_f02f30))
            }
            is SettingRead.Failed -> TweakResult(
                displayName, false,
                L10n.s(R.string.opt_terkirim_tapi_verifikasi_gagal_554496, back.reason),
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
            ?: return TweakResult(displayName, false, L10n.s(R.string.opt_shizuku_belum_siap_terputus_94a798))
        if (!del.ok) {
            return TweakResult(displayName, false, L10n.s(R.string.opt_perintah_hapus_ditolak_hp_9b1550, del.exitCode))
        }
        return when (val back = readSetting(tracked.namespace, tracked.key)) {
            SettingRead.Absent -> {
                OptStore.addLog(context, L10n.s(R.string.opt_terhapus_terbaca_balik_tidak_2149f9, displayName))
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.SETTING, displayName,
                    tracked.id, beforeValue, beforeKnown, null,
                )
                TweakResult(displayName, true, L10n.s(R.string.opt_terhapus_kembali_bawaan_970a31))
            }
            is SettingRead.Present ->
                TweakResult(displayName, false, L10n.s(R.string.opt_masih_terbaca_d4b0c1, back.value))
            is SettingRead.Failed -> TweakResult(
                displayName, false,
                L10n.s(R.string.scan_baca_balik_gagal_belum_8837f0, back.reason),
            )
        }
    }

    // ---------- Tweak individual ----------

    suspend fun setAnimationScale(context: Context, scale: String): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, L10n.s(R.string.opt_skala_animasi_59fe0d, scale)) {
            withContext(Dispatchers.IO) {
                val parsed = scale.toFloatOrNull()
                if (parsed == null || parsed < 0f || parsed > 2f) {
                    return@withContext listOf(
                        TweakResult(L10n.s(R.string.opt_skala_animasi_b8cea8), false, L10n.s(R.string.opt_nilai_skala_tidak_sah_f61ffd, scale)),
                    )
                }
                snapshotKeys(context, ANIM_KEYS)?.let {
                    return@withContext listOf(snapshotFailedResult(L10n.s(R.string.opt_skala_animasi_220306, it.key)))
                }
                ANIM_KEYS.map { key ->
                    writeSettingVerified(context, key, scale, L10n.s(R.string.opt_animasi_f2d56e, key.key))
                }
            }
            }
        }

    suspend fun setAdaptiveBattery(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < MIN_API_ADAPTIVE_BATTERY) {
                    return@withContext unsupportedResult(
                        L10n.s(R.string.opt_baterai_adaptif_b770be), L10n.s(R.string.opt_baterai_adaptif_b770be), MIN_API_ADAPTIVE_BATTERY,
                    )
                }
                val result = writeSettingVerified(
                    context, ADAPTIVE_KEY, if (on) "1" else "0",
                    L10n.s(R.string.opt_baterai_adaptif_4ad4fb, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)),
                )
                // Fitur adaptif juga digerbang app_standby_enabled; setting
                // ON saja bukan bukti fitur aktif. Baca saja, jangan tulis.
                if (result.success && on) {
                    val gate = readSetting("global", "app_standby_enabled")
                    if (gate is SettingRead.Present && gate.value == "0") {
                        return@withContext result.copy(
                            detail = result.detail +
                                L10n.s(R.string.opt_catatan_app_standby_enabled_459f15),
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
            return snapshotFailedResult(L10n.s(R.string.opt_penghemat_baterai_149439, it.key))
        }
        val (beforeKnown, beforeValue) = when (val before = readSetting("global", "low_power")) {
            is SettingRead.Present -> true to before.value
            SettingRead.Absent -> true to null
            is SettingRead.Failed -> false to null
        }
        // Cara resmi: cmd power set-mode (bukan tulis low_power mentah).
        val r = shellArgv("cmd", "power", "set-mode", if (on) "1" else "0")
            ?: return TweakResult(L10n.s(R.string.opt_penghemat_baterai_7de334), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
        if (!r.ok) {
            OptStore.addLog(context, L10n.s(R.string.opt_penghemat_baterai_gagal_exit_4a0f76, r.exitCode))
            return TweakResult(
                L10n.s(R.string.opt_penghemat_baterai_7de334), false,
                L10n.s(R.string.opt_perintah_ditolak_hp_exit_bf9dd1, r.exitCode, versionHint()),
            )
        }
        val expected = if (on) "1" else "0"
        return when (val back = readSetting("global", "low_power")) {
            is SettingRead.Present -> if (valuesEqual(expected, back.value)) {
                OptStore.addLog(context, L10n.s(R.string.opt_penghemat_baterai_terverifikasi_912834, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)))
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.LOW_POWER,
                    L10n.s(R.string.opt_penghemat_baterai_20634f, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)),
                    "global/low_power", beforeValue, beforeKnown, back.value,
                )
                TweakResult(L10n.s(R.string.opt_penghemat_baterai_7de334), true, L10n.s(R.string.opt_diterapkan_low_power_181708, back.value))
            } else {
                OptStore.addLog(context, L10n.s(R.string.opt_penghemat_baterai_ditolak_low_5a0589, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9), back.value))
                TweakResult(L10n.s(R.string.opt_penghemat_baterai_7de334), false, L10n.s(R.string.opt_terverifikasi_low_power_4db787, back.value))
            }
            SettingRead.Absent ->
                TweakResult(L10n.s(R.string.opt_penghemat_baterai_7de334), false, L10n.s(R.string.opt_terverifikasi_low_power_tidak_5150af))
            is SettingRead.Failed ->
                TweakResult(L10n.s(R.string.opt_penghemat_baterai_7de334), false, L10n.s(R.string.scan_baca_balik_gagal_belum_8837f0, back.reason))
        }
    }

    /** Pangkas cache semua aplikasi. Irreversibel; di luar cakupan Pulihkan Semua. */
    suspend fun trimCaches(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val r = shellArgv("pm", "trim-caches", "999999999999", timeoutMs = ShizukuCtl.TIMEOUT_LONG_MS)
                ?: return@withContext TweakResult(L10n.s(R.string.opt_pangkas_cache_50d3f4), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
            if (r.ok) {
                OptStore.addLog(context, L10n.s(R.string.opt_pangkas_cache_semua_aplikasi_fa4d12))
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.TRIM_CACHES,
                    L10n.s(R.string.opt_pangkas_cache_semua_aplikasi_2c056d), L10n.s(R.string.opt_semua_aplikasi_4b6995),
                    null, false, null, undoable = false,
                )
                TweakResult(
                    L10n.s(R.string.opt_pangkas_cache_50d3f4), true,
                    L10n.s(R.string.opt_perintah_selesai_android_tidak_395325),
                )
            } else {
                OptStore.addLog(context, L10n.s(R.string.opt_pangkas_cache_gagal_exit_007e14, r.exitCode, r.output.take(120)))
                TweakResult(
                    L10n.s(R.string.opt_pangkas_cache_50d3f4), false,
                    if (r.timedOut) {
                        L10n.s(R.string.opt_timeout_pemangkasan_mungkin_masih_1bc8ef)
                    } else {
                        L10n.s(R.string.appmgr_gagal_exit_ebe665, r.exitCode)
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
                    L10n.s(R.string.opt_optimasi_aplikasi_art_13e8fc), false,
                    L10n.s(R.string.opt_pemicu_optimasi_art_sebelumnya_8021c6),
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
        val name = L10n.s(R.string.opt_optimasi_aplikasi_art_13e8fc)
        val stamp = System.currentTimeMillis()
        val logFile = "/data/local/tmp/optmobileku-dexopt-$stamp.log"
        // Log pemicuan lama dibersihkan; job baru menulis lognya
        // sendiri agar kegagalan awal (subperintah tidak dikenal di
        // Android lama, langsung error) terbaca, bukan mengaku sukses
        // dari exit code echo.
        val cmd = "rm -f /data/local/tmp/optmobileku-dexopt-*.log; " +
            "nohup cmd package bg-dexopt-job >$logFile 2>&1 & echo dipicu"
        val r = ShizukuCtl.execBlocking(cmd, ShizukuCtl.TIMEOUT_INTERNAL_MS)
            ?: return TweakResult(name, false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
        if (!r.ok || !r.output.contains("dipicu")) {
            OptStore.addLog(context, L10n.s(R.string.opt_optimasi_art_gagal_dipicu_a21aed, r.exitCode))
            return TweakResult(name, false, L10n.s(R.string.opt_gagal_dipicu_exit_bb0295, r.exitCode))
        }
        // Beri job kesempatan gagal seketika, lalu baca log awalnya.
        Thread.sleep(1_500)
        val log = ShizukuCtl.execBlocking(
            "cat $logFile 2>/dev/null", ShizukuCtl.TIMEOUT_INTERNAL_MS,
        )?.output.orEmpty()
        val failedEarly = listOf(
            "unknown command", "unknown option", "error", "exception",
            "not found", "no such", "failed",
        ).any { it in log.lowercase() }
        return if (failedEarly) {
            OptStore.addLog(
                context,
                L10n.s(R.string.opt_optimasi_art_gagal_dipicu_a21aed, -1) +
                    ": " + log.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(120),
            )
            TweakResult(
                name, false,
                L10n.s(R.string.ui_dexopt_failed_early, log.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(120)),
            )
        } else {
            OptStore.addLog(context, L10n.s(R.string.opt_optimasi_art_bg_dexopt_290698))
            ChangeJournal.record(
                context, FeatureLogic.JournalKind.TRIM_CACHES,
                name, L10n.s(R.string.opt_semua_aplikasi_4b6995),
                null, false, null, undoable = false,
            )
            TweakResult(name, true, L10n.s(R.string.opt_dipicu_di_latar_selesai_35fb15))
        }
    }

    // ---------- Preset ----------

    enum class Preset(val labelRes: Int) {
        HEMAT(R.string.feat_hemat_baterai_cffeef),
        SEIMBANG(R.string.opt_seimbang_7ab892),
        PERFORMA(R.string.opt_performa_game_82a0aa),
        ;

        val label: String get() = L10n.s(labelRes)

        /** Kode keadaan tersimpan untuk preset ini (bukan teks label). */
        val state: OptStore.PresetState
            get() = OptStore.PresetState.valueOf(name)
    }

    suspend fun applyPreset(context: Context, preset: Preset): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, L10n.s(R.string.opt_preset_0f7267, preset.label)) {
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
                val result = listOf(snapshotFailedResult(L10n.s(R.string.opt_preset_d333b6, preset.label, preflightFailed.key)))
                OptStore.addLog(context, L10n.s(R.string.opt_preset_dibatalkan_snapshot_gagal_1434e9, preset.label, preflightFailed.id))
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
            // Gagal total: status lama dipertahankan — label preset
            // tidak boleh mengaku diterapkan (tile ikut membaca ini).
            if (results.any { it.success && !it.info }) {
                OptStore.setPresetState(
                    context, preset.state,
                    partial = !results.all { it.success && !it.info },
                )
            }
            OptStore.addLog(context, L10n.s(R.string.opt_preset_diterapkan_berhasil_1e77bb, preset.label, results.count { it.success }, results.size))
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
                TweakResult(L10n.s(R.string.opt_pulihkan_semua_80f0aa), false, notice.text),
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
            actions += RestoreAction(L10n.s(R.string.opt_pulihkan_f47ec3, tracked.key)) {
                when {
                    (tracked == DNS_MODE_KEY || tracked == DNS_HOST_KEY) &&
                        Build.VERSION.SDK_INT < MIN_API_PRIVATE_DNS ->
                        unsupportedResult(
                            L10n.s(R.string.opt_pulihkan_f47ec3, tracked.key), L10n.s(R.string.opt_dns_pribadi_954e78), MIN_API_PRIVATE_DNS,
                        )
                    tracked == ADAPTIVE_KEY &&
                        Build.VERSION.SDK_INT < MIN_API_ADAPTIVE_BATTERY ->
                        unsupportedResult(
                            L10n.s(R.string.opt_pulihkan_f47ec3, tracked.key), L10n.s(R.string.opt_baterai_adaptif_b770be),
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
                            L10n.s(R.string.opt_pulihkan_f47ec3, tracked.key), true,
                            L10n.s(R.string.opt_dilewati_kunci_vendor_tidak_dd6f3d),
                            info = true,
                        )
                    tracked == LOW_POWER_KEY -> restoreLowPower(context, original)
                    tracked == DNS_MODE_KEY -> restoreDnsMode(context, original, entries)
                    else -> restoreSetting(
                        context, tracked.namespace, tracked.key, original,
                        L10n.s(R.string.opt_pulihkan_f47ec3, tracked.key),
                    )
                }
            }
        }

        // Item non-settings (netpolicy & wm).
        if (entries.containsKey(SNAP_NETPOLICY)) {
            val original = entries[SNAP_NETPOLICY]
            actions += RestoreAction(L10n.s(R.string.opt_pulihkan_penghemat_data_47eeb3)) {
                restoreNetpolicy(context, original)
            }
        } else {
            skipped += SNAP_NETPOLICY
        }
        if (entries.containsKey(SNAP_WM_DENSITY)) {
            val original = entries[SNAP_WM_DENSITY]
            actions += RestoreAction(L10n.s(R.string.opt_pulihkan_kepadatan_layar_3e3e9c)) {
                restoreWmDensity(context, original)
            }
        } else {
            skipped += SNAP_WM_DENSITY
        }
        if (entries.containsKey(SNAP_WM_SIZE)) {
            val original = entries[SNAP_WM_SIZE]
            actions += RestoreAction(L10n.s(R.string.opt_pulihkan_ukuran_layar_35af84)) {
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
            actions += RestoreAction(L10n.s(R.string.opt_pulihkan_pembatasan_per_aplikasi_4d64aa), mutating = false) {
                TweakResult(
                    L10n.s(R.string.opt_pulihkan_pembatasan_per_aplikasi_4d64aa), false,
                    L10n.s(R.string.opt_data_keadaan_asal_pembatasan_400806),
                )
            }
        }
        for ((pkg, original) in restrictions.toSortedMap()) {
            if (original.isEmpty) continue
            actions += RestoreAction(L10n.s(R.string.appmgr_pulihkan_pembatasan_ac4a9f, pkg)) {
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
                actions += RestoreAction(L10n.s(R.string.opt_pulihkan_c042cc, id), mutating = false) {
                    TweakResult(
                        L10n.s(R.string.opt_pulihkan_c042cc, id), false,
                        L10n.s(R.string.opt_entri_snapshot_tidak_dikenal_b24fae),
                    )
                }
            } else if (HiddenScanner.isProtectedKey(key)) {
                // Denylist pagar Rahasia berlaku juga saat pulihkan:
                // entri kunci terlindungi (mis. dari berkas impor) tidak
                // pernah ditulis/dihapus dari aplikasi ini.
                actions += RestoreAction(L10n.s(R.string.opt_pulihkan_c042cc, id), mutating = false) {
                    TweakResult(
                        L10n.s(R.string.opt_pulihkan_c042cc, id), false,
                        L10n.s(R.string.opt_kunci_terlindungi_pagar_rahasia_086e91),
                    )
                }
            } else if ((key.startsWith("tran_") || "_tran_" in key) && original == null) {
                // Kunci vendor dari snapshot tab Rahasia: asal tidak ada
                // dan kini pun tidak ada = dilewati, tidak disentuh.
                // Bila kini ada, restoreSetting menghapusnya kembali
                // ke keadaan asal (bersih-bersih tulisan aplikasi ini).
                actions += RestoreAction(L10n.s(R.string.opt_pulihkan_tersembunyi_60ea9d, key)) {
                    if (readSetting(ns, key) is SettingRead.Absent) {
                        TweakResult(
                            L10n.s(R.string.opt_pulihkan_tersembunyi_60ea9d, key), true,
                            L10n.s(R.string.opt_dilewati_kunci_vendor_tidak_dd6f3d),
                            info = true,
                        )
                    } else {
                        restoreSetting(context, ns, key, original, L10n.s(R.string.opt_pulihkan_tersembunyi_60ea9d, key))
                    }
                }
            } else {
                actions += RestoreAction(L10n.s(R.string.opt_pulihkan_tersembunyi_60ea9d, key)) {
                    restoreSetting(context, ns, key, original, L10n.s(R.string.opt_pulihkan_tersembunyi_60ea9d, key))
                }
            }
        }

        for ((canonical, applied, legacy) in conflicts) {
            actions += RestoreAction(L10n.s(R.string.opt_konflik_snapshot_lama_3fe21e, canonical), mutating = false) {
                TweakResult(
                    L10n.s(R.string.opt_konflik_snapshot_lama_3fe21e, canonical), false,
                    L10n.s(R.string.opt_dua_catatan_asal_berbeda_3624bd, applied ?: L10n.s(R.string.misc_tidak_ada_368ab0), legacy ?: L10n.s(R.string.misc_tidak_ada_368ab0)),
                )
            }
        }

        if (actions.none { it.mutating }) {
            return listOf(
                TweakResult(
                    L10n.s(R.string.opt_pulihkan_semua_80f0aa), false,
                    L10n.s(R.string.opt_tidak_ada_snapshot_yang_4252d9),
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
                    L10n.s(R.string.opt_tidak_dijalankan_shizuku_belum_39e581),
                )
                continue
            }
            results += runCatching { action.run() }.getOrElse {
                TweakResult(action.name, false, L10n.s(R.string.appmgr_gagal_tak_terduga_tidak_1121a5))
            }
        }

        if (skipped.isNotEmpty()) {
            results += TweakResult(
                L10n.s(R.string.opt_dilewati_tanpa_snapshot_506967), true,
                L10n.s(R.string.opt_belum_pernah_diubah_aplikasi_c345e6, skipped.joinToString(", ")),
                info = true,
            )
        }
        results += restoreScopeInfo()

        val mutatingResults = results.filter { !it.info }
        if (mutatingResults.isNotEmpty() && mutatingResults.all { it.success }) {
            OptStore.setPresetState(context, OptStore.PresetState.RESTORED)
            // Preset terakhir ikut dibersihkan: pengingat restart
            // tidak menawarkan menerapkan lagi yang sudah dipulihkan.
            OptStore.setLastPresetKey(context, null)
        } else if (mutatingResults.any { it.success }) {
            OptStore.setPresetState(context, OptStore.PresetState.PARTLY_RESTORED)
            OptStore.setLastPresetKey(context, null)
        }
        OptStore.addLog(
            context,
            L10n.s(R.string.opt_pulihkan_semua_butir_kembali_a5b9b6, mutatingResults.count { it.success }, mutatingResults.size),
        )
        return results
    }

    /** Cakupan Pulihkan Semua, dinyatakan eksplisit di setiap hasil. */
    private fun restoreScopeInfo(): List<TweakResult> = listOf(
        TweakResult(
            L10n.s(R.string.opt_cakupan_pulihkan_semua_e4cc58), true,
            L10n.s(R.string.opt_yang_dipulihkan_pengaturan_terlacak_5ae494),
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
            return TweakResult(displayName, false, L10n.s(R.string.opt_namespace_kunci_tidak_sah_fd2bf1))
        }
        if (HiddenScanner.isProtectedKey(key)) {
            return TweakResult(
                displayName, false,
                L10n.s(R.string.opt_kunci_terlindungi_pagar_rahasia_086e91),
            )
        }
        if (original != null && (original.length > 512 ||
                original.any { it.isISOControl() })
        ) {
            return TweakResult(
                displayName, false,
                L10n.s(R.string.opt_nilai_asal_terlalu_panjang_1c4200),
            )
        }
        if (namespace == "global" && key == "private_dns_specifier" &&
            original != null && !isValidDnsHostname(original)
        ) {
            return TweakResult(
                displayName, false,
                L10n.s(R.string.opt_hostname_asal_di_snapshot_c2f646, original),
            )
        }
        if (namespace == "global" && key == "private_dns_mode" &&
            original != null && original !in DNS_MODES
        ) {
            return TweakResult(
                displayName, false,
                L10n.s(R.string.opt_mode_dns_asal_di_3dd5cc, original),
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
                    L10n.s(R.string.opt_nilai_asal_di_snapshot_9675ee, verdict.reason),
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
                    L10n.s(R.string.opt_dilewati_kunci_vendor_tidak_f72ab7, vendor.second),
                    info = true,
                )
            }
        }
        val cmd = if (original == null) {
            shellArgv("settings", "--user", "0", "delete", namespace, key)
        } else {
            shellArgv("settings", "--user", "0", "put", namespace, key, original)
        } ?: return TweakResult(displayName, false, L10n.s(R.string.opt_shizuku_terputus_tidak_terverifikasi_e479f6))
        if (!cmd.ok) {
            return TweakResult(displayName, false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_423cd0, cmd.exitCode))
        }
        return when (val back = readSetting(namespace, key)) {
            SettingRead.Absent -> if (original == null) {
                TweakResult(displayName, true, L10n.s(R.string.opt_kembali_tidak_ada_asal_ba5bcc))
            } else {
                TweakResult(displayName, false, L10n.s(R.string.opt_gagal_terbaca_balik_tidak_f62a45))
            }
            is SettingRead.Present -> if (original != null && valuesEqual(original, back.value)) {
                TweakResult(displayName, true, L10n.s(R.string.opt_kembali_ke_asal_35b55d, original))
            } else {
                TweakResult(displayName, false, L10n.s(R.string.opt_gagal_terbaca_balik_4ac162, back.value))
            }
            is SettingRead.Failed ->
                TweakResult(displayName, false, L10n.s(R.string.opt_baca_balik_gagal_tidak_708d6b, back.reason))
        }
    }

    private fun restoreLowPower(context: Context, original: String?): TweakResult {
        val name = L10n.s(R.string.opt_pulihkan_penghemat_baterai_328bb1)
        if (original != null && original != "0" && original != "1") {
            return TweakResult(name, false, L10n.s(R.string.opt_nilai_asal_low_power_cf5ded, original))
        }
        val on = original == "1"
        val r = shellArgv("cmd", "power", "set-mode", if (on) "1" else "0")
            ?: return TweakResult(name, false, L10n.s(R.string.opt_shizuku_terputus_tidak_terverifikasi_e479f6))
        if (!r.ok) return TweakResult(name, false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_335dd0, r.exitCode))
        if (original == null) {
            // Asal memang tidak ada kunci: sesudah set-mode 0, hapus
            // kuncinya agar keadaan persis seperti semula.
            val del = shellArgv("settings", "--user", "0", "delete", "global", "low_power")
                ?: return TweakResult(name, false, L10n.s(R.string.opt_shizuku_terputus_saat_menghapus_6585bd))
            if (!del.ok) return TweakResult(name, false, L10n.s(R.string.opt_hapus_low_power_ditolak_f25648, del.exitCode))
            return when (val back = readSetting("global", "low_power")) {
                SettingRead.Absent -> TweakResult(name, true, L10n.s(R.string.opt_kembali_tidak_ada_asal_45d92c))
                is SettingRead.Present ->
                    TweakResult(name, false, L10n.s(R.string.opt_penghemat_mati_tapi_low_eb7a2d, back.value))
                is SettingRead.Failed ->
                    TweakResult(name, false, L10n.s(R.string.opt_baca_balik_gagal_tidak_708d6b, back.reason))
            }
        }
        return when (val back = readSetting("global", "low_power")) {
            is SettingRead.Present -> if (valuesEqual(original, back.value)) {
                TweakResult(name, true, L10n.s(R.string.opt_kembali_ke_asal_18ac02, back.value))
            } else {
                TweakResult(name, false, L10n.s(R.string.opt_gagal_terbaca_balik_4ac162, back.value))
            }
            SettingRead.Absent -> TweakResult(name, false, L10n.s(R.string.opt_gagal_low_power_terbaca_b5c86d))
            is SettingRead.Failed ->
                TweakResult(name, false, L10n.s(R.string.opt_baca_balik_gagal_tidak_708d6b, back.reason))
        }
    }

    private fun restoreDnsMode(
        context: Context,
        original: String?,
        entries: Map<String, String?>,
    ): TweakResult {
        val name = L10n.s(R.string.opt_pulihkan_private_dns_mode_d79ec9)
        if (original != null && original !in DNS_MODES) {
            return TweakResult(name, false, L10n.s(R.string.opt_mode_dns_asal_tidak_880693, original))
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
                    L10n.s(R.string.opt_mode_asal_hostname_tidak_227f11, if (fallback.success) " ✓" else L10n.s(R.string.misc_fallback_pun_gagal_7c76f8, fallback.detail)),
                )
            }
        }
        return restoreSetting(context, "global", "private_dns_mode", original, name)
    }

    private fun restoreNetpolicy(context: Context, original: String?): TweakResult {
        val name = L10n.s(R.string.opt_pulihkan_penghemat_data_47eeb3)
        if (original != "true" && original != "false") {
            return TweakResult(name, false, L10n.s(R.string.opt_snapshot_netpolicy_tidak_sah_37e1d2, original))
        }
        val on = original == "true"
        val r = shellArgv("cmd", "netpolicy", "set", "restrict-background", on.toString())
            ?: return TweakResult(name, false, L10n.s(R.string.opt_shizuku_terputus_tidak_terverifikasi_e479f6))
        if (!r.ok) return TweakResult(name, false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_335dd0, r.exitCode))
        val back = readRestrictBackground()
        return if (back == on) {
            TweakResult(name, true, L10n.s(R.string.opt_kembali_ke_asal_2142e7, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)))
        } else {
            TweakResult(
                name, false,
                L10n.s(R.string.opt_baca_balik_tidak_terverifikasi_00bceb, back?.toString() ?: L10n.s(R.string.misc_tidak_tersedia_f87835)),
            )
        }
    }

    private fun restoreWmDensity(context: Context, original: String?): TweakResult {
        val name = L10n.s(R.string.opt_pulihkan_kepadatan_layar_3e3e9c)
        if (original != null && !Regex("^\\d{2,4}$").matches(original)) {
            return TweakResult(name, false, L10n.s(R.string.opt_snapshot_density_tidak_sah_45d0a6, original))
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
                    L10n.s(R.string.opt_snapshot_density_dpi_di_22621e, original, physical),
                )
            }
        }
        val r = if (original == null) {
            shellArgv("wm", "density", "reset")
        } else {
            shellArgv("wm", "density", original)
        } ?: return TweakResult(name, false, L10n.s(R.string.opt_shizuku_terputus_tidak_terverifikasi_e479f6))
        if (!r.ok) return TweakResult(name, false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_335dd0, r.exitCode))
        val read = readWmDensityState()
        return if (read.readable && read.override == original) {
            TweakResult(name, true, L10n.s(R.string.opt_kembali_ke_asal_0e8e62, original ?: L10n.s(R.string.misc_bawaan_0b7aed)))
        } else {
            TweakResult(
                name, false,
                L10n.s(R.string.opt_terverifikasi_override_0ced40, read.override ?: L10n.s(R.string.misc_tidak_ada_368ab0), if (read.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_93d176)),
            )
        }
    }

    private fun restoreWmSize(context: Context, original: String?): TweakResult {
        val name = L10n.s(R.string.opt_pulihkan_ukuran_layar_35af84)
        if (original != null && !Regex("^\\d{3,5}x\\d{3,5}$").matches(original)) {
            return TweakResult(name, false, L10n.s(R.string.opt_snapshot_size_tidak_sah_0663a9, original))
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
                        L10n.s(R.string.opt_snapshot_ukuran_di_luar_0c396e, original, phys[0], phys[1]),
                    )
                }
            }
        }
        val r = if (original == null) {
            shellArgv("wm", "size", "reset")
        } else {
            shellArgv("wm", "size", original)
        } ?: return TweakResult(name, false, L10n.s(R.string.opt_shizuku_terputus_tidak_terverifikasi_e479f6))
        if (!r.ok) return TweakResult(name, false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_335dd0, r.exitCode))
        val read = readWmSizeState()
        return if (read.readable && read.override == original) {
            TweakResult(name, true, L10n.s(R.string.opt_kembali_ke_asal_0e8e62, original ?: L10n.s(R.string.misc_bawaan_0b7aed)))
        } else {
            TweakResult(
                name, false,
                L10n.s(R.string.opt_terverifikasi_override_0ced40, read.override ?: L10n.s(R.string.misc_tidak_ada_368ab0), if (read.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_93d176)),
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
                        L10n.s(R.string.opt_dns_pribadi_mode_568539, label), L10n.s(R.string.opt_dns_pribadi_954e78), MIN_API_PRIVATE_DNS,
                    )
                }
                if (mode !in DNS_MODES) {
                    return@withContext TweakResult(
                        L10n.s(R.string.opt_dns_pribadi_mode_568539, label), false, L10n.s(R.string.opt_mode_dns_tidak_dikenal_ec6b42, mode),
                    )
                }
                if (mode == "hostname") {
                    // Mode strict tanpa hostname sah = internet tampak
                    // mati. Cegah sebelum menulis apa pun.
                    val host = readSetting("global", "private_dns_specifier")
                    val valid = host is SettingRead.Present && isValidDnsHostname(host.value)
                    if (!valid) {
                        return@withContext TweakResult(
                            L10n.s(R.string.opt_dns_pribadi_mode_hostname_db9549), false,
                            L10n.s(R.string.opt_dibatalkan_belum_ada_hostname_a346f0),
                        )
                    }
                }
                writeSettingVerified(context, DNS_MODE_KEY, mode, L10n.s(R.string.opt_dns_pribadi_mode_568539, label))
            }
        }

    suspend fun setPrivateDnsHost(context: Context, host: String): List<TweakResult> =
        ShizukuCtl.serialized {
            ChangeJournal.group(context, L10n.s(R.string.opt_dns_pribadi_hostname_894a91)) {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < MIN_API_PRIVATE_DNS) {
                    return@withContext listOf(
                        unsupportedResult(
                            L10n.s(R.string.opt_dns_pribadi_host_b92034), L10n.s(R.string.opt_dns_pribadi_954e78), MIN_API_PRIVATE_DNS,
                        ),
                    )
                }
                val clean = normalizeDnsHostname(host)
                    ?: return@withContext listOf(
                        TweakResult(
                            L10n.s(R.string.opt_dns_pribadi_host_b92034), false,
                            L10n.s(R.string.opt_hostname_tidak_sah_pakai_369c31, host.trim()),
                        ),
                    )
                // Host+mode satu unit: snapshot keduanya dulu, catat
                // keadaan sebelum aksi untuk rollback bila mode gagal.
                snapshotKeys(context, listOf(DNS_HOST_KEY, DNS_MODE_KEY))?.let {
                    return@withContext listOf(snapshotFailedResult(L10n.s(R.string.opt_dns_pribadi_56a337, it.key)))
                }
                val hostBefore = readSetting("global", "private_dns_specifier")
                val modeBefore = readSetting("global", "private_dns_mode")
                if (hostBefore is SettingRead.Failed || modeBefore is SettingRead.Failed) {
                    return@withContext listOf(
                        TweakResult(
                            L10n.s(R.string.opt_dns_pribadi_host_b92034), false,
                            L10n.s(R.string.opt_dibatalkan_keadaan_dns_saat_40e13c),
                        ),
                    )
                }
                val hostResult = writeSettingVerified(context, DNS_HOST_KEY, clean, L10n.s(R.string.opt_dns_pribadi_host_b92034))
                if (!hostResult.success) return@withContext listOf(hostResult)
                val modeResult = writeSettingVerified(
                    context, DNS_MODE_KEY, "hostname", L10n.s(R.string.opt_dns_pribadi_mode_hostname_db9549),
                )
                if (modeResult.success) {
                    return@withContext listOf(
                        hostResult,
                        modeResult.copy(
                            detail = modeResult.detail +
                                L10n.s(R.string.opt_bila_hostname_ini_salah_e3b7a9),
                        ),
                    )
                }
                // Rollback host ke sebelum aksi agar tidak tertinggal
                // host baru dengan mode lama yang membingungkan.
                val rollback = when (hostBefore) {
                    is SettingRead.Present ->
                        restoreSetting(context, "global", "private_dns_specifier", hostBefore.value, L10n.s(R.string.opt_rollback_host_dns_8692d4))
                    SettingRead.Absent ->
                        restoreSetting(context, "global", "private_dns_specifier", null, L10n.s(R.string.opt_rollback_host_dns_8692d4))
                    is SettingRead.Failed ->
                        TweakResult(L10n.s(R.string.opt_rollback_host_dns_8692d4), false, L10n.s(R.string.opt_keadaan_awal_tidak_terbaca_25cf31))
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
                    L10n.s(R.string.opt_pemindaian_wi_fi_selalu_13fa10, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)),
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
                        return@withContext snapshotFailedResult(L10n.s(R.string.opt_penghemat_data_a32f3a))
                    is OptStore.SnapshotLookup.Present -> Unit
                    OptStore.SnapshotLookup.Missing -> {
                        val before = readRestrictBackground()
                            ?: return@withContext TweakResult(
                                L10n.s(R.string.opt_penghemat_data_a32f3a), false,
                                L10n.s(R.string.opt_dibatalkan_status_awal_penghemat_a9257d),
                            )
                        if (OptStore.snapshotOnce(context, SNAP_NETPOLICY, before.toString()) ==
                            OptStore.SnapshotWrite.FAILED
                        ) {
                            return@withContext snapshotFailedResult(L10n.s(R.string.opt_penghemat_data_a32f3a))
                        }
                    }
                }
                val beforeValue = readRestrictBackground()
                val r = shellArgv("cmd", "netpolicy", "set", "restrict-background", on.toString())
                    ?: return@withContext TweakResult(L10n.s(R.string.opt_penghemat_data_a32f3a), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
                if (!r.ok) {
                    return@withContext TweakResult(
                        L10n.s(R.string.opt_penghemat_data_a32f3a), false, L10n.s(R.string.opt_perintah_ditolak_hp_exit_335dd0, r.exitCode),
                    )
                }
                when (val back = readRestrictBackground()) {
                    on -> {
                        OptStore.addLog(context, L10n.s(R.string.opt_penghemat_data_terverifikasi_bc8417, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)))
                        ChangeJournal.record(
                            context, FeatureLogic.JournalKind.NETPOLICY_GLOBAL,
                            L10n.s(R.string.opt_penghemat_data_5afeb6, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)),
                            SNAP_NETPOLICY,
                            beforeValue?.toString(), beforeValue != null, on.toString(),
                        )
                        TweakResult(L10n.s(R.string.opt_penghemat_data_a32f3a), true, L10n.s(R.string.opt_diterapkan_terbaca_balik_554333))
                    }
                    null -> {
                        OptStore.addLog(context, L10n.s(R.string.opt_penghemat_data_terkirim_verifikasi_7c0b86, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9)))
                        TweakResult(
                            L10n.s(R.string.opt_penghemat_data_a32f3a), false,
                            L10n.s(R.string.opt_perintah_terkirim_tapi_status_14063e),
                        )
                    }
                    else -> {
                        OptStore.addLog(context, L10n.s(R.string.opt_penghemat_data_ditolak_terbaca_d16cff, if (on) L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9), back))
                        TweakResult(L10n.s(R.string.opt_penghemat_data_a32f3a), false, L10n.s(R.string.opt_hasil_verifikasi_tidak_cocok_75207b, back))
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
                        L10n.s(R.string.opt_skala_font_044740), false, L10n.s(R.string.opt_nilai_skala_font_di_a9bd5f, scale),
                    )
                }
                writeSettingVerified(context, FONT_SCALE_KEY, scale, L10n.s(R.string.opt_skala_font_ab29c2, scale))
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
            ChangeJournal.group(context, L10n.s(R.string.opt_refresh_rate_hz_9b0984, hz)) {
            withContext(Dispatchers.IO) {
                val parsed = hz.toIntOrNull()
                if (parsed == null || parsed !in 30..240) {
                    return@withContext listOf(
                        TweakResult(L10n.s(R.string.opt_refresh_rate_a91761), false, L10n.s(R.string.opt_nilai_hz_tidak_sah_2e5795, hz)),
                    )
                }
                val (tranAllowed, tranReason) = tranGate()
                val keysToSnapshot =
                    if (tranAllowed) listOf(PEAK_HZ_KEY) + TRAN_KEYS else listOf(PEAK_HZ_KEY)
                snapshotKeys(context, keysToSnapshot)?.let {
                    return@withContext listOf(snapshotFailedResult(L10n.s(R.string.opt_refresh_rate_aa4d64, it.key)))
                }
                val results = mutableListOf<TweakResult>()
                results += writeSettingVerified(context, PEAK_HZ_KEY, "$hz.0", L10n.s(R.string.opt_refresh_rate_puncak_generik_dc4312, hz))
                if (tranAllowed) {
                    for (key in TRAN_KEYS) {
                        results += writeSettingVerified(context, key, hz, L10n.s(R.string.opt_refresh_rate_xos_290200, key.key))
                    }
                } else {
                    OptStore.addLog(context, L10n.s(R.string.opt_refresh_rate_vendor_tran_f20049, tranReason))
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
            ChangeJournal.group(context, L10n.s(R.string.opt_lepas_kunci_refresh_rate_7b4224)) {
            withContext(Dispatchers.IO) {
                val (tranAllowed, tranReason) = tranGate()
                val results = mutableListOf<TweakResult>()
                results += deleteSettingVerified(context, PEAK_HZ_KEY, L10n.s(R.string.opt_lepas_1214a3, PEAK_HZ_KEY.key))
                if (tranAllowed) {
                    for (key in TRAN_KEYS) {
                        results += deleteSettingVerified(context, key, L10n.s(R.string.opt_lepas_dfb26e, key.key))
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
        val sb = StringBuilder(L10n.s(R.string.opt_diagnosis_refresh_rate_67a94e))
        for (ns in listOf("system", "secure", "global")) {
            val r = shellArgv("settings", "--user", "0", "list", ns, timeoutMs = ShizukuCtl.TIMEOUT_LONG_MS)
            val out = r?.takeIf { it.ok }?.output.orEmpty()
            val hits = out.lines().filter { line ->
                val low = line.lowercase()
                ("refresh" in low || "tran_" in low || "preferred" in low) && line.isNotBlank()
            }
            sb.append(L10n.s(R.string.opt_kunci_a4d2eb, ns, hits.size))
            if (r == null || !r.ok) sb.append(L10n.s(R.string.opt_gagal_membaca_namespace_ini_ca9cac))
            if (r?.truncated == true) sb.append(L10n.s(R.string.opt_output_terpotong_di_batas_e50831))
            if (hits.isEmpty()) sb.append(L10n.s(R.string.opt_tidak_ada_363bbd))
            hits.forEach { sb.append("\n$it") }
        }
        val disp = ShizukuCtl.execBlocking(
            "dumpsys display | grep -iE 'refresh|preferred|baseMode|activeMode|desiredDisplay' | head -40",
            ShizukuCtl.TIMEOUT_LONG_MS,
        )?.takeIf { it.ok }?.output.orEmpty()
        sb.append(L10n.s(R.string.opt_dumpsys_display_refresh_preferred_d0154a))
        if (disp.isBlank()) {
            // Format dumpsys beda antar OEM: kosong di sini berarti
            // pola tidak dikenali, BUKAN refresh tidak ada.
            sb.append(
                L10n.s(R.string.opt_format_dumpsys_display_di_594aef),
            )
        } else {
            sb.append("\n").append(disp.trim())
        }
        OptStore.addLog(context, sb.toString())
        TweakResult(
            L10n.s(R.string.opt_diagnosis_refresh_rate_b61bd0), true,
            L10n.s(R.string.opt_ditulis_ke_tab_log_25a7bf),
        )
    } }

    /** Paksa refresh tetap: min = peak. Matikan = hapus kunci min. */
    suspend fun setForceConstantRefresh(context: Context, on: Boolean): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                if (!on) {
                    return@withContext deleteSettingVerified(
                        context, MIN_HZ_KEY, L10n.s(R.string.opt_paksa_refresh_tetap_27f34d),
                    ).let {
                        if (it.success) it.copy(detail = L10n.s(R.string.opt_dimatikan_7ddaa1)) else it
                    }
                }
                if (!snapshotKey(context, MIN_HZ_KEY)) {
                    return@withContext snapshotFailedResult(L10n.s(R.string.opt_paksa_refresh_tetap_27f34d))
                }
                val peak = readSetting("system", "peak_refresh_rate")
                if (peak !is SettingRead.Present) {
                    return@withContext TweakResult(
                        L10n.s(R.string.opt_paksa_refresh_tetap_27f34d), false,
                        L10n.s(R.string.opt_atur_dulu_refresh_rate_d263a3),
                    )
                }
                writeSettingVerified(context, MIN_HZ_KEY, peak.value, L10n.s(R.string.opt_refresh_rate_minimum_hz_7f74be, peak.value))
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
                    L10n.s(R.string.opt_kepadatan_layar_699ba6), false, L10n.s(R.string.opt_nilai_dpi_di_luar_0a5df4, dpi),
                )
            }
            val before = readWmDensityState()
            // Jepitan relatif ke fisik perangkat ini: 75–125%. Di luar
            // itu UI bisa tidak terbaca/terketuk, termasuk tombol
            // Reset/Pulihkan itu sendiri.
            val physical = before.physical?.toIntOrNull()
            if (physical == null) {
                return@withContext TweakResult(
                    L10n.s(R.string.opt_kepadatan_layar_699ba6), false,
                    L10n.s(R.string.opt_dibatalkan_kepadatan_fisik_tidak_34d659),
                )
            }
            if (dpi < physical * 75 / 100 || dpi > physical * 125 / 100) {
                return@withContext TweakResult(
                    L10n.s(R.string.opt_kepadatan_layar_699ba6), false,
                    L10n.s(R.string.opt_nilai_dpi_di_luar_b8b5ba, dpi, physical, physical * 75 / 100, physical * 125 / 100),
                )
            }
            if (!snapshotWm(context, SNAP_WM_DENSITY, before)) {
                return@withContext snapshotFailedResult(L10n.s(R.string.opt_kepadatan_layar_699ba6))
            }
            val r = shellArgv("wm", "density", dpi.toString())
                ?: return@withContext TweakResult(L10n.s(R.string.opt_kepadatan_layar_699ba6), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
            val back = readWmDensityState()
            val ok = r.ok && back.readable && back.override == dpi.toString()
            OptStore.addLog(context, L10n.s(R.string.opt_kepadatan_layar_03a5d4, dpi, if (ok) "✓" else L10n.s(R.string.misc_ditolak_override_7d8100, back.override)))
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_DENSITY,
                    L10n.s(R.string.opt_kepadatan_layar_dpi_6aa2e8, dpi), SNAP_WM_DENSITY,
                    before.override, before.readable, dpi.toString(),
                )
            }
            TweakResult(
                L10n.s(R.string.opt_kepadatan_layar_699ba6), ok,
                if (ok) L10n.s(R.string.opt_diterapkan_override_dpi_971a48, dpi)
                else L10n.s(R.string.opt_terverifikasi_override_f97126, back.override ?: L10n.s(R.string.misc_tidak_ada_368ab0), if (back.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_belum_242bac)),
            )
        }
    }

    suspend fun resetWmDensity(context: Context): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val beforeReset = readWmDensityState()
            if (!snapshotWm(context, SNAP_WM_DENSITY, beforeReset)) {
                return@withContext snapshotFailedResult(L10n.s(R.string.opt_kepadatan_layar_699ba6))
            }
            val r = shellArgv("wm", "density", "reset")
                ?: return@withContext TweakResult(L10n.s(R.string.opt_kepadatan_layar_699ba6), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
            val back = readWmDensityState()
            val ok = r.ok && back.readable && back.override == null
            OptStore.addLog(context, L10n.s(R.string.opt_kepadatan_layar_direset_2a348d, if (ok) "✓" else L10n.s(R.string.misc_override_masih_252234, back.override)))
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_DENSITY,
                    L10n.s(R.string.opt_kepadatan_layar_direset_27abc4), SNAP_WM_DENSITY,
                    beforeReset.override, beforeReset.readable, null,
                )
            }
            TweakResult(
                L10n.s(R.string.opt_kepadatan_layar_699ba6), ok,
                if (ok) L10n.s(R.string.opt_kembali_ke_bawaan_9fac9e)
                else L10n.s(R.string.opt_override_masih_terbaca_4e544e, back.override, if (back.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_belum_242bac)),
            )
        }
    }

    suspend fun setWmSizePercent(context: Context, percent: Int): TweakResult = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            if (percent !in 70..100) {
                return@withContext TweakResult(
                    L10n.s(R.string.opt_ukuran_layar_e937c4), false,
                    L10n.s(R.string.opt_persen_ukuran_di_luar_192233, percent),
                )
            }
            val before = readWmSizeState()
            if (!snapshotWm(context, SNAP_WM_SIZE, before)) {
                return@withContext snapshotFailedResult(L10n.s(R.string.opt_ukuran_layar_e937c4))
            }
            val parts = before.physical?.split("x")?.map { it.trim().toIntOrNull() }
            if (parts == null || parts.size != 2 || parts.any { it == null }) {
                return@withContext TweakResult(L10n.s(R.string.opt_ukuran_layar_e937c4), false, L10n.s(R.string.opt_ukuran_fisik_layar_tidak_7739f6))
            }
            val w = parts[0]!! * percent / 100
            val h = parts[1]!! * percent / 100
            val target = "${w}x${h}"
            val r = shellArgv("wm", "size", target)
                ?: return@withContext TweakResult(L10n.s(R.string.opt_ukuran_layar_e937c4), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
            val back = readWmSizeState()
            val ok = r.ok && back.readable && back.override == target
            OptStore.addLog(context, L10n.s(R.string.opt_ukuran_layar_eb5ec3, target, percent, if (ok) "✓" else L10n.s(R.string.misc_ditolak_override_7d8100, back.override)))
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_SIZE,
                    L10n.s(R.string.opt_ukuran_layar_036081, target), SNAP_WM_SIZE,
                    before.override, before.readable, target,
                )
            }
            TweakResult(
                L10n.s(R.string.opt_ukuran_layar_e937c4), ok,
                if (ok) L10n.s(R.string.opt_diterapkan_a2b774, target)
                else L10n.s(R.string.opt_terverifikasi_override_f97126, back.override ?: L10n.s(R.string.misc_tidak_ada_368ab0), if (back.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_belum_242bac)),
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
                return@withContext snapshotFailedResult(L10n.s(R.string.opt_ukuran_layar_e937c4))
            }
            val r = shellArgv("wm", "size", "reset")
                ?: return@withContext TweakResult(L10n.s(R.string.opt_ukuran_layar_e937c4), false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
            val back = readWmSizeState()
            val ok = r.ok && back.readable && back.override == null
            OptStore.addLog(context, L10n.s(R.string.opt_ukuran_layar_direset_66486e, if (ok) "✓" else L10n.s(R.string.misc_override_masih_252234, back.override)))
            if (ok) {
                ChangeJournal.record(
                    context, FeatureLogic.JournalKind.WM_SIZE,
                    L10n.s(R.string.opt_ukuran_layar_direset_5111b7), SNAP_WM_SIZE,
                    beforeReset.override, beforeReset.readable, null,
                )
            }
            TweakResult(
                L10n.s(R.string.opt_ukuran_layar_e937c4), ok,
                if (ok) L10n.s(R.string.opt_kembali_ke_bawaan_9fac9e)
                else L10n.s(R.string.opt_override_masih_terbaca_4e544e, back.override, if (back.readable) "" else L10n.s(R.string.misc_bacaan_wm_gagal_belum_242bac)),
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
                    L10n.s(R.string.opt_nilai_di_luar_rentang_fb0d53, value),
                )
            }
            val tracked = TrackedKey(key.namespace, key.key)
            val display = when (key) {
                FeatureLogic.COMFORT_SCREEN_OFF ->
                    L10n.s(R.string.opt_batas_waktu_layar_714f23, FeatureLogic.screenOffLabel(value))
                FeatureLogic.COMFORT_STAY_ON ->
                    L10n.s(R.string.opt_tetap_menyala_saat_dicas_916cae, if (value == "0") L10n.s(R.string.app_mati_8dfba9) else L10n.s(R.string.appmgr_aktif_81c335))
                else -> L10n.s(R.string.opt_comfort_display, key.label, if (value == "1") L10n.s(R.string.appmgr_aktif_81c335) else L10n.s(R.string.app_mati_8dfba9))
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
                    L10n.s(R.string.opt_mode_hostname_tidak_dikembalikan_aa7207),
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
                    L10n.s(R.string.opt_preset_terakhir_cfd290), true,
                    L10n.s(R.string.opt_belum_ada_preset_tercatat_866dff),
                    info = true,
                )
            }
            val profiles = OptStore.getAllAppProfiles(context)
            if (profiles.isNotEmpty()) {
                results += AppManager.applyAllProfiles(context)
            } else {
                results += TweakResult(
                    L10n.s(R.string.opt_profil_aplikasi_f6a37b), true,
                    L10n.s(R.string.opt_belum_ada_profil_aplikasi_2ab9be),
                    info = true,
                )
            }
            // Gagal sebagian/total: tawaran tetap ada agar bisa
            // dicoba lagi, bukan hilang sampai restart berikutnya.
            if (results.none { !it.success && !it.info }) {
                OptStore.setBootPending(context, false)
            }
            OptStore.addLog(
                context,
                L10n.s(R.string.opt_terapkan_ulang_sesudah_restart_83e6cd, results.count { it.success && !it.info }, results.count { !it.info }),
            )
            results
        }
}
