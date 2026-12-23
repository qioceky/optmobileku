package id.optmobileku.data

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import org.json.JSONObject

/**
 * Keadaan ASAL pembatasan per aplikasi (v1.0.0):
 * `app_restrictions.json` = {pkg: {netpolicy, wakelock, gameMode,
 * permissions:{izin: bool}, specialOps:{op: mode asal}}}.
 *
 * Setiap knob dicatat SEKALI sebelum pertama diubah dari aplikasi
 * ini (snapshot-once, sama seperti trio profil): inilah bahan
 * Pulihkan Semua untuk data latar per aplikasi, AppOps WAKE_LOCK,
 * Game Mode resmi, dan izin privasi. Nilai null di dalam entri =
 * knob itu belum pernah disentuh. File ditulis atomik + `.bak` +
 * karantina korup lewat mesin OptStore; korup tidak dibaca kosong
 * lalu tertimpa (pencatatan baru ditolak fail-closed).
 */
object RestrictionStore {

    private const val FILE = "app_restrictions.json"

    /** Keadaan asal satu aplikasi; null per knob = belum disentuh. */
    data class Original(
        val netpolicyRestricted: Boolean? = null,
        val wakeLockMode: String? = null,
        val gameMode: String? = null,
        /** Izin -> terberi sebelum dicabut dari sini. */
        val permissions: Map<String, Boolean> = emptyMap(),
        /**
         * Izin khusus (AppOps) -> mode ASAL sebelum pertama diubah
         * dari sini. "default" dibedakan dari "allow" eksplisit:
         * Pulihkan Semua mengembalikan persis mode ini.
         */
        val specialOps: Map<String, String> = emptyMap(),
    ) {
        val isEmpty: Boolean
            get() = netpolicyRestricted == null && wakeLockMode == null &&
                gameMode == null && permissions.isEmpty() && specialOps.isEmpty()
    }

    @Synchronized
    fun loadAll(context: Context): Pair<Map<String, Original>, Boolean> {
        return when (val load = OptStore.loadJsonFile(context, FILE)) {
            is OptStore.JsonLoad.Ok -> parseAll(load.json) to false
            OptStore.JsonLoad.Missing -> emptyMap<String, Original>() to false
            OptStore.JsonLoad.Corrupt -> emptyMap<String, Original>() to true
        }
    }

    fun get(context: Context, pkg: String): Original? =
        loadAll(context).first[pkg]

    fun isCorrupt(context: Context): Boolean = loadAll(context).second

    fun hasAny(context: Context): Boolean = loadAll(context).first.isNotEmpty()

    private fun parseAll(json: JSONObject): Map<String, Original> {
        val out = mutableMapOf<String, Original>()
        for (pkg in json.keys()) {
            val e = json.optJSONObject(pkg) ?: continue
            val perms = mutableMapOf<String, Boolean>()
            e.optJSONObject("permissions")?.let { p ->
                for (perm in p.keys()) {
                    (p.opt(perm) as? Boolean)?.let { perms[perm] = it }
                }
            }
            val specialOps = mutableMapOf<String, String>()
            e.optJSONObject("specialOps")?.let { ops ->
                for (op in ops.keys()) {
                    val mode = ops.opt(op) as? String
                    if (op in SPECIAL_OPS && mode in APPOP_MODES) {
                        specialOps[op] = mode!!
                    }
                }
            }
            out[pkg] = Original(
                netpolicyRestricted = e.opt("netpolicy") as? Boolean,
                wakeLockMode = (e.opt("wakelock") as? String)
                    ?.takeIf { it in WAKELOCK_MODES },
                gameMode = (e.opt("gameMode") as? String)
                    ?.takeIf { it in GAME_MODES },
                permissions = perms,
                specialOps = specialOps,
            )
        }
        return out
    }

    private fun toJson(all: Map<String, Original>): JSONObject {
        val root = JSONObject()
        for ((pkg, o) in all) {
            if (o.isEmpty) continue
            val e = JSONObject()
            o.netpolicyRestricted?.let { e.put("netpolicy", it) }
            o.wakeLockMode?.let { e.put("wakelock", it) }
            o.gameMode?.let { e.put("gameMode", it) }
            if (o.permissions.isNotEmpty()) {
                val p = JSONObject()
                o.permissions.forEach { (perm, granted) -> p.put(perm, granted) }
                e.put("permissions", p)
            }
            if (o.specialOps.isNotEmpty()) {
                val ops = JSONObject()
                o.specialOps.forEach { (op, mode) -> ops.put(op, mode) }
                e.put("specialOps", ops)
            }
            root.put(pkg, e)
        }
        return root
    }

    /**
     * Catat keadaan asal satu knob HANYA bila belum tercatat.
     * True bila catatan ada dan terverifikasi di disk sesudahnya;
     * pemanggil wajib membatalkan perubahan knob bila false.
     */
    @Synchronized
    fun recordOnce(
        context: Context,
        pkg: String,
        update: (Original) -> Original,
        alreadyRecorded: (Original) -> Boolean,
    ): Boolean {
        val (all, corrupt) = loadAll(context)
        if (corrupt) return false
        val current = all[pkg] ?: Original()
        if (alreadyRecorded(current)) return true
        val updated = all.toMutableMap()
        updated[pkg] = update(current)
        if (!OptStore.writeJsonAtomic(context, FILE, toJson(updated))) return false
        val verify = get(context, pkg) ?: return false
        return alreadyRecorded(verify)
    }

    fun recordNetpolicyOnce(context: Context, pkg: String, restricted: Boolean): Boolean =
        recordOnce(
            context, pkg,
            update = { it.copy(netpolicyRestricted = restricted) },
            alreadyRecorded = { it.netpolicyRestricted != null },
        )

    fun recordWakeLockOnce(context: Context, pkg: String, mode: String): Boolean =
        recordOnce(
            context, pkg,
            update = { it.copy(wakeLockMode = mode) },
            alreadyRecorded = { it.wakeLockMode != null },
        )

    fun recordGameModeOnce(context: Context, pkg: String, mode: String): Boolean =
        recordOnce(
            context, pkg,
            update = { it.copy(gameMode = mode) },
            alreadyRecorded = { it.gameMode != null },
        )

    fun recordPermissionOnce(
        context: Context,
        pkg: String,
        permission: String,
        granted: Boolean,
    ): Boolean = recordOnce(
        context, pkg,
        update = { it.copy(permissions = it.permissions + (permission to granted)) },
        alreadyRecorded = { permission in it.permissions },
    )

    fun recordSpecialOpOnce(
        context: Context,
        pkg: String,
        op: String,
        mode: String,
    ): Boolean {
        if (op !in SPECIAL_OPS || mode !in APPOP_MODES) return false
        return recordOnce(
            context, pkg,
            update = { it.copy(specialOps = it.specialOps + (op to mode)) },
            alreadyRecorded = { op in it.specialOps },
        )
    }

    /** JSON mentah untuk ekspor cadangan; null bila korup. */
    @Synchronized
    fun rawForExport(context: Context): JSONObject? =
        when (val load = OptStore.loadJsonFile(context, FILE)) {
            is OptStore.JsonLoad.Ok -> JSONObject(load.json.toString())
            OptStore.JsonLoad.Missing -> JSONObject()
            OptStore.JsonLoad.Corrupt -> null
        }

    private val WAKELOCK_MODES = setOf("allow", "ignore", "deny", "default", "foreground")
    val APPOP_MODES = WAKELOCK_MODES

    /** Izin khusus yang diaudit (v1.4.0); satu-satunya allowlist op. */
    val SPECIAL_OPS = setOf(
        "SYSTEM_ALERT_WINDOW",
        "SCHEDULE_EXACT_ALARM",
        "REQUEST_INSTALL_PACKAGES",
        "USE_FULL_SCREEN_INTENT",
        "READ_CLIPBOARD",
    )
    private val GAME_MODES = setOf("standard", "performance", "battery", "custom", "unsupported")

    /**
     * Bersihkan JSON pembatasan dari berkas impor: package/knob/nilai
     * tidak sah dilewati + dilaporkan. [isValidPackage] dan
     * [isPrivacyPermission] disuntikkan agar berkas ini tidak
     * bergantung balik ke core.
     */
    fun cleanImported(
        raw: JSONObject,
        isValidPackage: (String) -> Boolean,
        isPrivacyPermission: (String) -> Boolean,
    ): Pair<JSONObject, List<String>> {
        val rejected = mutableListOf<String>()
        val cleaned = mutableMapOf<String, Original>()
        if (raw.length() > 1_000) {
            return JSONObject() to listOf(
                L10n.s(R.string.restrict_pembatasan_per_aplikasi_entri_b22cb2),
            )
        }
        for (pkg in raw.keys().asSequence().sorted()) {
            if (!isValidPackage(pkg)) {
                rejected += L10n.s(R.string.restrict_pembatasan_nama_paket_tidak_0a4264, pkg)
                continue
            }
            val e = raw.optJSONObject(pkg)
            if (e == null) {
                rejected += L10n.s(R.string.restrict_pembatasan_bukan_objek_36f1f6, pkg)
                continue
            }
            val unknown = e.keys().asSequence()
                .filter {
                    it !in setOf(
                        "netpolicy", "wakelock", "gameMode", "permissions",
                        "specialOps",
                    )
                }
                .toList()
            if (unknown.isNotEmpty()) {
                rejected += L10n.s(R.string.restrict_pembatasan_field_tak_dikenal_68e255, pkg, unknown.joinToString(", "))
                continue
            }
            val netpolicy = e.opt("netpolicy")
            if (netpolicy != null && netpolicy !is Boolean) {
                rejected += L10n.s(R.string.restrict_pembatasan_netpolicy_bukan_boolean_d85567, pkg)
                continue
            }
            val wakelock = e.opt("wakelock")
            if (wakelock != null && (wakelock !is String || wakelock !in WAKELOCK_MODES)) {
                rejected += L10n.s(R.string.restrict_pembatasan_mode_wake_lock_b1ade0, pkg)
                continue
            }
            val gameMode = e.opt("gameMode")
            if (gameMode != null && (gameMode !is String || gameMode !in GAME_MODES)) {
                rejected += L10n.s(R.string.restrict_pembatasan_game_mode_tidak_c73b99, pkg)
                continue
            }
            val perms = mutableMapOf<String, Boolean>()
            var permBad = false
            e.optJSONObject("permissions")?.let { p ->
                for (perm in p.keys()) {
                    val v = p.opt(perm)
                    if (!isPrivacyPermission(perm) || v !is Boolean) {
                        rejected += L10n.s(R.string.restrict_pembatasan_izin_tidak_dikenal_211b0b, pkg, perm)
                        permBad = true
                    } else {
                        perms[perm] = v
                    }
                }
            }
            if (permBad) continue
            val specialOps = mutableMapOf<String, String>()
            var specialBad = false
            val specialRaw = e.opt("specialOps")
            if (specialRaw != null && specialRaw !is JSONObject) {
                rejected += L10n.s(
                    R.string.restrict_pembatasan_field_tak_dikenal_68e255,
                    pkg, "specialOps",
                )
                continue
            }
            (specialRaw as? JSONObject)?.let { ops ->
                for (op in ops.keys()) {
                    val mode = ops.opt(op)
                    if (op !in SPECIAL_OPS || mode !is String || mode !in APPOP_MODES) {
                        rejected += L10n.s(
                            R.string.restrict_pembatasan_field_tak_dikenal_68e255,
                            pkg, "specialOps/$op",
                        )
                        specialBad = true
                    } else {
                        specialOps[op] = mode
                    }
                }
            }
            if (specialBad) continue
            cleaned[pkg] = Original(
                netpolicyRestricted = netpolicy as? Boolean,
                wakeLockMode = wakelock as? String,
                gameMode = gameMode as? String,
                permissions = perms,
                specialOps = specialOps,
            )
        }
        return toJson(cleaned) to rejected
    }
}
