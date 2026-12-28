package com.coinfolio.portfolio

import android.content.Context
import android.os.LocaleList
import android.view.View
import android.view.Window

/**
 * The language the app shows, one of [Language]: chosen in the app's settings, or the phone's. [Texts] gives the app's
 * texts in it, [Formats] writes numbers as it writes them, and a window runs the way it is written ([direct]); what
 * the user wrote is shown as it was written.
 */
object AppLanguage {
    const val SYSTEM = "system"

    /** Where the choice is kept: the same place since the app first spoke English. */
    private const val PREFS = "coinfolio_language_v1"

    @JvmStatic
    @Volatile
    var current: Language = Language.RU
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The code of the language chosen in the app, or [SYSTEM]. */
    @JvmStatic fun mode(c: Context): String = prefs(c).getString("mode", null) ?: SYSTEM

    /** Called before the first screen. Phones already using the app keep Russian; a new install follows the phone. */
    @JvmStatic fun init(c: Context) {
        val p = prefs(c)
        if (!p.contains("mode")) {
            val existing = c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).all.isNotEmpty()
            p.edit().putString("mode", if (existing) Language.RU.code else SYSTEM).apply()
        }
        use(resolve(c))
    }

    @JvmStatic fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mode", mode).apply()
        use(resolve(c))
    }

    private fun resolve(c: Context): Language = Language.of(mode(c)) ?: LocaleList.getDefault().let { spoken ->
        Language.ofPhone((0 until spoken.size()).map { spoken[it].language })
    }

    @JvmStatic fun use(language: Language) {
        current = language
        Formats.numbers = language.numbers
    }

    /** For tests and the visual harness: English or Russian. */
    @JvmStatic fun use(english: Boolean) = use(if (english) Language.EN else Language.RU)

    /** Turns [window] the way the app's language is written, whatever way the phone's is. */
    @JvmStatic fun direct(window: Window) {
        window.decorView.layoutDirection = direction()
    }

    /** The way the app's language is written, as a View says it. */
    fun direction(): Int = if (current.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
}
