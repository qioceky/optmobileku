package id.optmobileku.core

import android.content.Context
import id.optmobileku.core.FeatureLogic.JournalEntry
import id.optmobileku.core.FeatureLogic.JournalKind
import id.optmobileku.core.Optimizer.TweakResult
import id.optmobileku.data.JournalStore
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Jurnal perubahan + Urungkan (v1.0.0).
 *
 * Setiap aksi mutasi yang berhasil dan terverifikasi dicatat satu
 * entri (nilai sebelum → sesudah). Aksi majemuk (preset, profil,
 * batch, DNS host+mode, refresh) dikelompokkan jadi SATU entri
 * lewat [group] agar "Urungkan aksi terakhir" membatalkan seluruh
 * aksi itu, bukan hanya butir terakhirnya.
 *
 * Urungkan menulis kembali nilai sebelum entri itu + read-back,
 * BUKAN snapshot asal Pulihkan Semua. Bila nilai sekarang sudah
 * berubah lagi sesudah aksi itu (diubah manual / aksi lain /
 * Pulihkan Semua), urungkan berhenti dan memperingatkan konflik —
 * tidak menimpa diam-diam. User boleh memaksa sesudah peringatan.
 *
 * Pencatatan jurnal tidak pernah membatalkan aksi pengguna: snapshot
 * tetap jalan pulang utama. Gagal mencatat hanya dicatat di log.
 * Selama urungkan/pulihkan berjalan, pencatatan ditekan agar
 * pembatalan tidak tercatat sebagai aksi baru.
 */
object ChangeJournal {

    private val idCounter = AtomicInteger(0)
    private val suppressDepth = AtomicInteger(0)

    // Tumpukan kelompok aktif. Aksi mutasi diserialisasi ShizukuCtl,
    // jadi satu tumpukan global aman dari selingan aksi lain.
    private class GroupFrame(val label: String) {
        val children = mutableListOf<JournalEntry>()
    }

    private val groupStack = ArrayDeque<GroupFrame>()

    private fun newId(): String =
        "${System.currentTimeMillis()}-${idCounter.incrementAndGet()}"

    /** Tekan pencatatan selama [block] (urungkan/pulihkan). */
    suspend fun <T> suppressed(block: suspend () -> T): T {
        suppressDepth.incrementAndGet()
        try {
            return block()
        } finally {
            suppressDepth.decrementAndGet()
        }
    }

    /**
     * Jalankan [block] sebagai satu entri jurnal berkelompok.
     * Kelompok bersarang diratakan ke kelompok terluar. Anak tunggal
     * dicatat apa adanya; tanpa anak tidak ada entri.
     */
    suspend fun <T> group(context: Context, label: String, block: suspend () -> T): T {
        val frame = GroupFrame(label)
        synchronized(groupStack) { groupStack.addLast(frame) }
        try {
            return block()
        } finally {
            synchronized(groupStack) { groupStack.remove(frame) }
            if (frame.children.isNotEmpty() && suppressDepth.get() == 0) {
                val parent = synchronized(groupStack) { groupStack.lastOrNull() }
                if (parent != null) {
                    synchronized(groupStack) { parent.children += frame.children }
                } else if (frame.children.size == 1) {
                    append(context, frame.children.single())
                } else {
                    append(
                        context,
                        JournalEntry(
                            id = newId(),
                            timeMs = System.currentTimeMillis(),
                            kind = JournalKind.GROUP,
                            label = label,
                            target = label,
                            before = null,
                            beforeKnown = true,
                            after = null,
                            children = frame.children.toList(),
                        ),
                    )
                }
            }
        }
    }

    /**
     * Catat satu perubahan terverifikasi. Perubahan tanpa beda
     * (sebelum == sesudah) tidak dicatat: mengurungkannya justru
     * akan mengubah keadaan yang memang sudah begitu sebelumnya.
     */
    fun record(
        context: Context,
        kind: String,
        label: String,
        target: String,
        before: String?,
        beforeKnown: Boolean,
        after: String?,
        undoable: Boolean = true,
        tier: String? = null,
        extra: String? = null,
    ) {
        if (suppressDepth.get() > 0) return
        if (undoable && beforeKnown && FeatureLogic.valuesMatch(before, after)) return
        val entry = JournalEntry(
            id = newId(),
            timeMs = System.currentTimeMillis(),
            kind = kind,
            label = label,
            target = target,
            before = before,
            beforeKnown = beforeKnown,
            after = after,
            undoable = undoable,
            tier = tier,
            extra = extra,
        )
        val parent = synchronized(groupStack) { groupStack.lastOrNull() }
        if (parent != null) {
            synchronized(groupStack) { parent.children += entry }
        } else {
            append(context, entry)
        }
    }

    private fun append(context: Context, entry: JournalEntry) {
        if (!JournalStore.append(context, entry)) {
            OptStore.addLog(
                context,
                "Jurnal perubahan gagal dicatat untuk \"${entry.label}\" — " +
                    "aksi tetap berlaku, urungkan untuk aksi ini tidak tersedia; " +
                    "Pulihkan Semua tetap jalan pulang utama",
            )
        }
    }

    fun load(context: Context): JournalStore.Loaded = JournalStore.load(context)

    /** Entri terakhir yang masih bisa diurungkan, atau null. */
    fun lastUndoable(context: Context): JournalEntry? =
        load(context).entries.lastOrNull { it.undoable && !it.undone }

    sealed class UndoOutcome {
        data class Done(val results: List<TweakResult>) : UndoOutcome()

        /** Nilai sekarang beda dari sesudah aksi: butuh konfirmasi paksa. */
        data class Conflict(val entryId: String, val detail: String) : UndoOutcome()
        data class Failed(val results: List<TweakResult>) : UndoOutcome()
    }

    /**
     * Urungkan satu entri teratas. [force] hanya sesudah user melihat
     * peringatan konflik. [confirmedHighRisk] hanya sesudah konfirmasi
     * ketik RISIKO di UI untuk entri tier Tinggi yang arah urungkannya
     * membatasi lagi; pagar inti tetap yang memutuskan.
     */
    suspend fun undo(
        context: Context,
        entryId: String,
        force: Boolean = false,
        confirmedHighRisk: Boolean = false,
    ): UndoOutcome = ShizukuCtl.serialized {
        withContext(Dispatchers.IO) {
            val loaded = load(context)
            if (loaded.corrupt) {
                return@withContext UndoOutcome.Failed(
                    listOf(
                        TweakResult(
                            "Urungkan", false,
                            "Jurnal perubahan rusak/terkarantina — urungkan tidak " +
                                "tersedia. Pulihkan Semua tetap bisa dipakai.",
                        ),
                    ),
                )
            }
            val entry = loaded.entries.firstOrNull { it.id == entryId }
                ?: return@withContext UndoOutcome.Failed(
                    listOf(
                        TweakResult(
                            "Urungkan", false,
                            "Entri jurnal tidak ditemukan (mungkin sudah terbuang " +
                                "melewati batas ${JournalStore.MAX_ENTRIES} entri).",
                        ),
                    ),
                )
            if (entry.undone) {
                return@withContext UndoOutcome.Failed(
                    listOf(TweakResult("Urungkan ${entry.label}", false, "Sudah pernah diurungkan.")),
                )
            }
            if (!entry.undoable) {
                return@withContext UndoOutcome.Failed(
                    listOf(
                        TweakResult(
                            "Urungkan ${entry.label}", false,
                            "Aksi ini tidak bisa diurungkan (cache yang dibersihkan " +
                                "tidak bisa dikembalikan).",
                        ),
                    ),
                )
            }
            val leaves = if (entry.isGroup) entry.children else listOf(entry)
            // Periksa konflik SEMUA daun dulu: konflik tanpa paksa =
            // tidak ada yang dieksekusi sama sekali.
            val conflicts = mutableListOf<String>()
            for (leaf in leaves) {
                if (leaf.undone || !leaf.undoable) continue
                val (known, current) = currentValue(context, leaf)
                when (val decision = FeatureLogic.undoDecision(leaf, current, known)) {
                    is FeatureLogic.UndoDecision.Conflict -> conflicts +=
                        "${leaf.label}: nilai sekarang " +
                        (if (known) (current ?: "(tidak ada)") else "tidak terbaca") +
                        ", sesudah aksi itu ${leaf.after ?: "(tidak ada)"}"
                    FeatureLogic.UndoDecision.BeforeUnknown -> conflicts +=
                        "${leaf.label}: nilai sebelum aksi tidak tercatat, " +
                        "jadi urungkan tidak punya tujuan yang pasti"
                    else -> Unit
                }
            }
            if (conflicts.isNotEmpty() && !force) {
                return@withContext UndoOutcome.Conflict(
                    entryId,
                    "Nilai sudah berubah lagi sesudah aksi ini, jadi urungkan " +
                        "tidak menimpanya diam-diam:\n" +
                        conflicts.joinToString("\n") { "• $it" } +
                        "\n\nTetap urungkan ke nilai sebelum aksi itu?",
                )
            }
            val results = mutableListOf<TweakResult>()
            var allOk = true
            suppressed {
                for (leaf in leaves.asReversed()) {
                    if (leaf.undone) {
                        results += TweakResult(
                            "Urungkan ${leaf.label}", true,
                            "Sudah diurungkan sebelumnya", info = true,
                        )
                        continue
                    }
                    if (!leaf.undoable) {
                        results += TweakResult(
                            "Urungkan ${leaf.label}", false,
                            "Tidak bisa diurungkan", info = true,
                        )
                        continue
                    }
                    if (!leaf.beforeKnown) {
                        allOk = false
                        results += TweakResult(
                            "Urungkan ${leaf.label}", false,
                            "Nilai sebelum aksi tidak tercatat — dilewati, tidak ditebak",
                        )
                        continue
                    }
                    if (!ShizukuCtl.isReady()) {
                        allOk = false
                        results += TweakResult(
                            "Urungkan ${leaf.label}", false,
                            "Tidak dijalankan — Shizuku belum siap/terputus",
                        )
                        continue
                    }
                    val result = runCatching {
                        executeUndoLeaf(context, leaf, confirmedHighRisk)
                    }.getOrElse {
                        TweakResult(
                            "Urungkan ${leaf.label}", false,
                            "Gagal tak terduga — tidak terverifikasi; rincian ada di Log",
                        )
                    }
                    results += result
                    if (result.success) {
                        JournalStore.markUndone(context, leaf.id)
                    } else {
                        allOk = false
                    }
                }
            }
            if (allOk) {
                JournalStore.markUndone(context, entry.id)
                OptStore.addLog(context, "Urungkan \"${entry.label}\" ✓")
                UndoOutcome.Done(results)
            } else {
                OptStore.addLog(
                    context,
                    "Urungkan \"${entry.label}\" SEBAGIAN: " +
                        "${results.count { it.success }}/${results.size} butir kembali",
                )
                UndoOutcome.Failed(results)
            }
        }
    }

    /** (terbaca, nilai sekarang) untuk pemeriksaan konflik. */
    private fun currentValue(context: Context, leaf: JournalEntry): Pair<Boolean, String?> =
        when (leaf.kind) {
            JournalKind.SETTING, JournalKind.LOW_POWER -> {
                val slash = leaf.target.indexOf('/')
                if (slash <= 0) {
                    false to null
                } else {
                    when (val read = Optimizer.readSetting(
                        leaf.target.substring(0, slash),
                        leaf.target.substring(slash + 1),
                    )) {
                        is Optimizer.SettingRead.Present -> true to read.value
                        Optimizer.SettingRead.Absent -> true to null
                        is Optimizer.SettingRead.Failed -> false to null
                    }
                }
            }
            JournalKind.NETPOLICY_GLOBAL ->
                Optimizer.readRestrictBackground()?.let { true to it.toString() }
                    ?: (false to null)
            JournalKind.WM_DENSITY -> {
                val read = Optimizer.readWmDensityState()
                read.readable to read.override
            }
            JournalKind.WM_SIZE -> {
                val read = Optimizer.readWmSizeState()
                read.readable to read.override
            }
            else -> AppManager.readJournalValue(context, leaf)
        }

    private suspend fun executeUndoLeaf(
        context: Context,
        leaf: JournalEntry,
        confirmedHighRisk: Boolean,
    ): TweakResult = when (leaf.kind) {
        JournalKind.SETTING -> {
            val slash = leaf.target.indexOf('/')
            if (slash <= 0) {
                TweakResult("Urungkan ${leaf.label}", false, "Target jurnal tidak sah")
            } else {
                Optimizer.undoSetting(
                    context,
                    leaf.target.substring(0, slash),
                    leaf.target.substring(slash + 1),
                    leaf.before,
                    "Urungkan ${leaf.label}",
                )
            }
        }
        JournalKind.LOW_POWER -> Optimizer.undoLowPower(context, leaf.before)
        JournalKind.NETPOLICY_GLOBAL -> Optimizer.undoNetpolicyGlobal(context, leaf.before)
        JournalKind.WM_DENSITY -> Optimizer.undoWmDensity(context, leaf.before)
        JournalKind.WM_SIZE -> Optimizer.undoWmSize(context, leaf.before)
        else -> AppManager.executeUndoLeaf(context, leaf, confirmedHighRisk)
    }
}
