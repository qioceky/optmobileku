package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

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
    enum class RiskTier(val labelRes: Int) {
        TERKUNCI(R.string.appmgr_terkunci_8b1933),
        TINGGI(R.string.appmgr_risiko_tinggi_463c5c),
        SEDANG(R.string.appmgr_risiko_sedang_776af2),
        AMAN(R.string.appmgr_risiko_rendah_94ff84),
        ;

        val label: String get() = L10n.s(labelRes)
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
        pkg in OEM_CRITICAL -> L10n.s(R.string.appmgr_komponen_kritis_oem_keamanan_e15d75)
        OEM_CRITICAL_PREFIXES.any { pkg.startsWith(it) } ->
            L10n.s(R.string.appmgr_komponen_keamanan_izin_oem_fb0f3e)
        else -> null
    }

    // sharedUserId yang menandakan komponen inti sistem.
    private val SYSTEM_SHARED_UIDS = setOf(
        "android.uid.system", "android.uid.phone", "android.uid.bluetooth",
        "android.uid.nfc", "android.uid.shell",
    )

    // Semua perintah internal argv (tanpa shell): nama package adalah
    // satu argumen utuh, tidak pernah ditafsirkan shell.
    internal fun shellArgv(vararg argv: String): ShizukuCtl.ShellResult? =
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
    private val CURATED_BLOATWARE: Map<String, String> get() = mapOf(
        "com.google.android.music" to
            L10n.s(R.string.appmgr_play_musik_layanannya_sudah_7c7e71),
        "com.google.android.videos" to
            L10n.s(R.string.appmgr_google_tv_film_pra_11b5d1),
        "com.google.android.apps.tachyon" to
            L10n.s(R.string.appmgr_google_meet_duo_lama_54def5),
        "com.google.android.apps.wellbeing" to
            L10n.s(R.string.appmgr_digital_wellbeing_pemantau_waktu_f0c315),
        "com.google.android.feedback" to
            L10n.s(R.string.appmgr_market_feedback_agent_pengirim_fdbc97),
        "com.google.android.partnersetup" to
            L10n.s(R.string.appmgr_partner_setup_penyiapan_mitra_3607b1),
        "com.android.bookmarkprovider" to
            L10n.s(R.string.appmgr_bookmark_provider_lama_sisa_78b72b),
        "com.android.providers.partnerbookmarks" to
            L10n.s(R.string.appmgr_partner_bookmarks_bookmark_promosi_9b502d),
        "com.android.dreams.basic" to
            L10n.s(R.string.appmgr_screensaver_bawaan_daydream_hiasan_348d5a),
        "com.android.dreams.phototable" to
            L10n.s(R.string.appmgr_screensaver_foto_daydream_hiasan_9b1bd4),
        "com.android.egg" to
            L10n.s(R.string.appmgr_easter_egg_android_mainan_720f68),
        "com.facebook.katana" to
            L10n.s(R.string.appmgr_facebook_pra_pasang_dari_1e18ab),
        "com.facebook.system" to
            L10n.s(R.string.appmgr_facebook_system_pendamping_pra_a45a56),
        "com.facebook.appmanager" to
            L10n.s(R.string.appmgr_facebook_app_manager_pengelola_e8b0d5),
        "com.facebook.services" to
            L10n.s(R.string.appmgr_facebook_services_layanan_pendamping_042d62),
        "com.miui.analytics" to
            L10n.s(R.string.appmgr_miui_analytics_pengumpul_statistik_ecb76c),
        "com.miui.msa.global" to
            L10n.s(R.string.appmgr_msa_xiaomi_layanan_iklan_a45bb5),
        "com.xiaomi.mipicks" to
            L10n.s(R.string.appmgr_getapps_xiaomi_toko_aplikasi_3b67de),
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
            L10n.s(R.string.appmgr_launcher_bawaan_b557fa),
        )
        protect(
            resolvePkg(Intent(Intent.ACTION_DIAL), "telepon bawaan", critical = false),
            L10n.s(R.string.appmgr_telepon_bawaan_824a68),
        )
        protect(
            resolvePkg(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
                "browser bawaan", critical = false,
            ),
            L10n.s(R.string.appmgr_browser_bawaan_a02580),
        )
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }
            .getOrNull()?.let { protect(it, L10n.s(R.string.appmgr_sms_bawaan_b43034)) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                protect(tm?.defaultDialerPackage, L10n.s(R.string.appmgr_dialer_bawaan_350460))
            }
        }
        try {
            protect(WebView.getCurrentWebViewPackage()?.packageName, L10n.s(R.string.appmgr_penyedia_webview_aktif_b2325e))
        } catch (_: Exception) {
            failed += L10n.s(R.string.appmgr_penyedia_webview_aktif_33680e)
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
        protectComponent(inputMethod, L10n.s(R.string.appmgr_keyboard_bawaan_63cea1))
        // Layanan aksesibilitas + pendengar notifikasi yang sedang aktif:
        // daftar komponen dipisah ':' di Settings.Secure.
        secureString(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.forEach { protectComponent(it, L10n.s(R.string.appmgr_layanan_aksesibilitas_aktif_6e51f1)) }
        secureString("enabled_notification_listeners")
            ?.split(':')?.forEach { protectComponent(it, L10n.s(R.string.appmgr_pendengar_notifikasi_aktif_092ebc)) }
        protectComponent(secureString("autofill_service"), L10n.s(R.string.appmgr_layanan_autofill_bawaan_d1f2ed))
        protectComponent(secureString("voice_interaction_service"), L10n.s(R.string.appmgr_asisten_suara_bawaan_8ce4e2))
        // VPN always-on: nama package-nya tercatat di Settings.Secure.
        protect(secureString("always_on_vpn_app"), L10n.s(R.string.appmgr_vpn_always_on_aktif_8f32ca))
        runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE)
                as? DevicePolicyManager
            dpm?.activeAdmins?.forEach { protect(it.packageName, L10n.s(R.string.appmgr_admin_perangkat_aktif_fb79c2)) }
        }
        return DynamicProtection(out, failed.distinct())
    }

    /** Alasan perlindungan sebuah package, atau null bila boleh diubah. */
    fun protectedReason(context: Context, pkg: String): String? {
        if (pkg == context.packageName) return L10n.s(R.string.appmgr_opt_mobileku_sendiri_9f2d74)
        if (pkg in HARD_PROTECTED) return L10n.s(R.string.appmgr_aplikasi_inti_sistem_e205ce)
        oemCriticalReason(pkg)?.let { return it }
        return dynamicProtected(context)[pkg]
    }

    private fun protectedReason(
        context: Context,
        pkg: String,
        dynamic: Map<String, String>,
    ): String? = when {
        pkg == context.packageName -> L10n.s(R.string.appmgr_opt_mobileku_sendiri_9f2d74)
        pkg in HARD_PROTECTED -> L10n.s(R.string.appmgr_aplikasi_inti_sistem_e205ce)
        oemCriticalReason(pkg) != null -> oemCriticalReason(pkg)
        else -> dynamic[pkg]
    }

    /** Tier risiko satu package dihitung ulang di core (bukan label UI). */
    internal fun riskTierOf(context: Context, pkg: String): Pair<RiskTier, String?> {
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
                RiskTier.TINGGI to L10n.s(R.string.appmgr_berbagi_uid_sistem_86098e, sharedUid)
            persistent -> RiskTier.TINGGI to L10n.s(R.string.appmgr_proses_persisten_sistem_f76259)
            isSystem -> RiskTier.SEDANG to L10n.s(R.string.appmgr_aplikasi_sistem_fitur_lain_af5f92)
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
    internal fun guardProtected(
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
                L10n.s(R.string.appmgr_dilindungi_aksi_ditolak_di_c4eb30, reason),
            )
        }
        // Fail-closed: peran kritis (launcher/keyboard/WebView) yang
        // gagal terdeteksi berarti daftar lindung mungkin tidak
        // lengkap — aksi membatasi ditolak, bukan diloloskan.
        val failedRoles = dynamicProtectedDetailed(context).failedCriticalRoles
        if (failedRoles.isNotEmpty()) {
            return result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_demi_keamanan_deteksi_42e018, failedRoles.joinToString(", ")),
            )
        }
        // Tier TINGGI terkunci di core: wajib konfirmasi kuat eksplisit
        // dari UI (ketik RISIKO), bukan hanya label peringatan.
        val (tier, tierReason) = riskTierOf(context, pkg)
        if (tier == RiskTier.TINGGI && !confirmedHighRisk) {
            return result(
                context, name, false,
                L10n.s(R.string.appmgr_risiko_tinggi_aksi_ini_1a0ef2, tierReason ?: L10n.s(R.string.misc_komponen_sistem_6f73a2)),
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
                L10n.s(R.string.appmgr_dibatalkan_demi_keamanan_user_5b6009),
            )
        }
        if (currentUser != 0) {
            return result(
                context, name, false,
                L10n.s(R.string.appmgr_ditolak_profil_yang_sedang_6cda14, currentUser),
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
                RiskTier.TINGGI to L10n.s(R.string.appmgr_berbagi_uid_sistem_86098e, sharedUid)
            persistent -> RiskTier.TINGGI to L10n.s(R.string.appmgr_proses_persisten_sistem_f76259)
            isSystem -> RiskTier.SEDANG to L10n.s(R.string.appmgr_aplikasi_sistem_fitur_lain_af5f92)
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
                    L10n.s(R.string.appmgr_daftar_aplikasi_gagal_dibaca_8863f5),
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
        10 -> L10n.s(R.string.appmgr_aktif_10_bd9337)
        20 -> L10n.s(R.string.appmgr_sering_dipakai_20_e3b45b)
        30 -> L10n.s(R.string.appmgr_kadang_30_538e8d)
        40 -> L10n.s(R.string.appmgr_jarang_40_578ac2)
        45 -> L10n.s(R.string.appmgr_dibatasi_45_09f143)
        50 -> L10n.s(R.string.appmgr_tidak_pernah_50_48813b)
        else -> L10n.s(R.string.appmgr_kode_572f87, code)
    }

    // ---------- Pembaca status ringan (detail, jurnal, probe) ----------

    private fun readBucketCode(pkg: String): Int? =
        shellArgv("am", "get-standby-bucket", "--user", "0", pkg)?.takeIf { it.ok }
            ?.output?.trim()?.lines()?.firstOrNull()?.trim()?.toIntOrNull()

    /**
     * Kode standby bucket satu aplikasi lewat pembaca yang sama
     * dengan detail aplikasi; null = tidak terbaca (tidak diketahui,
     * bukan jarang dipakai). Dipakai rekomendasi jarang dipakai.
     */
    fun readStandbyBucketCode(pkg: String): Int? =
        if (isValidPackage(pkg)) readBucketCode(pkg) else null

    private fun readDozeWhitelisted(pkg: String): Boolean? {
        val result = shellArgv("dumpsys", "deviceidle", "whitelist")?.takeIf { it.ok }
            ?: return null
        val found = result.output
            .lines().map { it.trim().removePrefix("system-excidle,").removePrefix("user,") }
            .any { it == pkg || it.endsWith(",$pkg") || it == "user,$pkg" }
        // Output terpotong + tidak ketemu = tidak diketahui, bukan "tidak".
        return if (!found && result.truncated) null else found
    }

    internal fun readAppOpMode(pkg: String, op: String): String? {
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

    internal fun result(context: Context, name: String, ok: Boolean, detail: String): TweakResult {
        OptStore.addLog(context, L10n.s(R.string.log_result_line, name, if (ok) "✓" else L10n.s(R.string.log_failed_word), detail))
        return TweakResult(name, ok, detail)
    }

    /** Tier risiko untuk entri jurnal (konfirmasi ketik saat urungkan). */
    private fun journalTier(context: Context, pkg: String): String =
        riskTierOf(context, pkg).first.name

    /** Catat jurnal aksi aplikasi yang berhasil terverifikasi. */
    internal fun journalApp(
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
            val name = L10n.s(R.string.appmgr_batasan_latar_0d193f, pkg, bucketLabel)
            if (!isValidPackage(pkg) || bucket !in BUCKET_NAMES) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_batasan_latar_6e8266))
            }
            // Gerbang versi: standby bucket sejak Android 9 (API 28),
            // bucket restricted sejak Android 11 (API 30). Di bawahnya
            // dilewati berstatus info, bukan sukses/gagal palsu.
            if (Build.VERSION.SDK_INT < 28) {
                return@withContext Optimizer.unsupportedResult(
                    name, L10n.s(R.string.appmgr_batasan_latar_5f08c1), 28,
                ).also { OptStore.addLog(context, L10n.s(R.string.ui_skipped_log, name, it.detail)) }
            }
            if (bucket == "restricted" && Build.VERSION.SDK_INT < 30) {
                return@withContext Optimizer.unsupportedResult(
                    name, L10n.s(R.string.appmgr_bucket_dibatasi_restricted_776043), 30,
                ).also { OptStore.addLog(context, L10n.s(R.string.ui_skipped_log, name, it.detail)) }
            }
            guardProtected(
                context, pkg, name,
                recoveryDirection = bucket in setOf("active", "working_set", "frequent"),
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeBucket = readBucketCode(pkg)
            val r = shellArgv("am", "set-standby-bucket", "--user", "0", pkg, bucket)
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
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
                if (ok) L10n.s(R.string.appmgr_terverifikasi_sistem_bisa_menggeser_b86240, bucketLabelFromCode(backCode!!))
                else L10n.s(R.string.appmgr_terverifikasi_exit_1819e7, back ?: L10n.s(R.string.misc_gagal_baca_e652fe), r.exitCode),
            )
        } }

    suspend fun setDozeWhitelist(
        context: Context, pkg: String, add: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = L10n.s(R.string.appmgr_pengecualian_doze_e6c712, pkg, if (add) "ditambah" else "dicabut")
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
            }
            guardProtected(
                context, pkg, name, recoveryDirection = add,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeDoze = readDozeWhitelisted(pkg)
            val r = shellArgv("dumpsys", "deviceidle", "whitelist", (if (add) "+" else "-") + pkg)
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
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
                if (ok) L10n.s(R.string.appmgr_terverifikasi_c09f4b) else L10n.s(R.string.appmgr_terverifikasi_pengecualiandoze_sebagian_81ea70, detail.dozeWhitelisted),
            )
        } }

    suspend fun setBackgroundIgnored(
        context: Context, pkg: String, ignore: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = L10n.s(R.string.appmgr_data_latar_f92cee, pkg, if (ignore) "dibatasi" else "diizinkan")
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
            }
            guardProtected(
                context, pkg, name, recoveryDirection = !ignore,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeBg = readBackgroundIgnored(pkg)
            val mode = if (ignore) "ignore" else "allow"
            val r1 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_ANY_IN_BACKGROUND", mode)
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
            val r2 = shellArgv("cmd", "appops", "set", "--user", "0", pkg, "RUN_IN_BACKGROUND", mode)
            val detail = loadDetail(context, pkg)
            val ok = r1.ok && r2?.ok == true && detail.backgroundIgnored == ignore
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_BACKGROUND, name, pkg,
                    beforeBg?.toString(), beforeBg != null, ignore.toString(),
                )
            }
            result(context, name, ok, if (ok) L10n.s(R.string.appmgr_terverifikasi_c09f4b) else L10n.s(R.string.appmgr_hasil_verifikasi_tidak_cocok_1489cd, detail.backgroundIgnored))
        } }

    suspend fun forceStop(
        context: Context, pkg: String, confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = L10n.s(R.string.appmgr_paksa_berhenti_80fd2b, pkg)
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
        }
        guardProtected(
            context, pkg, name, recoveryDirection = false,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val r = shellArgv("am", "force-stop", "--user", "0", pkg)
            ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
        // Tidak ada baca-balik proses yang stabil antar OEM (nama proses
        // bisa beda dari package): label jujur "perintah terkirim".
        result(
            context, name, r.ok,
            if (r.ok) L10n.s(R.string.appmgr_perintah_terkirim_aplikasi_dihentikan_709d3d)
            else L10n.s(R.string.appmgr_gagal_exit_ebe665, r.exitCode),
        )
    } }

    suspend fun setSuspended(
        context: Context, pkg: String, suspend: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = if (suspend) L10n.s(R.string.appmgr_bekukan_683ae6, pkg) else L10n.s(R.string.appmgr_cairkan_ce843b, pkg)
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
            }
            guardProtected(
                context, pkg, name, recoveryDirection = !suspend,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeSuspended = readSuspended(pkg)
            val r = shellArgv("pm", if (suspend) "suspend" else "unsuspend", "--user", "0", pkg)
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
            val detail = loadDetail(context, pkg)
            val ok = r.ok && detail.suspended == suspend
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_SUSPEND, name, pkg,
                    beforeSuspended?.toString(), beforeSuspended != null, suspend.toString(),
                )
            }
            result(context, name, ok, if (ok) L10n.s(R.string.appmgr_terverifikasi_c09f4b) else L10n.s(R.string.appmgr_perintah_jalan_exit_verifikasi_535672, r.exitCode, detail.suspended))
        } }

    suspend fun setEnabled(
        context: Context, pkg: String, enable: Boolean,
        confirmedHighRisk: Boolean = false,
    ): TweakResult =
        ShizukuCtl.serialized { withContext(Dispatchers.IO) {
            val name = if (enable) L10n.s(R.string.appmgr_aktifkan_fe4fe6, pkg) else L10n.s(R.string.appmgr_nonaktifkan_1324e1, pkg)
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
            }
            guardProtected(
                context, pkg, name, recoveryDirection = enable,
                confirmedHighRisk = confirmedHighRisk,
            )?.let { return@withContext it }
            val beforeEnabled = isEnabledNow(context, pkg, appInfoOrNull(context, pkg))
            val r = (if (enable) shellArgv("pm", "enable", "--user", "0", pkg) else shellArgv("pm", "disable-user", "--user", "0", pkg))
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
            val nowEnabled = isEnabledNow(context, pkg, appInfoOrNull(context, pkg))
            val ok = r.ok && nowEnabled == enable
            if (ok) {
                journalApp(
                    context, FeatureLogic.JournalKind.APP_ENABLED, name, pkg,
                    beforeEnabled.toString(), true, enable.toString(),
                )
            }
            result(context, name, ok, if (ok) L10n.s(R.string.appmgr_terverifikasi_c09f4b) else L10n.s(R.string.appmgr_terverifikasi_enabled_exit_0c8aec, nowEnabled, r.exitCode))
        } }

    suspend fun uninstallUser0(
        context: Context, pkg: String, confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val name = L10n.s(R.string.appmgr_copot_dari_profil_utama_bec12a, pkg)
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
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
                L10n.s(R.string.appmgr_ditolak_ini_bukan_aplikasi_89c5c6),
            )
        }
        val beforeInstalled = readInstalledForUser0(pkg)
        val r = shellArgv("pm", "uninstall", "-k", "--user", "0", pkg)
            ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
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
            if (ok) L10n.s(R.string.appmgr_terverifikasi_tercopot_dari_profil_981f91)
            else L10n.s(R.string.appmgr_terverifikasi_installed_exit_0a42ab, detail.installedForUser0, r.exitCode, r.output.take(100)),
        )
    } }

    /**
     * Inti install-existing satu aplikasi (pemanggil memegang
     * serialisasi aksi). Verifikasi baca-balik ramping: daftar package
     * user 0 harus memuat package ini — perintah yang sama yang
     * dipakai loadDetail untuk status terpasang.
     */
    private fun installExistingCore(context: Context, pkg: String): TweakResult {
        val name = L10n.s(R.string.appmgr_pulihkan_aplikasi_a15bcb, pkg)
        if (!isValidPackage(pkg)) {
            return result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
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
                L10n.s(R.string.appmgr_tidak_bisa_dipulihkan_dari_b54b8b),
            )
        }
        val beforeInstalled = readInstalledForUser0(pkg)
        val r = shellArgv("cmd", "package", "install-existing", "--user", "0", pkg)
            ?: return result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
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
            if (ok) L10n.s(R.string.appmgr_terverifikasi_terpasang_lagi_di_342275)
            else L10n.s(R.string.appmgr_terverifikasi_installed_exit_57f322, installed, r.exitCode, r.output.take(100)),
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
                    TweakResult(L10n.s(R.string.appmgr_pulihkan_massal_tercopot_2fb716), false, L10n.s(R.string.appmgr_daftar_kosong_tidak_ada_d6eb94)),
                )
            }
            val out = mutableListOf<TweakResult>()
            ChangeJournal.group(context, L10n.s(R.string.appmgr_pulihkan_massal_tercopot_aplikasi_d74d99, targets.size)) {
            for (pkg in targets) {
                if (!ShizukuCtl.isReady()) {
                    out += TweakResult(
                        L10n.s(R.string.appmgr_pulihkan_aplikasi_a15bcb, pkg), false,
                        L10n.s(R.string.appmgr_tidak_dijalankan_shizuku_belum_375d9f),
                    )
                    continue
                }
                out += runCatching { installExistingCore(context, pkg) }.getOrElse {
                    TweakResult(
                        L10n.s(R.string.appmgr_pulihkan_aplikasi_a15bcb, pkg), false,
                        L10n.s(R.string.appmgr_gagal_tak_terduga_tidak_1121a5),
                    )
                }
            }
            }
            OptStore.addLog(
                context,
                L10n.s(R.string.appmgr_pulihkan_massal_tercopot_aplikasi_c016b7, out.count { it.success }, out.size),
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
                val name = L10n.s(R.string.appmgr_kompilasi_profil_kecepatan_d34ff5, pkg)
                if (!isValidPackage(pkg)) {
                    return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
                }
                if (Build.VERSION.SDK_INT < 28) {
                    return@withContext Optimizer.unsupportedResult(
                        name, L10n.s(R.string.appmgr_kompilasi_profil_kecepatan_ef7a27), 28,
                    ).also { OptStore.addLog(context, L10n.s(R.string.ui_skipped_log, name, it.detail)) }
                }
                val info = appInfoOrNull(context, pkg)
                val installed = info != null &&
                    (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                if (!installed) {
                    return@withContext result(
                        context, name, false,
                        L10n.s(R.string.appmgr_ditolak_aplikasi_tercopot_dari_55f248),
                    )
                }
                val r = ShizukuCtl.execArgvBlocking(
                    listOf("cmd", "package", "compile", "-m", "speed-profile", "-f", "--user", "0", pkg),
                    ShizukuCtl.TIMEOUT_COMPILE_MS,
                ) ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
                val out = r.output.trim().replace(Regex("\\s+"), " ").take(200)
                when {
                    r.timedOut -> result(
                        context, name, false,
                        L10n.s(R.string.appmgr_timeout_sesudah_detik_klien_91b8a1, ShizukuCtl.TIMEOUT_COMPILE_MS / 1000),
                    )
                    r.binderDead -> result(
                        context, name, false,
                        L10n.s(R.string.appmgr_shizuku_terputus_di_tengah_9866e5),
                    )
                    r.ok -> result(
                        context, name, true,
                        L10n.s(R.string.appmgr_selesai_exit_0_android_77421d, if (out.isNotEmpty()) ": $out" else ""),
                    )
                    else -> result(
                        context, name, false,
                        L10n.s(R.string.appmgr_gagal_exit_f7e1ad, r.exitCode, if (out.isNotEmpty()) ": $out" else ""),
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
        10 -> "active" to L10n.s(R.string.appmgr_aktif_81c335)
        20 -> "working_set" to L10n.s(R.string.appmgr_sering_dipakai_f64813)
        30 -> "frequent" to L10n.s(R.string.appmgr_kadang_cd701d)
        40 -> "rare" to L10n.s(R.string.appmgr_jarang_93857d)
        45 -> "restricted" to L10n.s(R.string.appmgr_dibatasi_ce5c23)
        50 -> "never" to L10n.s(R.string.appmgr_tidak_pernah_a2dd61)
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
                setStandbyBucket(context, pkg, "active", L10n.s(R.string.appmgr_aktif_81c335), confirmedHighRisk),
                setDozeWhitelist(context, pkg, true, confirmedHighRisk),
                setBackgroundIgnored(context, pkg, false, confirmedHighRisk),
            )
            else -> listOf( // TIDUR (sudah divalidasi pemanggil)
                setStandbyBucket(context, pkg, "restricted", L10n.s(R.string.appmgr_dibatasi_ce5c23), confirmedHighRisk),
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
                    result(context, L10n.s(R.string.appmgr_profil_b80436, pkg), false, L10n.s(R.string.appmgr_nama_paket_profil_tidak_87af19)),
                )
            }
            protectedReason(context, pkg)?.let {
                return@withContext listOf(result(context, L10n.s(R.string.appmgr_profil_b80436, pkg), false, "Dilindungi: $it"))
            }
            if (!ensureProfileSnapshot(context, pkg)) {
                return@withContext listOf(
                    result(
                        context, L10n.s(R.string.appmgr_profil_b80436, pkg), false,
                        L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_batasan_ae66e2),
                    ),
                )
            }
            val results = ChangeJournal.group(
                context,
                L10n.s(R.string.appmgr_profil_e87802, if (profile == PROFILE_GAME) L10n.s(R.string.apps_game_63d720) else L10n.s(R.string.apps_tidur_d09b3d), pkg),
            ) {
                applyProfileBundle(context, pkg, profile, confirmedHighRisk)
            }.toMutableList()
            // Butir info (dilewati karena versi Android) = profil tidak
            // utuh; penanda tidak disimpan seolah penuh.
            if (results.all { it.success && !it.info }) {
                if (OptStore.setAppProfile(context, pkg, profile)) {
                    OptStore.addLog(context, L10n.s(R.string.appmgr_profil_diterapkan_ke_3_e67510, profile, pkg))
                } else {
                    results += result(
                        context, L10n.s(R.string.appmgr_penanda_profil_5b43b9, pkg), false,
                        L10n.s(R.string.appmgr_profil_diterapkan_tapi_penanda_b7ce61),
                    )
                }
            } else {
                OptStore.addLog(
                    context,
                    L10n.s(R.string.appmgr_profil_ke_sebagian_3_4c9dfc, profile, pkg, results.count { it.success }),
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
                    result(context, L10n.s(R.string.appmgr_lepas_profil_b68636, pkg), false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58)),
                )
            }
            val snap = OptStore.getProfileSnapshot(context, pkg)
            if (snap == null) {
                results += result(
                    context, L10n.s(R.string.appmgr_lepas_profil_b68636, pkg), false,
                    if (OptStore.profileSnapshotCorrupt(context)) {
                        L10n.s(R.string.appmgr_keadaan_asal_profil_rusak_7ae31d)
                    } else {
                        L10n.s(R.string.appmgr_tidak_ada_keadaan_asal_701225)
                    },
                )
                return@withContext results
            }
            val (bucketCode, doze, bg) = snap
            ChangeJournal.group(context, L10n.s(R.string.appmgr_lepas_profil_b68636, pkg)) {
            if (bucketCode != null) {
                val nl = bucketNameLabel(bucketCode)
                if (nl != null) results += setStandbyBucket(context, pkg, nl.first, nl.second, confirmedHighRisk = true)
                else results += result(context, L10n.s(R.string.appmgr_pulihkan_batasan_latar_a6fb88, pkg), false, L10n.s(R.string.appmgr_kode_batasan_latar_asal_88f97f, bucketCode))
            } else {
                results += result(
                    context, L10n.s(R.string.appmgr_pulihkan_batasan_latar_a6fb88, pkg), false,
                    L10n.s(R.string.appmgr_batasan_latar_asal_tidak_c73826),
                )
            }
            if (doze != null) {
                results += setDozeWhitelist(context, pkg, doze, confirmedHighRisk = true)
            } else {
                results += result(
                    context, L10n.s(R.string.appmgr_pulihkan_pengecualian_doze_41277b, pkg), false,
                    L10n.s(R.string.appmgr_keadaan_asal_tidak_tercatat_21ea41),
                )
            }
            if (bg != null) {
                results += setBackgroundIgnored(context, pkg, bg, confirmedHighRisk = true)
            } else {
                results += result(
                    context, L10n.s(R.string.appmgr_pulihkan_data_latar_a31f63, pkg), false,
                    L10n.s(R.string.appmgr_keadaan_asal_tidak_tercatat_21ea41),
                )
            }
            }
            if (results.all { it.success }) {
                if (OptStore.setAppProfile(context, pkg, null)) {
                    OptStore.addLog(context, L10n.s(R.string.appmgr_profil_dilepas_keadaan_asal_2c11e4, pkg))
                } else {
                    results += result(
                        context, L10n.s(R.string.appmgr_penanda_profil_5b43b9, pkg), false,
                        L10n.s(R.string.appmgr_trio_pulih_tapi_penanda_62b0c9),
                    )
                }
            } else {
                OptStore.addLog(
                    context,
                    L10n.s(R.string.appmgr_lepas_profil_sebagian_penanda_2dfbf8, pkg, results.count { it.success }, results.size),
                )
            }
            results
        } }

    /** Terapkan ulang semua profil tersimpan sekaligus (mis. sesudah restart HP). */
    suspend fun applyAllProfiles(context: Context): List<TweakResult> = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val profiles = OptStore.getAllAppProfiles(context)
        if (profiles.isEmpty()) {
            return@withContext listOf(
                TweakResult(L10n.s(R.string.appmgr_terapkan_semua_profil_7263c3), false, L10n.s(R.string.appmgr_belum_ada_aplikasi_yang_9542f1)),
            )
        }
        val out = mutableListOf<TweakResult>()
        for ((pkg, profile) in profiles.toSortedMap()) {
            if (!isValidPackage(pkg) || profile !in setOf(PROFILE_GAME, PROFILE_TIDUR)) {
                out += TweakResult(L10n.s(R.string.appmgr_profil_92cbdd, profile, pkg), false, L10n.s(R.string.appmgr_nama_paket_profil_tidak_04642e))
                continue
            }
            if (protectedReason(context, pkg) != null) {
                out += TweakResult(L10n.s(R.string.appmgr_profil_92cbdd, profile, pkg), false, L10n.s(R.string.appmgr_dilindungi_dilewati_3a50a6))
                continue
            }
            if (!ensureProfileSnapshot(context, pkg)) {
                out += TweakResult(
                    L10n.s(R.string.appmgr_profil_92cbdd, profile, pkg), false,
                    L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_tidak_0c5f5a),
                )
                continue
            }
            val rs = ChangeJournal.group(
                context,
                L10n.s(R.string.appmgr_profil_e87802, if (profile == PROFILE_GAME) L10n.s(R.string.apps_game_63d720) else L10n.s(R.string.apps_tidur_d09b3d), pkg),
            ) { applyProfileBundle(context, pkg, profile) }
            val okCount = rs.count { it.success && !it.info }
            out += TweakResult(
                L10n.s(R.string.appmgr_profil_92cbdd, profile, pkg), okCount == rs.size,
                if (okCount == rs.size) L10n.s(R.string.appmgr_diterapkan_3_3_ae0ffc) else L10n.s(R.string.appmgr_sebagian_3_berhasil_lihat_ca2274, okCount),
            )
        }
        OptStore.addLog(context, L10n.s(R.string.appmgr_terapkan_ulang_semua_profil_304b09, out.count { it.success }, out.size))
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
            ?: return result(context, name, false, L10n.s(R.string.appmgr_uid_aplikasi_tidak_terbaca_e6234a))
        val before = readNetpolicyBlacklist()
            ?: return result(
                context, name, false,
                L10n.s(R.string.appmgr_daftar_hitam_data_latar_fb8300),
            )
        if ((uid in before) == restricted) {
            return result(
                context, name, true,
                if (restricted) L10n.s(R.string.appmgr_sudah_dibatasi_sebelumnya_terbaca_6dd9dc)
                else L10n.s(R.string.appmgr_sudah_tidak_dibatasi_tidak_743cf5),
            )
        }
        val r = shellArgv(
            "cmd", "netpolicy",
            if (restricted) "add" else "remove",
            "restrict-background-blacklist", uid.toString(),
        ) ?: return result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
        val after = readNetpolicyBlacklist()
        val ok = r.ok && after != null && (uid in after) == restricted
        val sharedNote = runCatching {
            context.packageManager.getPackageInfo(pkg, 0).sharedUserId
        }.getOrNull()?.let {
            L10n.s(R.string.appmgr_catatan_aplikasi_berbagi_uid_b6dc81, it)
        } ?: ""
        return result(
            context, name, ok,
            if (ok) {
                (if (restricted) {
                    L10n.s(R.string.appmgr_terverifikasi_masuk_daftar_hitam_877778)
                } else {
                    L10n.s(R.string.appmgr_terverifikasi_keluar_dari_daftar_220a15)
                }) + sharedNote
            } else {
                L10n.s(R.string.appmgr_terverifikasi_daftar_hitam_uid_9e2992, after?.let { if (uid in it) L10n.s(R.string.ui_contains) else L10n.s(R.string.misc_tidak_memuat_a4a093) } ?: L10n.s(R.string.misc_tidak_terbaca_5af912), r.exitCode)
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
            ?: return result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
        val back = readAppOpMode(pkg, "WAKE_LOCK")
        val ok = r.ok && back == mode
        return result(
            context, name, ok,
            if (ok) {
                L10n.s(R.string.appmgr_terverifikasi_wake_lock_4a694f, FeatureLogic.appOpModeLabel(back), if (mode == "ignore") {
                        L10n.s(R.string.appmgr_wakelock_note)
                    } else {
                        ""
                    })
            } else {
                L10n.s(R.string.appmgr_terverifikasi_wake_lock_exit_981a7e, FeatureLogic.appOpModeLabel(back), r.exitCode)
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
            ?: return result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
        val back = readGameMode(pkg)
        val ok = r.ok && back == mode
        return result(
            context, name, ok,
            if (ok) {
                L10n.s(R.string.appmgr_terverifikasi_game_mode_hanya_8150aa, FeatureLogic.gameModeLabel(back))
            } else {
                L10n.s(R.string.appmgr_terverifikasi_game_mode_exit_6845a8, FeatureLogic.gameModeLabel(back), r.exitCode)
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
        ) ?: return result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
        val back = isPermissionGranted(context, pkg, permission)
        val ok = back == granted
        return result(
            context, name, ok,
            if (ok) {
                if (granted) {
                    L10n.s(R.string.appmgr_terverifikasi_izin_diberikan_lagi_402071)
                } else {
                    L10n.s(R.string.appmgr_terverifikasi_izin_dicabut_aplikasi_1a3415)
                }
            } else {
                L10n.s(R.string.appmgr_terverifikasi_izin_exit_sebagian_cc5151, if (back == true) L10n.s(R.string.misc_masih_terberi_266391) else L10n.s(R.string.misc_tidak_terberi_2bd82b), r.exitCode)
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
        val name = L10n.s(R.string.appmgr_data_latar_per_aplikasi_54e14f, pkg, if (restricted) "dibatasi" else "diizinkan")
        if (!isValidPackage(pkg)) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
        }
        guardProtected(
            context, pkg, name, recoveryDirection = !restricted,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readNetpolicyRestricted(context, pkg)
            ?: return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_daftar_hitam_data_c6a0df),
            )
        if (!id.optmobileku.data.RestrictionStore.recordNetpolicyOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_gagal_b04b60),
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
        val name = L10n.s(R.string.appmgr_wake_lock_871fb5, pkg, FeatureLogic.appOpModeLabel(mode))
        if (!isValidPackage(pkg) || mode !in setOf("allow", "ignore", "default")) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_mode_tidak_e9a750))
        }
        guardProtected(
            context, pkg, name, recoveryDirection = mode != "ignore",
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readAppOpMode(pkg, "WAKE_LOCK")
            ?: return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_mode_wake_lock_2109db),
            )
        if (!id.optmobileku.data.RestrictionStore.recordWakeLockOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_gagal_b04b60),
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
        val name = L10n.s(R.string.appmgr_game_mode_6451f0, pkg, FeatureLogic.gameModeLabel(mode))
        if (!isValidPackage(pkg) || mode !in FeatureLogic.GAME_MODES) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_mode_tidak_e9a750))
        }
        if (Build.VERSION.SDK_INT < 31) {
            return@withContext Optimizer.unsupportedResult(
                name, L10n.s(R.string.appmgr_game_mode_resmi_eaae88), 31,
            ).also { OptStore.addLog(context, L10n.s(R.string.ui_skipped_log, name, it.detail)) }
        }
        guardProtected(
            context, pkg, name, recoveryDirection = mode != "battery",
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = readGameMode(pkg)
            ?: return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_perintah_game_mode_afc777),
            )
        if (!id.optmobileku.data.RestrictionStore.recordGameModeOnce(context, pkg, before)) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_gagal_b04b60),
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
        val name = L10n.s(R.string.appmgr_cabut_izin_5cb1bf, label ?: permission, pkg)
        if (!isValidPackage(pkg) || label == null) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_izin_ini_di_luar_57e61a),
            )
        }
        if (!isRuntimePermission(context, permission)) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_izin_ini_bukan_izin_f508fb),
            )
        }
        guardProtected(
            context, pkg, name, recoveryDirection = false,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = isPermissionGranted(context, pkg, permission)
            ?: return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_keadaan_izin_saat_72a7cb),
            )
        if (!before) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_izin_ini_sedang_tidak_69d064),
            )
        }
        if (!id.optmobileku.data.RestrictionStore.recordPermissionOnce(
                context, pkg, permission, granted = true,
            )
        ) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_dibatalkan_keadaan_asal_gagal_b04b60),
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
        val name = L10n.s(R.string.appmgr_berikan_lagi_izin_ff5529, label ?: permission, pkg)
        if (!isValidPackage(pkg) || label == null) {
            return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_izin_tidak_df5d24))
        }
        val original = id.optmobileku.data.RestrictionStore.get(context, pkg)
        if (original?.permissions?.get(permission) != true) {
            return@withContext result(
                context, name, false,
                L10n.s(R.string.appmgr_izin_ini_tidak_tercatat_940b4c),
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
            val name = L10n.s(R.string.appmgr_bersihkan_cache_9eecbc, pkg)
            if (!isValidPackage(pkg)) {
                return@withContext result(context, name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_d52b58))
            }
            if (!supportsCacheOnly()) {
                return@withContext TweakResult(
                    name, true,
                    L10n.s(R.string.appmgr_dilewati_hp_ini_android_bf01d5, Build.VERSION.RELEASE),
                    info = true,
                ).also { OptStore.addLog(context, L10n.s(R.string.appmgr_dilewati_cache_only_tidak_3c1fe1, name)) }
            }
            val sizeBefore = loadAppSize(context, pkg)
            val r = shellArgv("pm", "clear", "--cache-only", "--user", "0", pkg)
                ?: return@withContext result(context, name, false, L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2))
            val ok = r.ok && r.output.contains("Success", ignoreCase = true)
            if (!ok) {
                return@withContext result(
                    context, name, false,
                    L10n.s(R.string.appmgr_gagal_exit_data_aplikasi_9ff2cf, r.exitCode, r.output.trim().take(120)),
                )
            }
            val sizeAfter = loadAppSize(context, pkg)
            val sizeNote = when {
                sizeBefore.cacheBytes != null && sizeAfter.cacheBytes != null ->
                    L10n.s(R.string.appmgr_cache_b8336a, formatBytesId(sizeBefore.cacheBytes), formatBytesId(sizeAfter.cacheBytes))
                else ->
                    L10n.s(R.string.appmgr_ukuran_cache_sebelum_sesudah_c9080e)
            }
            ChangeJournal.record(
                context, FeatureLogic.JournalKind.CACHE_CLEAR, name, pkg,
                null, false, null, undoable = false,
            )
            result(
                context, name, true,
                L10n.s(R.string.appmgr_cache_dibersihkan_hanya_cache_93fadb, sizeNote),
            )
        } }

    private fun formatBytesId(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> String.format(L10n.locale(), "%.1f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(L10n.locale(), "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L -> String.format(L10n.locale(), "%.1f KB", bytes / 1024.0)
        else -> L10n.s(R.string.appmgr_b_6bce04, bytes)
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
                    L10n.s(R.string.appmgr_aplikasi_tidak_ditemukan_lagi_69ea23),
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
                        L10n.s(R.string.appmgr_batch_memuat_aplikasi_risiko_8aaad6),
                    )
                }
                return@withContext results
            }
            ChangeJournal.group(
                context,
                L10n.s(R.string.appmgr_batch_aplikasi_8a9d4e, action.label, plan.executable.size),
            ) {
                for (candidate in plan.executable) {
                    if (!ShizukuCtl.isReady()) {
                        results += TweakResult(
                            "${action.label} ${candidate.label}", false,
                            L10n.s(R.string.appmgr_tidak_dijalankan_shizuku_belum_9a3da1),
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
                            L10n.s(R.string.appmgr_gagal_tak_terduga_tidak_5b50a3),
                        )
                    }
                    results += outcome
                }
            }
            OptStore.addLog(
                context,
                L10n.s(R.string.appmgr_batch_berhasil_ditolak_pagar_238971, action.label, results.count { it.success }, results.size, plan.rejected.size),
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
        val name = L10n.s(R.string.appmgr_pulihkan_pembatasan_ac4a9f, pkg)
        if (!isValidPackage(pkg)) {
            return TweakResult(name, false, L10n.s(R.string.appmgr_nama_paket_tidak_sah_3901a0))
        }
        if (appInfoOrNull(context, pkg) == null) {
            return TweakResult(
                name, true,
                L10n.s(R.string.appmgr_dilewati_aplikasi_sudah_tidak_25e3e3),
                info = true,
            )
        }
        val protectedNow = protectedReason(context, pkg)
        val parts = mutableListOf<TweakResult>()
        fun guardRestricting(restricting: Boolean, knob: String): Boolean {
            if (restricting && protectedNow != null) {
                parts += TweakResult(
                    "$knob $pkg", false,
                    L10n.s(R.string.appmgr_dilewati_aplikasi_kini_dilindungi_6473a1, protectedNow),
                )
                return false
            }
            return true
        }
        original.netpolicyRestricted?.let { target ->
            if (guardRestricting(target, L10n.s(R.string.appmgr_data_latar_per_aplikasi_39d9b6))) {
                parts += setNetpolicyCore(
                    context, pkg, target, L10n.s(R.string.appmgr_pulihkan_data_latar_per_38605d, pkg),
                )
            }
        }
        original.wakeLockMode?.let { target ->
            if (guardRestricting(target == "ignore", "WAKE_LOCK")) {
                parts += setWakeLockCore(
                    context, pkg, target, L10n.s(R.string.appmgr_pulihkan_wake_lock_10c901, pkg),
                )
            }
        }
        original.gameMode?.let { target ->
            if (target == "unsupported" || target == "custom") {
                parts += TweakResult(
                    L10n.s(R.string.appmgr_pulihkan_game_mode_76ca53, pkg), true,
                    L10n.s(R.string.appmgr_dilewati_mode_asal_tidak_1bc8cd, FeatureLogic.gameModeLabel(target)),
                    info = true,
                )
            } else if (Build.VERSION.SDK_INT < 31) {
                parts += Optimizer.unsupportedResult(
                    L10n.s(R.string.appmgr_pulihkan_game_mode_76ca53, pkg), L10n.s(R.string.appmgr_game_mode_resmi_eaae88), 31,
                )
            } else if (guardRestricting(target == "battery", L10n.s(R.string.appmgr_game_mode_dc9929))) {
                parts += setGameModeCore(
                    context, pkg, target, L10n.s(R.string.appmgr_pulihkan_game_mode_76ca53, pkg),
                )
            }
        }
        for ((op, target) in original.specialOps) {
            val label = SpecialAccess.labelOf(op)
            val critical = SpecialAccess.criticalReason(context, pkg)
            if ((target == "ignore" || target == "deny") && critical != null) {
                parts += TweakResult(
                    L10n.s(R.string.f3_restore_name, label, pkg), false,
                    L10n.s(R.string.f3_err_critical, critical),
                )
            } else if (guardRestricting(target == "ignore" || target == "deny", label)) {
                parts += SpecialAccess.setModeCore(
                    context, pkg, op, target,
                    L10n.s(R.string.f3_restore_name, label, pkg),
                )
            }
        }
        for ((permission, granted) in original.permissions) {
            val label = FeatureLogic.privacyPermissionLabel(permission) ?: permission
            if (guardRestricting(!granted, L10n.s(R.string.appmgr_izin_47bd57, label))) {
                parts += setPermissionCore(
                    context, pkg, permission, granted,
                    L10n.s(R.string.appmgr_pulihkan_izin_b420e3, label, pkg),
                )
            }
        }
        if (parts.isEmpty()) {
            return TweakResult(name, true, L10n.s(R.string.appmgr_tidak_ada_pembatasan_tercatat_3b79b1), info = true)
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
            FeatureLogic.JournalKind.APP_SPECIAL_OP -> {
                val op = leaf.extra ?: return false to null
                if (op !in id.optmobileku.data.RestrictionStore.SPECIAL_OPS) {
                    false to null
                } else {
                    readAppOpMode(pkg, op)?.let { true to it } ?: (false to null)
                }
            }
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
                        L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false,
                        L10n.s(R.string.appmgr_kode_batasan_latar_asal_901d4d, before),
                    )
                } else {
                    setStandbyBucket(context, pkg, nl.first, nl.second, confirmedHighRisk)
                }
            }
            FeatureLogic.JournalKind.APP_DOZE ->
                setDozeWhitelist(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_WAKELOCK ->
                if (before == null) {
                    TweakResult(L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false, L10n.s(R.string.appmgr_mode_asal_tidak_tercatat_630130))
                } else {
                    setWakeLockMode(context, pkg, before, confirmedHighRisk)
                }
            FeatureLogic.JournalKind.APP_NETPOLICY ->
                setNetpolicyRestricted(context, pkg, before == "true", confirmedHighRisk)
            FeatureLogic.JournalKind.APP_GAME_MODE ->
                if (before == null || before !in FeatureLogic.GAME_MODES) {
                    TweakResult(
                        L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false,
                        L10n.s(R.string.appmgr_mode_asal_tidak_bisa_3fadab, FeatureLogic.gameModeLabel(before)),
                    )
                } else {
                    setGameMode(context, pkg, before, confirmedHighRisk)
                }
            FeatureLogic.JournalKind.APP_SPECIAL_OP -> {
                val op = leaf.extra
                if (op == null || before == null) {
                    TweakResult(
                        L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false,
                        L10n.s(R.string.f3_err_unknown_op),
                    )
                } else {
                    SpecialAccess.setMode(context, pkg, op, before, confirmedHighRisk)
                }
            }
            FeatureLogic.JournalKind.APP_PERMISSION -> {
                val perm = leaf.extra
                if (perm == null) {
                    TweakResult(L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false, L10n.s(R.string.appmgr_nama_izin_tidak_tercatat_fc2a26))
                } else if (before == "true") {
                    grantPrivacyPermission(context, pkg, perm)
                } else {
                    revokePrivacyPermission(context, pkg, perm, confirmedHighRisk)
                }
            }
            else -> TweakResult(
                L10n.s(R.string.appmgr_urungkan_163d47, leaf.label), false,
                L10n.s(R.string.appmgr_jenis_jurnal_tidak_dikenal_9338b5, leaf.kind),
            )
        }
    }
}
