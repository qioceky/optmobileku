package id.optmobileku.data

import id.optmobileku.L10n
import id.optmobileku.R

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
        if (data == null) return null to (error ?: L10n.s(R.string.backup_data_lokal_tidak_terbaca_008c34))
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
            ?: return null to L10n.s(R.string.backup_gagal_menyusun_berkas_cadangan_ae6054)
        val notes = mutableListOf<String>()
        if (rejected.isNotEmpty()) {
            notes += L10n.s(R.string.backup_entri_lokal_dilewati_pagar_c06c19, rejected.size, rejected.take(5).joinToString("; "))
        }
        if (risky.isNotEmpty()) {
            notes += L10n.s(R.string.backup_entri_kunci_tak_dikenal_b782a8, risky.size)
        }
        return text to notes.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    // ---------- Impor: parse + validasi ----------

    fun parse(bytes: ByteArray): ParseResult {
        if (bytes.isEmpty()) return ParseResult.Failed(L10n.s(R.string.backup_berkas_kosong_1d0e63))
        if (bytes.size > MAX_FILE_BYTES) {
            return ParseResult.Failed(
                L10n.s(R.string.backup_berkas_terlalu_besar_byte_4e82d3, bytes.size, MAX_FILE_BYTES),
            )
        }
        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
            ?: return ParseResult.Failed(L10n.s(R.string.backup_berkas_bukan_teks_utf_2bc0e0))
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return ParseResult.Failed(L10n.s(R.string.backup_berkas_bukan_json_yang_67ea5f))
        val keys = root.keys().asSequence().toList()
        val unknown = keys.filter { it !in TOP_LEVEL_KEYS }
        if (unknown.isNotEmpty()) {
            return ParseResult.Failed(
                L10n.s(R.string.backup_berkas_memuat_field_tak_130615, unknown.joinToString(", ")),
            )
        }
        if (root.opt("format") != FORMAT) {
            return ParseResult.Failed(
                L10n.s(R.string.backup_ini_bukan_berkas_cadangan_7f96bf),
            )
        }
        val version = root.opt("formatVersion") as? Number
            ?: return ParseResult.Failed(L10n.s(R.string.backup_versi_format_cadangan_tidak_734b52))
        if (version.toDouble() != version.toInt().toDouble()) {
            return ParseResult.Failed(L10n.s(R.string.backup_versi_format_cadangan_tidak_952ea6))
        }
        if (version.toInt() !in SUPPORTED_VERSIONS) {
            return ParseResult.Failed(
                L10n.s(R.string.backup_versi_format_cadangan_tidak_a7feb8, version.toInt(), SUPPORTED_VERSIONS.sorted().joinToString(", ")),
            )
        }
        val exportedAt = (root.opt("exportedAt") as? Number)?.toLong()
            ?: return ParseResult.Failed(L10n.s(R.string.backup_waktu_ekspor_cadangan_tidak_bfcb5a))
        if (exportedAt <= 0L) {
            return ParseResult.Failed(L10n.s(R.string.backup_waktu_ekspor_cadangan_tidak_bec9d3))
        }
        val appVersion = when (val v = root.opt("appVersion")) {
            null, JSONObject.NULL -> null
            is String -> v.takeIf { it.length <= 32 && it.none { c -> c.isISOControl() } }
                ?: return ParseResult.Failed(L10n.s(R.string.backup_versi_aplikasi_di_berkas_c4d198))
            else -> return ParseResult.Failed(L10n.s(R.string.backup_versi_aplikasi_di_berkas_204be2))
        }
        if (root.has("appVersionCode") && root.opt("appVersionCode") !is Number) {
            return ParseResult.Failed(L10n.s(R.string.backup_kode_versi_aplikasi_di_83c6ad))
        }
        val deviceLabel = when (val d = root.opt("device")) {
            null, JSONObject.NULL -> null
            is JSONObject -> {
                val mfr = d.opt("manufacturer")
                val model = d.opt("model")
                if ((mfr != null && mfr !is String) || (model != null && model !is String)) {
                    return ParseResult.Failed(L10n.s(R.string.backup_info_perangkat_di_berkas_c40a49))
                }
                listOfNotNull(
                    (mfr as? String)?.take(64)?.takeIf { it.isNotBlank() },
                    (model as? String)?.take(64)?.takeIf { it.isNotBlank() },
                ).joinToString(" ").takeIf { it.isNotBlank() }
            }
            else -> return ParseResult.Failed(L10n.s(R.string.backup_info_perangkat_di_berkas_c40a49))
        }
        val snapshotRaw = root.opt("snapshot") as? JSONObject
            ?: return ParseResult.Failed(L10n.s(R.string.backup_bagian_snapshot_cadangan_hilang_137660))
        val profilesRaw = root.opt("profiles") as? JSONObject
            ?: return ParseResult.Failed(L10n.s(R.string.backup_bagian_profil_cadangan_hilang_4939ce))
        val trioRaw = root.opt("profileSnapshots") as? JSONObject
            ?: return ParseResult.Failed(L10n.s(R.string.backup_bagian_keadaan_asal_profil_ea3652))
        if (snapshotRaw.length() > MAX_SNAPSHOT_ENTRIES ||
            profilesRaw.length() > MAX_PROFILE_ENTRIES ||
            trioRaw.length() > MAX_PROFILE_ENTRIES
        ) {
            return ParseResult.Failed(L10n.s(R.string.backup_cadangan_memuat_entri_jauh_d51086))
        }
        // Tipe dasar diperiksa sebelum checksum: nilai snapshot wajib
        // teks/null, profil wajib teks, trio wajib objek. Tipe asing =
        // berkas rusak/asing, tolak utuh (bukan dilewati per entri).
        for (k in snapshotRaw.keys()) {
            if (!snapshotRaw.isNull(k) && snapshotRaw.opt(k) !is String) {
                return ParseResult.Failed(L10n.s(R.string.backup_nilai_snapshot_bukan_teks_899764, k))
            }
        }
        for (k in profilesRaw.keys()) {
            if (profilesRaw.opt(k) !is String) {
                return ParseResult.Failed(L10n.s(R.string.backup_nilai_profil_bukan_teks_707c1c, k))
            }
        }
        for (k in trioRaw.keys()) {
            if (trioRaw.opt(k) !is JSONObject) {
                return ParseResult.Failed(L10n.s(R.string.backup_keadaan_asal_profil_bukan_5fbf26, k))
            }
        }
        val checksum = root.opt("checksum") as? String
            ?: return ParseResult.Failed(L10n.s(R.string.backup_checksum_cadangan_hilang_berkas_3fe552))
        val unsigned = JSONObject(root.toString()).apply { remove("checksum") }
        if (!checksum.equals(checksumOf(unsigned), ignoreCase = true)) {
            return ParseResult.Failed(
                L10n.s(R.string.backup_checksum_cadangan_tidak_cocok_315bec),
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
            else -> return ParseResult.Failed(L10n.s(R.string.backup_bagian_jurnal_cadangan_bukan_2c7fb8))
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
                L10n.s(R.string.backup_bagian_pembatasan_per_aplikasi_43f6a8),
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
                        rejected += L10n.s(R.string.backup_snapshot_duplikat_kunci_dengan_ea227d, id, canonical)
                    }
                }
                else -> {
                    out.put(canonical, value ?: JSONObject.NULL)
                    if (risk != null) risky += L10n.s(R.string.backup_risky_entry, canonical, value ?: L10n.s(R.string.feat_tidak_ada_92ac0d), risk)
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
                else L10n.s(R.string.backup_nilai_penghemat_data_harus_6b099a) to null
            Optimizer.SNAP_WM_DENSITY ->
                return if (value == null || Regex("^\\d{2,4}$").matches(value)) {
                    null to value?.let {
                        L10n.s(R.string.backup_kepadatan_layar_asal_pulihkan_ed84c4)
                    }
                } else {
                    L10n.s(R.string.backup_nilai_kepadatan_layar_tidak_41040b) to null
                }
            Optimizer.SNAP_WM_SIZE ->
                return if (value == null || Regex("^\\d{3,5}x\\d{3,5}$").matches(value)) {
                    null to value?.let {
                        L10n.s(R.string.backup_ukuran_layar_asal_pulihkan_130c00)
                    }
                } else {
                    L10n.s(R.string.backup_nilai_ukuran_layar_tidak_7d3682) to null
                }
        }
        if (id.startsWith("special/")) return L10n.s(R.string.backup_entri_spesial_tidak_dikenal_034c04) to null
        val slash = id.indexOf('/')
        if (slash <= 0) return L10n.s(R.string.backup_id_format) to null
        val ns = id.substring(0, slash)
        val key = id.substring(slash + 1)
        if (!Optimizer.isValidSettingKey(ns, key)) {
            return L10n.s(R.string.backup_namespace_kunci_tidak_sah_97fda3) to null
        }
        if (HiddenScanner.isProtectedKey(key)) {
            return L10n.s(R.string.backup_kunci_terlindungi_pagar_rahasia_2fb71d) to null
        }
        // Kunci vendor merek lain dengan nilai: tidak diimpor, agar
        // Pulihkan tidak menciptakan kunci asing di HP ini. Nilai
        // null tetap boleh (hanya menghapus bila kini ada) dan
        // disebut sebagai risiko di pratinjau.
        val vendor = HiddenScanner.vendorGroupOfKey(key)
        if (vendor != null && vendor.first != HiddenScanner.deviceVendorGroup() &&
            value != null
        ) {
            return L10n.s(R.string.backup_kunci_vendor_hp_ini_38a5e9, vendor.second) to null
        }
        if (value == null) {
            // Kunci terlacak aplikasi: null adalah keadaan asal yang
            // wajar dan sudah disebut di daftar entri pratinjau.
            // Kunci generik/tak dikenal bernilai null adalah risiko
            // tersendiri: Pulihkan menghapus kunci yang kini ada.
            return if (id in Optimizer.trackedSnapshotIds) {
                null to null
            } else {
                null to L10n.s(R.string.backup_nilai_asal_tidak_ada_461879)
            }
        }
        if (ns == "global" && key == "private_dns_specifier") {
            return if (Optimizer.isValidDnsHostname(value)) null to null
            else L10n.s(R.string.backup_hostname_dns_tidak_sah_0f9d9a) to null
        }
        if (ns == "global" && key == "private_dns_mode") {
            return if (value in DNS_MODES) null to null
            else L10n.s(R.string.backup_mode_dns_tidak_dikenal_43d953) to null
        }
        if (key in BINARY_KEYS && value != "0" && value != "1") {
            return L10n.s(R.string.backup_kunci_saklar_ini_hanya_1dd40a) to null
        }
        // Pagar rentang/tipe yang sama dengan tab Rahasia. Flag
        // needsExtraConfirm TIDAK dibuang: entri itu masuk daftar
        // risiko pratinjau dengan kunci+nilai+alasannya.
        val verdict = HiddenScanner.validateValue(key, null, value)
        return when {
            !verdict.allowed ->
                (verdict.reason ?: L10n.s(R.string.backup_nilai_ditolak_pagar_kunci_1241e6)) to null
            verdict.needsExtraConfirm ->
                null to (verdict.reason ?: L10n.s(R.string.backup_kunci_tak_dikenal_butuh_b62e1a))
            else -> null to null
        }
    }

    private fun cleanProfiles(raw: JSONObject, rejected: MutableList<String>): JSONObject {
        val out = JSONObject()
        for (pkg in raw.keys().asSequence().sorted()) {
            val value = raw.optString(pkg)
            when {
                !AppManager.isValidPackage(pkg) ->
                    rejected += L10n.s(R.string.backup_profil_nama_paket_tidak_a78b67, pkg)
                value != AppManager.PROFILE_GAME && value != AppManager.PROFILE_TIDUR ->
                    rejected += L10n.s(R.string.backup_profil_profil_tidak_dikenal_9aee5f, pkg, value)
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
                rejected += L10n.s(R.string.backup_keadaan_asal_profil_nama_a56ef7, pkg)
                continue
            }
            val entry = raw.optJSONObject(pkg)
            if (entry == null) {
                rejected += L10n.s(R.string.backup_keadaan_asal_profil_bukan_5944f8, pkg)
                continue
            }
            val unknownKeys = entry.keys().asSequence()
                .filter { it !in setOf("bucket", "doze", "bg") }.toList()
            if (unknownKeys.isNotEmpty()) {
                rejected += L10n.s(R.string.backup_keadaan_asal_profil_field_c671cd, pkg, unknownKeys.joinToString(", "))
                continue
            }
            val bucketRaw = if (entry.isNull("bucket")) null else entry.opt("bucket")
            val bucketValid = bucketRaw == null || (bucketRaw is Number &&
                bucketRaw.toDouble() == bucketRaw.toInt().toDouble() &&
                bucketRaw.toInt() in BUCKET_CODES)
            if (!bucketValid) {
                rejected += L10n.s(R.string.backup_keadaan_asal_profil_kode_40a29b, pkg)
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
                rejected += L10n.s(R.string.backup_keadaan_asal_profil_nilai_5efdc9, pkg)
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
