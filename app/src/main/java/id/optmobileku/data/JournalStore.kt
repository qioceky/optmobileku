package id.optmobileku.data

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import id.optmobileku.core.FeatureLogic
import org.json.JSONArray
import org.json.JSONObject

/**
 * Penyimpanan jurnal perubahan (v1.0.0): `journal.json` berisi
 * entri aksi mutasi terakhir (waktu, aksi, target, nilai sebelum,
 * nilai sesudah) sebagai bahan tombol Urungkan per entri.
 *
 * Ditulis atomik + `.bak` + karantina korup memakai mesin yang sama
 * dengan snapshot (OptStore.loadJsonFile/writeJsonAtomic). Jurnal
 * korup tidak dibaca sebagai kosong lalu tertimpa: berkasnya
 * dikarantina dan pencatatan baru ditolak sampai berkas sah lagi
 * (mis. lewat impor cadangan) — aksi pengguna sendiri tidak
 * diblokir jurnal, hanya urungkannya yang tidak tersedia.
 *
 * Batas [MAX_ENTRIES] entri teratas; yang tertua dibuang dan itu
 * dinyatakan di UI jurnal. Jurnal ikut ekspor cadangan berkas.
 */
object JournalStore {

    private const val JOURNAL_FILE = "journal.json"
    const val MAX_ENTRIES = 100
    private const val MAX_CHILDREN = 120
    private const val MAX_TEXT = 300

    /** Hasil muat jurnal: entri + keadaan berkas. */
    data class Loaded(val entries: List<FeatureLogic.JournalEntry>, val corrupt: Boolean)

    @Synchronized
    fun load(context: Context): Loaded {
        return when (val load = OptStore.loadJsonFile(context, JOURNAL_FILE)) {
            is OptStore.JsonLoad.Ok -> {
                val arr = load.json.optJSONArray("entries")
                if (arr == null) {
                    Loaded(emptyList(), corrupt = true)
                } else {
                    val entries = mutableListOf<FeatureLogic.JournalEntry>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        entryFromJson(obj)?.let { entries += it }
                    }
                    Loaded(entries, corrupt = false)
                }
            }
            OptStore.JsonLoad.Missing -> Loaded(emptyList(), corrupt = false)
            OptStore.JsonLoad.Corrupt -> Loaded(emptyList(), corrupt = true)
        }
    }

    /**
     * Tambah satu entri teratas. False bila jurnal korup/gagal tulis —
     * pemanggil TIDAK membatalkan aksi pengguna karenanya (snapshot
     * tetap jalan pulang utama), tapi kegagalan dicatat di log.
     */
    @Synchronized
    fun append(context: Context, entry: FeatureLogic.JournalEntry): Boolean {
        val loaded = load(context)
        if (loaded.corrupt) return false
        val entries = (loaded.entries + entry).takeLast(MAX_ENTRIES)
        return writeAll(context, entries)
    }

    /** Tandai entri (termasuk anak kelompok) sudah diurungkan. */
    @Synchronized
    fun markUndone(context: Context, entryId: String): Boolean {
        val loaded = load(context)
        if (loaded.corrupt) return false
        var found = false
        fun mark(e: FeatureLogic.JournalEntry): FeatureLogic.JournalEntry {
            if (e.id == entryId) {
                found = true
                return e.copy(undone = true)
            }
            if (e.children.isNotEmpty()) {
                return e.copy(children = e.children.map { mark(it) })
            }
            return e
        }
        val updated = loaded.entries.map { mark(it) }
        return found && writeAll(context, updated)
    }

    @Synchronized
    fun clear(context: Context): Boolean = writeAll(context, emptyList())

    private fun writeAll(
        context: Context,
        entries: List<FeatureLogic.JournalEntry>,
    ): Boolean {
        val arr = JSONArray()
        entries.forEach { arr.put(entryToJson(it)) }
        val root = JSONObject().put("entries", arr)
        return OptStore.writeJsonAtomic(context, JOURNAL_FILE, root)
    }

    /** JSON mentah untuk ekspor cadangan; null bila korup. */
    @Synchronized
    fun rawForExport(context: Context): JSONObject? =
        when (val load = OptStore.loadJsonFile(context, JOURNAL_FILE)) {
            is OptStore.JsonLoad.Ok -> JSONObject(load.json.toString())
            OptStore.JsonLoad.Missing -> JSONObject().put("entries", JSONArray())
            OptStore.JsonLoad.Corrupt -> null
        }

    // ---------- Konversi + validasi ----------

    fun entryToJson(e: FeatureLogic.JournalEntry): JSONObject {
        val obj = JSONObject()
        obj.put("id", e.id)
        obj.put("timeMs", e.timeMs)
        obj.put("kind", e.kind)
        obj.put("label", e.label)
        obj.put("target", e.target)
        obj.put("before", e.before ?: JSONObject.NULL)
        obj.put("beforeKnown", e.beforeKnown)
        obj.put("after", e.after ?: JSONObject.NULL)
        obj.put("undoable", e.undoable)
        obj.put("undone", e.undone)
        e.tier?.let { obj.put("tier", it) }
        e.extra?.let { obj.put("extra", it) }
        if (e.children.isNotEmpty()) {
            val arr = JSONArray()
            e.children.forEach { arr.put(entryToJson(it)) }
            obj.put("children", arr)
        }
        return obj
    }

    /**
     * Parse + validasi ketat satu entri (dipakai muat lokal DAN impor
     * cadangan: berkas impor bisa datang dari orang lain dan isinya
     * kelak menjadi perintah shell saat Urungkan). Null = tidak sah.
     */
    fun entryFromJson(obj: JSONObject, depth: Int = 0): FeatureLogic.JournalEntry? {
        if (depth > 1) return null
        fun text(key: String, required: Boolean = true): String? {
            if (!obj.has(key) || obj.isNull(key)) return null
            val v = obj.opt(key) as? String ?: return null
            if (v.length > MAX_TEXT || v.any { it.isISOControl() }) return null
            return v.takeIf { it.isNotBlank() || !required }
        }
        fun nullableText(key: String): Pair<Boolean, String?> {
            if (!obj.has(key)) return false to null
            if (obj.isNull(key)) return true to null
            val v = obj.opt(key) as? String ?: return false to null
            if (v.length > MAX_TEXT || v.any { it.isISOControl() }) return false to null
            return true to v
        }
        val id = text("id") ?: return null
        val timeMs = (obj.opt("timeMs") as? Number)?.toLong() ?: return null
        if (timeMs <= 0L) return null
        val kind = text("kind") ?: return null
        if (kind !in FeatureLogic.JournalKind.ALL) return null
        val label = text("label") ?: return null
        val target = text("target") ?: return null
        val (beforeOk, before) = nullableText("before")
        if (!beforeOk) return null
        val (afterOk, after) = nullableText("after")
        if (!afterOk) return null
        val beforeKnown = obj.opt("beforeKnown") as? Boolean ?: return null
        val undoable = obj.opt("undoable") as? Boolean ?: true
        val undone = obj.opt("undone") as? Boolean ?: false
        val tier = text("tier", required = false)
        if (tier != null && tier !in setOf(
                FeatureLogic.TIER_TERKUNCI, FeatureLogic.TIER_TINGGI,
                FeatureLogic.TIER_SEDANG, FeatureLogic.TIER_AMAN,
            )
        ) {
            return null
        }
        val extra = text("extra", required = false)
        val children = mutableListOf<FeatureLogic.JournalEntry>()
        val childArr = obj.optJSONArray("children")
        if (childArr != null) {
            if (childArr.length() > MAX_CHILDREN) return null
            for (i in 0 until childArr.length()) {
                val childObj = childArr.optJSONObject(i) ?: return null
                children += entryFromJson(childObj, depth + 1) ?: return null
            }
        }
        if (kind == FeatureLogic.JournalKind.GROUP && children.isEmpty()) return null
        if (kind != FeatureLogic.JournalKind.GROUP && children.isNotEmpty()) return null
        return FeatureLogic.JournalEntry(
            id = id,
            timeMs = timeMs,
            kind = kind,
            label = label,
            target = target,
            before = before,
            beforeKnown = beforeKnown,
            after = after,
            undoable = undoable,
            undone = undone,
            tier = tier,
            extra = extra,
            children = children,
        )
    }

    /**
     * Bersihkan JSON jurnal dari berkas impor: entri tidak sah
     * dilewati + dilaporkan, bukan diterapkan. Mengembalikan JSON
     * bersih siap simpan + daftar alasan penolakan.
     */
    fun cleanImported(raw: JSONObject): Pair<JSONObject, List<String>> {
        val rejected = mutableListOf<String>()
        val arr = raw.optJSONArray("entries")
        if (arr == null) {
            return JSONObject().put("entries", JSONArray()) to
                listOf(L10n.s(R.string.journal_jurnal_bagian_entries_hilang_439aca))
        }
        if (arr.length() > MAX_ENTRIES) {
            rejected += L10n.s(R.string.journal_jurnal_entri_melewati_batas_b0c75d, arr.length(), MAX_ENTRIES, MAX_ENTRIES)
        }
        val out = JSONArray()
        val start = maxOf(0, arr.length() - MAX_ENTRIES)
        for (i in start until arr.length()) {
            val obj = arr.optJSONObject(i)
            val entry = obj?.let { entryFromJson(it) }
            if (entry == null) {
                rejected += L10n.s(R.string.journal_jurnal_entri_ke_tidak_6c0746, i + 1)
            } else {
                out.put(entryToJson(entry))
            }
        }
        return JSONObject().put("entries", out) to rejected
    }
}
