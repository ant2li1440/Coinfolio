package com.coinfolio.portfolio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every text of the screens in ui/ is one of the app's texts (res/values and res/values-en, said by [Texts]): no
 * Russian text is written in their code. Comments may say what a text is («Покупки»); a string in the code may
 * not.
 */
class UiCodeTextsTest {
    @Test fun theUiCodeWritesNoRussianText() {
        val found = File(UI).walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .flatMap { file -> russianStrings(file.readText()).map { "${file.path}: $it" } }
            .toList()
        assertTrue("Russian text in the code of ui/:\n" + found.joinToString("\n"), found.isEmpty())
        assertTrue("The check read the code of ui/", File(UI).walkTopDown().count { it.extension == "kt" } > 0)
    }

    /** The check itself: a Russian string is found, Russian in a comment or a character is not. */
    @Test fun aRussianStringIsFoundButNotARussianComment() {
        val code = """
            // «Покупки» and "в комментарии"
            /* "тоже" и 'это' */
            val link = "https://example.com" // "не строка"
            val quote = '"'
            val label = "Цена, USD"
            val name = "BTC"
        """
        assertEquals(listOf("\"Цена, USD\""), russianStrings(code))
    }

    private companion object {
        const val UI = "src/main/java/com/coinfolio/portfolio/ui"

        val cyrillic = Regex("[А-Яа-яЁё]")

        /**
         * A comment, a string or a character of Kotlin or Java, the leftmost first: what is inside one is not read as
         * another (a quote in a comment does not start a string, nor "//" in a string a comment).
         */
        val token = Regex(
            "//[^\\n]*|/\\*[\\s\\S]*?\\*/|\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'",
        )

        /** The strings of [code] (with their quotes) that hold Russian. */
        fun russianStrings(code: String): List<String> = token.findAll(code).map { it.value }
            .filter { it.startsWith("\"") && cyrillic.containsMatchIn(it) }
            .toList()
    }
}
