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

    data class AppDetailState(
        val bucketLabel: String?,
        val dozeWhitelisted: Boolean?,
        val backgroundIgnored: Boolean?,
        val installedForUser0: Boolean?,
        val suspended: Boolean?,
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

    suspend fun loadDetail(pkg: String): AppDetailState = withContext(Dispatchers.IO) {
        if (!isValidPackage(pkg)) {
            return@withContext AppDetailState(null, null, null, null, null)
        }
        val bucket = shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.takeIf { it.ok }
            ?.output?.trim()?.lines()?.firstOrNull()?.trim()?.toIntOrNull()
        val dozeResult = shellArgv("dumpsys", "deviceidle", "whitelist")?.takeIf { it.ok }
        val dozeFound = dozeResult?.output
            ?.lines()?.map { it.trim().removePrefix("system-excidle,").removePrefix("user,") }
            ?.any { it == pkg || it.endsWith(",$pkg") || it == "user,$pkg" }
        // Output terpotong + tidak ketemu = tidak diketahui, bukan "tidak".
        val doze = if (dozeFound == false && dozeResult?.truncated == true) null else dozeFound
        fun appopIgnored(op: String): Boolean? {
            val out = shellArgv("cmd", "appops", "get", "--user", "0", pkg, op)?.takeIf { it.ok }?.output
                ?: return null
            if (out.contains("No operations", ignoreCase = true)) return false
            return out.contains("ignore", ignoreCase = true)
        }
        // Dua op yang ditulis aksi Batasi Background harus dua-duanya
        // terbaca; satu saja gagal baca = status tidak diketahui.
        val bgAny = appopIgnored("RUN_ANY_IN_BACKGROUND")
        val bgRun = appopIgnored("RUN_IN_BACKGROUND")
        val bgIgnored = if (bgAny == null || bgRun == null) null else (bgAny || bgRun)
        val installed0 = shellArgv("cmd", "package", "list", "packages", "--user", "0", pkg)?.takeIf { it.ok }?.output
            ?.lines()?.any { it.trim() == "package:$pkg" }
        // Status suspend tidak punya query list yang stabil antar OEM;
        // cek lewat dumpsys package, HANYA di blok "User 0:" — blok user
        // lain (profil kerja/kloning) tidak boleh menentukan status ini.
        // Blok tidak ditemukan / output terpotong = tidak diketahui.
        val dumpResult = shellArgv("dumpsys", "package", pkg)?.takeIf { it.ok }
        val suspended = dumpResult?.output?.let { out ->
            val startIdx = out.indexOf("User 0:")
            if (startIdx < 0) {
                null
            } else {
                val rest = out.substring(startIdx)
                val nextUser = Regex("\\n\\s*User \\d+:").find(rest, 1)?.range?.first
                val block = if (nextUser != null) rest.substring(0, nextUser) else rest
                when {
                    block.contains("suspended=true") -> true
                    block.contains("suspended=false") -> false
                    dumpResult.truncated -> null
                    else -> null
                }
            }
        }
        AppDetailState(
            bucketLabel = bucket?.let { bucketLabelFromCode(it) },
            dozeWhitelisted = doze,
            backgroundIgnored = bgIgnored,
            installedForUser0 = installed0,
            suspended = suspended,
        )
    }

    // ---------- Aksi per aplikasi ----------

    private fun result(context: Context, name: String, ok: Boolean, detail: String): TweakResult {
        OptStore.addLog(context, "$name ${if (ok) "✓" else "GAGAL"} — $detail")
        return TweakResult(name, ok, detail)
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
            val r = shellArgv("am", "set-standby-bucket", "--user", "0", pkg, bucket)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val back = shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.output?.trim()?.lines()?.firstOrNull()?.trim()
            val backCode = back?.toIntOrNull()
            val ok = r.ok && backCode != null &&
                bucketLabelFromCode(backCode).startsWith(bucketLabel.substringBefore(" ("))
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
            val r = shellArgv("dumpsys", "deviceidle", "whitelist", (if (add) "+" else "-") + pkg)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val detail = loadDetail(pkg)
            val ok = r.ok && detail.dozeWhitelisted == add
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
            val mode = if (ignore) "ignore" else "allow"
            val r1 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_ANY_IN_BACKGROUND", mode)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val r2 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_IN_BACKGROUND", mode)
            val detail = loadDetail(pkg)
            val ok = r1.ok && r2?.ok == true && detail.backgroundIgnored == ignore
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
            val r = shellArgv("pm", if (suspend) "suspend" else "unsuspend", "--user", "0", pkg)
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val detail = loadDetail(pkg)
            val ok = r.ok && detail.suspended == suspend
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
            val r = (if (enable) shellArgv("pm", "enable", "--user", "0", pkg) else shellArgv("pm", "disable-user", "--user", "0", pkg))
                ?: return@withContext result(context, name, false, "Shizuku belum siap")
            val nowEnabled = isEnabledNow(context, pkg, appInfoOrNull(context, pkg))
            val ok = r.ok && nowEnabled == enable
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
        val r = shellArgv("pm", "uninstall", "-k", "--user", "0", pkg)
            ?: return@withContext result(context, name, false, "Shizuku belum siap")
        val detail = loadDetail(pkg)
        val ok = r.ok && detail.installedForUser0 == false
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
        val r = shellArgv("cmd", "package", "install-existing", "--user", "0", pkg)
            ?: return result(context, name, false, "Shizuku belum siap")
        val installed = shellArgv("cmd", "package", "list", "packages", "--user", "0", pkg)
            ?.takeIf { it.ok }?.output
            ?.lines()?.any { it.trim() == "package:$pkg" }
        val ok = installed == true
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
        val detail = loadDetail(pkg)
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
            val results = applyProfileBundle(
                context, pkg, profile, confirmedHighRisk,
            ).toMutableList()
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
            val rs = applyProfileBundle(context, pkg, profile)
            val okCount = rs.count { it.success && !it.info }
            out += TweakResult(
                "Profil $profile $pkg", okCount == rs.size,
                if (okCount == rs.size) "Diterapkan ✓ (3/3)" else "Sebagian: $okCount/3 berhasil — lihat Log Eksekusi",
            )
        }
        OptStore.addLog(context, "Terapkan ulang semua profil: ${out.count { it.success }}/${out.size} aplikasi penuh")
        out
    } }
}
