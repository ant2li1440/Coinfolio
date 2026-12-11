package com.coinfolio.portfolio

import android.content.Context
import android.os.LocaleList

/**
 * The language the app shows: Russian, its own (res/values), or English (res/values-en). Chosen in the app's settings,
 * or the phone's: a phone in a Russian-speaking language gets Russian, any other English. [Texts] gives the app's
 * texts in it and [Formats] writes numbers as it writes them; what the user wrote is shown as it was written.
 */
object AppLanguage {
    const val SYSTEM = "system"
    const val RU = "ru"
    const val EN = "en"

    /** Where the choice is kept: the same place since the app first spoke English. */
    private const val PREFS = "coinfolio_language_v1"

    @JvmStatic
    @Volatile
    var english: Boolean = false
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** [RU], [EN] or [SYSTEM]: the language chosen in the app, or the phone's. */
    @JvmStatic fun mode(c: Context): String = prefs(c).getString("mode", null) ?: SYSTEM

    /**
     * Called before the first screen. Phones already using the app keep Russian; a new
     * install follows the phone language (Russian-speaking locales → Russian, others → English).
     */
    @JvmStatic fun init(c: Context) {
        val p = prefs(c)
        if (!p.contains("mode")) {
            val existing = c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).all.isNotEmpty()
            p.edit().putString("mode", if (existing) RU else SYSTEM).apply()
        }
        use(resolve(c))
    }

    @JvmStatic fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mode", mode).apply()
        use(resolve(c))
    }

    private fun resolve(c: Context) = when (mode(c)) {
        EN -> true
        RU -> false
        else -> LocaleList.getDefault()[0].language !in setOf("ru", "be", "kk", "ky", "tg", "uz")
    }

    /** For tests and the visual harness. */
    @JvmStatic fun use(englishText: Boolean) {
        english = englishText
        Formats.english = englishText
    }
}
