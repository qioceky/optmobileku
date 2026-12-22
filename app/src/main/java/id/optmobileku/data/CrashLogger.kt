package id.optmobileku.data

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Penangkap crash lokal: menyimpan stack trace terakhir agar bisa
 * disalin user. Isi dibatasi ukurannya dan pola rahasia tersamar saat
 * menulis (pesan exception bisa memuat nilai perintah); pemasangan
 * idempoten agar handler tidak memanggil dirinya sendiri.
 */
object CrashLogger {

    private const val FILE_NAME = "last_crash.txt"
    private const val MAX_CHARS = 64 * 1024
    private val installed = AtomicBoolean(false)
    private var defaultHandler: Thread.UncaughtExceptionHandler? = null

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val text = OptStore.redactSecrets(
                    L10n.s(R.string.crash_opt_mobileku_crash_thread_0fe3c9, time, thread.name, sw),
                )
                File(appContext.filesDir, FILE_NAME).writeText(
                    if (text.length > MAX_CHARS) {
                        text.take(MAX_CHARS) + L10n.s(R.string.crash_log_crash_dipotong_di_333409)
                    } else {
                        text
                    },
                )
            } catch (_: Exception) {
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    /** Ada log crash tersimpan? Cek keberadaan saja, tanpa membaca isi. */
    fun exists(context: Context): Boolean {
        val f = File(context.filesDir, FILE_NAME)
        return f.exists() && f.length() > 0L
    }

    fun read(context: Context): String? {
        val f = File(context.filesDir, FILE_NAME)
        if (!f.exists()) return null
        return runCatching {
            f.inputStream().bufferedReader().use { reader ->
                val buf = CharArray(MAX_CHARS)
                val n = reader.read(buf)
                if (n <= 0) "" else String(buf, 0, n)
            }
        }.getOrNull()
    }

    fun clear(context: Context) {
        try { File(context.filesDir, FILE_NAME).delete() } catch (_: Exception) {}
    }
}
