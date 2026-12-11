package com.coinfolio.portfolio

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/**
 * The app's texts kept in its resources ([Texts]): said in the language the app shows, whatever the phone's; each in
 * both languages; in English as the app said it before it kept the text there ([I18n.tr] of its Russian).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TextsTest {
    @After fun russian() = I18n.use(false)

    private val app get() = RuntimeEnvironment.getApplication()

    @Config(qualifiers = "en")
    @Test
    fun anAppInRussianSaysItsTextsInRussianOnAPhoneInEnglish() {
        I18n.use(false)
        assertEquals("Закрыть", Texts.get(app, R.string.close))
    }

    @Config(qualifiers = "ru")
    @Test
    fun anAppInEnglishSaysItsTextsInEnglishOnAPhoneInRussian() {
        I18n.use(true)
        assertEquals("Close", Texts.get(app, R.string.close))
    }

    @Test fun aChangeOfTheAppsLanguageChangesItsTexts() {
        I18n.use(false)
        assertEquals("Назад", Texts.get(app, R.string.back))
        I18n.use(true)
        assertEquals("Back", Texts.get(app, R.string.back))
        I18n.use(false)
        assertEquals("Назад", Texts.get(app, R.string.back))
    }

    @Test fun everyTextIsInBothLanguages() {
        val russian = texts("values").filterValues { it.translatable }.keys
        val english = texts("values-en").keys
        assertEquals("In Russian only", emptySet<String>(), russian - english)
        assertEquals("In English only", emptySet<String>(), english - russian)
    }

    /**
     * Until the dictionary is gone, a text says in English what I18n.tr made of its Russian before it moved here: what
     * the dictionary says of it whole, or of its fragments ("Время: " of "Время: %1$s") where they made English of all
     * of it. A text said alike in both languages (not translatable, as a language's name in itself) is said as written.
     * A text its screen said in English itself ([saidByTheirScreen]) says what it said.
     */
    @Test fun aTextSaysInEnglishWhatTheDictionarySays() {
        I18n.use(true)
        val english = texts("values-en")
        val differ = texts("values").mapNotNull { (name, russian) ->
            val known = saidByTheirScreen[name] ?: I18nDictionary.EN[russian.text]
                ?: I18n.tr(russian.text)?.takeUnless { it == russian.text || cyrillic.containsMatchIn(it) }
                ?: return@mapNotNull null
            val said = if (russian.translatable) english[name]?.text else russian.text
            "$name: $said ≠ $known".takeIf { said != known }
        }
        assertTrue(differ.joinToString("\n"), differ.isEmpty())
    }

    /** A text written in quotes keeps the space it ends with, in both languages. */
    @Test fun aTextInQuotesKeepsItsSpaces() {
        I18n.use(false)
        assertEquals("Валюта: ", Texts.get(app, R.string.currency_said))
        I18n.use(true)
        assertEquals("Currency: ", Texts.get(app, R.string.currency_said))
    }

    /**
     * Texts whose English their screen said itself (I18n.t with both languages), not through the dictionary: what it
     * said. The analytics screen said « and N more» after the coins without quotes; the dictionary says « и ещё » as
     * « and ».
     */
    private val saidByTheirScreen = mapOf("no_quotes_and_more" to "No quotes: %1\$s and %2\$d more")

    private class Text(val text: String, val translatable: Boolean)

    private val cyrillic = Regex("[А-Яа-яЁё]")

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
