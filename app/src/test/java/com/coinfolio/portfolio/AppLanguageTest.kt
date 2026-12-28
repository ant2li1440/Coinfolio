package com.coinfolio.portfolio

import android.content.Context
import android.view.View
import com.coinfolio.portfolio.ui.kit.nameCapitals
import org.junit.After
import org.junit.Assert.assertEquals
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
        assertEquals(Language.EN, AppLanguage.current)
    }

    @Config(qualifiers = "ru")
    @Test
    fun aNewInstallOnAPhoneInRussianIsInRussian() {
        firstStart(used = false)
        assertEquals(AppLanguage.SYSTEM, AppLanguage.mode(app))
        assertEquals(Language.RU, AppLanguage.current)
    }

    @Config(qualifiers = "en")
    @Test
    fun aPhoneThatUsedTheAppBeforeKeepsRussian() {
        firstStart(used = true)
        assertEquals(Language.RU.code, AppLanguage.mode(app))
        assertEquals(Language.RU, AppLanguage.current)
    }

    @Test fun theChoiceIsKeptWhereItWasKept() {
        AppLanguage.setMode(app, Language.EN.code)
        assertEquals("en", app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null))
        assertEquals(Language.EN, AppLanguage.current)
        AppLanguage.setMode(app, Language.RU.code)
        assertEquals("ru", app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null))
        assertEquals(Language.RU, AppLanguage.current)
    }

    /** The first of the phone's languages the app speaks; Russian where it is commonly read; English otherwise. */
    @Test fun aNewInstallSpeaksThePhonesLanguage() {
        for (language in Language.entries) assertEquals(language, Language.ofPhone(listOf(language.code, "en")))
        assertEquals("Hebrew by its old name", Language.HE, Language.ofPhone(listOf("iw")))
        assertEquals("Kazakh", Language.RU, Language.ofPhone(listOf("kk", "en")))
        assertEquals("Italian, then French", Language.FR, Language.ofPhone(listOf("it", "fr", "en")))
        assertEquals("Italian only", Language.EN, Language.ofPhone(listOf("it")))
    }

    @Config(qualifiers = "iw")
    @Test
    fun aPhoneInHebrewIsAnsweredInHebrewFromRightToLeft() {
        firstStart(used = false)
        assertEquals(Language.HE, AppLanguage.current)
        assertEquals(View.LAYOUT_DIRECTION_RTL, AppLanguage.direction())
        assertEquals("סגירה", Texts.get(app, R.string.close))
    }

    /** A choice of a later version, or a damaged one, is no choice. */
    @Test fun anUnknownChoiceIsThePhonesLanguage() {
        AppLanguage.setMode(app, "xx")
        assertEquals(Language.EN, AppLanguage.current)
    }

    @Test fun eachLanguageWritesNumbersItsWay() {
        fun said(language: Language): List<String> {
            AppLanguage.use(language)
            return listOf(Formats.money(-1234567.891), Formats.signedPercent(12.5), Formats.quantity(1234.5))
        }
        val spaced = listOf("−$1\u202F234\u202F567,89", "+12,50%", "1\u202F234,5")
        val points = "−$1.234.567,89"
        assertEquals(spaced, said(Language.RU))
        assertEquals(spaced, said(Language.UK))
        assertEquals(listOf("−$1\u202F234\u202F567,89", "+12,50\u202F%", "1\u202F234,5"), said(Language.FR))
        assertEquals(listOf(points, "+12,50\u202F%", "1.234,5"), said(Language.DE))
        assertEquals(listOf(points, "+12,50\u202F%", "1.234,5"), said(Language.ES))
        assertEquals(listOf(points, "+12,50%", "1.234,5"), said(Language.PT))
        assertEquals(listOf(points, "+\u2060%12,50", "1.234,5"), said(Language.TR))
        for (language in listOf(Language.EN, Language.ZH, Language.JA, Language.KO)) {
            assertEquals(listOf("−$1,234,567.89", "+12.50%", "1,234.5"), said(language))
        }
        assertEquals("Lakhs", listOf("−$12,34,567.89", "+12.50%", "1,234.5"), said(Language.HI))
        assertEquals("1,00,000", Formats.quantity(100_000.0))
        assertEquals("99,999", Formats.quantity(99_999.0))
    }

    /** From right to left an amount stands apart, so that its sign and currency stay where they are written. */
    @Test fun fromRightToLeftAnAmountIsKeptInOnePiece() {
        for (language in listOf(Language.AR, Language.HE)) {
            AppLanguage.use(language)
            assertEquals("\u2066−$1,234.50\u2069", Formats.money(-1234.5))
            assertEquals("\u2066+12.50%\u2069", Formats.signedPercent(12.5))
            assertEquals("\u2066+$5.00\u2069", Formats.signedMoney(5.0))
            assertEquals("\u2066+0.5\u2069", Formats.signedQuantity(0.5))
            assertEquals("\u2066−0.5\u2069", Formats.signedQuantity(-0.5))
        }
    }

    /** The marks of the return chart's axis: with the language's own decimal mark and sign of percent. */
    @Test fun theAxisInPercentIsWrittenAsTheLanguageWritesIt() {
        fun marks(language: Language): List<String> {
            AppLanguage.use(language)
            return listOf(-2.5, 0.0, 2.5).map { Formats.percentMark(it, 2.5) }
        }
        assertEquals(listOf("−2.5%", "0.0%", "+2.5%"), marks(Language.EN))
        assertEquals(listOf("−2,5%", "0,0%", "+2,5%"), marks(Language.RU))
        assertEquals(listOf("−2,5\u202F%", "0,0\u202F%", "+2,5\u202F%"), marks(Language.DE))
    }

    /** A coin's or a network's name in capitals is the same in Turkish, whose own words have a dotted capital «İ». */
    @Test fun aNameInCapitalsIsNoTurkishWord() {
        AppLanguage.use(Language.TR)
        assertEquals("BITCOIN", nameCapitals("Bitcoin"))
        assertEquals("BITCOIN · 3 GİRİŞ", nameCapitals("Bitcoin · 3 giriş"))
        AppLanguage.use(Language.RU)
        assertEquals("BITCOIN · СЧЁТ", nameCapitals("Bitcoin · счёт"))
    }

    @Test fun eachLanguageListsNamesAndEndsSentencesItsWay() {
        fun said(language: Language): String {
            AppLanguage.use(language)
            return Texts.sentence(listOf("BTC", "ETH").listed())
        }
        assertEquals("BTC, ETH.", said(Language.EN))
        assertEquals("BTC、ETH。", said(Language.JA))
        assertEquals("BTC、ETH。", said(Language.ZH))
        assertEquals("BTC، ETH.", said(Language.AR))
        assertEquals("BTC, ETH।", said(Language.HI))
    }

    private companion object {
        /** Where the language chosen in the app has been kept since it first spoke English. */
        const val PREFS = "coinfolio_language_v1"
    }
}
