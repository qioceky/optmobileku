package id.optmobileku.data

import android.content.Context

/** Tema tampilan yang bisa dipilih pengguna di Pengaturan. */
enum class AppTheme {
    TERANG_ELEGAN,
    GELAP_PREMIUM,
    KUNING_DIRAPIKAN,
}

/**
 * Pilihan tema persisten. Berkas preferensi terpisah dari data
 * snapshot/log agar urusan tampilan tidak pernah menyentuh fondasi
 * Pulihkan Semua. Default Kuning Dirapikan: identitas yang dikenal
 * pengguna lama, versi rapi.
 */
object ThemeStore {
    private const val PREFS = "optmobileku_theme"
    private const val KEY_THEME = "app_theme"

    fun get(context: Context): AppTheme {
        val name = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_THEME, null)
        }.getOrNull()
        return AppTheme.entries.firstOrNull { it.name == name }
            ?: AppTheme.KUNING_DIRAPIKAN
    }

    fun set(context: Context, theme: AppTheme) {
        // commit(): pilihan harus bertahan walau proses mati sesaat
        // sesudah ketukan; ini aksi UI singkat, bukan jalur panas.
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_THEME, theme.name).commit()
        }
    }
}
