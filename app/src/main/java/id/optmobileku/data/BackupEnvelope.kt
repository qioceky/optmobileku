package id.optmobileku.data

import android.content.Context
import android.os.Build
import id.optmobileku.BuildConfig
import id.optmobileku.core.AppManager
import id.optmobileku.core.HiddenScanner
import id.optmobileku.core.Optimizer
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Envelope cadangan berkas Opt Mobileku (v0.8): satu berkas JSON
 * berversi berisi snapshot nilai asal + profil per aplikasi +
 * snapshot trio profil, agar jalan pulang tidak hilang saat aplikasi
 * dicopot / ganti HP (data lokal tidak ikut backup Android).
 *
 * Keamanan impor — berkas bisa datang dari orang lain, dan isinya
 * kelak menjadi perintah shell saat Pulihkan Semua:
 * - Ukuran berkas dibatasi, JSON + tipe setiap field diperiksa ketat,
 *   field tak dikenal di tingkat atas menolak seluruh berkas.
 * - Checksum SHA-256 atas isi kanonis wajib cocok (korupsi/edit
 *   manual terdeteksi).
 * - Setiap entri melewati pagar yang sama dengan jalur tulis biasa:
 *   namespace/kunci sah, denylist kunci terlindungi, rentang/tipe
 *   nilai kunci, hostname DNS sah, nama package sah, profil hanya
 *   GAME/TIDUR, trio hanya bucket/Doze/background yang dikenal.
 *   Entri yang tidak lolos DILEWATI dan dilaporkan di pratinjau,
 *   bukan diterapkan diam-diam dan bukan menggagalkan entri sah.
 * - Impor hanya memulihkan DATA. Setting tidak langsung diterapkan;
 *   penerapan tetap aksi user terpisah (Pulihkan Semua, Lepas
 *   Profil, Terapkan Ulang Semua Profil) sesudah pratinjau+konfirmasi.
 */
object BackupEnvelope {

    const val FORMAT = "optmobileku-backup"

    /**
     * v2 (v1.0.0) menambah jurnal perubahan + keadaan asal pembatasan
     * per aplikasi. Berkas v1 tetap bisa diimpor (jurnal/pembatasan
     * lokal dipertahankan); berkas v2 ditolak aplikasi lama dengan
     * pesan versi, bukan dibaca setengah.
     */
    const val FORMAT_VERSION = 2
    private val SUPPORTED_VERSIONS = setOf(1, 2)

    /** Batas ukuran berkas impor; cadangan sah jauh di bawah ini. */
    const val MAX_FILE_BYTES = 1_048_576

    private const val MAX_SNAPSHOT_ENTRIES = 2_000
    private const val MAX_PROFILE_ENTRIES = 1_000
    private const val MAX_KEY_CHARS = 160
    private const val MAX_VALUE_CHARS = 512

    private val TOP_LEVEL_KEYS = setOf(
        "format", "formatVersion", "appVersion", "appVersionCode",
        "exportedAt", "device", "snapshot", "profiles",
        "profileSnapshots", "journal", "appRestrictions", "checksum",
    )
    private val BUCKET_CODES = setOf(10, 20, 30, 40, 45, 50)
    private val DNS_MODES = setOf("off", "opportunistic", "hostname")

    // Kunci saklar 0/1 yang dikenal: nilai lain ditolak walau angka.
    private val BINARY_KEYS = setOf(
        "low_power", "low_power_sticky",
        "adaptive_battery_management_enabled", "wifi_scan_always_enabled",
        // Paket kenyamanan v1.0.0 (saklar 0/1).
        "heads_up_notifications_enabled", "accelerometer_rotation",
        "screen_brightness_mode",
    )

    /** Hasil validasi satu berkas cadangan, siap pratinjau. */
    data class ParsedBackup(
        val appVersion: String?,
        val exportedAtMs: Long,
        val deviceLabel: String?,
        val snapshot: JSONObject,
        val profiles: JSONObject,
        val profileSnapshots: JSONObject,
        /** Jurnal perubahan; null = berkas format lama, jurnal lokal dipertahankan. */
        val journal: JSONObject?,
        /** Pembatasan per aplikasi; null = berkas format lama, data lokal dipertahankan. */
        val appRestrictions: JSONObject?,
        /** Entri yang dilewati pagar validasi, dengan alasannya. */
        val rejected: List<String>,
        /**
         * Entri yang lolos pagar tetapi berisiko (kunci tak dikenal/
         * vendor yang butuh konfirmasi ekstra, atau nilai null yang
         * saat Pulihkan akan menghapus kunci yang kini ada). Wajib
         * ditampilkan per entri di pratinjau impor — flag konfirmasi
         * ekstra tidak boleh dibuang jalur impor.
         */
        val risky: List<String>,
    )

    sealed class ParseResult {
        data class Ok(val backup: ParsedBackup) : ParseResult()
        data class Failed(val reason: String) : ParseResult()
    }

    // ---------- Ekspor ----------

    /**
     * Bangun teks envelope dari data lokal. Mengembalikan teks +
     * daftar entri lokal yang dilewati pagar (seharusnya kosong;
     * dilaporkan agar tidak ada yang hilang diam-diam), atau null +
     * alasan bila data lokal korup/terblokir.
     */
    fun buildExport(context: Context): Pair<String?, String?> {
        val (data, error) = OptStore.readLocalDataForExport(context)
        if (data == null) return null to (error ?: "Data lokal tidak terbaca.")
        val rejected = mutableListOf<String>()
        val risky = mutableListOf<String>()
        val snapshot = cleanSnapshot(data.snapshot, rejected, risky)
        val profiles = cleanProfiles(data.profiles, rejected)
        val trio = cleanProfileSnapshots(data.profileSnapshots, rejected)
        val (journal, journalRejected) = JournalStore.cleanImported(data.journal)
        rejected += journalRejected
        val (restrictions, restrictionRejected) = RestrictionStore.cleanImported(
            data.appRestrictions,
            isValidPackage = { AppManager.isValidPackage(it) },
            isPrivacyPermission = {
                id.optmobileku.core.FeatureLogic.isPrivacyPermission(it)
            },
        )
        rejected += restrictionRejected
        val envelope = JSONObject()
        envelope.put("format", FORMAT)
        envelope.put("formatVersion", FORMAT_VERSION)
        envelope.put("appVersion", BuildConfig.VERSION_NAME)
        envelope.put("appVersionCode", BuildConfig.VERSION_CODE)
        envelope.put("exportedAt", System.currentTimeMillis())
        envelope.put(
            "device",
            JSONObject()
                .put("manufacturer", Build.MANUFACTURER ?: "")
                .put("model", Build.MODEL ?: ""),
        )
        envelope.put("snapshot", snapshot)
        envelope.put("profiles", profiles)
        envelope.put("profileSnapshots", trio)
        envelope.put("journal", journal)
        envelope.put("appRestrictions", restrictions)
        envelope.put("checksum", checksumOf(envelope))
        val text = runCatching { envelope.toString(2) }.getOrNull()
            ?: return null to "Gagal menyusun berkas cadangan."
        val notes = mutableListOf<String>()
        if (rejected.isNotEmpty()) {
            notes += "${rejected.size} entri lokal dilewati pagar validasi dan " +
                "tidak ikut cadangan: " + rejected.take(5).joinToString("; ")
        }
        if (risky.isNotEmpty()) {
            notes += "${risky.size} entri kunci tak dikenal/vendor ikut cadangan " +
                "dan akan disebut satu-satu di pratinjau saat impor."
        }
        return text to notes.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    // ---------- Impor: parse + validasi ----------

    fun parse(bytes: ByteArray): ParseResult {
        if (bytes.isEmpty()) return ParseResult.Failed("Berkas kosong.")
        if (bytes.size > MAX_FILE_BYTES) {
            return ParseResult.Failed(
                "Berkas terlalu besar (${bytes.size} byte; batas $MAX_FILE_BYTES) — " +
                    "ini bukan cadangan Opt Mobileku yang wajar.",
            )
        }
        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
            ?: return ParseResult.Failed("Berkas bukan teks UTF-8 yang sah.")
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return ParseResult.Failed("Berkas bukan JSON yang sah.")
        val keys = root.keys().asSequence().toList()
        val unknown = keys.filter { it !in TOP_LEVEL_KEYS }
        if (unknown.isNotEmpty()) {
            return ParseResult.Failed(
                "Berkas memuat field tak dikenal (${unknown.joinToString(", ")}) — ditolak.",
            )
        }
        if (root.opt("format") != FORMAT) {
            return ParseResult.Failed(
                "Ini bukan berkas cadangan Opt Mobileku (penanda format tidak cocok).",
            )
        }
        val version = root.opt("formatVersion") as? Number
            ?: return ParseResult.Failed("Versi format cadangan tidak terbaca.")
        if (version.toDouble() != version.toInt().toDouble()) {
            return ParseResult.Failed("Versi format cadangan tidak sah.")
        }
        if (version.toInt() !in SUPPORTED_VERSIONS) {
            return ParseResult.Failed(
                "Versi format cadangan ${version.toInt()} tidak didukung aplikasi ini " +
                    "(didukung: ${SUPPORTED_VERSIONS.sorted().joinToString(", ")}). " +
                    "Perbarui Opt Mobileku dulu.",
            )
        }
        val exportedAt = (root.opt("exportedAt") as? Number)?.toLong()
            ?: return ParseResult.Failed("Waktu ekspor cadangan tidak terbaca.")
        if (exportedAt <= 0L) {
            return ParseResult.Failed("Waktu ekspor cadangan tidak sah.")
        }
        val appVersion = when (val v = root.opt("appVersion")) {
            null, JSONObject.NULL -> null
            is String -> v.takeIf { it.length <= 32 && it.none { c -> c.isISOControl() } }
                ?: return ParseResult.Failed("Versi aplikasi di berkas tidak sah.")
            else -> return ParseResult.Failed("Versi aplikasi di berkas bukan teks.")
        }
        if (root.has("appVersionCode") && root.opt("appVersionCode") !is Number) {
            return ParseResult.Failed("Kode versi aplikasi di berkas bukan angka.")
        }
        val deviceLabel = when (val d = root.opt("device")) {
            null, JSONObject.NULL -> null
            is JSONObject -> {
                val mfr = d.opt("manufacturer")
                val model = d.opt("model")
                if ((mfr != null && mfr !is String) || (model != null && model !is String)) {
                    return ParseResult.Failed("Info perangkat di berkas tidak sah.")
                }
                listOfNotNull(
                    (mfr as? String)?.take(64)?.takeIf { it.isNotBlank() },
                    (model as? String)?.take(64)?.takeIf { it.isNotBlank() },
                ).joinToString(" ").takeIf { it.isNotBlank() }
            }
            else -> return ParseResult.Failed("Info perangkat di berkas tidak sah.")
        }
        val snapshotRaw = root.opt("snapshot") as? JSONObject
            ?: return ParseResult.Failed("Bagian snapshot cadangan hilang/bukan objek.")
        val profilesRaw = root.opt("profiles") as? JSONObject
            ?: return ParseResult.Failed("Bagian profil cadangan hilang/bukan objek.")
        val trioRaw = root.opt("profileSnapshots") as? JSONObject
            ?: return ParseResult.Failed("Bagian keadaan asal profil cadangan hilang/bukan objek.")
        if (snapshotRaw.length() > MAX_SNAPSHOT_ENTRIES ||
            profilesRaw.length() > MAX_PROFILE_ENTRIES ||
            trioRaw.length() > MAX_PROFILE_ENTRIES
        ) {
            return ParseResult.Failed("Cadangan memuat entri jauh melebihi batas wajar — ditolak.")
        }
        // Tipe dasar diperiksa sebelum checksum: nilai snapshot wajib
        // teks/null, profil wajib teks, trio wajib objek. Tipe asing =
        // berkas rusak/asing, tolak utuh (bukan dilewati per entri).
        for (k in snapshotRaw.keys()) {
            if (!snapshotRaw.isNull(k) && snapshotRaw.opt(k) !is String) {
                return ParseResult.Failed("Nilai snapshot '$k' bukan teks — berkas ditolak.")
            }
        }
        for (k in profilesRaw.keys()) {
            if (profilesRaw.opt(k) !is String) {
                return ParseResult.Failed("Nilai profil '$k' bukan teks — berkas ditolak.")
            }
        }
        for (k in trioRaw.keys()) {
            if (trioRaw.opt(k) !is JSONObject) {
                return ParseResult.Failed("Keadaan asal profil '$k' bukan objek — berkas ditolak.")
            }
        }
        val checksum = root.opt("checksum") as? String
            ?: return ParseResult.Failed("Checksum cadangan hilang — berkas ditolak.")
        val unsigned = JSONObject(root.toString()).apply { remove("checksum") }
        if (!checksum.equals(checksumOf(unsigned), ignoreCase = true)) {
            return ParseResult.Failed(
                "Checksum cadangan tidak cocok — berkas rusak atau sudah diubah " +
                    "sesudah diekspor. Impor dibatalkan, data lama utuh.",
            )
        }
        val rejected = mutableListOf<String>()
        val risky = mutableListOf<String>()
        val journalRaw = root.opt("journal")
        val journal = when {
            journalRaw == null || journalRaw == JSONObject.NULL -> null
            journalRaw is JSONObject -> {
                val (cleaned, journalRejected) = JournalStore.cleanImported(journalRaw)
                rejected += journalRejected
                cleaned
            }
            else -> return ParseResult.Failed("Bagian jurnal cadangan bukan objek.")
        }
        val restrictionsRaw = root.opt("appRestrictions")
        val restrictions = when {
            restrictionsRaw == null || restrictionsRaw == JSONObject.NULL -> null
            restrictionsRaw is JSONObject -> {
                val (cleaned, restrictionRejected) = RestrictionStore.cleanImported(
                    restrictionsRaw,
                    isValidPackage = { AppManager.isValidPackage(it) },
                    isPrivacyPermission = {
                        id.optmobileku.core.FeatureLogic.isPrivacyPermission(it)
                    },
                )
                rejected += restrictionRejected
                cleaned
            }
            else -> return ParseResult.Failed(
                "Bagian pembatasan per aplikasi cadangan bukan objek.",
            )
        }
        return ParseResult.Ok(
            ParsedBackup(
                appVersion = appVersion,
                exportedAtMs = exportedAt,
                deviceLabel = deviceLabel,
                snapshot = cleanSnapshot(snapshotRaw, rejected, risky),
                profiles = cleanProfiles(profilesRaw, rejected),
                profileSnapshots = cleanProfileSnapshots(trioRaw, rejected),
                journal = journal,
                appRestrictions = restrictions,
                rejected = rejected,
                risky = risky,
            ),
        )
    }

    // ---------- Pagar per entri (dipakai ekspor & impor) ----------

    private fun cleanSnapshot(
        raw: JSONObject,
        rejected: MutableList<String>,
        risky: MutableList<String>,
    ): JSONObject {
        val out = JSONObject()
        for (id in raw.keys().asSequence().sorted()) {
            val value: String? = if (raw.isNull(id)) null else raw.optString(id)
            val canonical = OptStore.canonicalSnapshotId(id)
            val (problem, risk) = snapshotEntryProblem(canonical, value)
            when {
                problem != null -> rejected += "snapshot $id: $problem"
                out.has(canonical) -> {
                    val existing: String? =
                        if (out.isNull(canonical)) null else out.optString(canonical)
                    if (existing != value) {
                        rejected += "snapshot $id: duplikat kunci $canonical dengan nilai berbeda"
                    }
                }
                else -> {
                    out.put(canonical, value ?: JSONObject.NULL)
                    if (risk != null) risky += "$canonical = ${value ?: "(tidak ada)"} — $risk"
                }
            }
        }
        return out
    }

    /**
     * (alasan ditolak, catatan risiko) untuk satu entri snapshot.
     * Ditolak = tidak diimpor. Risiko = lolos pagar tetapi wajib
     * disebut per entri di pratinjau dan disetujui eksplisit user:
     * kunci tak dikenal/vendor (needsExtraConfirm pagar Rahasia) dan
     * nilai null generik (Pulihkan akan menghapus kunci itu bila di
     * HP penerima kini ada).
     */
    private fun snapshotEntryProblem(id: String, value: String?): Pair<String?, String?> {
        if (id.length > MAX_KEY_CHARS) return "id terlalu panjang" to null
        if (value != null && (value.length > MAX_VALUE_CHARS ||
                value.any { it.isISOControl() })
        ) {
            return "nilai terlalu panjang/mengandung karakter kontrol" to null
        }
        when (id) {
            Optimizer.SNAP_NETPOLICY ->
                return if (value == "true" || value == "false") null to null
                else "nilai penghemat data harus true/false" to null
            Optimizer.SNAP_WM_DENSITY ->
                return if (value == null || Regex("^\\d{2,4}$").matches(value)) {
                    null to value?.let {
                        "kepadatan layar asal; Pulihkan menjepitnya ke 75–125% fisik HP ini"
                    }
                } else {
                    "nilai kepadatan layar tidak sah" to null
                }
            Optimizer.SNAP_WM_SIZE ->
                return if (value == null || Regex("^\\d{3,5}x\\d{3,5}$").matches(value)) {
                    null to value?.let {
                        "ukuran layar asal; Pulihkan menjepitnya ke 70–110% fisik HP ini"
                    }
                } else {
                    "nilai ukuran layar tidak sah" to null
                }
        }
        if (id.startsWith("special/")) return "entri spesial tidak dikenal" to null
        val slash = id.indexOf('/')
        if (slash <= 0) return "id bukan format namespace/kunci" to null
        val ns = id.substring(0, slash)
        val key = id.substring(slash + 1)
        if (!Optimizer.isValidSettingKey(ns, key)) {
            return "namespace/kunci tidak sah" to null
        }
        if (HiddenScanner.isProtectedKey(key)) {
            return "kunci terlindungi pagar Rahasia" to null
        }
        // Kunci vendor merek lain dengan nilai: tidak diimpor, agar
        // Pulihkan tidak menciptakan kunci asing di HP ini. Nilai
        // null tetap boleh (hanya menghapus bila kini ada) dan
        // disebut sebagai risiko di pratinjau.
        val vendor = HiddenScanner.vendorGroupOfKey(key)
        if (vendor != null && vendor.first != HiddenScanner.deviceVendorGroup() &&
            value != null
        ) {
            return "kunci vendor ${vendor.second}, HP ini bukan merek itu" to null
        }
        if (value == null) {
            // Kunci terlacak aplikasi: null adalah keadaan asal yang
            // wajar dan sudah disebut di daftar entri pratinjau.
            // Kunci generik/tak dikenal bernilai null adalah risiko
            // tersendiri: Pulihkan menghapus kunci yang kini ada.
            return if (id in Optimizer.trackedSnapshotIds) {
                null to null
            } else {
                null to "nilai asal tidak ada — Pulihkan Semua akan " +
                    "MENGHAPUS kunci ini bila di HP ini kini ada"
            }
        }
        if (ns == "global" && key == "private_dns_specifier") {
            return if (Optimizer.isValidDnsHostname(value)) null to null
            else "hostname DNS tidak sah" to null
        }
        if (ns == "global" && key == "private_dns_mode") {
            return if (value in DNS_MODES) null to null
            else "mode DNS tidak dikenal" to null
        }
        if (key in BINARY_KEYS && value != "0" && value != "1") {
            return "kunci saklar ini hanya boleh 0/1" to null
        }
        // Pagar rentang/tipe yang sama dengan tab Rahasia. Flag
        // needsExtraConfirm TIDAK dibuang: entri itu masuk daftar
        // risiko pratinjau dengan kunci+nilai+alasannya.
        val verdict = HiddenScanner.validateValue(key, null, value)
        return when {
            !verdict.allowed ->
                (verdict.reason ?: "nilai ditolak pagar kunci") to null
            verdict.needsExtraConfirm ->
                null to (verdict.reason ?: "kunci tak dikenal butuh konfirmasi ekstra")
            else -> null to null
        }
    }

    private fun cleanProfiles(raw: JSONObject, rejected: MutableList<String>): JSONObject {
        val out = JSONObject()
        for (pkg in raw.keys().asSequence().sorted()) {
            val value = raw.optString(pkg)
            when {
                !AppManager.isValidPackage(pkg) ->
                    rejected += "profil $pkg: nama paket tidak sah"
                value != AppManager.PROFILE_GAME && value != AppManager.PROFILE_TIDUR ->
                    rejected += "profil $pkg: profil '$value' tidak dikenal"
                else -> out.put(pkg, value)
            }
        }
        return out
    }

    private fun cleanProfileSnapshots(
        raw: JSONObject,
        rejected: MutableList<String>,
    ): JSONObject {
        val out = JSONObject()
        for (pkg in raw.keys().asSequence().sorted()) {
            if (!AppManager.isValidPackage(pkg)) {
                rejected += "keadaan asal profil $pkg: nama paket tidak sah"
                continue
            }
            val entry = raw.optJSONObject(pkg)
            if (entry == null) {
                rejected += "keadaan asal profil $pkg: bukan objek"
                continue
            }
            val unknownKeys = entry.keys().asSequence()
                .filter { it !in setOf("bucket", "doze", "bg") }.toList()
            if (unknownKeys.isNotEmpty()) {
                rejected += "keadaan asal profil $pkg: field tak dikenal (${unknownKeys.joinToString(", ")})"
                continue
            }
            val bucketRaw = if (entry.isNull("bucket")) null else entry.opt("bucket")
            val bucketValid = bucketRaw == null || (bucketRaw is Number &&
                bucketRaw.toDouble() == bucketRaw.toInt().toDouble() &&
                bucketRaw.toInt() in BUCKET_CODES)
            if (!bucketValid) {
                rejected += "keadaan asal profil $pkg: kode batasan latar tidak dikenal"
                continue
            }
            val bucket: Int? = (bucketRaw as? Number)?.toInt()
            fun boolOrNull(field: String): Pair<Boolean, Boolean?> {
                if (!entry.has(field) || entry.isNull(field)) return true to null
                val v = entry.opt(field)
                return if (v is Boolean) true to v else false to null
            }
            val (dozeOk, doze) = boolOrNull("doze")
            val (bgOk, bg) = boolOrNull("bg")
            if (!dozeOk || !bgOk) {
                rejected += "keadaan asal profil $pkg: nilai Doze/data latar bukan boolean"
                continue
            }
            out.put(
                pkg,
                JSONObject()
                    .put("bucket", bucket ?: JSONObject.NULL)
                    .put("doze", doze ?: JSONObject.NULL)
                    .put("bg", bg ?: JSONObject.NULL),
            )
        }
        return out
    }

    // ---------- Checksum kanonis ----------

    private fun checksumOf(envelopeWithoutChecksum: JSONObject): String {
        val canonical = canonicalJson(envelopeWithoutChecksum)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Serialisasi JSON deterministik (kunci terurut) untuk checksum.
     * Hanya tipe yang dipakai envelope: objek, teks, angka bulat,
     * boolean, null. Angka desimal tidak pernah ditulis envelope;
     * bila muncul dari berkas asing, bentuknya tetap deterministik
     * dari nilai parse-nya sehingga checksum tetap bisa diverifikasi.
     */
    private fun canonicalJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().sorted()
            .joinToString(",", "{", "}") { k ->
                JSONObject.quote(k) + ":" + canonicalJson(value.opt(k))
            }
        // Jurnal v2 memuat daftar: urutan entri dipertahankan, isi
        // tiap entri dikanonisasi rekursif (urutan kunci tidak
        // boleh mengubah checksum sesudah parse ulang).
        is org.json.JSONArray -> (0 until value.length())
            .joinToString(",", "[", "]") { canonicalJson(value.opt(it)) }
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
}
