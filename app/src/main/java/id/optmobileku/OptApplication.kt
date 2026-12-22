package id.optmobileku

import android.app.Application
import id.optmobileku.data.CrashLogger
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl

class OptApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Bahasa aktif (sistem/pilihan user) untuk semua teks pengguna,
        // termasuk pesan core dan notifikasi restart.
        L10n.init(this)
        // Migrasi v0.9.1: tema tunggal Kuning Dirapikan. Pilihan tema
        // lama (termasuk yang dulu memilih tema lain) dibersihkan agar
        // tidak ada sisa preferensi yang membingungkan; tampilan selalu
        // kuning dan tidak bergantung berkas ini lagi.
        runCatching {
            getSharedPreferences("optmobileku_theme", MODE_PRIVATE)
                .edit().clear().apply()
        }
        // Berkas cache sensitif (pending cadangan/log, ekspor log
        // bagikan) tidak boleh tertinggal tanpa batas: yang lebih tua
        // dari satu jam dihapus saat aplikasi dibuka. Ambang umur
        // menjaga berkas yang masih dipakai pemilih berkas/chooser
        // yang sedang berjalan saat proses dibuat ulang.
        runCatching {
            val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
            listOf("backup-pending.json", "log-pending.txt").forEach { name ->
                val f = java.io.File(cacheDir, name)
                if (f.exists() && f.lastModified() < cutoff) f.delete()
            }
            java.io.File(cacheDir, "exports").listFiles()?.forEach { f ->
                if (f.lastModified() < cutoff) f.delete()
            }
        }
        CrashLogger.install(this)
        // Listener binder Shizuku: kematian service terdeteksi dan
        // bind ulang proaktif saat Shizuku hidup lagi (tanpa restart app).
        ShizukuCtl.diagLogger = { msg -> OptStore.addLog(applicationContext, "Shizuku: $msg") }
        ShizukuCtl.init(this)
        // Log eksekusi rinci (v0.3.2): setiap perintah shell yang dijalankan
        // aplikasi dicatat perintah + kode exit + outputnya ke tab Log,
        // supaya error terlihat apa adanya, bukan cuma ringkasan.
        val appContext = applicationContext
        ShizukuCtl.execLogger = { cmd, exitCode, output, durationMs ->
            OptStore.addExecLog(appContext, cmd, exitCode, output, durationMs)
        }
    }
}
