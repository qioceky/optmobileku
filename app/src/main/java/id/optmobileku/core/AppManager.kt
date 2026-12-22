package id.optmobileku.core

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.usage.StorageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.webkit.WebView
import java.io.File
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Manajemen aplikasi Opt Mobileku v0.2 — semua lewat shell Shizuku,
 * semua reversibel, semua tercatat di log, dan status penting dibaca
 * balik untuk verifikasi (bukan sekadar percaya exit code).
 *
 * DAFTAR LINDUNG tidak bisa dinonaktifkan / dibekukan / dicopot dari
 * aplikasi ini: aplikasi inti sistem + peran dinamis (launcher, keyboard,
 * dialer bawaan) + Shizuku + Opt Mobileku sendiri.
 */
object AppManager {

    /** Tier risiko aksi destruktif/pembatas untuk satu aplikasi. */
    enum class RiskTier(val label: String) {
        TERKUNCI("Terkunci"),
        TINGGI("Risiko tinggi"),
        SEDANG("Risiko sedang"),
        AMAN("Risiko rendah"),
    }

    data class AppEntry(
        val pkg: String,
        val label: String,
        val isSystem: Boolean,
        val enabled: Boolean,
        val protectedReason: String?,
        /** False = tercopot untuk user 0 (APK sistem masih ada, bisa dipulihkan). */
        val installedForUser0: Boolean = true,
        val riskTier: RiskTier = RiskTier.AMAN,
        val riskReason: String? = null,
        /** Ukuran berkas APK (+split) nyata di disk; null = tidak terbaca. */
        val apkSizeBytes: Long? = null,
        /**
         * Alasan label "Umum dicopot" (daftar terkurasi konservatif),
         * atau null. Hanya terisi untuk aplikasi sistem yang tidak
         * terlindungi dan tier-nya bukan TINGGI/TERKUNCI — daftar
         * lindung + tier selalu menang atas label ini.
         */
        val bloatwareReason: String? = null,
        /** Pra-hitung untuk pencarian: filter tidak lowercase ulang per ketukan. */
        val labelLower: String = label.lowercase(),
        val pkgLower: String = pkg.lowercase(),
    )

    /** Ukuran satu aplikasi: APK selalu diusahakan nyata; data/cache
     *  hanya bila akses statistik penggunaan diberikan user. */
    data class AppSize(
        val apkBytes: Long?,
        val dataBytes: Long?,
        val cacheBytes: Long?,
        val usageAccessGranted: Boolean,
    )

    /** Satu izin privasi aplikasi: keadaan terberi saat ini. */
    data class PrivacyState(
        val permission: String,
        val label: String,
        val granted: Boolean,
        /** True bila izin ini dicabut lewat Opt Mobileku (bisa diberikan lagi dari sini). */
        val revokedByUs: Boolean,
    )

    data class AppDetailState(
        val bucketLabel: String?,
        val dozeWhitelisted: Boolean?,
        val backgroundIgnored: Boolean?,
        val installedForUser0: Boolean?,
        val suspended: Boolean?,
        /** Mode AppOps WAKE_LOCK terbaca (allow/ignore/default/...), null = tidak diketahui. */
        val wakeLockMode: String? = null,
        /** Masuk daftar hitam data latar netpolicy; null = probe tidak menjawab. */
        val netpolicyRestricted: Boolean? = null,
        /** Game Mode resmi terbaca; null = tidak diketahui/tidak didukung. */
        val gameMode: String? = null,
        /** Izin privasi terberi + yang dicabut dari sini. */
        val privacyPermissions: List<PrivacyState> = emptyList(),
    )

    // Package inti yang hardcoded dilindungi (di luar peran dinamis).
    private val HARD_PROTECTED = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.providers.settings",
        "com.android.providers.media",
        "com.android.providers.media.module",
        "com.android.providers.downloads",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.android.shell",
        "moe.shizuku.privileged.api",
        "com.android.keychain",
        "com.android.certinstaller",
        "com.google.android.permissioncontroller",
        "com.google.android.providers.media.module",
        "com.android.providers.telephony",
        "com.android.providers.contacts",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.documentsui",
        "com.android.externalstorage",
        "com.android.captiveportallogin",
        "com.android.emergency",
        "com.android.cellbroadcastreceiver",
        "com.android.stk",
        "com.android.carrierconfig",
        "com.android.inputdevices",
        "com.android.managedprovisioning",
    )

    // Komponen kritis OEM (keamanan/izin/power/launcher/telepon) yang
    // dikenal luas per merek. Daftar lindung tidak lagi AOSP/Google-
    // sentris: mencopot komponen ini bisa merusak izin, autostart,
    // atau keamanan HP merek tersebut. Bila ragu, package tidak
    // dimasukkan — tier risiko tetap menjaga sisanya.
    private val OEM_CRITICAL = setOf(
        // Xiaomi / HyperOS-MIUI
        "com.miui.securitycenter", "com.miui.home", "com.miui.powerkeeper",
        "com.miui.notification", "com.xiaomi.finddevice",
        "com.miui.packageinstaller", "com.xiaomi.simactivate.service",
        // Samsung / One UI
        "com.sec.android.app.launcher", "com.samsung.android.dialer",
        "com.samsung.android.incallui", "com.samsung.android.messaging",
        "com.samsung.android.honeyboard",
        "com.samsung.android.providers.contacts",
        "com.samsung.android.permissioncontroller",
        "com.samsung.android.packageinstaller",
        // Oppo / Realme / OnePlus ColorOS
        "com.coloros.securitypermission", "com.coloros.safecenter",
        "com.oppo.launcher", "com.coloros.launcher", "com.oplus.launcher",
        "com.coloros.phonemanager", "com.oplus.phonemanager",
        "com.coloros.oppoguardelf",
        // Vivo / iQOO
        "com.vivo.permissionmanager", "com.iqoo.secure",
        "com.vivo.launcher", "com.bbk.launcher2",
        // Transsion / XOS-HiOS
        "com.transsion.hilauncher", "com.transsion.phonemaster",
    )

    // Awalan package komponen keamanan/izin OEM yang selalu kritis.
    private val OEM_CRITICAL_PREFIXES = listOf(
        "com.miui.security", "com.samsung.android.knox",
        "com.coloros.security", "com.oplus.security",
        "com.vivo.permission", "com.iqoo.secure",
    )

    /** Alasan perlindungan komponen kritis OEM, atau null. */
    private fun oemCriticalReason(pkg: String): String? = when {
        pkg in OEM_CRITICAL -> "Komponen kritis OEM (keamanan/izin/power/launcher)"
        OEM_CRITICAL_PREFIXES.any { pkg.startsWith(it) } ->
            "Komponen keamanan/izin OEM"
        else -> null
    }

    // sharedUserId yang menandakan komponen inti sistem.
    private val SYSTEM_SHARED_UIDS = setOf(
        "android.uid.system", "android.uid.phone", "android.uid.bluetooth",
        "android.uid.nfc", "android.uid.shell",
    )

    // Semua perintah internal argv (tanpa shell): nama package adalah
    // satu argumen utuh, tidak pernah ditafsirkan shell.
    private fun shellArgv(vararg argv: String): ShizukuCtl.ShellResult? =
        ShizukuCtl.execArgvBlocking(argv.toList(), ShizukuCtl.TIMEOUT_LONG_MS)

    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val BUCKET_NAMES = setOf(
        "active", "working_set", "frequent", "rare", "restricted", "never",
    )

    fun isValidPackage(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg)

    /**
     * Daftar bloatware terkurasi KONSERVATIF (v0.8): hanya package
     * pra-pasang yang dikenal luas sebagai bloatware, reversibel
     * (aplikasi sistem, bisa install-existing), dan bukan komponen
     * kritis/peran aktif. Label ini hanya petunjuk "umum dicopot" —
     * tidak ada aksi otomatis/massal dari daftar ini; copot tetap per
     * aplikasi dengan pratinjau+konfirmasi, dan daftar lindung +
     * tier risiko selalu menang (label tidak tampil untuk yang
     * terlindungi / tier TINGGI / TERKUNCI). Bila ragu, package tidak
     * dimasukkan — daftar pendek yang aman lebih baik daripada
     * panjang yang merusak HP orang.
     */
    private val CURATED_BLOATWARE: Map<String, String> = mapOf(
        "com.google.android.music" to
            "Play Musik — layanannya sudah ditutup Google, aplikasi sisa pra-pasang",
        "com.google.android.videos" to
            "Google TV/Film pra-pasang — jarang dipakai, bisa dipasang lagi dari Play Store",
        "com.google.android.apps.tachyon" to
            "Google Meet (Duo) lama pra-pasang — versi barunya terpisah di Play Store",
        "com.google.android.apps.wellbeing" to
            "Digital Wellbeing — pemantau waktu layar, tidak dibutuhkan fungsi HP lain",
        "com.google.android.feedback" to
            "Market Feedback Agent — pengirim laporan crash lama, tanpa fungsi pengguna",
        "com.google.android.partnersetup" to
            "Partner Setup — penyiapan mitra lama, tanpa fungsi pengguna",
        "com.android.bookmarkprovider" to
            "Bookmark Provider lama — sisa browser generasi lama",
        "com.android.providers.partnerbookmarks" to
            "Partner Bookmarks — bookmark promosi mitra pra-pasang",
        "com.android.dreams.basic" to
            "Screensaver bawaan (Daydream) — hiasan layar saat diisi daya",
        "com.android.dreams.phototable" to
            "Screensaver foto (Daydream) — hiasan layar saat diisi daya",
        "com.android.egg" to
            "Easter egg Android — mainan tersembunyi versi Android",
        "com.facebook.katana" to
            "Facebook pra-pasang dari pabrik — bisa dipasang lagi dari Play Store",
        "com.facebook.system" to
            "Facebook System — pendamping pra-pasang Facebook",
        "com.facebook.appmanager" to
            "Facebook App Manager — pengelola pra-pasang Facebook",
        "com.facebook.services" to
            "Facebook Services — layanan pendamping pra-pasang Facebook",
        "com.miui.analytics" to
            "MIUI Analytics — pengumpul statistik Xiaomi",
        "com.miui.msa.global" to
            "MSA Xiaomi — layanan iklan sistem MIUI/HyperOS",
        "com.xiaomi.mipicks" to
            "GetApps Xiaomi — toko aplikasi kedua pra-pasang",
    )

    /**
     * Alasan label "Umum dicopot" untuk package ini, atau null.
     * Syarat semua harus terpenuhi: ada di daftar terkurasi, aplikasi
     * sistem (reversibel), tidak terlindungi, tier bukan
     * TINGGI/TERKUNCI.
     */
    fun bloatwareReason(
        pkg: String,
        isSystem: Boolean,
        protectedReason: String?,
        riskTier: RiskTier,
    ): String? {
        if (!isSystem || protectedReason != null) return null
        if (riskTier == RiskTier.TINGGI || riskTier == RiskTier.TERKUNCI) return null
        return CURATED_BLOATWARE[pkg]
    }

    /**
     * Peran kritis AKTIF saat ini: package -> alasan perlindungan.
     * Dihitung dari keadaan perangkat sekarang (bukan daftar basi),
     * tanpa izin baru: resolusi intent bawaan, Settings.Secure,
     * Telephony/Telecom, WebView aktif, admin perangkat aktif, dan
     * VPN always-on. Package VPN yang sedang aktif tapi bukan
     * always-on tidak bisa diidentifikasi tanpa izin khusus, jadi
     * tidak diklaim terdeteksi.
     */
    /**
     * Hasil deteksi peran kritis: peta terlindungi + daftar peran
     * kritis yang GAGAL terdeteksi. Kegagalan deteksi tidak boleh
     * fail-open (keyboard/launcher yang tidak terdeteksi lalu boleh
     * dinonaktifkan): aksi membatasi ditolak fail-closed di
     * [guardProtected] selama ada peran kritis yang gagal.
     */
    data class DynamicProtection(
        val protected: Map<String, String>,
        val failedCriticalRoles: List<String>,
    )

    fun dynamicProtected(context: Context): Map<String, String> =
        dynamicProtectedDetailed(context).protected

    fun dynamicProtectedDetailed(context: Context): DynamicProtection {
        val out = mutableMapOf<String, String>()
        val failed = mutableListOf<String>()
        fun protect(pkg: String?, reason: String) {
            if (!pkg.isNullOrBlank() && pkg !in out) out[pkg] = reason
        }
        val pm = context.packageManager
        // null = tidak ada peran itu (wajar untuk sebagian peran);
        // exception = deteksi gagal. Launcher + keyboard adalah peran
        // kritis: null pun dianggap gagal deteksi.
        fun resolvePkg(intent: Intent, role: String, critical: Boolean): String? {
            val pkg = try {
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
            } catch (_: Exception) {
                failed += role
                return null
            }
            if (pkg.isNullOrBlank() && critical) failed += role
            return pkg
        }
        protect(
            resolvePkg(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                "launcher bawaan", critical = true,
            ),
            "Launcher bawaan",
        )
        protect(
            resolvePkg(Intent(Intent.ACTION_DIAL), "telepon bawaan", critical = false),
            "Telepon bawaan",
        )
        protect(
            resolvePkg(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
                "browser bawaan", critical = false,
            ),
            "Browser bawaan",
        )
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }
            .getOrNull()?.let { protect(it, "SMS bawaan") }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                protect(tm?.defaultDialerPackage, "Dialer bawaan")
            }
        }
        try {
            protect(WebView.getCurrentWebViewPackage()?.packageName, "Penyedia WebView aktif")
        } catch (_: Exception) {
            failed += "penyedia WebView aktif"
        }
        val resolver = context.contentResolver
        fun secureString(key: String): String? =
            runCatching { Settings.Secure.getString(resolver, key) }.getOrNull()
        fun protectComponent(value: String?, reason: String) {
            val cn = value?.let { ComponentName.unflattenFromString(it) }
            protect(cn?.packageName ?: value?.substringBefore('/')?.takeIf { it.contains('.') }, reason)
        }
        val inputMethod = secureString(Settings.Secure.DEFAULT_INPUT_METHOD)
        if (inputMethod.isNullOrBlank()) {
            // Keyboard bawaan tidak terdeteksi: jangan fail-open,
            // menonaktifkan keyboard aktif bisa mengunci layar kunci.
            failed += "keyboard bawaan"
        }
        protectComponent(inputMethod, "Keyboard bawaan")
        // Layanan aksesibilitas + pendengar notifikasi yang sedang aktif:
        // daftar komponen dipisah ':' di Settings.Secure.
        secureString(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.forEach { protectComponent(it, "Layanan aksesibilitas aktif") }
        secureString("enabled_notification_listeners")
            ?.split(':')?.forEach { protectComponent(it, "Pendengar notifikasi aktif") }
        protectComponent(secureString("autofill_service"), "Layanan autofill bawaan")
        protectComponent(secureString("voice_interaction_service"), "Asisten suara bawaan")
        // VPN always-on: nama package-nya tercatat di Settings.Secure.
        protect(secureString("always_on_vpn_app"), "VPN always-on aktif")
        runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE)
                as? DevicePolicyManager
            dpm?.activeAdmins?.forEach { protect(it.packageName, "Admin perangkat aktif") }
        }
        return DynamicProtection(out, failed.distinct())
    }

    /** Alasan perlindungan sebuah package, atau null bila boleh diubah. */
    fun protectedReason(context: Context, pkg: String): String? {
        if (pkg == context.packageName) return "Opt Mobileku sendiri"
        if (pkg in HARD_PROTECTED) return "Aplikasi inti sistem"
        oemCriticalReason(pkg)?.let { return it }
        return dynamicProtected(context)[pkg]
    }

    private fun protectedReason(
        context: Context,
        pkg: String,
        dynamic: Map<String, String>,
    ): String? = when {
        pkg == context.packageName -> "Opt Mobileku sendiri"
        pkg in HARD_PROTECTED -> "Aplikasi inti sistem"
        oemCriticalReason(pkg) != null -> oemCriticalReason(pkg)
        else -> dynamic[pkg]
    }

    /** Tier risiko satu package dihitung ulang di core (bukan label UI). */
    private fun riskTierOf(context: Context, pkg: String): Pair<RiskTier, String?> {
        protectedReason(context, pkg)?.let { return RiskTier.TERKUNCI to it }
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong(),
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES,
                )
            }
        }.getOrNull()
        val appInfo = info?.applicationInfo
        val sharedUid = info?.sharedUserId
        val persistent = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
        val isSystem = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        return when {
            sharedUid in SYSTEM_SHARED_UIDS ->
                RiskTier.TINGGI to "Berbagi UID sistem ($sharedUid)"
            persistent -> RiskTier.TINGGI to "Proses persisten sistem"
            isSystem -> RiskTier.SEDANG to "Aplikasi sistem — fitur lain bisa bergantung padanya"
            else -> RiskTier.AMAN to null
        }
    }

    /** User foreground saat ini menurut shell, atau null bila tak terbaca. */
    private fun currentUserId(): Int? =
        shellArgv("am", "get-current-user")?.takeIf { it.ok }
            ?.output?.trim()?.lines()?.firstOrNull()?.trim()?.toIntOrNull()

    /**
     * Gerbang inti daftar lindung. Mengembalikan hasil penolakan bila
     * aksi ini dilarang untuk package terlindungi, atau null bila boleh
     * jalan. Arah pemulihan (aktifkan, cairkan, izinkan, pulihkan)
     * sengaja tetap boleh agar tidak ada keadaan terkunci tanpa jalan
     * pulang; arah membatasi/menghapus yang ditolak di sini, di lapisan
     * inti — bukan hanya disembunyikan UI.
     */
    private fun guardProtected(
        context: Context,
        pkg: String,
        name: String,
        recoveryDirection: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult? {
        if (recoveryDirection) return null
        protectedReason(context, pkg)?.let { reason ->
            return result(
                context, name, false,
                "Dilindungi: $reason — aksi ditolak di lapisan inti",
            )
        }
        // Fail-closed: peran kritis (launcher/keyboard/WebView) yang
        // gagal terdeteksi berarti daftar lindung mungkin tidak
        // lengkap — aksi membatasi ditolak, bukan diloloskan.
        val failedRoles = dynamicProtectedDetailed(context).failedCriticalRoles
        if (failedRoles.isNotEmpty()) {
            return result(
                context, name, false,
                "Dibatalkan demi keamanan: deteksi peran kritis gagal " +
                    "(${failedRoles.joinToString(", ")}), jadi daftar lindung " +
                    "mungkin tidak lengkap. Aksi membatasi tidak dijalankan " +
                    "agar launcher/keyboard aktif tidak ikut ternonaktifkan.",
            )
        }
        // Tier TINGGI terkunci di core: wajib konfirmasi kuat eksplisit
        // dari UI (ketik RISIKO), bukan hanya label peringatan.
        val (tier, tierReason) = riskTierOf(context, pkg)
        if (tier == RiskTier.TINGGI && !confirmedHighRisk) {
            return result(
                context, name, false,
                "Risiko tinggi (${tierReason ?: "komponen sistem"}) — aksi ini " +
                    "butuh konfirmasi kuat di layar detail aplikasi sebelum " +
                    "boleh jalan. Tidak ada yang diubah.",
            )
        }
        // Cakupan user 0: sebagian perintah shell (mis. whitelist
        // Doze) tidak menerima --user dan menyasar user foreground.
        // Bila user foreground bukan 0 (ruang kedua/Secure Folder
        // aktif), aksi membatasi ditolak agar tidak mengenai profil
        // yang salah.
        val currentUser = currentUserId()
        if (currentUser == null) {
            return result(
                context, name, false,
                "Dibatalkan demi keamanan: user foreground tidak terbaca, jadi " +
                    "cakupan profil utama tidak bisa dipastikan. Periksa Shizuku " +
                    "lalu coba lagi.",
            )
        }
        if (currentUser != 0) {
            return result(
                context, name, false,
                "Ditolak: profil yang sedang aktif saat ini $currentUser, bukan profil utama " +
                    "(profil utama). Opt Mobileku hanya mengubah profil utama — " +
                    "kembali ke profil utama dulu.",
            )
        }
        return null
    }

    /** Satu-satunya definisi "aktif" untuk daftar, detail, dan baca-balik. */
    private fun isEnabledNow(context: Context, pkg: String, appInfo: ApplicationInfo?): Boolean {
        val setting = runCatching {
            context.packageManager.getApplicationEnabledSetting(pkg)
        }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        return setting != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
            setting != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER &&
            setting != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED &&
            (appInfo?.enabled ?: true)
    }

    private fun appInfoOrNull(context: Context, pkg: String): ApplicationInfo? =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getApplicationInfo(
                    pkg,
                    PackageManager.ApplicationInfoFlags.of(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong(),
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(
                    pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES,
                )
            }
        }.getOrNull()

    /**
     * Muat daftar semua aplikasi (user + sistem), TERMASUK aplikasi
     * sistem yang sudah tercopot untuk user 0
     * (MATCH_UNINSTALLED_PACKAGES) agar tombol Pulihkan tetap
     * terjangkau sesudah copot. Berat — panggil dari IO.
     */
    /** Hasil muat daftar aplikasi: gagal muat dibedakan dari kosong. */
    sealed class LoadAppsResult {
        data class Ok(
            val apps: List<AppEntry>,
            /** Peran kritis yang gagal terdeteksi (daftar lindung ragu). */
            val failedCriticalRoles: List<String>,
        ) : LoadAppsResult()

        data class Failed(val reason: String) : LoadAppsResult()
    }

    suspend fun loadApps(context: Context): List<AppEntry> =
        (loadAppsResult(context) as? LoadAppsResult.Ok)?.apps ?: emptyList()

    // Cache daftar seumur proses: masuk tab Aplikasi berulang tidak
    // membayar label+ukuran+enabled-setting semua paket lagi.
    // Invalidasi konservatif: tombol Muat Ulang (force), aksi massal
    // (invalidateAppsCache), dan sesudah aksi satu aplikasi entri itu
    // saja yang disegarkan (refreshAppEntry). Cache hanya untuk
    // tampilan daftar — pagar aksi di inti selalu memeriksa ulang
    // daftar lindung segar sebelum mengubah apa pun, jadi cache basi
    // tidak bisa meloloskan aksi destruktif.
    @Volatile
    private var cachedApps: LoadAppsResult.Ok? = null
    private val appsCacheLock = Any()

    fun invalidateAppsCache() {
        synchronized(appsCacheLock) { cachedApps = null }
    }

    private fun entryFor(
        context: Context,
        info: PackageInfo,
        dynamic: Map<String, String>,
    ): AppEntry {
        val pm = context.packageManager
        val appInfo = info.applicationInfo
        val isSystem = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val installed = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_INSTALLED) != 0
        val reason = protectedReason(context, info.packageName, dynamic)
        val sharedUid = info.sharedUserId
        val persistent = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
        val (tier, riskReason) = when {
            reason != null -> RiskTier.TERKUNCI to reason
            sharedUid in SYSTEM_SHARED_UIDS ->
                RiskTier.TINGGI to "Berbagi UID sistem ($sharedUid)"
            persistent -> RiskTier.TINGGI to "Proses persisten sistem"
            isSystem -> RiskTier.SEDANG to "Aplikasi sistem — fitur lain bisa bergantung padanya"
            else -> RiskTier.AMAN to null
        }
        return AppEntry(
            pkg = info.packageName,
            label = runCatching { appInfo?.loadLabel(pm)?.toString() }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: info.packageName,
            isSystem = isSystem,
            enabled = installed && isEnabledNow(context, info.packageName, appInfo),
            protectedReason = reason,
            installedForUser0 = installed,
            riskTier = tier,
            riskReason = riskReason,
            apkSizeBytes = apkSizeBytes(appInfo),
            bloatwareReason = bloatwareReason(info.packageName, isSystem, reason, tier),
        )
    }

    suspend fun loadAppsResult(
        context: Context,
        forceRefresh: Boolean = false,
    ): LoadAppsResult {
        if (!forceRefresh) cachedApps?.let { return it }
        return withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val protection = dynamicProtectedDetailed(context)
            val dynamic = protection.protected
            val packages = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong(),
                        ),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)
                }
            }.getOrNull() ?: run {
                // Gagal muat tidak menyisakan cache lama yang bisa
                // bangkit lagi dan menyembunyikan kegagalan ini.
                invalidateAppsCache()
                return@withContext LoadAppsResult.Failed(
                    "Daftar aplikasi gagal dibaca dari sistem — ini kegagalan muat, " +
                        "bukan berarti tidak ada aplikasi. Coba muat ulang.",
                )
            }
            val apps = packages.map { info -> entryFor(context, info, dynamic) }
                .sortedWith(compareBy({ it.labelLower }))
            LoadAppsResult.Ok(apps, protection.failedCriticalRoles).also { ok ->
                synchronized(appsCacheLock) { cachedApps = ok }
            }
        }
    }

    /**
     * Segarkan SATU entri sesudah aksi pada aplikasi itu, lalu tambal
     * cache. Null = tidak ada cache / paket gagal dibaca; pemanggil
     * jatuh ke muat penuh. Paket yang benar-benar hilang dicabut dari
     * daftar (bukan dipertahankan basi).
     */
    suspend fun refreshAppEntry(context: Context, pkg: String): LoadAppsResult.Ok? =
        withContext(Dispatchers.IO) {
            val current = cachedApps ?: return@withContext null
            val pm = context.packageManager
            // NameNotFound = paket benar-benar hilang (cabut dari
            // daftar); kegagalan lain = jangan tebak, muat penuh saja.
            val info = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong(),
                        ),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                }
            } catch (e: PackageManager.NameNotFoundException) {
                null
            } catch (e: Exception) {
                return@withContext null
            }
            val protection = dynamicProtectedDetailed(context)
            val updated = if (info == null) {
                current.apps.filter { it.pkg != pkg }
            } else {
                val fresh = entryFor(context, info, protection.protected)
                (current.apps.filter { it.pkg != pkg } + fresh)
                    .sortedWith(compareBy({ it.labelLower }))
            }
            LoadAppsResult.Ok(updated, protection.failedCriticalRoles).also { ok ->
                synchronized(appsCacheLock) { cachedApps = ok }
            }
        }

    // ---------- Ukuran aplikasi ----------

    /**
     * Ukuran berkas APK nyata (base + split) dari disk. Ini ukuran
     * berkas pemasangan saja — bukan data/cache, dan tidak butuh izin
     * apa pun. Null bila path tidak terbaca (jangan karang angka).
     */
    private fun apkSizeBytes(appInfo: ApplicationInfo?): Long? {
        val base = appInfo?.sourceDir ?: return null
        var total = 0L
        var any = false
        val paths = listOf(base) + (appInfo.splitSourceDirs?.toList() ?: emptyList())
        for (path in paths) {
            val len = runCatching { File(path).length() }.getOrDefault(0L)
            if (len > 0L) {
                total += len
                any = true
            }
        }
        return if (any) total else null
    }

    /**
     * True bila user sudah memberi "Akses penggunaan" (Usage Access)
     * ke Opt Mobileku di Pengaturan. Ini BUKAN izin manifest baru:
     * aplikasi tidak mendeklarasikan PACKAGE_USAGE_STATS dan tidak
     * memintanya diam-diam — tanpa akses ini, data/cache ditampilkan
     * "tidak diketahui" dan user ditawari membuka pengaturannya.
     */
    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Buka Pengaturan > Akses penggunaan. False bila tidak terbuka. */
    fun openUsageAccessSettings(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /**
     * Ukuran aplikasi untuk detail: APK dari berkas nyata; data +
     * cache dari StorageStatsManager HANYA bila akses penggunaan
     * diberikan (jalur sah Android untuk angka ini). Tanpa akses,
     * data/cache null = "tidak diketahui", bukan tebakan.
     */
    suspend fun loadAppSize(context: Context, pkg: String): AppSize =
        withContext(Dispatchers.IO) {
            val apk = apkSizeBytes(appInfoOrNull(context, pkg))
            val granted = hasUsageAccess(context)
            if (!granted || !isValidPackage(pkg)) {
                return@withContext AppSize(apk, null, null, granted)
            }
            val stats = runCatching {
                val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE)
                    as? StorageStatsManager ?: return@runCatching null
                ssm.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle(),
                )
            }.getOrNull()
            AppSize(
                apkBytes = apk,
                dataBytes = stats?.dataBytes,
                cacheBytes = stats?.cacheBytes,
                usageAccessGranted = true,
            )
        }

    // ---------- Baca status detail (read-back) ----------

    private fun bucketLabelFromCode(code: Int): String = when (code) {
        10 -> "Aktif (10)"
        20 -> "Sering dipakai (20)"
        30 -> "Kadang (30)"
        40 -> "Jarang (40)"
        45 -> "Dibatasi (45)"
        50 -> "Tidak pernah (50)"
        else -> "Kode $code"
    }

    // ---------- Pembaca status ringan (detail, jurnal, probe) ----------

    private fun readBucketCode(pkg: String): Int? =
        shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.takeIf { it.ok }
            ?.output?.trim()?.lines()?.firstOrNull()?.trim()?.toIntOrNull()

    private fun readDozeWhitelisted(pkg: String): Boolean? {
        val result = shellArgv("dumpsys", "deviceidle", "whitelist")?.takeIf { it.ok }
            ?: return null
        val found = result.output
            .lines().map { it.trim().removePrefix("system-excidle,").removePrefix("user,") }
            .any { it == pkg || it.endsWith(",$pkg") || it == "user,$pkg" }
        // Output terpotong + tidak ketemu = tidak diketahui, bukan "tidak".
        return if (!found && result.truncated) null else found
    }

    private fun readAppOpMode(pkg: String, op: String): String? {
        val out = shellArgv("cmd", "appops", "get", "--user", "0", pkg, op)
            ?.takeIf { it.ok }?.output ?: return null
        return FeatureLogic.parseAppOpMode(out, op)
    }

    private fun readBackgroundIgnored(pkg: String): Boolean? {
        // Dua op yang ditulis aksi Batasi Background harus dua-duanya
        // terbaca; satu saja gagal baca = status tidak diketahui.
        val any = readAppOpMode(pkg, "RUN_ANY_IN_BACKGROUND") ?: return null
        val run = readAppOpMode(pkg, "RUN_IN_BACKGROUND") ?: return null
        return any == "ignore" || run == "ignore"
    }

    private fun readInstalledForUser0(pkg: String): Boolean? =
        shellArgv("cmd", "package", "list", "packages", "--user", "0", pkg)
            ?.takeIf { it.ok }?.output
            ?.lines()?.any { it.trim() == "package:$pkg" }

    private fun readSuspended(pkg: String): Boolean? {
        // Status suspend tidak punya query list yang stabil antar OEM;
        // cek lewat dumpsys package, HANYA di blok "User 0:" — blok user
        // lain (profil kerja/kloning) tidak boleh menentukan status ini.
        // Blok tidak ditemukan / output terpotong = tidak diketahui.
        val dump = shellArgv("dumpsys", "package", pkg)?.takeIf { it.ok } ?: return null
        val out = dump.output
        val startIdx = out.indexOf("User 0:")
        if (startIdx < 0) return null
        val rest = out.substring(startIdx)
        val nextUser = Regex("\n\\s*User \\d+:").find(rest, 1)?.range?.first
        val block = if (nextUser != null) rest.substring(0, nextUser) else rest
        return when {
            block.contains("suspended=true") -> true
            block.contains("suspended=false") -> false
            else -> null
        }
    }

    private fun uidOf(context: Context, pkg: String): Int? =
        appInfoOrNull(context, pkg)?.uid?.takeIf { it >= 10_000 }

    /**
     * Probe daftar hitam data latar netpolicy. Null = perintah tidak
     * dikenal/format tidak terbaca di HP ini (fitur digerbang mati,
     * bukan tampil tapi bohong). Jalur utama subperintah list;
     * cadangan baris blacklist dumpsys netpolicy.
     */
    fun readNetpolicyBlacklist(): Set<Int>? {
        val listed = shellArgv("cmd", "netpolicy", "list", "restrict-background-blacklist")
        if (listed != null && listed.ok && !listed.truncated) {
            FeatureLogic.parseNetpolicyBlacklist(listed.output)?.let { return it }
        }
        val dump = shellArgv("dumpsys", "netpolicy")?.takeIf { it.ok && !it.truncated }
            ?: return null
        return FeatureLogic.parseNetpolicyBlacklist(dump.output)
    }

    private fun readNetpolicyRestricted(context: Context, pkg: String): Boolean? {
        val uid = uidOf(context, pkg) ?: return null
        val blacklist = readNetpolicyBlacklist() ?: return null
        return uid in blacklist
    }

    /** Probe Game Mode resmi; null = tidak menjawab/tidak dikenal. */
    private fun readGameMode(pkg: String): String? {
        if (Build.VERSION.SDK_INT < 31) return null
        val r = shellArgv("cmd", "game", "list-modes", "--user", "0", pkg)
            ?.takeIf { it.ok } ?: return null
        return FeatureLogic.parseGameMode(r.output, pkg)
    }

    /** Izin privasi terberi + yang dicabut dari sini, dari PackageManager. */
    private fun readPrivacyPermissions(
        context: Context,
        pkg: String,
    ): List<PrivacyState> {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.GET_PERMISSIONS.toLong() or
                            PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong(),
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.GET_PERMISSIONS or
                        PackageManager.MATCH_UNINSTALLED_PACKAGES,
                )
            }
        }.getOrNull() ?: return emptyList()
        val requested = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags
        val original = id.optmobileku.data.RestrictionStore.get(context, pkg)
        val out = mutableListOf<PrivacyState>()
        requested.forEachIndexed { i, perm ->
            val label = FeatureLogic.privacyPermissionLabel(perm) ?: return@forEachIndexed
            val granted = flags != null && i < flags.size &&
                (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            val revokedByUs = !granted && original?.permissions?.get(perm) == true
            if (granted || revokedByUs) {
                out += PrivacyState(perm, label, granted, revokedByUs)
            }
        }
        return out
    }

    private fun isPermissionGranted(context: Context, pkg: String, perm: String): Boolean? {
        val states = readPrivacyPermissions(context, pkg)
        return states.firstOrNull { it.permission == perm }?.granted
            ?: run {
                // Tidak tampil = tidak terberi (atau tidak diminta aplikasi).
                val requested = runCatching {
                    context.packageManager.getPackageInfo(
                        pkg, PackageManager.GET_PERMISSIONS,
                    ).requestedPermissions?.contains(perm)
                }.getOrNull() ?: return null
                if (requested) false else null
            }
    }

    suspend fun loadDetail(context: Context, pkg: String): AppDetailState =
        withContext(Dispatchers.IO) {
            if (!isValidPackage(pkg)) {
                return@withContext AppDetailState(null, null, null, null, null)
            }
            AppDetailState(
                bucketLabel = readBucketCode(pkg)?.let { bucketLabelFromCode(it) },
                dozeWhitelisted = readDozeWhitelisted(pkg),
                backgroundIgnored = readBackgroundIgnored(pkg),
                installedForUser0 = readInstalledForUser0(pkg),
                suspended = readSuspended(pkg),
                wakeLockMode = readAppOpMode(pkg, "WAKE_LOCK"),
                netpolicyRestricted = readNetpolicyRestricted(context, pkg),
                gameMode = readGameMode(pkg),
                privacyPermissions = readPrivacyPermissions(context, pkg),
            )
        }

    // ---------- Aksi per aplikasi ----------

    private fun result(context: Context, name: String, ok: Boolean, detail: String): TweakResult {
        OptStore.addLog(context, "$name ${if (ok) "✓" else "GAGAL"} — $detail")
        return TweakResult(name, ok, detail)
    }

    /** Tier risiko untuk entri jurnal (konfirmasi ketik saat urungkan). */
    private fun journalTier(context: Context, pkg: String): String =
        riskTierOf(context, pkg).first.name

    /** Catat jurnal aksi aplikasi yang berhasil terverifikasi. */
    private fun journalApp(
        context: Context,
        kind: String,
        label: String,
        pkg: String,
        before: String?,
        beforeKnown: Boolean,
        after: String?,
        extra: String? = null,
    ) {
        ChangeJournal.record(
            context, kind, label, pkg, before, beforeKnown, after,
            tier = journalTier(context, pkg), extra = extra,
        )
    }

    suspend fun setStandbyBucket(
        context: Context, pkg: String, bucket: String, bucketLabel: String,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = "Batasan latar $pkg → $bucketLabel"
            if (!isValidPackage(pkg) || bucket !in BUCKET_NAMES) {
                return@withContext result(context, name, false, "Nama paket/batasan latar tidak sah, aksi ditolak.")
            }
            // Gerbang versi: standby bucket sejak Android 9 (API 28),
            // bucket restricted sejak Android 11 (API 30). Di bawahnya
            // dilewati berstatus info, bukan sukses/gagal palsu.
            if (Build.VERSION.SDK_INT < 28) {
                return@withContext Optimizer.unsupportedResult(
                    name, "Batasan latar", 28,
                ).also { OptStore.addLog(context, "$name DILEWATI: ${it.detail}") }
            }
            if (bucket == "restricted" && Build.VERSION.SDK_INT < 30) {
                return@withContext Optimizer.unsupportedResult(
                    name, "Bucket Dibatasi (restricted)", 30,
                ).also { OptStore.addLog(context, "$name DILEWATI: ${it.detail}") }
            }
            guardProtected(
                context, pkg, name,
                recoveryDirection = bucket in setOf("active", "working_set", "frequent"),
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeBucket = readBucketCode(pkg)
            val r = shellArgv("am", "set-standby-bucket", "--user", "0", pkg, bucket)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val back = shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.output?.trim()?.lines()?.firstOrNull()?.trim()
            val backCode = back?.toIntOrNull()
            val ok = r.ok && backCode != null &&
                bucketLabelFromCode(backCode).startsWith(bucketLabel.substringBefore(" ("))
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_BUCKET, name, pkg,
                    beforeBucket?.toString(), beforeBucket != null, backCode.toString(),
                )
            }
            result(
                context, name, ok,
                if (ok) "Terverifikasi: ${bucketLabelFromCode(backCode!!)} (sistem bisa menggeser batasan latar lagi menurut statistik pemakaian)"
                else "Terverifikasi: ${back ?: "gagal baca"} (exit ${r.exitCode})",
            )
        } }

    suspend fun setDozeWhitelist(
        context: Context, pkg: String, add: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = "Pengecualian Doze $pkg → ${if (add) "ditambah" else "dicabut"}"
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
            }
            guardProtected(
                context, pkg, name, recoveryDirection = add,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeDoze = readDozeWhitelisted(pkg)
            val r = shellArgv("dumpsys", "deviceidle", "whitelist", (if (add) "+" else "-") + pkg)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val detail = loadDetail(context, pkg)
            val ok = r.ok && detail.dozeWhitelisted == add
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_DOZE, name, pkg,
                    beforeDoze?.toString(), beforeDoze != null, add.toString(),
                )
            }
            result(
                context, name, ok,
                if (ok) "Terverifikasi ✓" else "Terverifikasi: pengecualianDoze=${detail.dozeWhitelisted} — sebagian entri sistem memang tidak bisa dicabut",
            )
        } }

    suspend fun setBackgroundIgnored(
        context: Context, pkg: String, ignore: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = "Data latar $pkg → ${if (ignore) "dibatasi" else "diizinkan"}"
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
            }
            guardProtected(
                context, pkg, name, recoveryDirection = !ignore,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeBg = readBackgroundIgnored(pkg)
            val mode = if (ignore) "ignore" else "allow"
            val r1 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_ANY_IN_BACKGROUND", mode)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val r2 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_IN_BACKGROUND", mode)
            val detail = loadDetail(context, pkg)
            val ok = r1.ok && r2?.ok == true && detail.backgroundIgnored == ignore
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_BACKGROUND, name, pkg,
                    beforeBg?.toString(), beforeBg != null, ignore.toString(),
                )
            }
            result(context, name, ok, if (ok) "Terverifikasi ✓" else "Hasil verifikasi tidak cocok (appops=${detail.backgroundIgnored})")
        } }

    suspend fun forceStop(
        context: Context, pkg: String, confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = "Paksa berhenti $pkg"
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
        }
        guardProtected(
            context, pkg, name, recoveryDirection = false,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val r = shellArgv("am", "force-stop", "--user", "0", pkg)
            ?: return@withContext result(context, name, false, "Shizuku belum siap")
        // Tidak ada baca-balik proses yang stabil antar OEM (nama proses
        // bisa beda dari package): label jujur "perintah terkirim".
        result(
            context, name, r.ok,
            if (r.ok) "Perintah terkirim — aplikasi dihentikan sekarang, sistem bisa menjalankannya lagi nanti"
            else "Gagal (exit ${r.exitCode})",
        )
    } }

    suspend fun setSuspended(
        context: Context, pkg: String, suspend: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = if (suspend) "Bekukan $pkg" else "Cairkan $pkg"
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
            }
            guardProtected(
                context, pkg, name, recoveryDirection = !suspend,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeSuspended = readSuspended(pkg)
            val r = shellArgv("pm", if (suspend) "suspend" else "unsuspend", "--user", "0", pkg)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val detail = loadDetail(context, pkg)
            val ok = r.ok && detail.suspended == suspend
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_SUSPEND, name, pkg,
                    beforeSuspended?.toString(), beforeSuspended != null, suspend.toString(),
                )
            }
            result(context, name, ok, if (ok) "Terverifikasi ✓" else "Perintah jalan (exit ${r.exitCode}), verifikasi beku=${detail.suspended}")
        } }

    suspend fun setEnabled(
        context: Context, pkg: String, enable: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = if (enable) "Aktifkan $pkg" else "Nonaktifkan $pkg"
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
            }
            guardProtected(
                context, pkg, name, recoveryDirection = enable,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeEnabled = isEnabledNow(context, pkg, appInfoOrNull(context, pkg))
            val r = (if (enable) shellArgv("pm", "enable", "--user", "0", pkg) else shellArgv("pm", "disable-user", "--user", "0", pkg))
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val nowEnabled = isEnabledNow(context, pkg, appInfoOrNull(context, pkg))
            val ok = r.ok && nowEnabled == enable
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_ENABLED, name, pkg,
                    beforeEnabled.toString(), true, enable.toString(),
                )
            }
            result(context, name, ok, if (ok) "Terverifikasi ✓" else "Terverifikasi: enabled=$nowEnabled (exit ${r.exitCode})")
        } }

    suspend fun uninstallUser0(
        context: Context, pkg: String, confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = "Copot dari profil utama $pkg"
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
        }
        guardProtected(
            context, pkg, name, recoveryDirection = false,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        // install-existing HANYA bisa memulihkan aplikasi sistem.
        // Aplikasi pengguna yang dicopot hilang permanen dari sini,
        // jadi jalur ini menolaknya — copot aplikasi pengguna lewat
        // Pengaturan Android agar akibatnya jelas di sana.
        val info = appInfoOrNull(context, pkg)
        val isSystem = info != null &&
            (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        if (!isSystem) {
            return@withContext result(
                context, name, false,
                "Ditolak: ini bukan aplikasi sistem — dicopot dari sini tidak bisa " +
                    "dipulihkan dari APK sistem yang masih ada. Copot lewat Pengaturan Android bila memang mau.",
            )
        }
        val beforeInstalled = readInstalledForUser0(pkg)
        val r = shellArgv("pm", "uninstall", "-k", "--user", "0", pkg)
            ?: return@withContext result(context, name, false, "Shizuku belum siap")
        val detail = loadDetail(context, pkg)
        val ok = r.ok && detail.installedForUser0 == false
        if (ok) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_INSTALLED, name, pkg,
                beforeInstalled?.toString(), beforeInstalled != null, "false",
            )
        }
        result(
            context, name, ok,
            if (ok) "Terverifikasi: tercopot dari profil utama ✓ — APK sistem tetap ada, data dipertahankan (-k), bisa dipulihkan dari daftar Tercopot"
            else "Terverifikasi: installed=${detail.installedForUser0} (exit ${r.exitCode}): ${r.output.take(100)}",
        )
    } }

    /**
     * Inti install-existing satu aplikasi (pemanggil memegang
     * serialisasi aksi). Verifikasi baca-balik ramping: daftar package
     * user 0 harus memuat package ini — perintah yang sama yang
     * dipakai loadDetail untuk status terpasang.
     */
    private fun installExistingCore(context: Context, pkg: String): TweakResult {
        val name = "Pulihkan aplikasi $pkg"
        if (!isValidPackage(pkg)) {
            return result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
        }
        // Arah pemulihan: daftar lindung tidak menghalangi. Tapi
        // install-existing hanya bekerja untuk aplikasi sistem yang
        // APK-nya masih ada; selain itu katakan terus terang.
        val info = appInfoOrNull(context, pkg)
        val isSystem = info != null &&
            (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        if (!isSystem) {
            return result(
                context, name, false,
                "Tidak bisa dipulihkan dari sini: paket ini bukan aplikasi sistem " +
                    "yang tercopot (APK-nya tidak ada di sistem) — pasang ulang dari sumber aslinya.",
            )
        }
        val beforeInstalled = readInstalledForUser0(pkg)
        val r = shellArgv("cmd", "package", "install-existing", "--user", "0", pkg)
            ?: return result(context, name, false, "Shizuku belum siap")
        val installed = shellArgv("cmd", "package", "list", "packages", "--user", "0", pkg)
            ?.takeIf { it.ok }?.output
            ?.lines()?.any { it.trim() == "package:$pkg" }
        val ok = installed == true
        if (ok) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_INSTALLED, name, pkg,
                beforeInstalled?.toString(), beforeInstalled != null, "true",
            )
        }
        return result(
            context, name, ok,
            if (ok) "Terverifikasi: terpasang lagi di profil utama ✓"
            else "Terverifikasi: installed=$installed (exit ${r.exitCode}): ${r.output.take(100)}",
        )
    }

    suspend fun installExisting(context: Context, pkg: String): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) { installExistingCore(context, pkg) } }

    /**
     * Pulihkan massal daftar tercopot (v0.8): install-existing per
     * aplikasi dari daftar yang sudah dipratinjau + dikonfirmasi user,
     * hasil per butir, dalam satu serialisasi aksi. Shizuku mati di
     * tengah = butir sisanya dilaporkan tidak dijalankan, bukan sukses
     * palsu. Daftar kosong / duplikat dibersihkan di sini juga.
     */
    suspend fun restoreAllUninstalled(
        context: Context,
        pkgs: List<String>,
    ): List<TweakResult> = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val targets = pkgs.distinct()
            if (targets.isEmpty()) {
                return@withContext listOf(
                    TweakResult("Pulihkan massal tercopot", false, "Daftar kosong — tidak ada yang dipulihkan"),
                )
            }
            val out = mutableListOf<TweakResult>()
            ChangeJournal.group(context, "Pulihkan massal tercopot (${targets.size} aplikasi)") {
            for (pkg in targets) {
                if (!ShizukuCtl.isReady()) {
                    out += TweakResult(
                        "Pulihkan aplikasi $pkg", false,
                        "Tidak dijalankan — Shizuku belum siap/terputus di tengah pulihkan massal",
                    )
                    continue
                }
                out += runCatching { installExistingCore(context, pkg) }.getOrElse {
                    TweakResult(
                        "Pulihkan aplikasi $pkg", false,
                        "Gagal tak terduga — tidak terverifikasi; rincian teknis ada di Log",
                    )
                }
            }
            }
            OptStore.addLog(
                context,
                "Pulihkan massal tercopot: ${out.count { it.success }}/${out.size} aplikasi kembali",
            )
            out
        }
    }

    /**
     * Compile speed-profile satu aplikasi (v0.8):
     * `cmd package compile -m speed-profile -f <pkg>` sebagai argv,
     * timeout panjang. Jinak untuk aplikasi terlindungi (tidak
     * mengubah keadaan aplikasi), tapi aplikasi tercopot ditolak.
     * Hasil jujur dari exit + output; tidak ada klaim performa —
     * Android sendiri yang memutuskan profil dipakai atau tidak.
     */
    suspend fun compileSpeedProfile(context: Context, pkg: String): TweakResult =
        ShizukuCtl.serialized {
            withContext(Dispatchers.IO) {
                val name = "Kompilasi profil kecepatan $pkg"
                if (!isValidPackage(pkg)) {
                    return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
                }
                if (Build.VERSION.SDK_INT < 28) {
                    return@withContext Optimizer.unsupportedResult(
                        name, "Kompilasi profil kecepatan", 28,
                    ).also { OptStore.addLog(context, "$name DILEWATI: ${it.detail}") }
                }
                val info = appInfoOrNull(context, pkg)
                val installed = info != null &&
                    (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                if (!installed) {
                    return@withContext result(
                        context, name, false,
                        "Ditolak: aplikasi tercopot dari profil utama (atau tidak dikenal) — " +
                            "pulihkan dulu dari daftar Tercopot bila mau mengompilasinya.",
                    )
                }
                val r = ShizukuCtl.execArgvBlocking(
                    listOf("cmd", "package", "compile", "-m", "speed-profile", "-f", "--user", "0", pkg),
                    ShizukuCtl.TIMEOUT_COMPILE_MS,
                ) ?: return@withContext result(context, name, false, "Shizuku belum siap")
                val out = r.output.trim().replace(Regex("\\s+"), " ").take(200)
                when {
                    r.timedOut -> result(
                        context, name, false,
                        "Timeout sesudah ${ShizukuCtl.TIMEOUT_COMPILE_MS / 1000} detik — " +
                            "klien shell dihentikan, tetapi kompilasi di system_server " +
                            "mungkin masih berjalan; hasilnya tidak terverifikasi. " +
                            "Tunggu beberapa menit sebelum mencoba lagi, sebaiknya sambil diisi daya.",
                    )
                    r.binderDead -> result(
                        context, name, false,
                        "Shizuku terputus di tengah kompilasi — hasil tidak terverifikasi.",
                    )
                    r.ok -> result(
                        context, name, true,
                        "Selesai (exit 0${if (out.isNotEmpty()) ": $out" else ""}). " +
                            "Android memakai profil ini menurut keputusannya sendiri; " +
                            "aplikasi ini tidak mengklaim kenaikan performa tertentu.",
                    )
                    else -> result(
                        context, name, false,
                        "Gagal (exit ${r.exitCode}${if (out.isNotEmpty()) ": $out" else ""})",
                    )
                }
            }
        }

    // ================= v0.4 — Profil per aplikasi =================
    // Profil = kumpulan tiga knob yang sudah ada sejak v0.2 (bucket
    // standby, whitelist Doze, AppOps background), diterapkan sekaligus:
    //  - GAME : bucket Aktif + whitelist Doze + background diizinkan
    //           (aplikasi bebas jalan; untuk game & aplikasi penting)
    //  - TIDUR: bucket Dibatasi + whitelist dicabut + background ignore
    //           (hemat maksimal; notifikasi bisa telat — dinyatakan jujur)
    // Sebelum profil PERTAMA diterapkan ke sebuah aplikasi, keadaan trio
    // aslinya disnapshot; "Lepas Profil" memulihkan dari snapshot itu.

    const val PROFILE_GAME = "GAME"
    const val PROFILE_TIDUR = "TIDUR"

    private fun bucketNameLabel(code: Int): Pair<String, String>? = when (code) {
        10 -> "active" to "Aktif"
        20 -> "working_set" to "Sering dipakai"
        30 -> "frequent" to "Kadang"
        40 -> "rare" to "Jarang"
        45 -> "restricted" to "Dibatasi"
        50 -> "never" to "Tidak pernah"
        else -> null
    }

    /**
     * Pastikan snapshot trio asal ada dan terverifikasi. False = salah
     * satu keadaan asal tidak terbaca atau snapshot gagal disimpan:
     * profil TIDAK boleh diterapkan (fail-closed), karena Lepas Profil
     * tidak akan punya jalan pulang yang jujur.
     */
    private suspend fun ensureProfileSnapshot(context: Context, pkg: String): Boolean {
        if (OptStore.getProfileSnapshot(context, pkg) != null) return true
        if (OptStore.profileSnapshotCorrupt(context)) return false
        val bucketCode = shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.takeIf { it.ok }
            ?.output?.trim()?.lines()?.firstOrNull()?.trim()?.toIntOrNull()
        val detail = loadDetail(context, pkg)
        if (bucketCode == null || detail.dozeWhitelisted == null ||
            detail.backgroundIgnored == null
        ) {
            return false
        }
        return OptStore.saveProfileSnapshotOnce(
            context, pkg, bucketCode, detail.dozeWhitelisted, detail.backgroundIgnored,
        )
    }

    private suspend fun applyProfileBundle(
        context: Context, pkg: String, profile: String,
        confirmedHighRisk: Boolean = false,
    ): List<TweakResult> =
        when (profile) {
            PROFILE_GAME -> listOf(
                setStandbyBucket(context, pkg, "active", "Aktif", confirmedHighRisk),
                setDozeWhitelist(context, pkg, true, confirmedHighRisk),
                setBackgroundIgnored(context, pkg, false, confirmedHighRisk),
            )
            else -> listOf( // TIDUR (sudah divalidasi pemanggil)
                setStandbyBucket(context, pkg, "restricted", "Dibatasi", confirmedHighRisk),
                setDozeWhitelist(context, pkg, false, confirmedHighRisk),
                setBackgroundIgnored(context, pkg, true, confirmedHighRisk),
            )
        }

    suspend fun applyProfile(
        context: Context, pkg: String, profile: String,
        confirmedHighRisk: Boolean = false,
    ): List<TweakResult> =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            if (!isValidPackage(pkg) || profile !in setOf(PROFILE_GAME, PROFILE_TIDUR)) {
                return@withContext listOf(
                    result(context, "Profil $pkg", false, "Nama paket/profil tidak sah, aksi ditolak."),
                )
            }
            protectedReason(context, pkg)?.let {
                return@withContext listOf(result(context, "Profil $pkg", false, "Dilindungi: $it"))
            }
            if (!ensureProfileSnapshot(context, pkg)) {
                return@withContext listOf(
                    result(
                        context, "Profil $pkg", false,
                        "Dibatalkan: keadaan asal (batasan latar/Doze/data latar) tidak terbaca lengkap " +
                            "atau snapshot gagal disimpan — tidak ada yang diubah (dibatalkan demi keamanan)",
                    ),
                )
            }
            val results = ChangeJournal.group(
                context,
                "Profil ${if (profile == PROFILE_GAME) "Game" else "Tidur"} $pkg",
            ) {
                applyProfileBundle(context, pkg, profile, confirmedHighRisk)
            }.toMutableList()
            // Butir info (dilewati karena versi Android) = profil tidak
            // utuh; penanda tidak disimpan seolah penuh.
            if (results.all { it.success && !it.info }) {
                if (OptStore.setAppProfile(context, pkg, profile)) {
                    OptStore.addLog(context, "Profil $profile diterapkan ke $pkg ✓ (3/3)")
                } else {
                    results += result(
                        context, "Penanda profil $pkg", false,
                        "Profil diterapkan tapi penanda gagal disimpan — periksa tab Aplikasi",
                    )
                }
            } else {
                OptStore.addLog(
                    context,
                    "Profil $profile ke $pkg SEBAGIAN (${results.count { it.success }}/3) — penanda profil tidak disimpan",
                )
            }
            results
        } }

    /**
     * Lepas profil: pulihkan trio dari snapshot profil. Penanda hanya
     * dicabut bila pemulihan penuh sukses; kegagalan/ketidaktahuan
     * dilaporkan per butir dan penanda dipertahankan agar jalan pulang
     * tidak hilang diam-diam. Profil di luar cakupan Pulihkan Semua.
     */
    suspend fun removeProfile(context: Context, pkg: String): List<TweakResult> =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val results = mutableListOf<TweakResult>()
            if (!isValidPackage(pkg)) {
                return@withContext listOf(
                    result(context, "Lepas profil $pkg", false, "Nama paket tidak sah, aksi ditolak."),
                )
            }
            val snap = OptStore.getProfileSnapshot(context, pkg)
            if (snap == null) {
                results += result(
                    context, "Lepas profil $pkg", false,
                    if (OptStore.profileSnapshotCorrupt(context)) {
                        "Keadaan asal profil rusak/terkarantina — tidak bisa dipulihkan otomatis; " +
                            "penanda profil dipertahankan"
                    } else {
                        "Tidak ada keadaan asal profil — keadaan asal tidak diketahui, tidak bisa " +
                            "dipulihkan otomatis; penanda profil dipertahankan"
                    },
                )
                return@withContext results
            }
            val (bucketCode, doze, bg) = snap
            ChangeJournal.group(context, "Lepas profil $pkg") {
            if (bucketCode != null) {
                val nl = bucketNameLabel(bucketCode)
                if (nl != null) results += setStandbyBucket(context, pkg, nl.first, nl.second, confirmedHighRisk = true)
                else results += result(context, "Pulihkan batasan latar $pkg", false, "Kode batasan latar asal ($bucketCode) tidak dikenal")
            } else {
                results += result(
                    context, "Pulihkan batasan latar $pkg", false,
                    "Batasan latar asal tidak tercatat di snapshot lama — tidak bisa dipulihkan otomatis",
                )
            }
            if (doze != null) {
                results += setDozeWhitelist(context, pkg, doze, confirmedHighRisk = true)
            } else {
                results += result(
                    context, "Pulihkan pengecualian Doze $pkg", false,
                    "Keadaan asal tidak tercatat di snapshot lama — tidak bisa dipulihkan otomatis",
                )
            }
            if (bg != null) {
                results += setBackgroundIgnored(context, pkg, bg, confirmedHighRisk = true)
            } else {
                results += result(
                    context, "Pulihkan data latar $pkg", false,
                    "Keadaan asal tidak tercatat di snapshot lama — tidak bisa dipulihkan otomatis",
                )
            }
            }
            if (results.all { it.success }) {
                if (OptStore.setAppProfile(context, pkg, null)) {
                    OptStore.addLog(context, "Profil $pkg dilepas, keadaan asal profil kembali ✓")
                } else {
                    results += result(
                        context, "Penanda profil $pkg", false,
                        "Trio pulih tapi penanda gagal dicabut — coba lagi",
                    )
                }
            } else {
                OptStore.addLog(
                    context,
                    "Lepas profil $pkg SEBAGIAN (${results.count { it.success }}/${results.size}) — penanda dipertahankan",
                )
            }
            results
        } }

    /** Terapkan ulang semua profil tersimpan sekaligus (mis. sesudah restart HP). */
    suspend fun applyAllProfiles(context: Context): List<TweakResult> = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val profiles = OptStore.getAllAppProfiles(context)
        if (profiles.isEmpty()) {
            return@withContext listOf(
                TweakResult("Terapkan semua profil", false, "Belum ada aplikasi yang diberi profil"),
            )
        }
        val out = mutableListOf<TweakResult>()
        for ((pkg, profile) in profiles.toSortedMap()) {
            if (!isValidPackage(pkg) || profile !in setOf(PROFILE_GAME, PROFILE_TIDUR)) {
                out += TweakResult("Profil $profile $pkg", false, "Nama paket/profil tidak sah, dilewati.")
                continue
            }
            if (protectedReason(context, pkg) != null) {
                out += TweakResult("Profil $profile $pkg", false, "Dilindungi — dilewati")
                continue
            }
            if (!ensureProfileSnapshot(context, pkg)) {
                out += TweakResult(
                    "Profil $profile $pkg", false,
                    "Dibatalkan: keadaan asal tidak terbaca lengkap/snapshot gagal (dibatalkan demi keamanan)",
                )
                continue
            }
            val rs = ChangeJournal.group(
                context,
                "Profil ${if (profile == PROFILE_GAME) "Game" else "Tidur"} $pkg",
            ) { applyProfileBundle(context, pkg, profile) }
            val okCount = rs.count { it.success && !it.info }
            out += TweakResult(
                "Profil $profile $pkg", okCount == rs.size,
                if (okCount == rs.size) "Diterapkan ✓ (3/3)" else "Sebagian: $okCount/3 berhasil — lihat Log Eksekusi",
            )
        }
        OptStore.addLog(context, "Terapkan ulang semua profil: ${out.count { it.success }}/${out.size} aplikasi penuh")
        out
    } }

    // ================= v1.0.0 — Pembatasan per aplikasi =================
    // Data latar per aplikasi (netpolicy), AppOps WAKE_LOCK, Game
    // Mode resmi, izin privasi, cache per aplikasi, batch multi-pilih.
    // Semua pengubah mencatat keadaan asal sekali (RestrictionStore)
    // sebelum disentuh, terverifikasi baca-balik, masuk jurnal
    // urungkan, dan ikut Pulihkan Semua. Probe dulu: perintah yang
    // tidak dikenal HP ini = fitur dinyatakan tidak tersedia, bukan
    // tampil tapi bohong. Daftar lindung + tier + cakupan profil
    // utama sama persis dengan aksi lama (guardProtected).

    // ---------- Inti tanpa pagar (pemanggil memegang pagar) ----------

    private fun setNetpolicyCore(
        context: Context,
        pkg: String,
        restricted: Boolean,
        name: String,
    ): TweakResult {
        val uid = uidOf(context, pkg)
            ?: return result(context, name, false, "UID aplikasi tidak terbaca — tidak ada yang diubah")
        val before = readNetpolicyBlacklist()
            ?: return result(
                context, name, false,
                "Daftar hitam data latar tidak terbaca di HP ini (probe netpolicy " +
                    "tidak menjawab) — fitur tidak tersedia di HP ini, tidak ada yang diubah",
            )
        if ((uid in before) == restricted) {
            return result(
                context, name, true,
                if (restricted) "Sudah dibatasi sebelumnya ✓ (terbaca di daftar hitam)"
                else "Sudah tidak dibatasi ✓ (tidak ada di daftar hitam)",
            )
        }
        val r = shellArgv(
            "cmd", "netpolicy",
            if (restricted) "add" else "remove",
            "restrict-background-blacklist", uid.toString(),
        ) ?: return result(context, name, false, "Shizuku belum siap")
        val after = readNetpolicyBlacklist()
        val ok = r.ok && after != null && (uid in after) == restricted
        val sharedNote = runCatching {
            context.packageManager.getPackageInfo(pkg, 0).sharedUserId
        }.getOrNull()?.let {
            " Catatan: aplikasi berbagi UID ($it), batasan ini mengenai semua aplikasi se-UID."
        } ?: ""
        return result(
            context, name, ok,
            if (ok) {
                (if (restricted) {
                    "Terverifikasi: masuk daftar hitam data latar ✓ — batasan berlaku " +
                        "saat Penghemat Data global aktif (Optimasi > Jaringan); " +
                        "notifikasi aplikasi ini bisa tertunda saat itu"
                } else {
                    "Terverifikasi: keluar dari daftar hitam data latar ✓"
                }) + sharedNote
            } else {
                "Terverifikasi: daftar hitam ${after?.let { if (uid in it) "memuat" else "tidak memuat" } ?: "tidak terbaca"} " +
                    "UID ini (exit ${r.exitCode}) — belum terverifikasi"
            },
        )
    }

    private fun setWakeLockCore(
        context: Context,
        pkg: String,
        mode: String,
        name: String,
    ): TweakResult {
        val r = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "WAKE_LOCK", mode)
            ?: return result(context, name, false, "Shizuku belum siap")
        val back = readAppOpMode(pkg, "WAKE_LOCK")
        val ok = r.ok && back == mode
        return result(
            context, name, ok,
            if (ok) {
                "Terverifikasi: WAKE_LOCK ${FeatureLogic.appOpModeLabel(back)} ✓" +
                    if (mode == "ignore") {
                        " — aplikasi tidak bisa menahan HP tetap bangun; " +
                            "notifikasi/pesan bisa tertunda sampai HP bangun sendiri"
                    } else {
                        ""
                    }
            } else {
                "Terverifikasi: WAKE_LOCK=${FeatureLogic.appOpModeLabel(back)} " +
                    "(exit ${r.exitCode}) — sebagian aplikasi mengatur ulang AppOps saat diperbarui"
            },
        )
    }

    private fun setGameModeCore(
        context: Context,
        pkg: String,
        mode: String,
        name: String,
    ): TweakResult {
        val r = shellArgv("cmd", "game", "mode", "--user", "0", mode, pkg)
            ?: return result(context, name, false, "Shizuku belum siap")
        val back = readGameMode(pkg)
        val ok = r.ok && back == mode
        return result(
            context, name, ok,
            if (ok) {
                "Terverifikasi: Game Mode ${FeatureLogic.gameModeLabel(back)} ✓ — " +
                    "hanya game yang dikenali sistem dan menghormati Game Mode " +
                    "yang terpengaruh; tidak ada klaim kenaikan performa"
            } else {
                "Terverifikasi: Game Mode=${FeatureLogic.gameModeLabel(back)} " +
                    "(exit ${r.exitCode}) — sistem/OEM mungkin mengabaikan mode ini " +
                    "untuk aplikasi ini"
            },
        )
    }

    private fun setPermissionCore(
        context: Context,
        pkg: String,
        permission: String,
        granted: Boolean,
        name: String,
    ): TweakResult {
        val r = shellArgv(
            "pm", if (granted) "grant" else "revoke",
            "--user", "0", pkg, permission,
        ) ?: return result(context, name, false, "Shizuku belum siap")
        val back = isPermissionGranted(context, pkg, permission)
        val ok = back == granted
        return result(
            context, name, ok,
            if (ok) {
                if (granted) {
                    "Terverifikasi: izin diberikan lagi ✓"
                } else {
                    "Terverifikasi: izin dicabut ✓ — aplikasi bisa mogok atau " +
                        "meminta izin ini lagi saat dibuka, itu normal"
                }
            } else {
                "Terverifikasi: izin ${if (back == true) "masih terberi" else "tidak terberi"} " +
                    "(exit ${r.exitCode}) — sebagian izin aplikasi sistem memang " +
                    "tidak bisa dicabut dari shell"
            },
        )
    }

    // ---------- Data latar per aplikasi (netpolicy) ----------

    suspend fun setNetpolicyRestricted(
        context: Context,
        pkg: String,
        restricted: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = "Data latar per aplikasi $pkg → ${if (restricted) "dibatasi" else "diizinkan"}"
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
        }
        guardProtected(
            context, pkg, name, recoveryDirection = !restricted,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readNetpolicyRestricted(context, pkg)
            ?: return@withContext result(
                context, name, false,
                "Dibatalkan: daftar hitam data latar tidak terbaca di HP ini " +
                    "(probe netpolicy tidak menjawab), jadi keadaan asal tidak " +
                    "bisa dicatat — fitur tidak tersedia di HP ini",
            )
        if (!id.optmobileku.data.RestrictionStore.recordNetpolicyOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                "Dibatalkan: keadaan asal gagal dicatat terverifikasi — tidak ada yang diubah",
            )
        }
        val outcome = setNetpolicyCore(context, pkg, restricted, name)
        if (outcome.success) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_NETPOLICY, name, pkg,
                before.toString(), true, restricted.toString(),
            )
        }
        outcome
    } }

    // ---------- AppOps WAKE_LOCK ----------

    /**
     * Atur WAKE_LOCK satu aplikasi (berdiri sendiri, TIDAK dibundel
     * diam-diam ke Mode Tidur). Mode "ignore" = aplikasi tidak bisa
     * menahan HP bangun. Konfirmasi dua langkah ada di UI.
     */
    suspend fun setWakeLockMode(
        context: Context,
        pkg: String,
        mode: String,
        confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = "WAKE_LOCK $pkg → ${FeatureLogic.appOpModeLabel(mode)}"
        if (!isValidPackage(pkg) || mode !in setOf("allow", "ignore", "default")) {
            return@withContext result(context, name, false, "Nama paket/mode tidak sah, aksi ditolak.")
        }
        guardProtected(
            context, pkg, name, recoveryDirection = mode != "ignore",
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readAppOpMode(pkg, "WAKE_LOCK")
            ?: return@withContext result(
                context, name, false,
                "Dibatalkan: mode WAKE_LOCK saat ini tidak terbaca, jadi keadaan " +
                    "asal tidak bisa dicatat — tidak ada yang diubah",
            )
        if (!id.optmobileku.data.RestrictionStore.recordWakeLockOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                "Dibatalkan: keadaan asal gagal dicatat terverifikasi — tidak ada yang diubah",
            )
        }
        val outcome = setWakeLockCore(context, pkg, mode, name)
        if (outcome.success) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_WAKELOCK, name, pkg,
                before, true, mode,
            )
        }
        outcome
    } }

    // ---------- Game Mode resmi (Android 12+, eksperimental) ----------

    suspend fun setGameMode(
        context: Context,
        pkg: String,
        mode: String,
        confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = "Game Mode $pkg → ${FeatureLogic.gameModeLabel(mode)}"
        if (!isValidPackage(pkg) || mode !in FeatureLogic.GAME_MODES) {
            return@withContext result(context, name, false, "Nama paket/mode tidak sah, aksi ditolak.")
        }
        if (Build.VERSION.SDK_INT < 31) {
            return@withContext Optimizer.unsupportedResult(
                name, "Game Mode resmi", 31,
            ).also { OptStore.addLog(context, "$name DILEWATI: ${it.detail}") }
        }
        guardProtected(
            context, pkg, name, recoveryDirection = mode != "battery",
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readGameMode(pkg)
            ?: return@withContext result(
                context, name, false,
                "Dibatalkan: perintah Game Mode (cmd game) tidak menjawab untuk " +
                    "aplikasi ini di HP ini — fitur eksperimental ini tidak " +
                    "tersedia di sini, tidak ada yang diubah",
            )
        if (!id.optmobileku.data.RestrictionStore.recordGameModeOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                "Dibatalkan: keadaan asal gagal dicatat terverifikasi — tidak ada yang diubah",
            )
        }
        val outcome = setGameModeCore(context, pkg, mode, name)
        if (outcome.success) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_GAME_MODE, name, pkg,
                before, true, mode,
            )
        }
        outcome
    } }

    // ---------- Izin privasi ----------

    /** True bila izin ini runtime (dangerous), bukan signature/sistem. */
    private fun isRuntimePermission(context: Context, permission: String): Boolean =
        runCatching {
            val info = context.packageManager.getPermissionInfo(permission, 0)
            @Suppress("DEPRECATION")
            (info.protectionLevel and
                android.content.pm.PermissionInfo.PROTECTION_MASK_BASE) ==
                android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
        }.getOrDefault(false)

    suspend fun revokePrivacyPermission(
        context: Context,
        pkg: String,
        permission: String,
        confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val label = FeatureLogic.privacyPermissionLabel(permission)
        val name = "Cabut izin ${label ?: permission} $pkg"
        if (!isValidPackage(pkg) || label == null) {
            return@withContext result(
                context, name, false,
                "Izin ini di luar cakupan privasi yang ditawarkan — ditolak.",
            )
        }
        if (!isRuntimePermission(context, permission)) {
            return@withContext result(
                context, name, false,
                "Izin ini bukan izin runtime di HP ini (signature/sistem) — tidak disentuh.",
            )
        }
        guardProtected(
            context, pkg, name, recoveryDirection = false,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = isPermissionGranted(context, pkg, permission)
            ?: return@withContext result(
                context, name, false,
                "Dibatalkan: keadaan izin saat ini tidak terbaca — tidak ada yang diubah",
            )
        if (!before) {
            return@withContext result(
                context, name, false,
                "Izin ini sedang tidak terberi ke aplikasi — tidak ada yang dicabut.",
            )
        }
        if (!id.optmobileku.data.RestrictionStore.recordPermissionOnce(
                context, pkg, permission, granted = true,
            )
        ) {
            return@withContext result(
                context, name, false,
                "Dibatalkan: keadaan asal gagal dicatat terverifikasi — tidak ada yang diubah",
            )
        }
        val outcome = setPermissionCore(context, pkg, permission, false, name)
        if (outcome.success) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_PERMISSION, name, pkg,
                "true", true, "false", extra = permission,
            )
        }
        outcome
    } }

    /**
     * Berikan lagi izin yang dulu dicabut lewat sini. Izin yang tidak
     * pernah dicabut dari aplikasi ini tidak diberikan dari sini —
     * itu keputusan user di Pengaturan Android.
     */
    suspend fun grantPrivacyPermission(
        context: Context,
        pkg: String,
        permission: String,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val label = FeatureLogic.privacyPermissionLabel(permission)
        val name = "Berikan lagi izin ${label ?: permission} $pkg"
        if (!isValidPackage(pkg) || label == null) {
            return@withContext result(context, name, false, "Nama paket/izin tidak sah, aksi ditolak.")
        }
        val original = id.optmobileku.data.RestrictionStore.get(context, pkg)
        if (original?.permissions?.get(permission) != true) {
            return@withContext result(
                context, name, false,
                "Izin ini tidak tercatat pernah dicabut lewat Opt Mobileku — " +
                    "berikan lewat Pengaturan Android bila memang mau.",
            )
        }
        val outcome = setPermissionCore(context, pkg, permission, true, name)
        if (outcome.success) {
            journalApp(
                context, FeatureLogic.JournalKind.APP_PERMISSION, name, pkg,
                "false", true, "true", extra = permission,
            )
        }
        outcome
    } }

    // ---------- Cache per aplikasi ----------

    @Volatile
    private var cacheOnlyProbe: Boolean? = null

    /**
     * Probe dukungan `pm clear --cache-only` dari teks bantuan pm.
     * Android lama hanya punya clear data penuh yang destruktif dan
     * TIDAK PERNAH dipakai sebagai pengganti diam-diam.
     */
    fun supportsCacheOnly(): Boolean {
        cacheOnlyProbe?.let { return it }
        val help = shellArgv("pm", "help")?.takeIf { it.ok }?.output.orEmpty()
        val supported = FeatureLogic.pmSupportsCacheOnly(help)
        cacheOnlyProbe = supported
        return supported
    }

    suspend fun clearAppCache(context: Context, pkg: String): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = "Bersihkan cache $pkg"
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, "Nama paket tidak sah, aksi ditolak.")
            }
            if (!supportsCacheOnly()) {
                return@withContext TweakResult(
                    name, true,
                    "Dilewati: HP ini (Android ${Build.VERSION.RELEASE}) tidak " +
                        "mendukung pm clear --cache-only, jadi cache per aplikasi " +
                        "tidak bisa dibersihkan tanpa menghapus data — dan data " +
                        "tidak akan dihapus diam-diam. Pakai Pangkas Cache semua " +
                        "aplikasi di tab Optimasi, atau Pengaturan > Aplikasi.",
                    info = true,
                ).also { OptStore.addLog(context, "$name DILEWATI: --cache-only tidak didukung") }
            }
            val sizeBefore = loadAppSize(context, pkg)
            val r = shellArgv("pm", "clear", "--cache-only", "--user", "0", pkg)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val ok = r.ok && r.output.contains("Success", ignoreCase = true)
            if (!ok) {
                return@withContext result(
                    context, name, false,
                    "Gagal (exit ${r.exitCode}): ${r.output.trim().take(120)} — " +
                        "data aplikasi tidak disentuh",
                )
            }
            val sizeAfter = loadAppSize(context, pkg)
            val sizeNote = when {
                sizeBefore.cacheBytes != null && sizeAfter.cacheBytes != null ->
                    " Cache ${formatBytesId(sizeBefore.cacheBytes)} → " +
                        "${formatBytesId(sizeAfter.cacheBytes)}."
                else ->
                    " Ukuran cache sebelum/sesudah tidak diketahui (butuh Akses penggunaan)."
            }
            ChangeJournal.record(
                context, FeatureLogic.JournalKind.CACHE_CLEAR, name, pkg,
                null, false, null, undoable = false,
            )
            result(
                context, name, true,
                "Cache dibersihkan ✓ — hanya cache, data/login tidak disentuh " +
                    "dan cache yang hilang tidak bisa dipulihkan.$sizeNote",
            )
        } }

    private fun formatBytesId(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    // ---------- Batch multi-pilih ----------

    /** Kandidat batch segar dari keadaan perangkat sekarang. */
    private fun batchCandidate(context: Context, pkg: String): FeatureLogic.BatchCandidate? {
        val info = appInfoOrNull(context, pkg) ?: return null
        val (tier, _) = riskTierOf(context, pkg)
        return FeatureLogic.BatchCandidate(
            pkg = pkg,
            label = runCatching {
                info.loadLabel(context.packageManager)?.toString()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg,
            tier = tier.name,
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            installedForUser0 = (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0,
            protectedReason = protectedReason(context, pkg),
        )
    }

    /**
     * Eksekusi batch dari pratinjau yang sudah dikonfirmasi user.
     * Rencana dihitung ULANG di inti dari keadaan segar (label UI
     * tidak dipercaya): Terkunci/terlindungi ditolak per aplikasi,
     * tier Tinggi tanpa konfirmasi ketik ditolak, hasil per aplikasi
     * apa adanya, satu entri jurnal berkelompok untuk seluruh batch.
     */
    suspend fun executeBatch(
        context: Context,
        action: FeatureLogic.BatchAction,
        pkgs: List<String>,
        confirmedHighRisk: Boolean = false,
    ): List<TweakResult> = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val candidates = pkgs.distinct().mapNotNull { batchCandidate(context, it) }
            val missing = pkgs.distinct().filter { pkg -> candidates.none { it.pkg == pkg } }
            val plan = FeatureLogic.planBatch(candidates, action)
            val results = mutableListOf<TweakResult>()
            missing.forEach { pkg ->
                results += TweakResult(
                    "${action.label} $pkg", false,
                    "Aplikasi tidak ditemukan lagi — dilewati",
                )
            }
            plan.rejected.forEach { rejection ->
                results += TweakResult(
                    "${action.label} ${rejection.candidate.label}", false,
                    "Ditolak: ${rejection.reason}",
                )
            }
            if (plan.needsTypedConfirm && !confirmedHighRisk) {
                plan.executable.forEach { c ->
                    results += TweakResult(
                        "${action.label} ${c.label}", false,
                        "Batch memuat aplikasi risiko tinggi dan konfirmasi ketik " +
                            "RISIKO belum diberikan — tidak ada yang dijalankan",
                    )
                }
                return@withContext results
            }
            ChangeJournal.group(
                context,
                "Batch ${action.label} (${plan.executable.size} aplikasi)",
            ) {
                for (candidate in plan.executable) {
                    if (!ShizukuCtl.isReady()) {
                        results += TweakResult(
                            "${action.label} ${candidate.label}", false,
                            "Tidak dijalankan — Shizuku belum siap/terputus di tengah batch",
                        )
                        continue
                    }
                    val outcome = runCatching {
                        when (action) {
                            FeatureLogic.BatchAction.BEKUKAN ->
                                setSuspended(context, candidate.pkg, true, confirmedHighRisk)
                            FeatureLogic.BatchAction.BATASI_DATA_LATAR ->
                                setBackgroundIgnored(context, candidate.pkg, true, confirmedHighRisk)
                            FeatureLogic.BatchAction.COPOT ->
                                uninstallUser0(context, candidate.pkg, confirmedHighRisk)
                        }
                    }.getOrElse {
                        TweakResult(
                            "${action.label} ${candidate.label}", false,
                            "Gagal tak terduga — tidak terverifikasi; rincian ada di Log",
                        )
                    }
                    results += outcome
                }
            }
            OptStore.addLog(
                context,
                "Batch ${action.label}: ${results.count { it.success }}/${results.size} berhasil " +
                    "(${plan.rejected.size} ditolak pagar tier/lindung)",
            )
            results
        }
    }

    // ---------- Pulihkan pembatasan (Pulihkan Semua) ----------

    /**
     * Kembalikan pembatasan satu aplikasi ke keadaan asal tercatat.
     * Dipakai Pulihkan Semua; jurnal ditekan pemanggil. Aplikasi yang
     * sudah tidak terpasang dilewati info; yang kini terlindungi dan
     * arah pulihnya membatasi lagi dilewati gagal jujur per knob.
     */
    fun restoreRestrictions(
        context: Context,
        pkg: String,
        original: id.optmobileku.data.RestrictionStore.Original,
    ): TweakResult {
        val name = "Pulihkan pembatasan $pkg"
        if (!isValidPackage(pkg)) {
            return TweakResult(name, false, "Nama paket tidak sah — dilewati")
        }
        if (appInfoOrNull(context, pkg) == null) {
            return TweakResult(
                name, true,
                "Dilewati: aplikasi sudah tidak ada di HP ini",
                info = true,
            )
        }
        val protectedNow = protectedReason(context, pkg)
        val parts = mutableListOf<TweakResult>()
        fun guardRestricting(restricting: Boolean, knob: String): Boolean {
            if (restricting && protectedNow != null) {
                parts += TweakResult(
                    "$knob $pkg", false,
                    "Dilewati: aplikasi kini dilindungi ($protectedNow) dan " +
                        "memulihkan keadaan asal berarti membatasinya lagi",
                )
                return false
            }
            return true
        }
        original.netpolicyRestricted?.let { target ->
            if (guardRestricting(target, "Data latar per aplikasi")) {
                parts += setNetpolicyCore(
                    context, pkg, target, "Pulihkan data latar per aplikasi $pkg",
                )
            }
        }
        original.wakeLockMode?.let { target ->
            if (guardRestricting(target == "ignore", "WAKE_LOCK")) {
                parts += setWakeLockCore(
                    context, pkg, target, "Pulihkan WAKE_LOCK $pkg",
                )
            }
        }
        original.gameMode?.let { target ->
            if (target == "unsupported" || target == "custom") {
                parts += TweakResult(
                    "Pulihkan Game Mode $pkg", true,
                    "Dilewati: mode asal ${FeatureLogic.gameModeLabel(target)} " +
                        "tidak bisa diatur kembali lewat cmd game",
                    info = true,
                )
            } else if (Build.VERSION.SDK_INT < 31) {
                parts += Optimizer.unsupportedResult(
                    "Pulihkan Game Mode $pkg", "Game Mode resmi", 31,
                )
            } else if (guardRestricting(target == "battery", "Game Mode")) {
                parts += setGameModeCore(
                    context, pkg, target, "Pulihkan Game Mode $pkg",
                )
            }
        }
        for ((permission, granted) in original.permissions) {
            val label = FeatureLogic.privacyPermissionLabel(permission) ?: permission
            if (guardRestricting(!granted, "Izin $label")) {
                parts += setPermissionCore(
                    context, pkg, permission, granted,
                    "Pulihkan izin $label $pkg",
                )
            }
        }
        if (parts.isEmpty()) {
            return TweakResult(name, true, "Tidak ada pembatasan tercatat", info = true)
        }
        val failed = parts.filter { !it.success && !it.info }
        return TweakResult(
            name,
            failed.isEmpty(),
            parts.joinToString("\n") { "• ${it.name}: ${it.detail}" },
            info = parts.all { it.info },
        )
    }

    // ---------- Urungkan daun jurnal aplikasi ----------

    /** (terbaca, nilai sekarang) untuk pemeriksaan konflik jurnal. */
    fun readJournalValue(
        context: Context,
        leaf: FeatureLogic.JournalEntry,
    ): Pair<Boolean, String?> {
        val pkg = leaf.target
        if (!isValidPackage(pkg)) return false to null
        return when (leaf.kind) {
            FeatureLogic.JournalKind.APP_SUSPEND ->
                readSuspended(pkg)?.let { true to it.toString() } ?: (false to null)
            FeatureLogic.JournalKind.APP_ENABLED ->
                true to isEnabledNow(context, pkg, appInfoOrNull(context, pkg)).toString()
            FeatureLogic.JournalKind.APP_INSTALLED ->
                readInstalledForUser0(pkg)?.let { true to it.toString() } ?: (false to null)
            FeatureLogic.JournalKind.APP_BACKGROUND ->
                readBackgroundIgnored(pkg)?.let { true to it.toString() } ?: (false to null)
            FeatureLogic.JournalKind.APP_BUCKET ->
                readBucketCode(pkg)?.let { true to it.toString() } ?: (false to null)
            FeatureLogic.JournalKind.APP_DOZE ->
                readDozeWhitelisted(pkg)?.let { true to it.toString() } ?: (false to null)
            FeatureLogic.JournalKind.APP_WAKELOCK ->
                readAppOpMode(pkg, "WAKE_LOCK")?.let { true to it } ?: (false to null)
            FeatureLogic.JournalKind.APP_NETPOLICY ->
                readNetpolicyRestricted(context, pkg)?.let { true to it.toString() }
                    ?: (false to null)
            FeatureLogic.JournalKind.APP_GAME_MODE ->
                readGameMode(pkg)?.let { true to it } ?: (false to null)
            FeatureLogic.JournalKind.APP_PERMISSION -> {
                val perm = leaf.extra ?: return false to null
                isPermissionGranted(context, pkg, perm)?.let { true to it.toString() }
                    ?: (false to null)
            }
            else -> false to null
        }
    }

    /** Jalankan urungkan satu daun jurnal aplikasi ke nilai before. */
    suspend fun executeUndoLeaf(
        context: Context,
        leaf: FeatureLogic.JournalEntry,
        confirmedHighRisk: Boolean,
    ): TweakResult {
        val pkg = leaf.target
        val before = leaf.before
        return when (leaf.kind) {
            FeatureLogic.JournalKind.APP_SUSPEND ->
                setSuspended(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_ENABLED ->
                setEnabled(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_INSTALLED ->
                if (before == "true") installExisting(context, pkg)
                else uninstallUser0(context, pkg, confirmedHighRisk)
            FeatureLogic.JournalKind.APP_BACKGROUND ->
                setBackgroundIgnored(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_BUCKET -> {
                val code = before?.toIntOrNull()
                val nl = code?.let { bucketNameLabel(it) }
                if (nl == null) {
                    TweakResult(
                        "Urungkan ${leaf.label}", false,
                        "Kode batasan latar asal ($before) tidak dikenal",
                    )
                } else {
                    setStandbyBucket(context, pkg, nl.first, nl.second, confirmedHighRisk)
                }
            }
            FeatureLogic.JournalKind.APP_DOZE ->
                setDozeWhitelist(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_WAKELOCK ->
                if (before == null) {
                    TweakResult("Urungkan ${leaf.label}", false, "Mode asal tidak tercatat")
                } else {
                    setWakeLockMode(context, pkg, before, confirmedHighRisk)
                }
            FeatureLogic.JournalKind.APP_NETPOLICY ->
                setNetpolicyRestricted(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_GAME_MODE ->
                if (before == null || before !in FeatureLogic.GAME_MODES) {
                    TweakResult(
                        "Urungkan ${leaf.label}", false,
                        "Mode asal ${FeatureLogic.gameModeLabel(before)} tidak bisa " +
                            "diatur kembali lewat cmd game",
                    )
                } else {
                    setGameMode(context, pkg, before, confirmedHighRisk)
                }
            FeatureLogic.JournalKind.APP_PERMISSION -> {
                val perm = leaf.extra
                if (perm == null) {
                    TweakResult("Urungkan ${leaf.label}", false, "Nama izin tidak tercatat")
                } else if (before == "true") {
                    grantPrivacyPermission(context, pkg, perm)
                } else {
                    revokePrivacyPermission(context, pkg, perm, confirmedHighRisk)
                }
            }
            else -> TweakResult(
                "Urungkan ${leaf.label}", false,
                "Jenis jurnal tidak dikenal: ${leaf.kind}",
            )
        }
    }
}
