package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Language
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a number field keeps of what is typed or pasted ([numberOnly]): the mark before the decimals as the app's
 * language writes it, a number pasted with its thousands set off, and the digits of other scripts.
 */
class KitNumbersTest {
    @After fun russian() = AppLanguage.use(Language.RU)

    /** An empty field after [keys], typed one at a time at its end. */
    private fun typed(keys: String, signed: Boolean = false): String =
        keys.fold(TextFieldValue("")) { field, key ->
            val text = field.text + key
            numberOnly(field, TextFieldValue(text, TextRange(text.length)), signed)
        }.also { assertEquals("The cursor is at the end", it.text.length, it.selection.end) }.text

    /** An empty field after [piece] is pasted in it. */
    private fun pasted(piece: String): String =
        numberOnly(TextFieldValue(""), TextFieldValue(piece, TextRange(piece.length)), signed = false).text

    @Test fun aCommaIsTheMarkWhereTheLanguageWritesItSo() {
        for (language in Language.entries) {
            AppLanguage.use(language)
            val comma = language.numbers.decimal == ','
            assertEquals("$language", if (comma) "0.25" else "025", typed("0,25"))
            assertEquals("$language", if (comma) "1.5" else "15", pasted("1,5"))
            assertEquals("$language, a point", "0.25", typed("0.25"))
            assertEquals("$language, one mark only", "0.255", typed("0.2.5.5"))
        }
    }

    @Test fun aSecondMarkIsNotTyped() {
        assertEquals("1.505", typed("1,5,0.5"))
        assertEquals("-0.5", typed("-0,5-", signed = true))
    }

    /** With both marks in it, a pasted number says itself which of them is before the decimals. */
    @Test fun aPastedNumberKeepsItsValueWithThousandsSetOff() {
        for (language in listOf(Language.RU, Language.EN, Language.DE)) {
            AppLanguage.use(language)
            assertEquals("$language", "1500.25", pasted("1,500.25"))
            assertEquals("$language", "1500.25", pasted("1.500,25"))
            assertEquals("$language", "1234567.8", pasted("$1,234,567.80".dropLast(1)))
            assertEquals("$language, commas between thousands", "1500000", pasted("1,500,000"))
            assertEquals("$language, spaces between thousands", "1500000", pasted("1 500\u202F000"))
        }
    }

    @Test fun theDigitsOfOtherScriptsAreDigits() {
        AppLanguage.use(Language.AR)
        assertEquals("Arabic", "12.5", typed("١٢٫٥"))
        assertEquals("Persian", "407", typed("۴۰۷"))
        AppLanguage.use(Language.HI)
        assertEquals("Devanagari", "390", typed("३९०"))
        AppLanguage.use(Language.JA)
        assertEquals("Wide", "15.02", typed("１５．０２"))
    }
}
