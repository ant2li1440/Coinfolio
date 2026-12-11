package com.coinfolio.portfolio

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/**
 * The app's texts kept in its resources ([Texts]): said in the language the app shows, whatever the phone's; each in
 * both languages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TextsTest {
    @After fun russian() = AppLanguage.use(false)

    private val app get() = RuntimeEnvironment.getApplication()

    @Config(qualifiers = "en")
    @Test
    fun anAppInRussianSaysItsTextsInRussianOnAPhoneInEnglish() {
        AppLanguage.use(false)
        assertEquals("Закрыть", Texts.get(app, R.string.close))
    }

    @Config(qualifiers = "ru")
    @Test
    fun anAppInEnglishSaysItsTextsInEnglishOnAPhoneInRussian() {
        AppLanguage.use(true)
        assertEquals("Close", Texts.get(app, R.string.close))
    }

    @Test fun aChangeOfTheAppsLanguageChangesItsTexts() {
        AppLanguage.use(false)
        assertEquals("Назад", Texts.get(app, R.string.back))
        AppLanguage.use(true)
        assertEquals("Back", Texts.get(app, R.string.back))
        AppLanguage.use(false)
        assertEquals("Назад", Texts.get(app, R.string.back))
    }

    @Test fun everyTextIsInBothLanguages() {
        val russian = texts("values").filterValues { it.translatable }.keys
        val english = texts("values-en").keys
        assertEquals("In Russian only", emptySet<String>(), russian - english)
        assertEquals("In English only", emptySet<String>(), english - russian)
        assertEquals("Counts", plurals("values"), plurals("values-en"))
    }

    /** A text written in quotes keeps the space it ends with, in both languages. */
    @Test fun aTextInQuotesKeepsItsSpaces() {
        AppLanguage.use(false)
        assertEquals("Валюта: ", Texts.get(app, R.string.currency_said))
        AppLanguage.use(true)
        assertEquals("Currency: ", Texts.get(app, R.string.currency_said))
    }

    /** A count takes the form of its word that each language gives it. */
    @Test fun aCountTakesTheFormOfItsWord() {
        AppLanguage.use(false)
        val russian = listOf(1, 2, 5, 11, 21, 22, 25).map { missing(it) }
        assertEquals(listOf("1 монета.", "2 монеты.", "5 монет.", "11 монет.", "21 монета.", "22 монеты.", "25 монет."),
            russian.map { it.removePrefix("Без вчерашней цены: ") })
        AppLanguage.use(true)
        assertEquals(listOf("Without yesterday's price: 1 coin.", "Without yesterday's price: 2 coins."),
            listOf(missing(1), missing(2)))
    }

    /** Purchases counted as the purchases' page counts them. */
    @Test fun purchasesAreCountedInEachLanguage() {
        AppLanguage.use(false)
        assertEquals(listOf("0 покупок", "1 покупка", "3 покупки", "7 покупок", "127 покупок"),
            listOf(0, 1, 3, 7, 127).map { purchases(it) })
        AppLanguage.use(true)
        assertEquals(listOf("0 purchases", "1 purchase", "3 purchases"), listOf(0, 1, 3).map { purchases(it) })
    }

    private fun purchases(count: Int) = Texts.plural(app, R.plurals.purchases_count, count, count)

    /** Other assets counted as their row on the home page counts them. */
    @Test fun otherAssetsAreCountedInEachLanguage() {
        AppLanguage.use(false)
        assertEquals(listOf("1 актив", "2 актива", "5 активов", "21 актив"), listOf(1, 2, 5, 21).map { assets(it) })
        AppLanguage.use(true)
        assertEquals(listOf("1 asset", "2 assets"), listOf(1, 2).map { assets(it) })
    }

    private fun assets(count: Int) = Texts.plural(app, R.plurals.assets_count, count, count)

    private fun missing(count: Int) = Texts.plural(app, R.plurals.coins_without_yesterday_price, count, count)

    private class Text(val text: String, val translatable: Boolean)

    /** The names of the counted texts (plurals) of res/[folder]/strings.xml. */
    private fun plurals(folder: String): Set<String> {
        val file = File("src/main/res/$folder/strings.xml")
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("plurals")
        return (0 until all.length).map { (all.item(it) as Element).getAttribute("name") }.toSet()
    }

    /**
     * The texts of res/[folder]/strings.xml by name, as the app says them: apostrophes, quotes and line breaks
     * unescaped, a text in quotes (kept whole with its spaces, "Валюта: ") without them.
     */
    private fun texts(folder: String): Map<String, Text> {
        val file = File("src/main/res/$folder/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = document.getElementsByTagName("string")
        return (0 until strings.length).map { strings.item(it) as Element }.associate {
            val written = it.textContent
            val whole = if (written.length > 1 && written.startsWith('"') && written.endsWith('"')) {
                written.substring(1, written.length - 1)
            } else {
                written
            }
            val text = whole.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
            it.getAttribute("name") to Text(text, it.getAttribute("translatable") != "false")
        }
    }
}
