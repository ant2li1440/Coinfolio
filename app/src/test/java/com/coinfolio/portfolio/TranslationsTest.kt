package com.coinfolio.portfolio

import java.io.File
import java.time.LocalDateTime
import java.util.Locale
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
 * The texts in the app's fourteen languages: each language has every text, with the same places for what is put in it
 * and the forms its counts need; none was left in Russian; its dates can be written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TranslationsTest {
    @After fun russian() = AppLanguage.use(false)

    private val app get() = RuntimeEnvironment.getApplication()
    private val english = Said("values-en")
    private val others = Language.entries - Language.RU - Language.EN

    @Test fun everyLanguageHasEveryText() {
        for (language in others) {
            val said = Said(language)
            assertEquals("$language", english.texts.keys, said.texts.keys)
            assertEquals("$language, counts", english.counts.keys, said.counts.keys)
            assertEquals("$language, lists", english.lists, said.lists)
        }
    }

    @Test fun aTranslationKeepsThePlacesOfTheText() {
        val wrong = others.flatMap { language ->
            val said = Said(language)
            said.texts.filter { (name, text) -> places(text) != places(english.texts.getValue(name)) }
                .map { "$language ${it.key}: ${it.value}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** A sign of percent is written twice where something is put in the text: alone it would stop the app. */
    @Test fun everyTextTakesWhatIsPutInIt() {
        val wrong = Language.entries.flatMap { language ->
            val said = Said(language)
            (said.texts.values + said.counts.values.flatMap { it.values }).filterNot(::takes).map { "$language: $it" }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun aCountHasTheFormsOfItsLanguage() {
        for (language in others) {
            val forms = FORMS.getValue(language)
            for ((name, said) in Said(language).counts) {
                assertEquals("$language $name", forms, said.keys)
                val whole = places(english.counts.getValue(name).getValue("other"))
                // «Один день», «يومان»: a form of one count may leave the number out.
                val wrong = said.filter { (form, text) ->
                    val all = places(text)
                    all != whole && !(form in ONE_COUNT && all == whole - "%1${'$'}d")
                }
                assertEquals("$language $name", emptyMap<String, String>(), wrong)
            }
        }
    }

    @Test fun noTextIsLeftInRussian() {
        val wrong = (others - Language.UK).flatMap { language ->
            Said(language).all.filter { CYRILLIC.containsMatchIn(it) }.map { "$language: $it" }
        }
        assertEquals(emptyList<String>(), wrong)
        val strange = Said(Language.UK).all.filter(NOT_UKRAINIAN::containsMatchIn)
        assertEquals("Letters Ukrainian has not", emptyList<String>(), strange)
    }

    /** The app finds the texts of each language, and the language itself writes its dates. */
    @Test fun eachLanguageSaysItsOwnTexts() {
        val moment = LocalDateTime.of(2026, 5, 3, 9, 5)
        val dates = listOf(R.string.date_long, R.string.date_month_year, R.string.date_day, R.string.date_day_time)
        val said = Language.entries.associateWith { language ->
            AppLanguage.use(language)
            assertEquals("$language", 12, Texts.get(app, R.string.months_full).split('|').size)
            assertEquals("$language", 12, Texts.get(app, R.string.months_short).split('|').size)
            for (id in listOf(R.string.date_weekday, R.string.date_chart_day, R.string.date_utc_time)) {
                Texts.dates(app, id).format(moment)
            }
            listOf(Texts.get(app, R.string.close)) + dates.map { Texts.dates(app, it).format(moment) }
        }
        assertEquals(SAID, said)
    }

    /** The texts of res/[folder]/strings.xml by name: single ones, counted ones by their forms, and lists. */
    private class Said(folder: String) {
        constructor(language: Language) : this(FOLDERS[language] ?: "values-${language.code}")

        private val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$folder/strings.xml")).documentElement

        val texts = named("string").associate { it.getAttribute("name") to it.textContent }
        val counts = named("plurals").associate { of ->
            of.getAttribute("name") to of.items().associate { it.getAttribute("quantity") to it.textContent }
        }
        val lists = named("string-array").associate { it.getAttribute("name") to it.items().size }
        val all get() = texts.values + counts.values.flatMap { it.values } +
            named("string-array").flatMap { list -> list.items().map { it.textContent } }

        private fun named(tag: String): List<Element> = root.getElementsByTagName(tag).let { found ->
            (0 until found.length).map { found.item(it) as Element }.filter { it.parentNode === root }
        }

        private fun Element.items(): List<Element> =
            getElementsByTagName("item").let { found -> (0 until found.length).map { found.item(it) as Element } }

        companion object {
            fun get(context: android.content.Context, id: Int) = com.coinfolio.portfolio.Texts.get(context, id)
            fun dates(context: android.content.Context, id: Int) = com.coinfolio.portfolio.Texts.dates(context, id)
        }
    }

    private companion object {
        /** The folders not named by the language's code: Russian is the app's own, Hebrew has its old code. */
        val FOLDERS = mapOf(Language.RU to "values", Language.HE to "values-iw")
        val CYRILLIC = Regex("[А-Яа-яЁёІіЇїЄєҐґ]")
        val PLACE = Regex("%(?:\\d+\\\$)?[sd]|%%")
        val NUMBERED = Regex("%(\\d+)\\\$([sd])")
        val IN_ORDER = Regex("%([sd])")
        val ONE_COUNT = setOf("zero", "one", "two")

        /** Whether [text] can be written with something in each of its places; one without places is said as it is. */
        fun takes(text: String): Boolean {
            val counted = NUMBERED.findAll(text).associate { it.groupValues[1].toInt() to it.groupValues[2] }
            val inOrder = IN_ORDER.findAll(text).mapIndexed { i, found -> i + 1 to found.groupValues[1] }.toMap()
            val places = counted + inOrder
            val given = Array<Any>(places.keys.maxOrNull() ?: 0) { if (places[it + 1] == "d") 1 else "a" }
            return given.isEmpty() || runCatching { String.format(Locale.ROOT, text, *given) }.isSuccess
        }

        /** The places of [text] for what is put in it, in whatever order the language puts them. */
        fun places(text: String): List<String> = PLACE.findAll(text).map { it.value }.sorted().toList()

        private val ONE = setOf("one", "other")
        private val MANY = setOf("one", "many", "other")
        private val SAME = setOf("other")

        /** The forms of a counted text, as the Unicode data name them. */
        val FORMS = mapOf(
            Language.DE to ONE, Language.TR to ONE, Language.HI to ONE,
            Language.ES to MANY, Language.FR to MANY, Language.PT to MANY,
            Language.UK to setOf("one", "few", "many", "other"),
            Language.AR to setOf("zero", "one", "two", "few", "many", "other"),
            Language.HE to setOf("one", "two", "other"),
            Language.ZH to SAME, Language.JA to SAME, Language.KO to SAME,
        )

        val NOT_UKRAINIAN = Regex("[ыэъёЫЭЪЁ]")

        val SAID = mapOf(
            Language.EN to listOf("Close", "3 May 2026", "May 2026", "3 May 2026", "3 May 09:05"),
            Language.RU to listOf("Закрыть", "3 мая 2026", "май 2026", "03.05.2026", "03.05 09:05"),
            Language.DE to listOf("Schließen", "3. Mai 2026", "Mai 2026", "03.05.2026", "03.05. 09:05"),
            Language.ES to listOf("Cerrar", "3 de mayo de 2026", "mayo de 2026", "03/05/2026", "03/05 09:05"),
            Language.FR to listOf("Fermer", "3 mai 2026", "mai 2026", "03/05/2026", "03/05 09:05"),
            Language.PT to listOf("Fechar", "3 de maio de 2026", "maio de 2026", "03/05/2026", "03/05 09:05"),
            Language.TR to listOf("Kapat", "3 Mayıs 2026", "Mayıs 2026", "03.05.2026", "03.05 09:05"),
            Language.UK to listOf("Закрити", "3 травня 2026", "травень 2026", "03.05.2026", "03.05 09:05"),
            Language.AR to listOf("إغلاق", "3 مايو 2026", "مايو 2026", "03/05/2026", "03/05 09:05"),
            Language.HE to listOf("סגירה", "3 במאי 2026", "מאי 2026", "03.05.2026", "03.05 09:05"),
            Language.HI to listOf("बंद करें", "3 मई 2026", "मई 2026", "03/05/2026", "03/05 09:05"),
            Language.ZH to listOf("关闭", "2026年5月3日", "2026年5月", "2026/05/03", "05/03 09:05"),
            Language.JA to listOf("閉じる", "2026年5月3日", "2026年5月", "2026/05/03", "05/03 09:05"),
            Language.KO to listOf("닫기", "2026년 5월 3일", "2026년 5월", "2026.05.03", "05.03 09:05"),
        )
    }
}
