package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pemindai fitur tersembunyi (v0.6) — evolusi tombol Diagnosis refresh
 * rate menjadi pemindai umum:
 *
 * 1) KUNCI SETTING: saring `settings list` di system/secure/global
 *    dengan pola menarik (refresh/fps/gpu/render/animasi/thermal/game/
 *    layar/baterai/vendor tran_*). Nilai angka/boolean boleh diubah
 *    dengan pengaman penuh: snapshot id kanonis "<ns>/<key>" yang sama
 *    dengan Optimizer (satu pemilik per kunci, ikut Pulihkan Semua),
 *    konfirmasi di UI, dan baca-balik.
 * 2) MENU TERSEMBYI: kode rahasia (broadcast SECRET_CODE lewat shell)
 *    + aktivitas exported berpola engineer/test/debug/dll yang bisa
 *    dibuka langsung. Hasil buka layar TIDAK bisa diverifikasi dari
 *    aplikasi — dinyatakan jujur di UI & hasil aksi.
 */
object HiddenScanner {

    data class HiddenKey(val namespace: String, val key: String, val value: String?) {
        /** Hanya nilai skalar sederhana yang boleh diubah dari aplikasi. */
        val editable: Boolean
            get() = value != null && SAFE_VALUE.matches(value.trim())
    }

    data class HiddenActivity(
        val pkg: String,
        val appLabel: String,
        val activity: String,
        val isSystem: Boolean = false,
        val permission: String? = null,
    ) {
        val shortName: String get() = activity.removePrefix(pkg)
        /** Layar factory/aging/kalibrasi/engineer: wajib konfirmasi. */
        val risky: Boolean
            get() = RISKY_ACT_PATTERNS.any { activity.lowercase().contains(it) }
    }

    /**
     * Hasil pindai kunci yang jujur: namespace yang gagal dibaca
     * disebut namanya, bukan diam menjadi "0 hasil".
     */
    data class KeyScanResult(
        val keys: List<HiddenKey>,
        val failedNamespaces: List<String>,
        val totalScanned: Int,
    )

    data class ActivityScanResult(
        val activities: List<HiddenActivity>,
        val failed: Boolean,
        val packagesScanned: Int,
    )

    /**
     * Vonis pagar nilai kunci: ditolak keras, boleh dengan konfirmasi
     * ekstra, atau boleh biasa. [reason] ditampilkan apa adanya di UI.
     */
    data class ValueVerdict(
        val allowed: Boolean,
        val needsExtraConfirm: Boolean,
        val reason: String?,
    )

    data class SecretCode(val code: String, val title: String, val desc: String)

    val SECRET_CODES get() = listOf(
        SecretCode(
            "4636", L10n.s(R.string.scan_info_telepon_pengujian_4e8893),
            L10n.s(R.string.scan_menu_testing_bawaan_android_5ffc17),
        ),
        SecretCode(
            "8255", L10n.s(R.string.scan_monitor_layanan_gtalk_191f0a),
            L10n.s(R.string.scan_layar_debug_layanan_google_2ec01e),
        ),
        SecretCode(
            "7594", L10n.s(R.string.scan_perilaku_tombol_power_290ee4),
            L10n.s(R.string.scan_layar_lama_pengubah_aksi_816402),
        ),
    )

    // Pola dicocokkan per segmen kunci (dipisah '_'), bukan substring
    // bebas: "frame" tidak lagi menangkap "framework_...", dan akhiran
    // statistik (_time/_count/_timestamp) disingkirkan sebagai noise.
    private val KEY_PATTERNS = listOf(
        "refresh", "fps", "hz", "frame", "vsync", "gpu", "hwui", "render", "anim",
        "thermal", "game", "gaming", "display", "screen", "touch", "battery", "power",
        "perf", "boost", "cpu", "hbm", "bright", "resolution", "density", "font",
        "vibrat", "haptic", "night", "dark", "doze",
    )
    private val KEY_PREFIX_PATTERNS = listOf(
        "tran_", "xos_", "infinix", "transsion",
        "miui_", "xiaomi_", "hyperos_",
        "samsung_", "sem_", "oneui_",
        "oplus_", "coloros_", "oppo_", "realme_",
        "vivo_", "iqoo_", "funtouch_",
    )

    /**
     * Kelompok vendor kunci setting: awalan kunci -> (id kelompok,
     * label). Kunci vendor hanya boleh diciptakan di merek kelompoknya
     * sendiri (atau bila kuncinya memang sudah ada di HP ini) — pola
     * yang sama dengan gerbang tran_* yang sudah terbukti, kini untuk
     * Samsung/Xiaomi/Oppo/Vivo juga.
     */
    private val VENDOR_KEY_PREFIXES: List<Pair<String, Pair<String, String>>> get() = listOf(
        "tran_" to ("transsion" to L10n.s(R.string.scan_transsion_infinix_tecno_itel_f5c348)),
        "xos_" to ("transsion" to L10n.s(R.string.scan_transsion_infinix_tecno_itel_f5c348)),
        "infinix" to ("transsion" to L10n.s(R.string.scan_transsion_infinix_tecno_itel_f5c348)),
        "transsion" to ("transsion" to L10n.s(R.string.scan_transsion_infinix_tecno_itel_f5c348)),
        "miui_" to ("xiaomi" to L10n.s(R.string.scan_xiaomi_hyperos_miui_d2a320)),
        "xiaomi_" to ("xiaomi" to L10n.s(R.string.scan_xiaomi_hyperos_miui_d2a320)),
        "hyperos_" to ("xiaomi" to L10n.s(R.string.scan_xiaomi_hyperos_miui_d2a320)),
        "samsung_" to ("samsung" to L10n.s(R.string.scan_samsung_one_ui_240497)),
        "sem_" to ("samsung" to L10n.s(R.string.scan_samsung_one_ui_240497)),
        "oneui_" to ("samsung" to L10n.s(R.string.scan_samsung_one_ui_240497)),
        "oplus_" to ("oppo" to L10n.s(R.string.scan_oppo_realme_oneplus_coloros_fc98c5)),
        "coloros_" to ("oppo" to L10n.s(R.string.scan_oppo_realme_oneplus_coloros_fc98c5)),
        "oppo_" to ("oppo" to L10n.s(R.string.scan_oppo_realme_oneplus_coloros_fc98c5)),
        "realme_" to ("oppo" to L10n.s(R.string.scan_oppo_realme_oneplus_coloros_fc98c5)),
        "vivo_" to ("vivo" to L10n.s(R.string.scan_vivo_iqoo_funtouch_originos_85f464)),
        "iqoo_" to ("vivo" to L10n.s(R.string.scan_vivo_iqoo_funtouch_originos_85f464)),
        "funtouch_" to ("vivo" to L10n.s(R.string.scan_vivo_iqoo_funtouch_originos_85f464)),
    )

    /** (id kelompok, label) vendor pemilik kunci ini, atau null. */
    fun vendorGroupOfKey(key: String): Pair<String, String>? {
        val k = key.lowercase()
        return VENDOR_KEY_PREFIXES.firstOrNull { (prefix, _) ->
            k.startsWith(prefix) || "_$prefix" in k
        }?.second
    }

    /** Id kelompok vendor HP ini dari MANUFACTURER/BRAND, atau null. */
    fun deviceVendorGroup(): String? {
        val names = listOf(Build.MANUFACTURER, Build.BRAND)
            .map { it.lowercase() }
        fun anyOf(vararg brands: String) = names.any { it in brands }
        return when {
            anyOf("infinix", "tecno", "itel", "transsion") -> "transsion"
            anyOf("xiaomi", "redmi", "poco") -> "xiaomi"
            anyOf("samsung") -> "samsung"
            anyOf("oppo", "realme", "oneplus") -> "oppo"
            anyOf("vivo", "iqoo") -> "vivo"
            anyOf("google") -> "pixel"
            else -> null
        }
    }
    private val KEY_NOISE_SUFFIXES = listOf("_time", "_timestamp", "_count", "_date")

    private val ACT_PATTERNS = listOf(
        "engineer", "test", "debug", "hidden", "secret", "factory",
        "diagnos", "calibrat", "aging", "hardware",
    )
    private val RISKY_ACT_PATTERNS = listOf("factory", "aging", "calibrat", "engineer")

    private fun keyMatches(key: String): Boolean {
        val k = key.lowercase()
        if (KEY_NOISE_SUFFIXES.any { k.endsWith(it) }) return false
        if (KEY_PREFIX_PATTERNS.any { k.startsWith(it) || k.contains("_$it") }) return true
        val segments = k.split('_', '.', '-').filter { it.isNotEmpty() }
        return segments.any { seg -> KEY_PATTERNS.any { seg.startsWith(it) } }
    }

    // Regex dibuat sekali, bukan per nama aktivitas di semua paket.
    private val CAMEL_BOUNDARY = Regex("([a-z0-9])([A-Z])")
    private val SECRET_CODE_FORMAT = Regex("^\\d{3,10}$")

    private fun activityMatches(name: String): Boolean {
        // Pecah CamelCase + pemisah, lalu cocokkan awal segmen:
        // "LatestActivity"/"Contest" tidak lagi kena pola "test".
        val segments = name
            .replace(CAMEL_BOUNDARY, "$1_$2")
            .lowercase()
            .split('_', '.', '$')
            .filter { it.isNotEmpty() }
        return segments.any { seg -> ACT_PATTERNS.any { seg.startsWith(it) } }
    }

    private val SAFE_VALUE = Regex("^-?\\d+(\\.\\d+)?$|^(true|false)$", RegexOption.IGNORE_CASE)

    private fun shellArgv(vararg argv: String): ShizukuCtl.ShellResult? =
        ShizukuCtl.execArgvBlocking(argv.toList(), ShizukuCtl.TIMEOUT_LONG_MS)

    private fun result(context: Context, name: String, ok: Boolean, detail: String): TweakResult {
        OptStore.addLog(context, L10n.s(R.string.log_result_line, name, if (ok) "✓" else L10n.s(R.string.log_failed_word), detail))
        return TweakResult(name, ok, detail)
    }

    // ---------- Pagar nilai kunci ----------

    // Kunci yang tidak boleh diubah dari sini sama sekali: bisa
    // mengunci user keluar atau merusak keadaan provisioning.
    private val DENY_KEYS = setOf(
        "device_provisioned", "user_setup_complete",
        "touch_exploration_enabled", "enabled_accessibility_services",
        "enabled_notification_listeners", "default_input_method",
        "always_on_vpn_app", "lock_screen_lock_after_timeout",
    )

    /**
     * True bila kunci masuk denylist pagar Rahasia. Dipakai juga jalur
     * impor cadangan dan Pulihkan Semua generik: entri snapshot untuk
     * kunci ini tidak pernah ditulis/dihapus dari aplikasi ini.
     */
    fun isProtectedKey(key: String): Boolean = key.lowercase() in DENY_KEYS

    // Rentang wajar kunci dikenal: kunci -> (min, maks, wajib bilangan bulat)
    private val KNOWN_RANGES: Map<String, Triple<Double, Double, Boolean>> = mapOf(
        "screen_brightness" to Triple(1.0, 255.0, true),
        "screen_brightness_float" to Triple(0.01, 1.0, false),
        "screen_off_timeout" to Triple(5_000.0, 2_147_483_647.0, true), // maks = "tidak pernah" OEM
        "font_scale" to Triple(0.5, 2.0, false),
        "animator_duration_scale" to Triple(0.0, 10.0, false), // opsi pengembang sampai 10x
        "window_animation_scale" to Triple(0.0, 10.0, false), // opsi pengembang sampai 10x
        "transition_animation_scale" to Triple(0.0, 10.0, false), // opsi pengembang sampai 10x
        "peak_refresh_rate" to Triple(0.0, 360.0, false), // 0 = otomatis di sebagian OEM
        "min_refresh_rate" to Triple(0.0, 360.0, false), // 0 = otomatis di sebagian OEM
        "stay_on_while_plugged_in" to Triple(0.0, 7.0, true),
        "low_power" to Triple(0.0, 1.0, true),
        "screen_brightness_mode" to Triple(0.0, 1.0, true),
    )

    /**
     * Nilai [newValue] untuk kunci [key] dengan nilai asal
     * [currentValue]. Konservatif: kunci dikenal wajib dalam rentang
     * wajar, tipe harus sama dengan asal (int tetap int, boolean tetap
     * boolean, 0/1 tetap 0/1), kunci tak dikenal butuh konfirmasi
     * ekstra, dan lompatan ekstrem (>10x / <0,1x asal) disebut.
     */
    fun validateValue(key: String, currentValue: String?, newValue: String): ValueVerdict {
        val k = key.lowercase()
        val v = newValue.trim()
        if (k in DENY_KEYS) {
            return ValueVerdict(false, false, L10n.s(R.string.scan_kunci_ini_dilindungi_mengubahnya_6f6323))
        }
        if (!SAFE_VALUE.matches(v)) {
            return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_hanya_boleh_angka_7713fa))
        }
        val current = currentValue?.trim()
        val currentBool = current?.equals("true", true) == true ||
            current?.equals("false", true) == true
        val newBool = v.equals("true", true) || v.equals("false", true)
        if (currentBool != newBool && current != null) {
            return ValueVerdict(false, false, L10n.s(R.string.scan_tipe_nilai_harus_sama_a846f5, if (currentBool) "true/false" else "angka"))
        }
        if (newBool) return ValueVerdict(true, k !in KNOWN_RANGES, null)
        val num = v.toDoubleOrNull()
            ?: return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_bukan_angka_yang_7de7bf))
        // screen_off_timeout sah sampai Int.MAX_VALUE ("tidak pernah");
        // rentang per kunci di bawah yang membatasinya, bukan cap umum.
        if (!num.isFinite() || (k != "screen_off_timeout" && kotlin.math.abs(num) > 1_000_000.0)) {
            return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_terlalu_ekstrem_ditolak_a11b0d))
        }
        KNOWN_RANGES[k]?.let { (min, max, intOnly) ->
            if (intOnly && num % 1.0 != 0.0) {
                return ValueVerdict(false, false, L10n.s(R.string.scan_kunci_ini_bilangan_bulat_b44353, min, max))
            }
            if (num < min || num > max) {
                return ValueVerdict(
                    false, false,
                    L10n.s(R.string.scan_di_luar_rentang_wajar_6274f8, min, max),
                )
            }
            return ValueVerdict(true, false, null)
        }
        // Kunci vendor (tran_*/miui_*/samsung_*/oplus_*/vivo_* dst):
        // mode/enum kecil vs rate besar dibedakan; selalu konfirmasi
        // ekstra karena arti nilainya tidak terdokumentasi.
        vendorGroupOfKey(k)?.let { (_, label) ->
            val rateLike = listOf("rate", "hz", "fps").any { k.contains(it) }
            val modeLike = listOf("mode", "level", "type", "state", "enable").any { k.contains(it) }
            return when {
                rateLike && (num < 1.0 || num > 360.0) ->
                    ValueVerdict(false, false, L10n.s(R.string.scan_nilai_rate_vendor_di_cfb638))
                modeLike && (num < 0.0 || num > 10.0 || num % 1.0 != 0.0) ->
                    ValueVerdict(false, false, L10n.s(R.string.scan_mode_vendor_ini_enum_ea088a))
                else -> ValueVerdict(
                    true, true,
                    L10n.s(R.string.scan_kunci_vendor_tidak_terdokumentasi_b885fb, label),
                )
            }
        }
        val curNum = current?.toDoubleOrNull()
        if (curNum != null) {
            val curInt = current.toLongOrNull() != null
            if (curInt && num % 1.0 != 0.0) {
                return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_asal_bilangan_bulat_ad5fc0))
            }
            if ((curNum == 0.0 || curNum == 1.0) && num != 0.0 && num != 1.0) {
                return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_asal_0_1_ae97d8))
            }
            if (curNum >= 0.0 && num < 0.0) {
                return ValueVerdict(false, false, L10n.s(R.string.scan_nilai_asal_tidak_negatif_e993b7))
            }
            val extreme = curNum != 0.0 &&
                (kotlin.math.abs(num) > kotlin.math.abs(curNum) * 10.0 ||
                    (num != 0.0 && kotlin.math.abs(num) < kotlin.math.abs(curNum) / 10.0))
            return ValueVerdict(
                true, true,
                if (extreme) L10n.s(R.string.scan_lompatan_besar_dari_nilai_851d20, current, v)
                else L10n.s(R.string.scan_kunci_ini_tidak_dikenal_0eaf78),
            )
        }
        return ValueVerdict(true, true, L10n.s(R.string.scan_nilai_asal_tidak_terbaca_674733))
    }

    // ---------- Kunci setting ----------

    suspend fun scanKeys(): KeyScanResult = withContext(Dispatchers.IO) {
        val out = mutableListOf<HiddenKey>()
        val failed = mutableListOf<String>()
        var total = 0
        for (ns in listOf("system", "secure", "global")) {
            val r = shellArgv("settings", "--user", "0", "list", ns)
            if (r == null || !r.ok) {
                failed += ns
                continue
            }
            if (r.truncated) failed += "$ns (terpotong)"
            for (line in r.output.lines()) {
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                total++
                val k = line.substring(0, eq).trim()
                val v = line.substring(eq + 1)
                if (Optimizer.isValidSettingKey(ns, k) && keyMatches(k)) {
                    out += HiddenKey(ns, k, v.takeIf { it.isNotEmpty() })
                }
            }
        }
        KeyScanResult(
            out.sortedWith(compareBy({ it.namespace }, { it.key })),
            failed,
            total,
        )
    }

    suspend fun setKey(
        context: Context,
        ns: String,
        key: String,
        newValue: String,
        confirmedRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                val name = L10n.s(R.string.scan_kunci_tersembunyi_30bd8b, ns, key)
                if (!Optimizer.isValidSettingKey(ns, key)) {
                    return@withContext result(
                        context, name, false,
                        L10n.s(R.string.scan_namespace_kunci_tidak_sah_0ead76),
                    )
                }
                if (!SAFE_VALUE.matches(newValue.trim())) {
                    return@withContext result(context, name, false, L10n.s(R.string.scan_nilai_tidak_diizinkan_hanya_e839ac, newValue))
                }
                val value = newValue.trim()
                // Gerbang kunci vendor (tran_*/miui_*/samsung_*/
                // oplus_*/vivo_* dst): hanya ditulis bila HP ini merek
                // kelompok vendor itu atau kunci itu memang sudah ada.
                // Kunci hasil pindaian selalu sudah ada; gerbang ini
                // menutup jalur lain yang mungkin menciptakan kunci
                // vendor asing di merek lain (sukses palsu).
                val vendor = vendorGroupOfKey(key)
                if (vendor != null && vendor.first != deviceVendorGroup() &&
                    Optimizer.readSetting(ns, key) !is Optimizer.SettingRead.Present
                ) {
                    return@withContext result(
                        context, name, false,
                        L10n.s(R.string.scan_dilewati_kunci_adalah_kunci_ae1feb, key, vendor.second),
                    )
                }
                // Pagar rentang/tipe/denylist di lapisan inti, dinilai
                // terhadap nilai asal yang terbaca sekarang. Gagal baca
                // asal = nilai asal tidak diketahui untuk validasi tipe;
                // jalur snapshot di bawah tetap fail-closed untuk itu.
                val currentRead = Optimizer.readSetting(ns, key)
                val currentForGuard = when (currentRead) {
                    is Optimizer.SettingRead.Present -> currentRead.value
                    else -> null
                }
                val beforeKnown = currentRead !is Optimizer.SettingRead.Failed
                val verdict = validateValue(key, currentForGuard, value)
                if (!verdict.allowed) {
                    return@withContext result(
                        context, name, false,
                        L10n.s(R.string.scan_ditolak_pagar_nilai_2e2718, verdict.reason),
                    )
                }
                if (verdict.needsExtraConfirm && !confirmedRisk) {
                    return@withContext result(
                        context, name, false,
                        L10n.s(R.string.scan_butuh_konfirmasi_ekstra_tidak_23421c, verdict.reason),
                    )
                }
                // Nilai asal tiga keadaan: gagal baca BUKAN "tidak ada".
                // Snapshot id kanonis yang sama dengan Optimizer agar
                // kunci ini tidak punya dua pemilik snapshot.
                when (OptStore.snapshotLookup(context, "$ns/$key")) {
                    is OptStore.SnapshotLookup.Present -> Unit
                    is OptStore.SnapshotLookup.Unavailable ->
                        return@withContext result(
                            context, name, false,
                            L10n.s(R.string.scan_dibatalkan_snapshot_tidak_terbaca_09a752),
                        )
                    OptStore.SnapshotLookup.Missing -> {
                        val original = when (val read = Optimizer.readSetting(ns, key)) {
                            is Optimizer.SettingRead.Present -> read.value
                            Optimizer.SettingRead.Absent -> null
                            is Optimizer.SettingRead.Failed ->
                                return@withContext result(
                                    context, name, false,
                                    L10n.s(R.string.scan_dibatalkan_nilai_asal_tidak_ca5028, read.reason),
                                )
                        }
                        if (OptStore.snapshotOnce(context, "$ns/$key", original) ==
                            OptStore.SnapshotWrite.FAILED
                        ) {
                            return@withContext result(
                                context, name, false,
                                L10n.s(R.string.scan_dibatalkan_snapshot_gagal_disimpan_a98963),
                            )
                        }
                    }
                }
                val put = shellArgv("settings", "--user", "0", "put", ns, key, value)
                    ?: return@withContext result(context, name, false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
                if (!put.ok) {
                    return@withContext result(
                        context, name, false, L10n.s(R.string.scan_perintah_ditolak_hp_exit_41cd48, put.exitCode),
                    )
                }
                when (val back = Optimizer.readSetting(ns, key)) {
                    is Optimizer.SettingRead.Present -> {
                        val ok = Optimizer.valuesEqual(value, back.value)
                        if (ok) {
                            ChangeJournal.record(
                                context, FeatureLogic.JournalKind.SETTING,
                                name, "$ns/$key",
                                currentForGuard, beforeKnown, back.value,
                            )
                        }
                        result(
                            context, name, ok,
                            if (ok) L10n.s(R.string.scan_terverifikasi_tercatat_di_snapshot_f7daa3, value)
                            else L10n.s(R.string.scan_terverifikasi_sistem_mungkin_menimpa_2e6b8c, back.value),
                        )
                    }
                    Optimizer.SettingRead.Absent -> result(
                        context, name, false,
                        L10n.s(R.string.scan_terverifikasi_tidak_ada_sistem_d6abb1),
                    )
                    is Optimizer.SettingRead.Failed -> result(
                        context, name, false,
                        L10n.s(R.string.scan_baca_balik_gagal_belum_8837f0, back.reason),
                    )
                }
            }
        }

    // ---------- Menu tersembunyi ----------

    // Cache hasil pindai seumur proses: pindah tab dan kembali tidak
    // memindai ulang semua paket. Tombol Pindai Ulang memaksa segar;
    // hasil gagal tidak di-cache.
    @Volatile
    private var cachedActivityScan: ActivityScanResult? = null

    suspend fun scanActivities(
        context: Context,
        forceRefresh: Boolean = false,
    ): ActivityScanResult {
        if (!forceRefresh) cachedActivityScan?.let { return it }
        return scanActivitiesFresh(context).also { result ->
            if (!result.failed) cachedActivityScan = result
        }
    }

    private suspend fun scanActivitiesFresh(context: Context): ActivityScanResult =
        withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packagesOrNull = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
            }
        }.getOrNull()
        if (packagesOrNull == null) {
            return@withContext ActivityScanResult(emptyList(), failed = true, packagesScanned = 0)
        }
        val packages = packagesOrNull
        val out = mutableListOf<HiddenActivity>()
        for (info in packages) {
            if (info.packageName == context.packageName) continue
            if (info.applicationInfo?.enabled == false) continue
            val acts = info.activities ?: continue
            // Saring aktivitas dulu; label (IPC PackageManager) hanya
            // dimuat untuk paket yang benar-benar punya hasil.
            val matched = acts.filter { a ->
                a.exported && a.enabled && activityMatches(a.name)
            }
            if (matched.isEmpty()) continue
            val label = runCatching { info.applicationInfo?.loadLabel(pm)?.toString() }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: info.packageName
            val isSystem = info.applicationInfo != null &&
                (info.applicationInfo!!.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            for (a in matched) {
                out += HiddenActivity(info.packageName, label, a.name, isSystem, a.permission)
            }
        }
        ActivityScanResult(
            out.sortedWith(
                compareBy({ !it.isSystem }, { it.appLabel.lowercase() }, { it.activity }),
            ),
            failed = false,
            packagesScanned = packages.size,
        )
    }

    /**
     * Ada penerima broadcast kode rahasia ini di HP? Null = tidak bisa
     * dipastikan (query gagal) — UI menyebutnya apa adanya, tombol
     * tidak dimatikan hanya karena query tidak meyakinkan.
     */
    fun secretCodeHasReceiver(context: Context, code: String): Boolean? {
        if (!SECRET_CODE_FORMAT.matches(code)) return false
        val intent = Intent("android.provider.Telephony.SECRET_CODE")
            .setData(android.net.Uri.parse("android_secret_code://$code"))
        return runCatching {
            val pm = context.packageManager
            val receivers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(intent, PackageManager.MATCH_ALL)
            }
            receivers.isNotEmpty()
        }.getOrNull()
    }

    /** Buka aktivitas exported langsung. True = intent terkirim tanpa error. */
    fun launchActivity(context: Context, entry: HiddenActivity): Boolean = runCatching {
        context.startActivity(
            Intent().setClassName(entry.pkg, entry.activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    suspend fun sendSecretCode(context: Context, code: String): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                val name = L10n.s(R.string.scan_kode_rahasia_a442d9, code)
                if (!SECRET_CODE_FORMAT.matches(code)) {
                    return@withContext result(
                        context, name, false, L10n.s(R.string.scan_kode_tidak_sah_hanya_910c48),
                    )
                }
                val r = shellArgv(
                    "am", "broadcast", "--user", "0",
                    "-a", "android.provider.Telephony.SECRET_CODE",
                    "-d", "android_secret_code://$code",
                ) ?: return@withContext result(context, name, false, L10n.s(R.string.scan_shizuku_belum_siap_terputus_b8322d))
                result(
                    context, name, r.ok,
                    if (r.ok) L10n.s(R.string.scan_broadcast_terkirim_exit_0_b76390)
                    else L10n.s(R.string.scan_gagal_mengirim_broadcast_exit_c2a319, r.exitCode),
                )
            }
        }
}
