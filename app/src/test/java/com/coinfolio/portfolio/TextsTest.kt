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
     * Until the dictionary is gone, a text it knows says in English what it says (as I18n.tr said it before); a text
     * said alike in both languages (not translatable, as a language's name in itself) is said as it is written.
     */
    @Test fun aTextSaysInEnglishWhatTheDictionarySays() {
        val english = texts("values-en")
        val differ = texts("values").mapNotNull { (name, russian) ->
            val known = I18nDictionary.EN[russian.text] ?: return@mapNotNull null
            val said = if (russian.translatable) english[name]?.text else russian.text
            "$name: $said ≠ $known".takeIf { said != known }
        }
        assertTrue(differ.joinToString("\n"), differ.isEmpty())
    }

    private class Text(val text: String, val translatable: Boolean)

    /** The texts of res/[folder]/strings.xml by name, as written there (apostrophes and quotes unescaped). */
    private fun texts(folder: String): Map<String, Text> {
        val file = File("src/main/res/$folder/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = document.getElementsByTagName("string")
        return (0 until strings.length).map { strings.item(it) as Element }.associate {
            val text = it.textContent.replace("\\'", "'").replace("\\\"", "\"")
            it.getAttribute("name") to Text(text, it.getAttribute("translatable") != "false")
        }
    }
}
