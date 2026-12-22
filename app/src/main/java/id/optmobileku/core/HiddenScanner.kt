package id.optmobileku.core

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

    val SECRET_CODES = listOf(
        SecretCode(
            "4636", "Info Telepon & Pengujian",
            "Menu Testing bawaan Android: info telepon, statistik pemakaian, baterai, Wi-Fi.",
        ),
        SecretCode(
            "8255", "Monitor Layanan GTalk",
            "Layar debug layanan Google lama — di kebanyakan HP modern penerimanya sudah tidak ada.",
        ),
        SecretCode(
            "7594", "Perilaku Tombol Power",
            "Layar lama pengubah aksi tombol power — umumnya tidak aktif lagi di Android baru.",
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
    private val VENDOR_KEY_PREFIXES: List<Pair<String, Pair<String, String>>> = listOf(
        "tran_" to ("transsion" to "Transsion (Infinix/Tecno/itel)"),
        "xos_" to ("transsion" to "Transsion (Infinix/Tecno/itel)"),
        "infinix" to ("transsion" to "Transsion (Infinix/Tecno/itel)"),
        "transsion" to ("transsion" to "Transsion (Infinix/Tecno/itel)"),
        "miui_" to ("xiaomi" to "Xiaomi (HyperOS/MIUI)"),
        "xiaomi_" to ("xiaomi" to "Xiaomi (HyperOS/MIUI)"),
        "hyperos_" to ("xiaomi" to "Xiaomi (HyperOS/MIUI)"),
        "samsung_" to ("samsung" to "Samsung (One UI)"),
        "sem_" to ("samsung" to "Samsung (One UI)"),
        "oneui_" to ("samsung" to "Samsung (One UI)"),
        "oplus_" to ("oppo" to "Oppo/Realme/OnePlus (ColorOS)"),
        "coloros_" to ("oppo" to "Oppo/Realme/OnePlus (ColorOS)"),
        "oppo_" to ("oppo" to "Oppo/Realme/OnePlus (ColorOS)"),
        "realme_" to ("oppo" to "Oppo/Realme/OnePlus (ColorOS)"),
        "vivo_" to ("vivo" to "Vivo/iQOO (Funtouch/OriginOS)"),
        "iqoo_" to ("vivo" to "Vivo/iQOO (Funtouch/OriginOS)"),
        "funtouch_" to ("vivo" to "Vivo/iQOO (Funtouch/OriginOS)"),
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
        OptStore.addLog(context, "$name ${if (ok) "✓" else "GAGAL"} — $detail")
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
        "screen_off_timeout" to Triple(5_000.0, 3_600_000.0, true),
        "font_scale" to Triple(0.5, 2.0, false),
        "animator_duration_scale" to Triple(0.0, 5.0, false),
        "window_animation_scale" to Triple(0.0, 5.0, false),
        "transition_animation_scale" to Triple(0.0, 5.0, false),
        "peak_refresh_rate" to Triple(24.0, 360.0, false),
        "min_refresh_rate" to Triple(1.0, 360.0, false),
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
            return ValueVerdict(false, false, "Kunci ini dilindungi — mengubahnya bisa mengunci akses HP, jadi ditolak.")
        }
        if (!SAFE_VALUE.matches(v)) {
            return ValueVerdict(false, false, "Nilai hanya boleh angka atau true/false.")
        }
        val current = currentValue?.trim()
        val currentBool = current?.equals("true", true) == true ||
            current?.equals("false", true) == true
        val newBool = v.equals("true", true) || v.equals("false", true)
        if (currentBool != newBool && current != null) {
            return ValueVerdict(false, false, "Tipe nilai harus sama dengan nilai asal (${if (currentBool) "true/false" else "angka"}).")
        }
        if (newBool) return ValueVerdict(true, k !in KNOWN_RANGES, null)
        val num = v.toDoubleOrNull()
            ?: return ValueVerdict(false, false, "Nilai bukan angka yang sah.")
        if (!num.isFinite() || kotlin.math.abs(num) > 1_000_000.0) {
            return ValueVerdict(false, false, "Nilai terlalu ekstrem — ditolak.")
        }
        KNOWN_RANGES[k]?.let { (min, max, intOnly) ->
            if (intOnly && num % 1.0 != 0.0) {
                return ValueVerdict(false, false, "Kunci ini bilangan bulat ($min–$max).")
            }
            if (num < min || num > max) {
                return ValueVerdict(
                    false, false,
                    "Di luar rentang wajar kunci ini ($min–$max) — ditolak demi keamanan layar/HP.",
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
                    ValueVerdict(false, false, "Nilai rate vendor di luar 1–360 — ditolak.")
                modeLike && (num < 0.0 || num > 10.0 || num % 1.0 != 0.0) ->
                    ValueVerdict(false, false, "Mode vendor ini enum kecil (bilangan bulat 0–10) — nilai di luar itu ditolak.")
                else -> ValueVerdict(
                    true, true,
                    "Kunci vendor $label tidak terdokumentasi — pastikan kamu tahu arti nilai ini.",
                )
            }
        }
        val curNum = current?.toDoubleOrNull()
        if (curNum != null) {
            val curInt = current.toLongOrNull() != null
            if (curInt && num % 1.0 != 0.0) {
                return ValueVerdict(false, false, "Nilai asal bilangan bulat — nilai baru juga harus bilangan bulat.")
            }
            if ((curNum == 0.0 || curNum == 1.0) && num != 0.0 && num != 1.0) {
                return ValueVerdict(false, false, "Nilai asal 0/1 (saklar) — nilai baru hanya boleh 0 atau 1.")
            }
            if (curNum >= 0.0 && num < 0.0) {
                return ValueVerdict(false, false, "Nilai asal tidak negatif — nilai negatif ditolak.")
            }
            val extreme = curNum != 0.0 &&
                (kotlin.math.abs(num) > kotlin.math.abs(curNum) * 10.0 ||
                    (num != 0.0 && kotlin.math.abs(num) < kotlin.math.abs(curNum) / 10.0))
            return ValueVerdict(
                true, true,
                if (extreme) "Lompatan besar dari nilai asal ($current → $v) pada kunci tak dikenal."
                else "Kunci ini tidak dikenal aplikasi — arti dan rentang amannya tidak terdokumentasi.",
            )
        }
        return ValueVerdict(true, true, "Nilai asal tidak terbaca sebagai angka — kunci tak dikenal butuh konfirmasi ekstra.")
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
                val name = "Kunci tersembunyi $ns/$key"
                if (!Optimizer.isValidSettingKey(ns, key)) {
                    return@withContext result(
                        context, name, false,
                        "Namespace/kunci tidak sah — ditolak sebelum perintah jalan",
                    )
                }
                if (!SAFE_VALUE.matches(newValue.trim())) {
                    return@withContext result(context, name, false, "Nilai '$newValue' tidak diizinkan (hanya angka/true/false)")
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
                        "Dilewati: kunci $key adalah kunci vendor ${vendor.second}, " +
                            "HP ini bukan merek itu dan kuncinya tidak ada — " +
                            "kunci vendor tidak diciptakan di merek lain",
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
                        "Ditolak pagar nilai: ${verdict.reason}",
                    )
                }
                if (verdict.needsExtraConfirm && !confirmedRisk) {
                    return@withContext result(
                        context, name, false,
                        "Butuh konfirmasi ekstra: ${verdict.reason} Tidak ada yang diubah.",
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
                            "Dibatalkan: snapshot tidak terbaca — tidak ada yang diubah (dibatalkan demi keamanan)",
                        )
                    OptStore.SnapshotLookup.Missing -> {
                        val original = when (val read = Optimizer.readSetting(ns, key)) {
                            is Optimizer.SettingRead.Present -> read.value
                            Optimizer.SettingRead.Absent -> null
                            is Optimizer.SettingRead.Failed ->
                                return@withContext result(
                                    context, name, false,
                                    "Dibatalkan: nilai asal tidak terbaca (${read.reason}) — " +
                                        "tidak ada yang diubah (dibatalkan demi keamanan)",
                                )
                        }
                        if (OptStore.snapshotOnce(context, "$ns/$key", original) ==
                            OptStore.SnapshotWrite.FAILED
                        ) {
                            return@withContext result(
                                context, name, false,
                                "Dibatalkan: snapshot gagal disimpan/terverifikasi — tidak ada yang diubah",
                            )
                        }
                    }
                }
                val put = shellArgv("settings", "--user", "0", "put", ns, key, value)
                    ?: return@withContext result(context, name, false, "Shizuku belum siap/terputus")
                if (!put.ok) {
                    return@withContext result(
                        context, name, false, "Perintah ditolak HP (exit ${put.exitCode})",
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
                            if (ok) "→ $value ✓ terverifikasi (tercatat di snapshot, ikut Pulihkan Semua)"
                            else "Terverifikasi: ${back.value} — sistem mungkin menimpa nilai ini (cerminan vendor)",
                        )
                    }
                    Optimizer.SettingRead.Absent -> result(
                        context, name, false,
                        "Terverifikasi: tidak ada — sistem mungkin menimpa nilai ini (cerminan vendor)",
                    )
                    is Optimizer.SettingRead.Failed -> result(
                        context, name, false,
                        "Baca-balik gagal (${back.reason}) — belum terverifikasi",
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
                val name = "Kode rahasia *#*#$code#*#*"
                if (!SECRET_CODE_FORMAT.matches(code)) {
                    return@withContext result(
                        context, name, false, "Kode tidak sah — hanya angka, ditolak sebelum perintah jalan",
                    )
                }
                val r = shellArgv(
                    "am", "broadcast", "--user", "0",
                    "-a", "android.provider.Telephony.SECRET_CODE",
                    "-d", "android_secret_code://$code",
                ) ?: return@withContext result(context, name, false, "Shizuku belum siap/terputus")
                result(
                    context, name, r.ok,
                    if (r.ok) "Broadcast terkirim (exit 0) — cek layar HP; tidak semua HP punya penerima kode ini"
                    else "Gagal mengirim broadcast (exit ${r.exitCode})",
                )
            }
        }
}
