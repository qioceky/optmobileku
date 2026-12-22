package id.optmobileku

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Bahasa aplikasi (v1.0.0): ikuti sistem secara default, atau pilihan
 * eksplisit Indonesia/English yang persisten. Tanpa AppCompat:
 * konteks dibungkus locale terpilih di attachBaseContext activity,
 * tile, dan penerima restart; ganti bahasa cukup recreate() activity
 * (tanpa reinstall, tanpa restart proses).
 *
 * Semua teks pengguna tinggal di res/values (Inggris, default dunia)
 * dan res/values-in (Indonesia). [L10n.s] adalah pintu tunggalnya agar
 * pesan core/data (TweakResult, error cadangan, alasan tier, jurnal)
 * ikut bahasa aktif sama seperti UI Compose — stringResource hanya
 * sah di dalam @Composable, sedangkan pesan hasil dibuat di lapisan
 * core. Log lama yang sudah tertulis tidak diterjemahkan ulang;
 * dinyatakan di tab Log.
 */
enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    INDONESIAN("in"),
    ENGLISH("en"),
    ;

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

object LanguagePref {
    private const val PREFS = "optmobileku_language"
    private const val KEY = "language"

    fun get(context: Context): AppLanguage =
        AppLanguage.fromCode(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null),
        )

    fun set(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, language.code).apply()
    }

    /**
     * Konteks dengan locale pilihan user. SYSTEM mengembalikan konteks
     * apa adanya (bahasa sistem, fallback Inggris dari values/).
     */
    fun wrap(context: Context): Context {
        val language = get(context)
        if (language == AppLanguage.SYSTEM) return context
        val locale = Locale.forLanguageTag(
            if (language == AppLanguage.INDONESIAN) "in" else "en",
        )
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return context.createConfigurationContext(config)
    }
}

object L10n {
    @Volatile
    private var appContext: Context? = null

    /** Panggil dari Application/activity/tile/receiver sebelum teks dibaca. */
    fun init(context: Context) {
        appContext = LanguagePref.wrap(context.applicationContext)
    }

    /**
     * Cadangan hanya untuk unit test JVM (tanpa Context Android):
     * tes memasang peta resId -> teks agar label logika murni tetap
     * bisa diassert. Di aplikasi nyata konteks selalu terpasang dari
     * Application sebelum teks apa pun dibaca.
     */
    @Volatile
    var fallbackProvider: ((Int, Array<out Any?>) -> String)? = null

    fun s(@StringRes res: Int, vararg args: Any?): String {
        val ctx = appContext
            ?: return fallbackProvider?.invoke(res, args) ?: ""
        if (args.isEmpty()) return ctx.getString(res)
        // Format string rusak tidak boleh menjatuhkan aplikasi:
        // tampilkan teks mentahnya daripada crash.
        return runCatching { ctx.getString(res, *args) }
            .getOrElse { ctx.getString(res) }
    }

    fun plural(@PluralsRes res: Int, count: Int, vararg args: Any?): String {
        val ctx = appContext
            ?: return fallbackProvider?.invoke(res, args) ?: ""
        return ctx.resources.getQuantityString(res, count, *args)
    }

    /** Locale aktif untuk format tanggal/angka yang tampil ke pengguna. */
    fun locale(): Locale =
        appContext?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
}
