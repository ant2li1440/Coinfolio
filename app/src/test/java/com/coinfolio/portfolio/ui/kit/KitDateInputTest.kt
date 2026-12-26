package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a date field keeps of what is typed ([KitKeyboard.DATE], [dateOnly]): the digits, with the dashes of
 * DD-MM-YYYY put in by the field. Each case is the field before, the edit a keyboard makes, and the field after;
 * «|» marks the cursor.
 */
class KitDateInputTest {
    /** The field holding [marked], «|» where the cursor is. */
    private fun field(marked: String): TextFieldValue =
        TextFieldValue(marked.replace("|", ""), TextRange(marked.indexOf('|')))

    private fun marked(field: TextFieldValue): String {
        assertEquals("Nothing is chosen", field.selection.min, field.selection.max)
        return field.text.substring(0, field.selection.start) + "|" + field.text.substring(field.selection.start)
    }

    /** [now] after [keys] are typed at its cursor one at a time, as a keyboard types. */
    private fun typed(now: String, keys: String): String {
        var field = field(now)
        for (key in keys) {
            val at = field.selection.start
            val text = field.text.substring(0, at) + key + field.text.substring(at)
            field = KitKeyboard.DATE.take(field, TextFieldValue(text, TextRange(at + 1)))
        }
        return marked(field)
    }

    /** [now] after delete is pressed [times] times: each deletes the character before the cursor. */
    private fun deleted(now: String, times: Int = 1): String {
        var field = field(now)
        repeat(times) {
            val at = field.selection.start
            if (at == 0) return@repeat
            val text = field.text.removeRange(at - 1, at)
            field = KitKeyboard.DATE.take(field, TextFieldValue(text, TextRange(at - 1)))
        }
        return marked(field)
    }

    /** [now] after the character after the cursor is deleted (a forward delete). */
    private fun deletedForwards(now: String): String {
        val field = field(now)
        val at = field.selection.start
        return marked(KitKeyboard.DATE.take(field, TextFieldValue(field.text.removeRange(at, at + 1), TextRange(at))))
    }

    /** [now] with all of it replaced by [pasted], the cursor after it. */
    private fun pasted(now: String, pasted: String): String =
        marked(KitKeyboard.DATE.take(field(now), TextFieldValue(pasted, TextRange(pasted.length))))

    @Test fun theDashesAreTypedByTheField() {
        assertEquals("2|", typed("|", "2"))
        assertEquals("The day typed: its dash, the cursor after it", "26-|", typed("|", "26"))
        assertEquals("26-1|", typed("|", "261"))
        assertEquals("26-12-|", typed("|", "2612"))
        assertEquals("26-12-2026|", typed("|", "26122026"))
    }

    @Test fun onlyDigitsAreTypedAndEightAtMost() {
        assertEquals("A dash typed where the field has put one", "26-12-|", typed("|", "26-12-"))
        assertEquals("26-1|", typed("|", "2x6 1"))
        assertEquals("A ninth digit", "26-12-2026|", typed("|", "261220267"))
    }

    @Test fun aSeparatorAfterOneDigitGivesItsZero() {
        assertEquals("05-|", typed("|", "5-"))
        assertEquals("05-03-|", typed("|", "5.3."))
        assertEquals("05-03-2026|", typed("|", "5/3/2026"))
        assertEquals("After two digits it is just the dash", "15-03-|", typed("|", "15-3-"))
        assertEquals("Not in a year", "05-03-2|", typed("|", "5-3-2-"))
    }

    @Test fun deleteGoesThroughADashToTheDigitBeforeIt() {
        assertEquals("26-12-202|", deleted("26-12-2026|"))
        assertEquals("The year, then the dash with the month's last digit", "26-1|", deleted("26-12-2026|", 5))
        assertEquals("26-|", deleted("26-1|"))
        assertEquals("The dash and the digit before it", "2|", deleted("26-|"))
        assertEquals("|", deleted("26-12-2026|", 10))
    }

    @Test fun theDayIsDeletedAndTypedAgainWithoutADash() {
        val without = deleted("26-|12-2026", 2)
        assertEquals("The rest moves up; the cursor is where the day was", "|12-20-26", without)
        assertEquals("27-|12-2026", typed(without, "27"))
    }

    @Test fun theMonthIsDeletedAndTypedAgainWithoutADash() {
        val without = deleted("26-12-|2026", 2)
        assertEquals("26-|20-26", without)
        assertEquals("26-11-|2026", typed(without, "11"))
    }

    @Test fun aDigitTypedInAWholeDateTakesThePlaceOfTheNext() {
        assertEquals("27-|12-2026", typed("2|6-12-2026", "7"))
        assertEquals("15-|12-2026", typed("|26-12-2026", "15"))
        assertEquals("26-12-2025|", typed("26-12-202|6", "5"))
        assertEquals("After the last digit nothing is typed", "26-12-2026|", typed("26-12-2026|", "5"))
    }

    @Test fun aDigitTypedInADateNotWholeIsPutIn() {
        assertEquals("26-1|2-202", typed("26-|2-202", "1"))
        assertEquals("21-|6", typed("2|6-", "1"))
    }

    @Test fun deletingADashForwardsDeletesTheDigitAfterIt() {
        assertEquals("The cursor goes past the dash", "26-|22-026", deletedForwards("26|-12-2026"))
        assertEquals("A digit is just deleted", "2|1-22-026", deletedForwards("2|6-12-2026"))
        assertEquals("|61-22-026", deletedForwards("|26-12-2026"))
    }

    @Test fun aDatePastedIsShownDayFirst() {
        assertEquals("20-05-2026|", pasted("26-12-2026|", "20-05-2026"))
        assertEquals("Year first is turned round", "20-05-2026|", pasted("26-12-2026|", "2026-05-20"))
        assertEquals("Digits alone", "20-05-2026|", pasted("|", "20052026"))
        assertEquals("Dots", "20-05-2026|", pasted("26-12-2026|", "20.05.2026"))
        assertEquals("Half a date", "20-05-20|", pasted("26-12-2026|", "20-05-20"))
        assertEquals("Nothing", "|", pasted("26-12-2026|", ""))
    }

    @Test fun theCursorMovedIsLeftWhereItIsPut() {
        val now = field("26-12-2026|")
        val moved = now.copy(selection = TextRange(2))
        assertEquals(moved, KitKeyboard.DATE.take(now, moved))
        val chosen = now.copy(selection = TextRange(0, 10))
        assertEquals(chosen, KitKeyboard.DATE.take(now, chosen))
    }

    @Test fun whatIsChosenIsReplacedByWhatIsTyped() {
        val all = TextFieldValue("26-12-2026", TextRange(0, 10))
        val typed = KitKeyboard.DATE.take(all, TextFieldValue("1", TextRange(1)))
        assertEquals("1|", marked(typed))
        val day = TextFieldValue("26-12-2026", TextRange(0, 2))
        assertEquals("1|1-22-026", marked(KitKeyboard.DATE.take(day, TextFieldValue("1-12-2026", TextRange(1)))))
    }
}
