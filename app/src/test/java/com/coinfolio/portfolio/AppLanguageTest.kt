package com.coinfolio.portfolio

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The language the app shows ([AppLanguage]): kept where the app has kept it since it first spoke English, the phone's
 * for a new install, Russian for a phone that already used the app; numbers written as that language writes them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppLanguageTest {
    @After fun russian() = AppLanguage.use(false)

    private val app get() = RuntimeEnvironment.getApplication()

    /** The phone as the app finds it on its first start: no language chosen yet, and [used] or not before. */
    private fun firstStart(used: Boolean) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        val before = app.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit().clear()
        if (used) before.putString("theme", "dark")
        before.commit()
        AppLanguage.init(app)
    }

    @Test fun numbersAreWrittenAsTheAppsLanguageWritesThem() {
        AppLanguage.use(false)
        assertEquals("$12\u202F835,50", Formats.money(12835.5))
        AppLanguage.use(true)
        assertEquals("$12,835.50", Formats.money(12835.5))
        assertEquals("+4.23%", Formats.signedPercent(4.23))
        assertEquals("1,234.5", Formats.quantity(1234.5))
    }

    @Config(qualifiers = "en")
    @Test
    fun aNewInstallOnAPhoneInEnglishIsInEnglish() {
        firstStart(used = false)
        assertEquals(AppLanguage.SYSTEM, AppLanguage.mode(app))
        assertTrue(AppLanguage.english)
    }

    @Config(qualifiers = "ru")
    @Test
    fun aNewInstallOnAPhoneInRussianIsInRussian() {
        firstStart(used = false)
        assertEquals(AppLanguage.SYSTEM, AppLanguage.mode(app))
        assertFalse(AppLanguage.english)
    }

    @Config(qualifiers = "en")
    @Test
    fun aPhoneThatUsedTheAppBeforeKeepsRussian() {
        firstStart(used = true)
        assertEquals(AppLanguage.RU, AppLanguage.mode(app))
        assertFalse(AppLanguage.english)
    }

    @Test fun theChoiceIsKeptWhereItWasKept() {
        AppLanguage.setMode(app, AppLanguage.EN)
        assertEquals("en", app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null))
        assertTrue(AppLanguage.english)
        AppLanguage.setMode(app, AppLanguage.RU)
        assertEquals("ru", app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null))
        assertFalse(AppLanguage.english)
    }

    private companion object {
        /** Where the language chosen in the app has been kept since it first spoke English. */
        const val PREFS = "coinfolio_language_v1"
    }
}
