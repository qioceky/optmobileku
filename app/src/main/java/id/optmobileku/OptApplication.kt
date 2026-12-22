package id.optmobileku

import android.app.Application
import id.optmobileku.data.CrashLogger
import id.optmobileku.data.OptStore
import id.optmobileku.shizuku.ShizukuCtl

class OptApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Migrasi v0.9.1: tema tunggal Kuning Dirapikan. Pilihan tema
        // lama (termasuk yang dulu memilih tema lain) dibersihkan agar
        // tidak ada sisa preferensi yang membingungkan; tampilan selalu
        // kuning dan tidak bergantung berkas ini lagi.
        runCatching {
            getSharedPreferences("optmobileku_theme", MODE_PRIVATE)
                .edit().clear().apply()
        }
        CrashLogger.install(this)
        // Listener binder Shizuku: kematian service terdeteksi dan
        // bind ulang proaktif saat Shizuku hidup lagi (tanpa restart app).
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
