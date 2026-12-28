package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the three boxes of a date keep of what is typed ([datePartEdited], [KitDate]): a day of 1 to 31, a month of 1
 * to 12, a year no later than the last allowed. A box is written with «|» where its cursor is.
 */
class KitDateInputTest {
    private fun box(marked: String): TextFieldValue =
        TextFieldValue(marked.replace("|", ""), TextRange(marked.indexOf('|')))

    private fun marked(field: TextFieldValue): String {
        assertEquals("Nothing is chosen", field.selection.min, field.selection.max)
        return field.text.substring(0, field.selection.start) + "|" + field.text.substring(field.selection.start)
    }

    /** [field] with [key] typed at its cursor, in place of what is chosen, as a keyboard types it. */
    private fun keyed(field: TextFieldValue, key: Char): TextFieldValue {
        val at = field.selection.min
        return TextFieldValue(field.text.replaceRange(at, field.selection.max, key.toString()), TextRange(at + 1))
    }

    /** [field] with the character before its cursor deleted. */
    private fun deleted(field: TextFieldValue): TextFieldValue {
        val at = field.selection.start
        return TextFieldValue(field.text.removeRange(at - 1, at), TextRange(at - 1))
    }

    /** The box of [part] holding [now] after [keys] are typed at its cursor one at a time. */
    private fun typed(part: DatePart, now: String, keys: String): String =
        marked(keys.fold(box(now)) { field, key -> datePartEdited(part, LAST, field, keyed(field, key)) })

    /** An Arabic or Hindi keyboard may type its own digits; the date is kept in 0 to 9. */
    @Test fun theDigitsOfOtherScriptsAreDigits() {
        assertEquals("15|", typed(DatePart.DAY, "|", "١٥"))
        assertEquals("2026|", typed(DatePart.YEAR, "|", "२०२६"))
        assertEquals(listOf("15", "03", "2026"), pastedDate(TextFieldValue(""), TextFieldValue("١٥/٠٣/٢٠٢٦")))
    }

    @Test fun aDayIsNoMoreThan31() {
        assertEquals("31|", typed(DatePart.DAY, "|", "31"))
        assertEquals("3|", typed(DatePart.DAY, "|", "32"))
        assertEquals("9|", typed(DatePart.DAY, "|", "99"))
        assertEquals("01|", typed(DatePart.DAY, "|", "01"))
        assertEquals("No day 0", "0|", typed(DatePart.DAY, "|", "00"))
        assertEquals("A third digit", "26|", typed(DatePart.DAY, "|", "261"))
    }

    @Test fun aMonthIsNoMoreThan12() {
        assertEquals("12|", typed(DatePart.MONTH, "|", "12"))
        assertEquals("1|", typed(DatePart.MONTH, "|", "13"))
        assertEquals("2|", typed(DatePart.MONTH, "|", "20"))
        assertEquals("No month 0", "0|", typed(DatePart.MONTH, "|", "00"))
        assertEquals("10|", typed(DatePart.MONTH, "|", "10"))
    }

    @Test fun aYearIsNoLaterThanTheLast() {
        assertEquals("2026|", typed(DatePart.YEAR, "|", "2026"))
        assertEquals("202|", typed(DatePart.YEAR, "|", "2027"))
        assertEquals("201|", typed(DatePart.YEAR, "|", "201"))
        assertEquals("The century too", "20|", typed(DatePart.YEAR, "|", "203"))
        assertEquals("No year of the third thousand's end", "|", typed(DatePart.YEAR, "|", "3"))
        assertEquals("A year starts with no 0", "|", typed(DatePart.YEAR, "|", "0"))
        assertEquals("1999|", typed(DatePart.YEAR, "|", "19999"))
    }

    @Test fun onlyDigitsAreTyped() {
        assertEquals("26|", typed(DatePart.DAY, "|", "2x-6"))
        assertEquals("|", typed(DatePart.YEAR, "|", "год"))
    }

    @Test fun aDigitTypedInAFullBoxTakesTheNextOnesPlace() {
        assertEquals("1|6", typed(DatePart.DAY, "|26", "1"))
        assertEquals("15|", typed(DatePart.DAY, "|26", "15"))
        assertEquals("What it would make is too much", "|26", typed(DatePart.DAY, "|26", "9"))
        assertEquals("Typed before the one digit there", "1|2", typed(DatePart.MONTH, "|2", "1"))
        assertEquals("|3", typed(DatePart.MONTH, "|3", "1"))
        assertEquals("201|6", typed(DatePart.YEAR, "20|26", "1"))
    }

    @Test fun whatIsDeletedIsDeleted() {
        fun without(part: DatePart, now: String) = marked(datePartEdited(part, LAST, box(now), deleted(box(now))))
        assertEquals("2|", without(DatePart.DAY, "26|"))
        assertEquals("Also where what is left is no year's start", "|026", without(DatePart.YEAR, "2|026"))
        val chosen = TextFieldValue("26", TextRange(0, 2))
        assertEquals("", datePartEdited(DatePart.DAY, LAST, chosen, TextFieldValue("")).text)
        val nine = TextFieldValue("9", TextRange(1))
        val month = TextFieldValue("12", TextRange(0, 2))
        assertEquals("Typed over what is chosen", "9", datePartEdited(DatePart.MONTH, LAST, month, nine).text)
        val letter = TextFieldValue("x", TextRange(1))
        assertEquals("What is refused leaves what is there", month,
            datePartEdited(DatePart.MONTH, LAST, month, letter))
        val moved = TextFieldValue("26", TextRange(1))
        assertEquals("The cursor goes where it is put", moved, datePartEdited(DatePart.DAY, LAST, box("26|"), moved))
    }

    @Test fun aBoxIsWholeWhenNoDigitCanFollow() {
        assertEquals(listOf(false, false, true, true), listOf("", "3", "4", "03").map(DatePart.DAY::whole))
        assertEquals(listOf(false, true, true), listOf("1", "2", "12").map(DatePart.MONTH::whole))
        assertEquals(listOf(false, true), listOf("202", "2026").map(DatePart.YEAR::whole))
        assertFalse("A day may start with 0", DatePart.DAY.whole("0"))
    }

    /** A date in boxes, [text] typed in it from the start, and what the form hears of it. */
    private class Typed(text: String) {
        val heard = mutableListOf<String>()
        val whole = KitFieldState(text) { heard += it }
        val date = KitDate(whole, LAST, KitDateWords(listOf("", "", ""), listOf("", "", "")))
        val boxes get() = date.boxes.map { it.text }
    }

    private fun Typed.type(box: Int, keys: String) = keys.forEach { key ->
        date.boxes[box].let { KitKeyboard.DIGITS.edit(it, keyed(it.value, key)) }
    }

    private fun Typed.put(box: Int, text: String) =
        KitKeyboard.DIGITS.edit(date.boxes[box], TextFieldValue(text, TextRange(text.length)))

    @Test fun theFormReadsOneDateOfTheThreeBoxes() {
        val typed = Typed("26-12-2026")
        assertEquals(listOf("26", "12", "2026"), typed.boxes)
        assertTrue("Shown, not typed", typed.heard.isEmpty())
        typed.put(0, "")
        assertEquals("-12-2026", typed.whole.text)
        typed.type(0, "5")
        assertEquals("One digit with its zero", "05-12-2026", typed.whole.text)
        assertEquals("As typed in the box", "5", typed.boxes[0])
        typed.put(1, "")
        typed.type(1, "3")
        assertEquals("05-03-2026", typed.whole.text)
        typed.date.boxes.indices.forEach { typed.put(it, "") }
        assertEquals("Nothing typed: no date", "", typed.whole.text)
    }

    @Test fun aDateTheFormFillsIsShownInTheBoxes() {
        val typed = Typed("")
        assertEquals(listOf("", "", ""), typed.boxes)
        typed.whole.fill("01-02-2025")
        assertEquals(listOf("01", "02", "2025"), typed.boxes)
        assertEquals("Said once", listOf("01-02-2025"), typed.heard)
        assertEquals("As much as was kept", listOf("", "12", "20"), Typed("-12-20").boxes)
    }

    @Test fun aWholeDatePastedFillsTheThreeBoxes() {
        val ways = listOf("20-05-2026", "2026-05-20", "20.05.2026", "20/5/2026", " 20 05 2026 ", "20052026")
        for (way in ways) {
            for (box in 0..2) {
                val typed = Typed("26-12-2025").also { it.put(box, way) }
                assertEquals("«$way» in the box $box", listOf("20", "05", "2026"), typed.boxes)
                assertEquals("20-05-2026", typed.whole.text)
            }
        }
        assertEquals("After what is typed", listOf("20", "05", "2026"), pastedDate(box("15|"), box("1520-05-2026|")))
        assertEquals("What a box cannot hold it leaves out", listOf("", "", ""), pasted("32-13-2027"))
        assertEquals(listOf("01", "01", ""), pasted("01-01-2099"))
    }

    private fun pasted(date: String): List<String> = Typed("26-12-2025").also { it.put(0, date) }.boxes

    @Test fun aSeparatorEndsAWrittenBoxOnly() {
        assertTrue(endsPart(box("5|"), box("5.|")))
        assertFalse("Nothing typed yet", endsPart(box("|"), box(".|")))
        assertFalse("A digit", endsPart(box("1|"), box("12|")))
        assertFalse("The cursor moved", endsPart(box("12|"), box("|12")))
    }

    private companion object {
        /** The last year a date here may have. */
        const val LAST = 2026
    }
}
