package id.optmobileku.data

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import android.os.Build
import id.optmobileku.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Penyimpanan lokal Opt Mobileku (file di filesDir, tanpa database):
 *
 * - `snapshot.json` — nilai ASAL setiap setting yang disentuh aplikasi,
 *   dicatat SEKALI sebelum perubahan pertama pada kunci itu. Inilah bahan
 *   tombol "Pulihkan Semua". Nilai JSON null = setting tadinya TIDAK ADA
 *   (dipulihkan dengan `settings delete`) — hanya boleh dicatat dari
 *   bacaan yang berhasil membuktikan ketiadaan, bukan dari gagal baca.
 * - `opt_log.txt` — log perubahan: satu baris per aksi, terbaru di bawah.
 * - SharedPreferences kecil untuk preset aktif.
 *
 * Integritas snapshot (fondasi kepercayaan):
 * - Tulis atomik: file sementara di direktori sama + flush/sync +
 *   rename; generasi sebelumnya yang masih sah disimpan sebagai `.bak`.
 * - File korup TIDAK dibaca sebagai kosong: dikarantina sebagai
 *   `snapshot.json.rusak-<waktu>`, lalu `.bak` dipakai bila sah; bila
 *   tidak ada cadangan sah, perubahan baru DIBLOKIR (fail-closed)
 *   sampai user sadar memilih mulai snapshot baru dari Beranda.
 * - Setiap tulis snapshot diverifikasi baca-balik dari disk sebelum
 *   pemanggil boleh mengubah setting apa pun.
 * - Satu pemilik per kunci: id kanonis "<namespace>/<key>" untuk semua
 *   jalur (Optimizer maupun tab Rahasia). Id lama "hidden:<ns>:<key>"
 *   tetap dibaca (migrasi v0.7.0) dan digabung ke id kanonis saat
 *   snapshot berikutnya ditulis; nilai pertama yang tercatat menang.
 */
object OptStore {

    private const val SNAPSHOT_FILE = "snapshot.json"
    private const val LOG_FILE = "opt_log.txt"
    private const val PREFS = "optmobileku"
    private const val KEY_PRESET = "preset_aktif"

    // ---------- Tipe hasil snapshot ----------

    /** Hasil pencatatan snapshot satu kunci. */
    enum class SnapshotWrite {
        /** Nilai asal baru saja tercatat dan terverifikasi di disk. */
        SAVED,

        /** Sudah ada catatan asal sebelumnya (yang pertama menang). */
        ALREADY_PRESENT,

        /** Gagal mencatat/memverifikasi — pemanggil WAJIB membatalkan perubahan. */
        FAILED,
    }

    /** Hasil pencarian satu entri snapshot: bedakan tidak-ada vs tidak-terbaca. */
    sealed class SnapshotLookup {
        /** Belum pernah dicatat. */
        object Missing : SnapshotLookup()

        /** Tercatat; [value] null = setting asalnya memang tidak ada. */
        data class Present(val value: String?) : SnapshotLookup()

        /** Snapshot tidak bisa dibaca (korup terkarantina dsb). */
        data class Unavailable(val reason: String) : SnapshotLookup()
    }

    /** Pemberitahuan snapshot untuk UI Beranda. */
    data class SnapshotNotice(val text: String, val blocked: Boolean)

    private sealed class SnapshotLoad {
        object Missing : SnapshotLoad()
        data class Ok(val json: JSONObject) : SnapshotLoad()
        data class Blocked(val reason: String) : SnapshotLoad()
    }

    // ---------- Id kanonis ----------

    /**
     * Id snapshot kanonis. "hidden:<ns>:<key>" (format v0.6/v0.7.0 tab
     * Rahasia) dipetakan ke "<ns>/<key>" agar kunci yang sama tidak
     * punya dua pemilik snapshot yang saling menimpa saat pulihkan.
     */
    fun canonicalSnapshotId(id: String): String {
        if (!id.startsWith("hidden:")) return id
        val parts = id.split(":", limit = 3)
        return if (parts.size == 3 && parts[1].isNotBlank() && parts[2].isNotBlank()) {
            "${parts[1]}/${parts[2]}"
        } else {
            id
        }
    }

    // ---------- Baca/tulis atomik ----------

    private fun snapshotFile(context: Context) = File(context.filesDir, SNAPSHOT_FILE)
    private fun snapshotBakFile(context: Context) = File(context.filesDir, "$SNAPSHOT_FILE.bak")
    private fun snapshotBlockedFile(context: Context) = File(context.filesDir, "snapshot.terblokir")
    private fun snapshotNoticeFile(context: Context) = File(context.filesDir, "snapshot.pemberitahuan")

    /** Parse + validasi bentuk: semua nilai harus string atau JSON null. */
    private fun parseSnapshot(text: String): JSONObject? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (json.isNull(k)) continue
            if (json.opt(k) !is String) return null
        }
        return json
    }

    private fun quarantine(context: Context, file: File): String? {
        if (!file.exists()) return null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var dest = File(context.filesDir, "${file.name}.rusak-$stamp")
        var n = 1
        while (dest.exists()) {
            dest = File(context.filesDir, "${file.name}.rusak-$stamp-${n++}")
        }
        return if (runCatching { file.renameTo(dest) }.getOrDefault(false)) dest.name else null
    }

    /**
     * Muat snapshot dengan pemulihan: utama sah -> pakai; utama korup ->
     * karantina + pakai `.bak` sah (ditulis ulang jadi utama); tidak ada
     * yang sah -> Blocked (perubahan baru dilarang sampai user memilih).
     */
    @Synchronized
    private fun loadSnapshot(context: Context): SnapshotLoad {
        val blocked = snapshotBlockedFile(context)
        if (blocked.exists()) {
            val reason = runCatching { blocked.readText().trim() }.getOrDefault("")
            return SnapshotLoad.Blocked(
                reason.ifBlank { L10n.s(R.string.store_snapshot_rusak_dan_terkarantina_ddeb93) },
            )
        }
        val main = snapshotFile(context)
        if (!main.exists()) {
            // Utama hilang tapi cadangan ada (mis. terhapus di tengah
            // rename): pulihkan dari cadangan, jangan anggap kosong.
            val bak = snapshotBakFile(context)
            if (bak.exists()) {
                val bakJson = runCatching { parseSnapshot(bak.readText()) }.getOrNull()
                if (bakJson != null) {
                    writeSnapshotAtomic(context, bakJson, keepBak = true)
                    setNotice(
                        context,
                        L10n.s(R.string.store_file_snapshot_utama_hilang_65b863),
                    )
                    return SnapshotLoad.Ok(bakJson)
                }
                // Cadangan ada tapi korup: ini bukan "belum ada snapshot".
                val reason = L10n.s(R.string.store_snapshot_utama_hilang_dan_bb7fd8)
                runCatching { blocked.writeText(reason) }
                return SnapshotLoad.Blocked(reason)
            }
            return SnapshotLoad.Missing
        }
        val mainJson = runCatching { parseSnapshot(main.readText()) }.getOrNull()
        if (mainJson != null) return SnapshotLoad.Ok(mainJson)

        // Utama korup: karantina, JANGAN ditimpa diam-diam.
        val quarantined = quarantine(context, main)
        val bak = snapshotBakFile(context)
        val bakJson = if (bak.exists()) {
            runCatching { parseSnapshot(bak.readText()) }.getOrNull()
        } else {
            null
        }
        if (bakJson != null) {
            if (writeSnapshotAtomic(context, bakJson, keepBak = true)) {
                setNotice(
                    context,
                    L10n.s(R.string.store_snapshot_rusak_terdeteksi_dan_8d18a8, (quarantined?.let { " sebagai $it" } ?: "")),
                )
                return SnapshotLoad.Ok(bakJson)
            }
        }
        val reason = L10n.s(R.string.store_snapshot_rusak_dan_tidak_b9bb59, (quarantined?.let { L10n.s(R.string.misc_dikarantina_sebagai_0a5254, it) } ?: ""))
        runCatching { blocked.writeText(reason) }
        return SnapshotLoad.Blocked(reason)
    }

    private fun setNotice(context: Context, text: String) {
        runCatching { snapshotNoticeFile(context).writeText(text) }
    }

    /** Pemberitahuan untuk hasil muat yang sudah ada (tanpa parse ulang). */
    private fun noticeFor(context: Context, load: SnapshotLoad): SnapshotNotice? =
        when (load) {
            is SnapshotLoad.Blocked -> SnapshotNotice(load.reason, blocked = true)
            else -> {
                val f = snapshotNoticeFile(context)
                val text = if (f.exists()) {
                    runCatching { f.readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                text?.let { SnapshotNotice(it, blocked = false) }
            }
        }

    /** Pemberitahuan snapshot untuk Beranda, atau null bila tidak ada masalah. */
    @Synchronized
    fun snapshotNotice(context: Context): SnapshotNotice? =
        noticeFor(context, loadSnapshot(context))

    /** Keadaan snapshot untuk UI: ada/tidak + pemberitahuan, satu kali muat. */
    data class SnapshotState(val hasSnapshot: Boolean, val notice: SnapshotNotice?)

    /**
     * [hasSnapshot] + [snapshotNotice] dalam satu kali baca+parse berkas.
     * Jalur UI (startup, sesudah aksi) wajib memakai ini, bukan dua
     * panggilan terpisah yang mem-parse JSON yang sama dua kali.
     */
    @Synchronized
    fun snapshotState(context: Context): SnapshotState {
        val load = loadSnapshot(context)
        val has = when (load) {
            is SnapshotLoad.Ok -> load.json.length() > 0
            // Tombol tetap hidup agar user melihat kegagalannya.
            is SnapshotLoad.Blocked -> true
            SnapshotLoad.Missing -> false
        }
        return SnapshotState(has, noticeFor(context, load))
    }

    /** Tutup pemberitahuan non-blokir (pemulihan dari .bak sudah dibaca user). */
    @Synchronized
    fun clearSnapshotNotice(context: Context) {
        runCatching { snapshotNoticeFile(context).delete() }
    }

    /**
     * Jalan keluar sadar dari snapshot korup tanpa cadangan: file rusak
     * tetap terkarantina untuk diagnosis, blokir dicabut, snapshot
     * berikutnya mulai dari keadaan HP saat itu. Hanya atas pilihan
     * eksplisit user di UI.
     */
    @Synchronized
    fun startNewSnapshotAfterCorruption(context: Context) {
        // Karantina sisa file korup (utama/.bak) agar pemuatan berikut
        // benar-benar mulai bersih, bukan terblokir lagi oleh file sama.
        val main = snapshotFile(context)
        if (main.exists() && runCatching { parseSnapshot(main.readText()) }.getOrNull() == null) {
            quarantine(context, main)
        }
        val bak = snapshotBakFile(context)
        if (bak.exists() && runCatching { parseSnapshot(bak.readText()) }.getOrNull() == null) {
            quarantine(context, bak)
        }
        runCatching { snapshotBlockedFile(context).delete() }
        runCatching { snapshotNoticeFile(context).delete() }
        addLog(context, L10n.s(R.string.store_snapshot_korup_user_memilih_35bdde))
    }

    /**
     * Tulis atomik + `.bak` generasi sah sebelumnya + verifikasi
     * baca-balik. True hanya bila isi di disk terbukti sama.
     */
    @Synchronized
    private fun writeSnapshotAtomic(context: Context, json: JSONObject, keepBak: Boolean = false): Boolean {
        val main = snapshotFile(context)
        val tmp = File(context.filesDir, "$SNAPSHOT_FILE.tmp")
        val bak = snapshotBakFile(context)
        return runCatching {
            // Cadangkan generasi sebelumnya HANYA bila masih sah —
            // file korup tidak boleh menimpa .bak yang baik.
            if (!keepBak && main.exists()) {
                val prev = runCatching { parseSnapshot(main.readText()) }.getOrNull()
                if (prev != null) {
                    val bakTmp = File(context.filesDir, "$SNAPSHOT_FILE.bak.tmp")
                    FileOutputStream(bakTmp).use { out ->
                        out.write(prev.toString().toByteArray(Charsets.UTF_8))
                        out.flush()
                        out.fd.sync()
                    }
                    moveReplacing(bakTmp, bak)
                }
            }
            FileOutputStream(tmp).use { out ->
                out.write(json.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            moveReplacing(tmp, main)
            // Verifikasi: baca ulang dari disk, harus parse dan setara.
            val reread = parseSnapshot(main.readText()) ?: return false
            jsonEquals(reread, json)
        }.getOrDefault(false)
    }


    /** Kesetaraan JSON tanpa bergantung urutan kunci JSONObject. */
    private fun jsonEquals(a: JSONObject, b: JSONObject): Boolean {
        if (a.length() != b.length()) return false
        val keys = a.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (!b.has(k)) return false
            val av = a.opt(k)
            val bv = b.opt(k)
            val equal = when {
                av is JSONObject && bv is JSONObject -> jsonEquals(av, bv)
                a.isNull(k) && b.isNull(k) -> true
                else -> av?.toString() == bv?.toString()
            }
            if (!equal) return false
        }
        return true
    }

    private fun moveReplacing(from: File, to: File) {
        try {
            Files.move(
                from.toPath(), to.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * Gabung entri lama "hidden:<ns>:<key>" ke id kanonis. Bila id
     * kanonis sudah ada, entri lama TIDAK dibuang di sini — konflik
     * nilai ditangani jujur saat Pulihkan Semua (lihat Optimizer);
     * penggabungan hanya untuk kunci yang belum punya entri kanonis.
     */
    private fun mergeLegacyHidden(json: JSONObject): Boolean {
        var changed = false
        val legacyIds = mutableListOf<String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.startsWith("hidden:")) legacyIds += k
        }
        for (legacy in legacyIds) {
            val canonical = canonicalSnapshotId(legacy)
            if (canonical == legacy) continue
            if (!json.has(canonical)) {
                json.put(canonical, if (json.isNull(legacy)) JSONObject.NULL else json.optString(legacy))
                json.remove(legacy)
                changed = true
            }
        }
        return changed
    }

    /**
     * Isi snapshot sebagai JSONObject. PERINGATAN: snapshot korup/
     * terblokir menghasilkan JSONObject kosong di sini — pemanggil yang
     * mengambil keputusan wajib memakai [snapshotLookup] /
     * [snapshotNotice], bukan fungsi ini.
     */
    @Synchronized
    fun readSnapshot(context: Context): JSONObject {
        return when (val load = loadSnapshot(context)) {
            is SnapshotLoad.Ok -> load.json
            else -> JSONObject()
        }
    }

    fun hasSnapshot(context: Context): Boolean = when (val load = loadSnapshot(context)) {
        is SnapshotLoad.Ok -> load.json.length() > 0
        is SnapshotLoad.Blocked -> true // tombol tetap hidup agar user melihat kegagalannya
        SnapshotLoad.Missing -> false
    }

    /**
     * Simpan nilai asal kunci [id] HANYA bila belum pernah disimpan.
     * [originalValue] null berarti "pengaturan tadinya tidak ada" dan hanya
     * boleh datang dari bacaan yang berhasil. Hasil FAILED = pemanggil
     * wajib membatalkan perubahan (fail-closed).
     */
    @Synchronized
    fun snapshotOnce(context: Context, id: String, originalValue: String?): SnapshotWrite {
        val canonical = canonicalSnapshotId(id)
        val json = when (val load = loadSnapshot(context)) {
            is SnapshotLoad.Blocked -> return SnapshotWrite.FAILED
            SnapshotLoad.Missing -> JSONObject()
            is SnapshotLoad.Ok -> load.json
        }
        val merged = mergeLegacyHidden(json)
        if (json.has(canonical)) {
            if (merged) writeSnapshotAtomic(context, json)
            return SnapshotWrite.ALREADY_PRESENT
        }
        json.put(canonical, originalValue ?: JSONObject.NULL)
        if (!writeSnapshotAtomic(context, json)) return SnapshotWrite.FAILED
        // Verifikasi entri ini benar-benar ada di disk sesudah tulis.
        val verify = loadSnapshot(context)
        if (verify is SnapshotLoad.Ok && verify.json.has(canonical)) {
            val stored = if (verify.json.isNull(canonical)) null else verify.json.optString(canonical)
            if (stored == originalValue) return SnapshotWrite.SAVED
        }
        return SnapshotWrite.FAILED
    }

    /** Cari satu entri snapshot (id lama hidden: ikut terbaca). */
    @Synchronized
    fun snapshotLookup(context: Context, id: String): SnapshotLookup {
        val canonical = canonicalSnapshotId(id)
        val json = when (val load = loadSnapshot(context)) {
            is SnapshotLoad.Blocked -> return SnapshotLookup.Unavailable(load.reason)
            SnapshotLoad.Missing -> return SnapshotLookup.Missing
            is SnapshotLoad.Ok -> load.json
        }
        val foundId = when {
            json.has(canonical) -> canonical
            json.has(id) -> id
            else -> {
                // Entri lama yang belum tergabung (mis. konflik kanonis).
                val legacy = json.keys().asSequence()
                    .firstOrNull { canonicalSnapshotId(it) == canonical }
                legacy ?: return SnapshotLookup.Missing
            }
        }
        return SnapshotLookup.Present(
            if (json.isNull(foundId)) null else json.optString(foundId),
        )
    }

    /**
     * Kompatibilitas lama: (ada, nilai). Snapshot tidak terbaca tampak
     * seperti tidak ada di sini — kode baru wajib [snapshotLookup].
     */
    fun snapshotValue(context: Context, id: String): Pair<Boolean, String?> =
        when (val lookup = snapshotLookup(context, id)) {
            is SnapshotLookup.Present -> true to lookup.value
            else -> false to null
        }

    // ---------- Redaksi rahasia ----------
    // Log eksekusi mencatat perintah + output; tanpa redaksi, token/
    // password/cookie yang diketik di Terminal atau muncul di output
    // dumpsys ikut tersimpan dan terbawa saat log dibagikan. Redaksi
    // dilakukan SAAT MENULIS (file di HP pun bersih) dan sekali lagi
    // saat ekspor (log lama dari versi sebelumnya ikut tersaring).
    // Pola konservatif: kata kunci rahasia + nilainya, header
    // Authorization, kredensial di URL, dan token panjang mirip kunci.
    // Ini pagar, bukan jaminan — pratinjau sebelum bagikan tetap wajib.

    // Blok kunci privat PEM multi-baris: samarkan seluruh isinya,
    // bukan hanya baris pertamanya.
    private val PEM_BLOCK = Regex(
        "(?is)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----",
    )
    private val PEM_UNTERMINATED = Regex(
        "(?is)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*",
    )
    // Header Cookie/Set-Cookie di mana pun dalam baris (mis. di dalam
    // argumen curl -H "Cookie: ..."): seluruh sisa baris adalah
    // rahasia majemuk (a=b; c=d), bukan satu token pertama saja.
    private val COOKIE_HEADER = Regex(
        "(?i)((?:set-)?cookie\\s*[:=]).*$",
        RegexOption.MULTILINE,
    )
    // Authorization: nilai header utuh sampai akhir baris — bentuk
    // "Authorization: Token abc" tidak boleh menyisakan abc.
    private val AUTH_HEADER_LINE = Regex(
        "(?i)(authorization\\s*[:=]).*$",
        RegexOption.MULTILINE,
    )
    // Kata kunci rahasia boleh majemuk (access_token, client_secret,
    // apiKey, refresh-token) dan dibungkus kutip JSON ("password":).
    private const val SECRET_WORDS =
        "password|passwd|pwd|passphrase|token|secret|api[_-]?key|apikey|" +
            "access[_-]?key|private[_-]?key|authorization|cookie|session[_-]?id|psk"
    // Nilai berkuotasi sesudah kata kunci rahasia: frasa ber-spasi di
    // dalam kutip harus tersamar utuh. Grup 1 = kunci+pemisah.
    private val SECRET_QUOTED = Regex(
        "(?i)([\"']?[\\w-]*(?:$SECRET_WORDS)[\\w-]*[\"']?\\s*[:=]\\s*|" +
            "\\b(?:password|passwd|pwd|passphrase|token|secret|authorization)\\s+)" +
            "(\"[\\s\\S]*?\"|'[\\s\\S]*?')",
    )
    private val SECRET_KEY_VALUE = Regex(
        "(?i)([\"']?[\\w-]*(?:$SECRET_WORDS|android_id|serialno|serial|imei|imsi)" +
            "[\\w-]*[\"']?\\s*[:=]\\s*|" +
            "\\b(?:password|passwd|pwd|passphrase|token|secret)\\s+)" +
            "([^\\s&\"',;]+)",
    )
    private val SECRET_FLAG = Regex(
        "(?i)(--?(?:password|passwd|pass|token|secret|api[_-]?key|cookie|authorization|psk)" +
            "(?:\\s+|=))(\"[\\s\\S]*?\"|'[\\s\\S]*?'|\\S+)",
    )
    // curl -u user:pass / --user user:pass / sshpass -p pass.
    private val CURL_USER = Regex(
        "(?i)(\\s-u\\s*|--user(?:\\s+|=))([^\\s:'\"]+:[^\\s'\"]+)",
    )
    private val SSHPASS = Regex("(?i)(sshpass\\s+-p\\s*)(\"[^\"]*\"|'[^']*'|\\S+)")
    private val AUTH_HEADER = Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}")
    private val URL_CREDENTIALS = Regex("(?i)([a-z][a-z0-9+.-]*://)[^/@\\s:]+:[^/@\\s]+@")
    private val JWT = Regex("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b")
    private val UUID_VALUE = Regex(
        "(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b",
    )
    private val HEX_KEY = Regex("(?i)\\b[0-9a-f]{32,}\\b")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.-]+")
    private val LONG_TOKEN = Regex("[A-Za-z0-9_-]{40,}")
    private val MAC_ADDRESS = Regex("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b")

    /** Ganti pola rahasia umum dengan [tersamar]. Aman dipanggil berulang. */
    fun redactSecrets(text: String): String {
        val masked = L10n.s(R.string.store_redacted)
        var out = text
        out = PEM_BLOCK.replace(out, L10n.s(R.string.store_redacted_private_key))
        out = PEM_UNTERMINATED.replace(out, L10n.s(R.string.store_redacted_private_key))
        out = COOKIE_HEADER.replace(out) { it.groupValues[1] + " " + masked }
        out = AUTH_HEADER_LINE.replace(out) { it.groupValues[1] + " " + masked }
        out = SECRET_QUOTED.replace(out) { it.groupValues[1] + masked }
        out = URL_CREDENTIALS.replace(out) { it.groupValues[1] + masked + "@" }
        out = AUTH_HEADER.replace(out) { it.groupValues[1] + " " + masked }
        out = SECRET_FLAG.replace(out) { it.groupValues[1] + masked }
        out = CURL_USER.replace(out) { it.groupValues[1] + masked }
        out = SSHPASS.replace(out) { it.groupValues[1] + masked }
        out = SECRET_KEY_VALUE.replace(out) { it.groupValues[1] + masked }
        out = JWT.replace(out, masked)
        out = UUID_VALUE.replace(out, masked)
        out = HEX_KEY.replace(out, masked)
        out = EMAIL.replace(out, masked)
        out = MAC_ADDRESS.replace(out, masked)
        out = LONG_TOKEN.replace(out, masked)
        return out
    }

    // ---------- Log ----------

    private const val EXEC_LOG_FILE = "exec_log.txt"

    /** Batas karakter output per perintah di log eksekusi. */
    private const val EXEC_OUTPUT_CAP = 1000

    private fun nowStamp(): String =
        SimpleDateFormat("dd-MM HH:mm", L10n.locale()).format(Date())

    /**
     * Tambah teks ke berkas log lalu pangkas HANYA bila ukuran berkas
     * melewati ambang (bukan baca-tulis ulang seluruh berkas tiap
     * perintah). Pangkas ditulis atomik (tmp + rename) agar crash di
     * tengah tidak mengosongkan log. Pemanggil memegang sinkronisasi
     * OptStore.
     */
    private fun appendLogTrimmed(
        context: Context,
        fileName: String,
        text: String,
        maxBytes: Long,
        keepLines: Int,
    ) {
        val f = File(context.filesDir, fileName)
        f.appendText(text)
        if (f.length() <= maxBytes) return
        val lines = f.readLines()
        if (lines.size <= keepLines) return
        val tmp = File(context.filesDir, "$fileName.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(
                (lines.takeLast(keepLines).joinToString("\n") + "\n")
                    .toByteArray(Charsets.UTF_8),
            )
            out.flush()
            out.fd.sync()
        }
        moveReplacing(tmp, f)
    }

    @Synchronized
    fun addLog(context: Context, text: String) {
        runCatching {
            appendLogTrimmed(
                context, LOG_FILE,
                "[${nowStamp()}] ${redactSecrets(text)}\n",
                maxBytes = 256 * 1024, keepLines = 1000,
            )
        }
    }

    @Synchronized
    fun readLog(context: Context): List<String> {
        val f = File(context.filesDir, LOG_FILE)
        if (!f.exists()) return emptyList()
        return runCatching { f.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clearLog(context: Context) {
        runCatching { File(context.filesDir, LOG_FILE).delete() }
        runCatching { File(context.filesDir, EXEC_LOG_FILE).delete() }
    }

    // ---------- Log eksekusi (v0.3.2) ----------
    // Setiap perintah shell yang dijalankan aplikasi dicatat dengan
    // redaksi rahasia (lihat redactSecrets): perintahnya, kode exit,
    // durasi, dan outputnya (stdout+stderr
    // sudah digabung di ShellService). exitCode null = perintah TIDAK
    // sempat jalan (Shizuku belum siap). Output dipotong di EXEC_OUTPUT_CAP
    // karakter dengan penanda jelas, supaya file tidak meledak oleh
    // perintah ber-output raksasa seperti `settings list`.

    @Synchronized
    fun addExecLog(context: Context, cmd: String, exitCode: Int?, output: String, durationMs: Long) {
        runCatching {
            val sb = StringBuilder()
            sb.append("[${nowStamp()}] \$ ").append(redactSecrets(cmd)).append('\n')
            sb.append("  exit=").append(exitCode?.toString() ?: L10n.s(R.string.store_tidak_jalan_shizuku_belum_686ce3))
                .append(" • ").append(durationMs).append("ms\n")
            val out = redactSecrets(output).trim()
            if (out.isEmpty()) {
                sb.append(L10n.s(R.string.store_out_kosong_c88124))
            } else {
                val shown = if (out.length > EXEC_OUTPUT_CAP) {
                    out.take(EXEC_OUTPUT_CAP) + L10n.s(R.string.store_output_dipotong_total_karakter_fa7682, out.length)
                } else {
                    out
                }
                shown.lines().forEach { sb.append("  out> ").append(it).append('\n') }
            }
            appendLogTrimmed(
                context, EXEC_LOG_FILE, sb.toString(),
                maxBytes = 512 * 1024, keepLines = 1500,
            )
        }
    }

    @Synchronized
    fun readExecLog(context: Context): List<String> {
        val f = File(context.filesDir, EXEC_LOG_FILE)
        if (!f.exists()) return emptyList()
        return runCatching { f.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
    }

    // ---------- Profil per aplikasi (v0.4) ----------
    // app_profiles.json: {pkg: "GAME"|"TIDUR"} — penanda profil aktif.
    // app_profile_snapshots.json: {pkg: {bucket: kode|null, doze: bool|null,
    // bg: bool|null}} — keadaan trio (bucket/whitelist/background) SEBELUM
    // profil pertama diterapkan; bahan tombol "Lepas Profil".
    // Keduanya ditulis atomik + .bak dan dikarantina bila korup, sama
    // seperti snapshot utama; korup tidak pernah dibaca sebagai kosong
    // lalu tertimpa.

    private const val PROFILES_FILE = "app_profiles.json"
    private const val PROFILE_SNAP_FILE = "app_profile_snapshots.json"

    internal sealed class JsonLoad {
        object Missing : JsonLoad()
        data class Ok(val json: JSONObject) : JsonLoad()
        object Corrupt : JsonLoad()
    }

    @Synchronized
    internal fun loadJsonFile(context: Context, name: String): JsonLoad {
        val main = File(context.filesDir, name)
        val bak = File(context.filesDir, "$name.bak")
        if (!main.exists()) {
            if (bak.exists()) {
                val bakJson = runCatching { JSONObject(bak.readText()) }.getOrNull()
                if (bakJson != null) {
                    writeJsonAtomic(context, name, bakJson, keepBak = true)
                    return JsonLoad.Ok(bakJson)
                }
                // Cadangan korup bukan "belum ada data": jangan dibaca
                // kosong lalu tertimpa snapshot baru dari keadaan kini.
                return JsonLoad.Corrupt
            }
            return JsonLoad.Missing
        }
        val mainJson = runCatching { JSONObject(main.readText()) }.getOrNull()
        if (mainJson != null) return JsonLoad.Ok(mainJson)
        quarantine(context, main)
        if (bak.exists()) {
            val bakJson = runCatching { JSONObject(bak.readText()) }.getOrNull()
            if (bakJson != null && writeJsonAtomic(context, name, bakJson, keepBak = true)) {
                setNotice(
                    context,
                    L10n.s(R.string.store_data_rusak_terdeteksi_dikarantina_e4aa68, name),
                )
                return JsonLoad.Ok(bakJson)
            }
        }
        setNotice(
            context,
            L10n.s(R.string.store_data_rusak_dan_dikarantina_606969, name),
        )
        return JsonLoad.Corrupt
    }

    @Synchronized
    internal fun writeJsonAtomic(
        context: Context,
        name: String,
        json: JSONObject,
        keepBak: Boolean = false,
    ): Boolean {
        val main = File(context.filesDir, name)
        val tmp = File(context.filesDir, "$name.tmp")
        val bak = File(context.filesDir, "$name.bak")
        return runCatching {
            if (!keepBak && main.exists()) {
                val prev = runCatching { JSONObject(main.readText()) }.getOrNull()
                if (prev != null) {
                    val bakTmp = File(context.filesDir, "$name.bak.tmp")
                    FileOutputStream(bakTmp).use { out ->
                        out.write(prev.toString().toByteArray(Charsets.UTF_8))
                        out.flush()
                        out.fd.sync()
                    }
                    moveReplacing(bakTmp, bak)
                }
            }
            FileOutputStream(tmp).use { out ->
                out.write(json.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            moveReplacing(tmp, main)
            val reread = runCatching { JSONObject(main.readText()) }.getOrNull() ?: return false
            jsonEquals(reread, json)
        }.getOrDefault(false)
    }

    @Synchronized
    fun getAllAppProfiles(context: Context): Map<String, String> {
        val json = when (val load = loadJsonFile(context, PROFILES_FILE)) {
            is JsonLoad.Ok -> load.json
            else -> return emptyMap()
        }
        val out = mutableMapOf<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            // Hanya nilai profil yang dikenal; tipe/nilai asing ditolak,
            // bukan diam-diam diperlakukan sebagai profil lain.
            val v = json.opt(k) as? String ?: continue
            if (v == "GAME" || v == "TIDUR") out[k] = v
        }
        return out
    }

    fun getAppProfile(context: Context, pkg: String): String? =
        getAllAppProfiles(context)[pkg]

    /** True bila penanda profil tersimpan terverifikasi. */
    @Synchronized
    fun setAppProfile(context: Context, pkg: String, profile: String?): Boolean {
        val json = when (val load = loadJsonFile(context, PROFILES_FILE)) {
            is JsonLoad.Ok -> load.json
            JsonLoad.Missing -> JSONObject()
            JsonLoad.Corrupt -> return false
        }
        if (profile == null) json.remove(pkg) else json.put(pkg, profile)
        return writeJsonAtomic(context, PROFILES_FILE, json)
    }

    /**
     * Simpan keadaan trio pkg HANYA bila belum pernah disimpan.
     * True bila snapshot trio ada dan terverifikasi di disk; pemanggil
     * wajib membatalkan penerapan profil bila false.
     */
    @Synchronized
    fun saveProfileSnapshotOnce(
        context: Context,
        pkg: String,
        bucketCode: Int?,
        dozeWhitelisted: Boolean?,
        backgroundIgnored: Boolean?,
    ): Boolean {
        val json = when (val load = loadJsonFile(context, PROFILE_SNAP_FILE)) {
            is JsonLoad.Ok -> load.json
            JsonLoad.Missing -> JSONObject()
            JsonLoad.Corrupt -> return false
        }
        if (json.has(pkg)) return true
        val entry = JSONObject()
        entry.put("bucket", bucketCode ?: JSONObject.NULL)
        entry.put("doze", dozeWhitelisted ?: JSONObject.NULL)
        entry.put("bg", backgroundIgnored ?: JSONObject.NULL)
        json.put(pkg, entry)
        if (!writeJsonAtomic(context, PROFILE_SNAP_FILE, json)) return false
        val verify = loadJsonFile(context, PROFILE_SNAP_FILE)
        return verify is JsonLoad.Ok && verify.json.has(pkg)
    }

    /**
     * (bucketCode, dozeWhitelisted, backgroundIgnored) asal, atau null
     * bila tak ada snapshot / data korup / tipe tidak sah. Nilai null di
     * dalam trio = tidak diketahui saat snapshot lama dicatat.
     */
    fun getProfileSnapshot(context: Context, pkg: String): Triple<Int?, Boolean?, Boolean?>? {
        val json = when (val load = loadJsonFile(context, PROFILE_SNAP_FILE)) {
            is JsonLoad.Ok -> load.json
            else -> return null
        }
        if (!json.has(pkg)) return null
        val e = json.optJSONObject(pkg) ?: return null
        fun intOrNull(k: String): Int? = when {
            e.isNull(k) -> null
            e.opt(k) is Number -> (e.opt(k) as Number).toInt()
            else -> null
        }
        fun boolOrNull(k: String): Boolean? = when {
            e.isNull(k) -> null
            e.opt(k) is Boolean -> e.opt(k) as Boolean
            else -> null
        }
        return Triple(intOrNull("bucket"), boolOrNull("doze"), boolOrNull("bg"))
    }

    /** True bila file snapshot trio profil korup tanpa cadangan sah. */
    fun profileSnapshotCorrupt(context: Context): Boolean =
        loadJsonFile(context, PROFILE_SNAP_FILE) is JsonLoad.Corrupt

    /**
     * Teks ekspor log lengkap (v0.5): header info perangkat + Log
     * Perubahan + Log Eksekusi, dalam satu dokumen teks. Inilah isi file
     * yang disimpan/dibagikan tombol Ekspor Log di tab Log — format file
     * dipilih karena log yang ditempel ke chat rawan terpotong.
     */
    fun buildExportText(context: Context): String {
        val stamp = SimpleDateFormat("dd-MM-yyyy HH:mm:ss", L10n.locale()).format(Date())
        return buildString {
            appendLine(L10n.s(R.string.store_opt_mobileku_ekspor_log_25e7f5))
            appendLine("Diekspor: $stamp")
            appendLine(L10n.s(R.string.store_aplikasi_v_code_5b849b, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
            appendLine(L10n.s(R.string.store_perangkat_29c882, Build.MANUFACTURER, Build.MODEL))
            appendLine(L10n.s(R.string.store_android_sdk_e16460, Build.VERSION.RELEASE, Build.VERSION.SDK_INT))
            appendLine(L10n.s(R.string.store_preset_aktif_7a66cc, getPreset(context)))
            appendLine()
            appendLine(L10n.s(R.string.store_log_perubahan_0eb02b))
            appendLine(redactSecrets(readLog(context).joinToString("\n")))
            appendLine()
            appendLine(L10n.s(R.string.store_log_eksekusi_perintah_exit_ac606f))
            appendLine(redactSecrets(readExecLog(context).joinToString("\n")))
        }
    }

    /** Isi snapshot utama dalam bentuk rapi, untuk diekspor user. */
    fun exportSnapshotJson(context: Context): String {
        return when (val load = loadSnapshot(context)) {
            is SnapshotLoad.Ok -> runCatching { load.json.toString(2) }.getOrDefault("{}")
            is SnapshotLoad.Blocked ->
                L10n.s(R.string.store_snapshot_warning_json)
            SnapshotLoad.Missing -> "{}"
        }
    }

    // ---------- Cadangan berkas: ekspor/impor snapshot+profil (v0.8) ----------
    // Envelope + validasi ada di BackupEnvelope; di sini hanya akses
    // data lokal mentah dan penerapan impor yang atomik: tiga berkas
    // (snapshot, profil, snapshot trio) diganti sekaligus, dan bila
    // satu saja gagal tulis, isi lama ketiganya dikembalikan persis
    // (impor gagal tidak merusak data lama). Impor TIDAK menerapkan
    // setting apa pun — hanya memulihkan data; penerapan tetap aksi
    // user terpisah (Pulihkan Semua / Lepas Profil / Terapkan Profil).

    /** Isi data lokal yang ikut cadangan berkas. */
    data class LocalBackupData(
        val snapshot: JSONObject,
        val profiles: JSONObject,
        val profileSnapshots: JSONObject,
        /** Jurnal perubahan (format cadangan v2). */
        val journal: JSONObject,
        /** Keadaan asal pembatasan per aplikasi (format cadangan v2). */
        val appRestrictions: JSONObject,
    )

    /**
     * Baca data lokal untuk diekspor. Null + alasan bila snapshot
     * terblokir korup atau berkas profil/trio korup — data korup tidak
     * pernah diekspor seolah kosong.
     */
    @Synchronized
    fun readLocalDataForExport(context: Context): Pair<LocalBackupData?, String?> {
        val snapshot = when (val load = loadSnapshot(context)) {
            is SnapshotLoad.Ok -> load.json
            SnapshotLoad.Missing -> JSONObject()
            is SnapshotLoad.Blocked -> return null to
                L10n.s(R.string.store_snapshot_rusak_terkarantina_ekspor_d4be0f, load.reason)
        }
        val profiles = when (val load = loadJsonFile(context, PROFILES_FILE)) {
            is JsonLoad.Ok -> load.json
            JsonLoad.Missing -> JSONObject()
            JsonLoad.Corrupt -> return null to
                L10n.s(R.string.store_data_profil_aplikasi_rusak_02e509)
        }
        val trio = when (val load = loadJsonFile(context, PROFILE_SNAP_FILE)) {
            is JsonLoad.Ok -> load.json
            JsonLoad.Missing -> JSONObject()
            JsonLoad.Corrupt -> return null to
                L10n.s(R.string.store_data_keadaan_asal_profil_5ea38f)
        }
        val journal = JournalStore.rawForExport(context)
            ?: return null to
                L10n.s(R.string.store_jurnal_perubahan_rusak_terkarantina_90a125)
        val restrictions = RestrictionStore.rawForExport(context)
            ?: return null to
                L10n.s(R.string.store_data_keadaan_asal_pembatasan_0eeee2)
        // Salinan dalam: pemanggil boleh menyaring tanpa mengubah cache load.
        return LocalBackupData(
            JSONObject(snapshot.toString()),
            JSONObject(profiles.toString()),
            JSONObject(trio.toString()),
            journal,
            restrictions,
        ) to null
    }

    /** Jumlah entri data lokal saat ini (untuk pratinjau impor). */
    @Synchronized
    fun localDataCounts(context: Context): Triple<Int, Int, Int> {
        val (data, _) = readLocalDataForExport(context)
        return if (data == null) {
            Triple(-1, -1, -1)
        } else {
            Triple(data.snapshot.length(), data.profiles.length(), data.profileSnapshots.length())
        }
    }

    private fun readRawOrNull(file: File): String? =
        if (file.exists()) runCatching { file.readText() }.getOrNull() else null

    /** Tulis teks mentah atomik, atau hapus berkas bila [text] null. */
    private fun writeRawAtomic(context: Context, file: File, text: String?): Boolean {
        if (text == null) {
            return !file.exists() || runCatching { file.delete() }.getOrDefault(false)
        }
        val tmp = File(context.filesDir, file.name + ".tmp")
        return runCatching {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            moveReplacing(tmp, file)
            file.readText() == text
        }.getOrDefault(false)
    }

    /**
     * Terapkan data hasil impor yang SUDAH divalidasi BackupEnvelope.
     * Mengembalikan null bila sukses, atau pesan gagal. Kegagalan di
     * tengah mengembalikan ketiga berkas + status blokir/pemberitahuan
     * ke isi sebelum impor (data lama utuh). Sukses juga mencabut
     * blokir snapshot korup: impor adalah jalan pemulihan yang sah
     * atas pilihan eksplisit user sesudah pratinjau.
     */
    @Synchronized
    fun applyImportedData(
        context: Context,
        snapshot: JSONObject,
        profiles: JSONObject,
        profileSnapshots: JSONObject,
        journal: JSONObject? = null,
        appRestrictions: JSONObject? = null,
    ): String? {
        // Pagar terakhir di lapisan penyimpanan, walau envelope sudah
        // memvalidasi: bentuk snapshot harus string/null per entri.
        if (parseSnapshot(snapshot.toString()) == null) {
            return L10n.s(R.string.store_isi_snapshot_impor_tidak_0f0113)
        }
        // Berkas .bak ikut transaksi: sesudah impor sukses, .bak harus
        // berisi generasi IMPOR (bukan generasi pra-impor yang bisa
        // bangkit lagi diam-diam saat korupsi berikutnya).
        val files = listOf(
            snapshotFile(context),
            File(context.filesDir, PROFILES_FILE),
            File(context.filesDir, PROFILE_SNAP_FILE),
            snapshotBlockedFile(context),
            snapshotNoticeFile(context),
            snapshotBakFile(context),
            File(context.filesDir, "$PROFILES_FILE.bak"),
            File(context.filesDir, "$PROFILE_SNAP_FILE.bak"),
            // Jurnal + pembatasan ikut transaksi yang sama. Impor
            // format lama (v1) tidak memuat keduanya: berkas lokal
            // dipertahankan, bukan dikosongkan diam-diam.
            File(context.filesDir, "journal.json"),
            File(context.filesDir, "journal.json.bak"),
            File(context.filesDir, "app_restrictions.json"),
            File(context.filesDir, "app_restrictions.json.bak"),
        )
        val before = files.map { readRawOrNull(it) }
        fun rollback(): Boolean =
            files.indices.all { writeRawAtomic(context, files[it], before[it]) }
        fun failImport(): String {
            val restored = rollback()
            return if (restored) {
                L10n.s(R.string.store_impor_gagal_saat_menulis_41b6a6)
            } else {
                L10n.s(R.string.store_impor_gagal_saat_menulis_a20a47)
            }
        }

        val ok = writeJsonAtomic(context, PROFILES_FILE, profiles) &&
            writeJsonAtomic(context, PROFILE_SNAP_FILE, profileSnapshots) &&
            writeSnapshotAtomic(context, snapshot) &&
            (journal == null || writeJsonAtomic(context, "journal.json", journal)) &&
            (appRestrictions == null ||
                writeJsonAtomic(context, "app_restrictions.json", appRestrictions))
        if (!ok) return failImport()
        // Snapshot hasil impor sah: blokir korup lama tidak berlaku
        // lagi. Penghapusan blokir/pemberitahuan DIVERIFIKASI sebagai
        // bagian sukses — impor tidak mengaku sukses bila snapshot
        // ternyata masih terblokir.
        val unblocked = writeRawAtomic(context, snapshotBlockedFile(context), null) &&
            writeRawAtomic(context, snapshotNoticeFile(context), null) &&
            !snapshotBlockedFile(context).exists()
        if (!unblocked) return failImport()
        // Samakan .bak dengan generasi impor yang baru terverifikasi.
        val bakOk = writeRawAtomic(
            context, snapshotBakFile(context), snapshot.toString(),
        ) && writeRawAtomic(
            context, File(context.filesDir, "$PROFILES_FILE.bak"), profiles.toString(),
        ) && writeRawAtomic(
            context, File(context.filesDir, "$PROFILE_SNAP_FILE.bak"),
            profileSnapshots.toString(),
        ) && (journal == null || writeRawAtomic(
            context, File(context.filesDir, "journal.json.bak"), journal.toString(),
        )) && (appRestrictions == null || writeRawAtomic(
            context, File(context.filesDir, "app_restrictions.json.bak"),
            appRestrictions.toString(),
        ))
        if (!bakOk) return failImport()
        addLog(
            context,
            L10n.s(R.string.store_impor_cadangan_berkas_entri_af29d0, snapshot.length(), profiles.length(), profileSnapshots.length(), (journal?.let {
                    L10n.s(R.string.misc_entri_jurnal_927fbc, it.optJSONArray("entries")?.length() ?: 0)
                } ?: L10n.s(R.string.misc_jurnal_lokal_dipertahankan_berkas_d6a4ee)), (appRestrictions?.let { L10n.s(R.string.misc_pembatasan_per_aplikasi_1e1ece, it.length()) } ?: "")),
        )
        return null
    }

    // ---------- Riwayat terminal (v0.7) ----------

    private const val TERM_HISTORY_FILE = "term_history.txt"
    private const val TERM_HISTORY_CAP = 50

    fun readTermHistory(context: Context): List<String> {
        val f = File(context.filesDir, TERM_HISTORY_FILE)
        if (!f.exists()) return emptyList()
        return runCatching { f.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
    }

    @Synchronized
    fun addTermHistory(context: Context, cmd: String) {
        runCatching {
            // Riwayat persisten tidak menyimpan rahasia mentah; perintah
            // ber-token tersimpan dalam bentuk tersamar (tidak bisa
            // dijalankan ulang apa adanya — itu disengaja).
            val safe = redactSecrets(cmd)
            val lines = readTermHistory(context).toMutableList()
            if (lines.lastOrNull() != safe) lines += safe
            File(context.filesDir, TERM_HISTORY_FILE)
                .writeText(lines.takeLast(TERM_HISTORY_CAP).joinToString("\n") + "\n")
        }
    }

    // ---------- Preset aktif ----------

    /**
     * Keadaan preset aktif sebagai KODE enum (v1.0.0), bukan teks
     * label: label diterjemahkan, kode tidak. Tile dan UI membaca
     * kode ini; teks hanya untuk tampil lewat [getPreset].
     */
    enum class PresetState(val labelRes: Int) {
        NONE(R.string.store_belum_ada_3ea774),
        HEMAT(R.string.feat_hemat_baterai_cffeef),
        SEIMBANG(R.string.opt_seimbang_7ab892),
        PERFORMA(R.string.opt_performa_game_82a0aa),
        KUSTOM(R.string.feat_kustom_4aec91),
        RESTORED(R.string.opt_belum_ada_sudah_dipulihkan_e0be55),
        PARTLY_RESTORED(R.string.opt_sebagian_dipulihkan_7f8cbe),
        ;

        val label: String get() = L10n.s(labelRes)
    }

    private const val KEY_PRESET_CODE = "preset_aktif_kode"
    private const val KEY_PRESET_PARTIAL = "preset_aktif_sebagian"

    /**
     * Kode preset aktif + flag sebagian. Nilai lama (label Indonesia
     * di KEY_PRESET, format sebelum v1.0.0) dimigrasikan sekali baca
     * ke kode; sesudah itu label lama tidak dibandingkan lagi.
     */
    fun getPresetState(context: Context): Pair<PresetState, Boolean> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = prefs.getString(KEY_PRESET_CODE, null)
        if (code != null) {
            val state = PresetState.entries.firstOrNull { it.name == code }
                ?: PresetState.NONE
            return state to prefs.getBoolean(KEY_PRESET_PARTIAL, false)
        }
        val legacy = prefs.getString(KEY_PRESET, null) ?: return PresetState.NONE to false
        val partial = legacy.endsWith(" (sebagian)")
        val base = legacy.removeSuffix(" (sebagian)")
        val state = when (base) {
            "Hemat Baterai" -> PresetState.HEMAT
            "Seimbang" -> PresetState.SEIMBANG
            "Performa / Game" -> PresetState.PERFORMA
            "Kustom" -> PresetState.KUSTOM
            "Belum ada (sudah dipulihkan)" -> PresetState.RESTORED
            "Sebagian dipulihkan" -> PresetState.PARTLY_RESTORED
            else -> PresetState.NONE
        }
        setPresetState(context, state, partial && state != PresetState.NONE)
        return state to (partial && state != PresetState.NONE)
    }

    fun setPresetState(context: Context, state: PresetState, partial: Boolean = false) {
        // commit(): kode preset adalah keadaan yang dibaca tile; jangan
        // hilang hanya karena proses mati sebelum apply() ter-flush.
        // Pemanggil berada di IO (preset/pulihkan) atau aksi UI singkat.
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PRESET_CODE, state.name)
                .putBoolean(KEY_PRESET_PARTIAL, partial)
                .commit()
        }
    }

    /** Label preset aktif dalam bahasa saat ini, hanya untuk tampil. */
    fun getPreset(context: Context): String {
        val (state, partial) = getPresetState(context)
        return if (partial) {
            state.label + L10n.s(R.string.opt_sebagian_74fdea)
        } else {
            state.label
        }
    }

    // ---------- Preset terakhir + pengingat restart (v1.0.0) ----------

    private const val KEY_PRESET_KEY = "preset_terakhir_key"
    private const val KEY_BOOT_REMINDER = "pengingat_restart"
    private const val KEY_BOOT_PENDING = "restart_menunggu"
    private const val KEY_LAST_BOOT_COUNT = "boot_count_terakhir"

    /** Kunci preset terakhir yang diterapkan (HEMAT/SEIMBANG/PERFORMA). */
    fun getLastPresetKey(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PRESET_KEY, null)

    fun setLastPresetKey(context: Context, key: String?) {
        runCatching {
            val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (key == null) edit.remove(KEY_PRESET_KEY) else edit.putString(KEY_PRESET_KEY, key)
            edit.commit()
        }
    }

    /**
     * Saklar pengingat sesudah restart (Info). Bawaan menyala untuk
     * kartu tawaran di dalam aplikasi; notifikasi hanya muncul bila
     * izin notifikasi diberikan dan ada preset/profil untuk
     * diterapkan ulang — satu notifikasi kepentingan rendah per
     * restart, tidak agresif. Mematikan saklar mematikan keduanya.
     */
    fun isBootReminderEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BOOT_REMINDER, true)

    fun setBootReminderEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_BOOT_REMINDER, enabled).commit()
        }
        if (!enabled) setBootPending(context, false)
    }

    /** True bila HP baru restart dan tawaran terapkan ulang belum ditutup. */
    fun isBootPending(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BOOT_PENDING, false)

    fun setBootPending(context: Context, pending: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_BOOT_PENDING, pending).commit()
        }
    }

    /**
     * Deteksi restart dari BOOT_COUNT sistem (tanpa izin): bila
     * hitungan boot naik sejak aplikasi terakhir dibuka, HP baru
     * restart — walau penerima BOOT_COMPLETED diblokir autostart
     * OEM. Mengembalikan true tepat pada pembukaan pertama sesudah
     * restart. BOOT_COUNT tidak terbaca = false (tidak menebak).
     */
    fun detectBootSinceLastOpen(context: Context): Boolean {
        val bootCount = runCatching {
            android.provider.Settings.Global.getInt(
                context.contentResolver,
                android.provider.Settings.Global.BOOT_COUNT,
            )
        }.getOrNull() ?: return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getInt(KEY_LAST_BOOT_COUNT, -1)
        runCatching { prefs.edit().putInt(KEY_LAST_BOOT_COUNT, bootCount).commit() }
        return last >= 0 && bootCount > last
    }

    // ---------- Dialog "Baru di versi ini" (v1.0.0) ----------

    private const val KEY_LAST_SEEN_VERSION = "versi_terakhir_dilihat"

    /**
     * True tepat sekali sesudah update: versionCode naik dari yang
     * terakhir dilihat. Instalasi baru tidak menampilkan dialog.
     * Versi sebelum v1.0.0 belum menyimpan penanda ini, jadi update
     * pertama dibedakan dari instalasi baru lewat keberadaan data
     * lama (snapshot/profil/jurnal/log/preset tersimpan); pengguna
     * lama tanpa data apa pun diperlakukan sebagai instalasi baru
     * dan tidak diganggu dialog.
     */
    fun shouldShowWhatsNew(context: Context, currentVersionCode: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastSeen = prefs.getInt(KEY_LAST_SEEN_VERSION, 0)
        if (lastSeen >= currentVersionCode) return false
        if (lastSeen > 0) return true
        return hasExistingData(context)
    }

    fun markWhatsNewSeen(context: Context, currentVersionCode: Int) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_LAST_SEEN_VERSION, currentVersionCode).commit()
        }
    }

    private fun hasExistingData(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_PRESET) || prefs.contains(KEY_PRESET_KEY) ||
            prefs.contains(KEY_BOOT_REMINDER)
        ) {
            return true
        }
        val files = listOf(
            SNAPSHOT_FILE, PROFILES_FILE, PROFILE_SNAP_FILE,
            LOG_FILE, EXEC_LOG_FILE,
        )
        return files.any { File(context.filesDir, it).exists() }
    }

}
