package id.optmobileku.core

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.telecom.TelecomManager
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.RestrictionStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Audit izin khusus per aplikasi (v1.4.0): overlay, alarm persis,
 * pasang aplikasi, layar-penuh, baca clipboard — lewat AppOps yang
 * sama dengan WAKE_LOCK (`cmd appops get/set --user 0 <pkg> <OP>`).
 *
 * Kejujuran batas Android:
 * - Kandidat = aplikasi yang MENDEKLARASIKAN izin terkait di manifest
 *   (+ yang mode asalnya tercatat di sini). Aplikasi yang tidak
 *   mendeklarasikan tidak diklaim aman; terutama READ_CLIPBOARD yang
 *   tidak punya izin manifest publik.
 * - Mode "default" = mengikuti pemberian sistem, bisa aktif bisa
 *   tidak; tidak pernah ditampilkan sebagai "diizinkan" maupun
 *   "aman". Mode tak terbaca / op tak dikenal perangkat = tidak
 *   diketahui.
 * - Pendengar notifikasi & aksesibilitas aktif hanya DIBACA dari
 *   Settings.Secure; daftar itu tidak pernah ditulis dari sini.
 *
 * Pengaman tulis sama dengan pembatasan lain: mode asal dicatat
 * sekali di [RestrictionStore] sebelum disentuh (gagal baca/gagal
 * catat = batal), baca-balik memverifikasi, jurnal urungkan, ikut
 * Pulihkan Semua + cadangan ekspor/impor. Peran bawaan kritis
 * (jam/kalender/telepon/launcher) + daftar lindung tidak bisa dicabut.
 */
object SpecialAccess {

    data class OpDef(
        val op: String,
        /** Izin manifest terkait; kandidat audit mendeklarasikan ini. */
        val permission: String,
        val labelRes: Int,
        val descRes: Int,
        val warnRes: Int,
    ) {
        val label: String get() = L10n.s(labelRes)
        val desc: String get() = L10n.s(descRes)
        val warn: String get() = L10n.s(warnRes)
    }

    val OPS: List<OpDef> = listOf(
        OpDef(
            "SYSTEM_ALERT_WINDOW", "android.permission.SYSTEM_ALERT_WINDOW",
            R.string.f3_op_overlay, R.string.f3_op_overlay_desc,
            R.string.f3_op_overlay_warn,
        ),
        OpDef(
            "SCHEDULE_EXACT_ALARM", "android.permission.SCHEDULE_EXACT_ALARM",
            R.string.f3_op_alarm, R.string.f3_op_alarm_desc,
            R.string.f3_op_alarm_warn,
        ),
        OpDef(
            "REQUEST_INSTALL_PACKAGES",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            R.string.f3_op_install, R.string.f3_op_install_desc,
            R.string.f3_op_install_warn,
        ),
        OpDef(
            "USE_FULL_SCREEN_INTENT",
            "android.permission.USE_FULL_SCREEN_INTENT",
            R.string.f3_op_fullscreen, R.string.f3_op_fullscreen_desc,
            R.string.f3_op_fullscreen_warn,
        ),
        OpDef(
            "READ_CLIPBOARD", "android.permission.READ_CLIPBOARD",
            R.string.f3_op_clipboard, R.string.f3_op_clipboard_desc,
            R.string.f3_op_clipboard_warn,
        ),
    )

    fun defOf(op: String): OpDef? = OPS.firstOrNull { it.op == op }

    fun labelOf(op: String): String = defOf(op)?.label ?: op

    // ---------- Logika murni (diuji unit test) ----------

    /** Mode yang membatasi: cabut dari sini selalu "ignore". */
    fun isRestricting(mode: String?): Boolean = mode == "ignore" || mode == "deny"

    /** Boleh ditawari tombol Cabut (mode saat ini berpotensi aktif). */
    fun canRevoke(mode: String?): Boolean =
        mode == "allow" || mode == "default" || mode == "foreground"

    /**
     * Target tombol Izinkan lagi: mode asal tercatat bila itu bukan
     * mode membatasi (kembali persis, termasuk "default"); selain itu
     * "allow" eksplisit. Null bila mode sekarang tidak membatasi.
     */
    fun allowTarget(current: String?, recordedOriginal: String?): String? {
        if (!isRestricting(current)) return null
        return recordedOriginal?.takeIf { !isRestricting(it) } ?: "allow"
    }

    /** Urutan tampil: pemegang eksplisit dulu, tidak diketahui terakhir. */
    fun modeSortRank(mode: String?): Int = when (mode) {
        "allow" -> 0
        "foreground" -> 1
        "default" -> 2
        "ignore" -> 3
        "deny" -> 4
        else -> 5
    }

    /**
     * Parse daftar komponen Settings.Secure (dipisah ':') menjadi
     * nama package unik berurutan. Entri rusak dilewati, bukan ditebak.
     */
    fun parseComponentPackages(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val out = mutableListOf<String>()
        // Bentuk komponen "pkg/kelas" atau "pkg/.Kelas"; package saja
        // tanpa '/' juga diterima. Murni teks agar teruji unit test.
        val pkgShape = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        for (entry in value.split(':')) {
            val pkg = entry.trim().substringBefore('/')
                .takeIf { pkgShape.matches(it) }
            if (pkg != null && pkg !in out) out += pkg
        }
        return out
    }

    // ---------- Model audit ----------

    data class Holder(
        val pkg: String,
        val label: String,
        val isSystem: Boolean,
        /** Mode AppOps terbaca; null = tidak diketahui. */
        val mode: String?,
        val protectedReason: String?,
        /** Peran bawaan kritis (jam/kalender/telepon/launcher), atau null. */
        val criticalReason: String?,
        val riskTier: AppManager.RiskTier,
        /** Mode asal tercatat di sini, atau null belum pernah disentuh. */
        val recordedOriginal: String?,
    ) {
        val revokeBlocked: Boolean
            get() = protectedReason != null || criticalReason != null
    }

    data class OpAudit(
        val def: OpDef,
        val holders: List<Holder>,
        /**
         * False = perangkat tidak melaporkan op ini (semua bacaan
         * gagal / probe gagal): keadaan tidak diketahui, bukan aman.
         */
        val opKnown: Boolean,
    ) {
        val unknownCount: Int get() = holders.count { it.mode == null }
    }

    data class ActiveComponent(val pkg: String, val label: String)

    data class Audit(
        val ops: List<OpAudit>,
        val notificationListeners: List<ActiveComponent>,
        val accessibilityServices: List<ActiveComponent>,
    )

    // ---------- Peran bawaan kritis ----------

    /**
     * Package peran bawaan kritis -> alasan. Launcher/telepon juga ada
     * di daftar lindung dinamis AppManager; jam & kalender ditambah di
     * sini karena mencabut alarm persis/overlay mereka mematahkan
     * fungsi inti HP. Resolusi gagal = peran itu tidak terdeteksi
     * (bukan diklaim tidak ada); daftar lindung dinamis tetap
     * fail-closed untuk launcher/keyboard lewat guardProtected.
     */
    fun criticalRoles(context: Context): Map<String, String> {
        val out = mutableMapOf<String, String>()
        fun protect(pkg: String?, reasonRes: Int) {
            if (!pkg.isNullOrBlank() && pkg !in out) out[pkg] = L10n.s(reasonRes)
        }
        val pm = context.packageManager
        fun resolve(intent: Intent): String? = runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        }.getOrNull()
        protect(
            resolve(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)),
            R.string.f3_role_launcher,
        )
        protect(resolve(Intent(Intent.ACTION_DIAL)), R.string.f3_role_dialer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE)
                    as? TelecomManager
                protect(tm?.defaultDialerPackage, R.string.f3_role_dialer)
            }
        }
        protect(
            resolve(Intent(AlarmClock.ACTION_SHOW_ALARMS)),
            R.string.f3_role_clock,
        )
        protect(
            resolve(
                Intent(Intent.ACTION_VIEW)
                    .setData(Uri.parse("content://com.android.calendar/time")),
            ),
            R.string.f3_role_calendar,
        )
        protect(
            resolve(
                Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI),
            ),
            R.string.f3_role_calendar,
        )
        return out
    }

    fun criticalReason(context: Context, pkg: String): String? =
        criticalRoles(context)[pkg]

    // ---------- Audit (baca-saja) ----------

    private fun labelOf(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg

    private fun activeComponents(
        context: Context,
        secureKey: String,
    ): List<ActiveComponent> {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, secureKey)
        }.getOrNull()
        return parseComponentPackages(raw)
            .map { ActiveComponent(it, labelOf(context, it)) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * Muat audit semua op. Berat (satu `cmd appops get` per kandidat):
     * panggil dari IO / saat bagian dibuka, bukan tiap recomposition.
     * Kandidat dari izin manifest + catatan asal; mode dibaca satu
     * per satu lewat pola AppManager yang sudah terbukti.
     */
    suspend fun loadAudit(context: Context): Audit = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packages = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_PERMISSIONS or
                            PackageManager.MATCH_UNINSTALLED_PACKAGES).toLong(),
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(
                    PackageManager.GET_PERMISSIONS or
                        PackageManager.MATCH_UNINSTALLED_PACKAGES,
                )
            }
        }.getOrDefault(emptyList())
        val (originals, _) = RestrictionStore.loadAll(context)
        val critical = criticalRoles(context)
        val dynamic = AppManager.dynamicProtected(context)

        data class Candidate(
            val pkg: String,
            val label: String,
            val isSystem: Boolean,
            val installed: Boolean,
        )

        val byPkg = packages.associate { info ->
            val appInfo = info.applicationInfo
            info.packageName to Candidate(
                pkg = info.packageName,
                label = runCatching { appInfo?.loadLabel(pm)?.toString() }
                    .getOrNull()?.takeIf { it.isNotBlank() } ?: info.packageName,
                isSystem = appInfo != null &&
                    (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
                installed = appInfo != null &&
                    (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED) != 0,
            )
        }
        val requestedByPkg = packages.associate { info ->
            info.packageName to (info.requestedPermissions?.toSet() ?: emptySet())
        }

        val opAudits = OPS.map { def ->
            val candidatePkgs = sortedSetOf<String>()
            for ((pkg, requested) in requestedByPkg) {
                if (def.permission in requested && byPkg[pkg]?.installed == true) {
                    candidatePkgs += pkg
                }
            }
            // Yang pernah diubah dari sini tetap tampil walau izinnya
            // kini tidak terdeklarasi, agar jalan pulangnya terlihat.
            for ((pkg, original) in originals) {
                if (def.op in original.specialOps) candidatePkgs += pkg
            }
            val holders = candidatePkgs.map { pkg ->
                val candidate = byPkg[pkg]
                Holder(
                    pkg = pkg,
                    label = candidate?.label ?: labelOf(context, pkg),
                    isSystem = candidate?.isSystem ?: false,
                    mode = AppManager.readAppOpMode(pkg, def.op),
                    protectedReason = AppManager.protectedReason(context, pkg)
                        ?: dynamic[pkg],
                    criticalReason = critical[pkg],
                    riskTier = AppManager.riskTierOf(context, pkg).first,
                    recordedOriginal = originals[pkg]?.specialOps?.get(def.op),
                )
            }.sortedWith(
                compareBy({ modeSortRank(it.mode) }, { it.label.lowercase() }),
            )
            val opKnown = when {
                holders.any { it.mode != null } -> true
                holders.isNotEmpty() -> false
                // Tanpa kandidat, probe ke package sendiri membedakan
                // "op dikenal, tidak ada pendeklarasi" dari "op tidak
                // dikenal perangkat ini" (mis. READ_CLIPBOARD lama).
                else -> AppManager.readAppOpMode(context.packageName, def.op) != null
            }
            OpAudit(def, holders, opKnown)
        }

        Audit(
            ops = opAudits,
            notificationListeners = activeComponents(
                context, "enabled_notification_listeners",
            ),
            accessibilityServices = activeComponents(
                context, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ),
        )
    }

    // ---------- Tulis (berpagar) ----------

    /**
     * Inti tulis tanpa pagar (pemanggil memegang pagar): set + baca
     * balik. Dipakai Pulihkan Semua; arah membatasi ke aplikasi yang
     * kini terlindungi/kritis sudah disaring pemanggil.
     */
    internal fun setModeCore(
        context: Context,
        pkg: String,
        op: String,
        mode: String,
        name: String,
    ): TweakResult {
        val r = AppManager.shellArgv(
            "cmd", "appops", "set", "--user", "0", pkg, op, mode,
        ) ?: return AppManager.result(
            context, name, false, L10n.s(R.string.f3_err_shizuku),
        )
        val back = AppManager.readAppOpMode(pkg, op)
        val ok = r.ok && back == mode
        return AppManager.result(
            context, name, ok,
            if (ok) {
                L10n.s(
                    R.string.f3_verified, labelOf(op),
                    FeatureLogic.appOpModeLabel(back),
                )
            } else {
                L10n.s(
                    R.string.f3_failed, labelOf(op),
                    FeatureLogic.appOpModeLabel(back), r.exitCode,
                )
            },
        )
    }

    /**
     * Atur mode satu izin khusus satu aplikasi. Mode membatasi
     * ("ignore"/"deny") melewati pagar daftar lindung + peran kritis
     * + tier tinggi + user 0; arah mengizinkan adalah arah pemulihan
     * (pola yang sama dengan pembatasan lain). Mode asal dicatat
     * sekali sebelum disentuh; gagal baca mode kini = batal, karena
     * tanpa itu tidak ada jalan pulang yang jujur.
     */
    suspend fun setMode(
        context: Context,
        pkg: String,
        op: String,
        mode: String,
        confirmedHighRisk: Boolean = false,
    ): TweakResult = ShizukuCtl.serialized { withContext(Dispatchers.IO) {
        val def = defOf(op)
        val restricting = isRestricting(mode)
        val name = if (restricting) {
            L10n.s(R.string.f3_name_revoke, pkg, labelOf(op))
        } else {
            L10n.s(R.string.f3_name_allow, pkg, labelOf(op))
        }
        if (def == null || op !in RestrictionStore.SPECIAL_OPS) {
            return@withContext AppManager.result(
                context, name, false, L10n.s(R.string.f3_err_unknown_op),
            )
        }
        if (!AppManager.isValidPackage(pkg) || mode !in RestrictionStore.APPOP_MODES) {
            return@withContext AppManager.result(
                context, name, false, L10n.s(R.string.f3_err_invalid),
            )
        }
        if (restricting) {
            criticalReason(context, pkg)?.let { reason ->
                return@withContext AppManager.result(
                    context, name, false,
                    L10n.s(R.string.f3_err_critical, reason),
                )
            }
        }
        AppManager.guardProtected(
            context, pkg, name,
            recoveryDirection = !restricting,
            confirmedHighRisk = confirmedHighRisk,
        )?.let { return@withContext it }
        val before = AppManager.readAppOpMode(pkg, op)
            ?: return@withContext AppManager.result(
                context, name, false, L10n.s(R.string.f3_err_read_before),
            )
        if (before == mode) {
            return@withContext AppManager.result(
                context, name, true,
                L10n.s(
                    R.string.f3_already, labelOf(op),
                    FeatureLogic.appOpModeLabel(before),
                ),
            )
        }
        if (!RestrictionStore.recordSpecialOpOnce(context, pkg, op, before)) {
            return@withContext AppManager.result(
                context, name, false, L10n.s(R.string.f3_err_record),
            )
        }
        val outcome = setModeCore(context, pkg, op, mode, name)
        if (outcome.success) {
            AppManager.journalApp(
                context, FeatureLogic.JournalKind.APP_SPECIAL_OP, name, pkg,
                before, true, mode, extra = op,
            )
        }
        outcome
    } }
}
