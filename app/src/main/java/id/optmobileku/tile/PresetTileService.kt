package id.optmobileku.tile

import id.optmobileku.L10n
import id.optmobileku.R

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import id.optmobileku.MainActivity
import id.optmobileku.core.Optimizer
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tile Quick Settings (v0.5): ketuk tile untuk MEMUTAR preset
 * Hemat → Seimbang → Performa → Hemat…
 *
 * Jujur soal batas: tile hanya bisa menerapkan preset bila Shizuku
 * sedang jalan dan izinnya ada. Bila belum siap (atau belum ter-bind),
 * ketukan membuka aplikasi utama supaya user menyambungkan Shizuku
 * dulu — tile tidak pura-pura berhasil: subtitle-nya menampilkan
 * preset yang BENAR-BENAR tersimpan (OptStore).
 *
 * Ketukan ganda dijaga flag in-flight (satu siklus dalam satu waktu)
 * dan penerapan preset diserialisasi terhadap UI lewat
 * ShizukuCtl.serialized di Optimizer.
 *
 * Tambahkan tile lewat editor panel Quick Settings HP (ikon pensil →
 * cari "Preset" / Opt Mobileku).
 */
class PresetTileService : TileService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun attachBaseContext(newBase: android.content.Context) {
        val wrapped = id.optmobileku.LanguagePref.wrap(newBase)
        L10n.init(wrapped)
        super.attachBaseContext(wrapped)
    }

    override fun onStartListening() {
        super.onStartListening()
        L10n.init(applicationContext)
        refreshTile()
    }

    override fun onDestroy() {
        // Scope preset adalah scope PROSES (companion), sengaja TIDAK
        // dibatalkan di sini: sistem menghancurkan service di tengah
        // preset tidak boleh meninggalkan sebagian setting berubah
        // dengan label preset tidak konsisten. Preset diselesaikan
        // sampai tuntas; refreshTile sesudahnya aman (qsTile bisa null).
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        // Layar terkunci: preset tidak diputar dari tile. Ketukan
        // membuka aplikasi (sistem meminta buka kunci dulu), jadi
        // orang lain yang memegang HP terkunci tidak bisa mengubah
        // preset berulang-ulang.
        if (isLocked) {
            OptStore.addLog(
                applicationContext,
                L10n.s(R.string.tile_tile_ketukan_saat_layar_39c337),
            )
            openApp()
            return
        }
        if (!inFlight.compareAndSet(false, true)) return // ketukan ganda: abaikan
        val ctx = applicationContext
        when (ShizukuCtl.state(ctx)) {
            ShizukuCtl.State.READY -> cyclePreset()
            ShizukuCtl.State.NOT_BOUND -> ShizukuCtl.ensureBound(ctx) { ok, _ ->
                if (ok) {
                    cyclePreset()
                } else {
                    inFlight.set(false)
                    openApp()
                }
            }
            else -> {
                inFlight.set(false)
                openApp() // NOT_INSTALLED / NOT_RUNNING / DENIED: perlu layar aplikasi
            }
        }
    }

    private fun cyclePreset() {
        val ctx = applicationContext
        // Siklus membaca KODE preset tersimpan, bukan teks label:
        // flag sebagian tetap dihitung preset yang terakhir dicoba,
        // agar siklus lanjut dari sana, bukan melompat ke Hemat —
        // dan ganti bahasa tidak mengubah siklus.
        val (storedState, _) = OptStore.getPresetState(ctx)
        val current = Optimizer.Preset.entries.firstOrNull { it.state == storedState }
        val next = when (current) {
            Optimizer.Preset.HEMAT -> Optimizer.Preset.SEIMBANG
            Optimizer.Preset.SEIMBANG -> Optimizer.Preset.PERFORMA
            Optimizer.Preset.PERFORMA -> Optimizer.Preset.HEMAT
            null -> Optimizer.Preset.HEMAT // "Belum ada"/"Kustom" → mulai dari Hemat
        }
        refreshTile()
        scope.launch {
            try {
                val results = runCatching { Optimizer.applyPreset(ctx, next) }.getOrNull()
                if (results == null || results.any { !it.success }) {
                    OptStore.addLog(
                        ctx,
                        L10n.s(R.string.tile_tile_preset_9968e4, next.label, if (results == null) {
                                L10n.s(R.string.misc_gagal_error_tak_terduga_29468c)
                            } else {
                                L10n.s(R.string.misc_sebagian_89bb35, results.count { it.success }, results.size)
                            }),
                    )
                }
            } finally {
                inFlight.set(false)
                refreshTile()
            }
        }
    }

    private fun refreshTile() {
        // updateTile dari thread mana pun diarahkan ke main thread.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { refreshTile() }
            return
        }
        val tile = runCatching { qsTile }.getOrNull() ?: return
        val ctx = applicationContext
        val ready = ShizukuCtl.state(ctx) == ShizukuCtl.State.READY
        tile.label = L10n.s(R.string.tile_preset_opt_mobileku_107dbe)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                inFlight.get() -> L10n.s(R.string.tile_applying)
                ready -> OptStore.getPreset(ctx)
                else -> L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2)
            }
        }
        tile.state = if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.stateDescription = if (ready) {
                L10n.s(R.string.tile_state_description_v130)
            } else {
                L10n.s(R.string.appmgr_shizuku_belum_siap_ccdab2)
            }
        }
        tile.updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        // Scope + flag proses: hidup melewati siklus service tile.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inFlight = AtomicBoolean(false)

        /** Minta sistem menyegarkan tile (dipanggil UI sesudah preset berubah). */
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, PresetTileService::class.java))
            }
        }
    }
}
