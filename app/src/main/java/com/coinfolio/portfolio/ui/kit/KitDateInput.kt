package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** The digits a date has: the day's two, the month's two and the year's four. */
private const val DATE_DIGITS = 8

/** After how many digits a dash stands: the day's two, and the month's two after them. */
private const val DAY_DIGITS = 2
private const val MONTH_END = 4

/** What a day or a month typed in one digit may be ended with, as «5.3.» or «5-3-»: it is given its zero. */
private const val SEPARATORS = "-./, "

/** A date as it is stored and pasted from elsewhere, year first: it is turned day first. */
private val ISO_DATE = Regex("""(\d{4})-(\d{2})-(\d{2})""")

/** [digits] as a date field shows them, DD-MM-YYYY: a dash stands after the day and after the month once typed. */
internal fun dateShown(digits: String): String = buildString {
    digits.forEachIndexed { at, digit ->
        append(digit)
        if (at == DAY_DIGITS - 1 || at == MONTH_END - 1) append('-')
    }
}

/** Where the cursor is in [dateShown]'s text after [digits] of its digits: after the dash that follows them. */
private fun dateCursor(digits: Int): Int =
    digits + (if (digits >= DAY_DIGITS) 1 else 0) + (if (digits >= MONTH_END) 1 else 0)

private fun digitsOf(text: String): String = text.filter { it in '0'..'9' }

/**
 * [next], an edit of [now] ([textEdit]), as a date field keeps it: only the digits, eight at most, with the dashes
 * put in by the field ([dateShown]), so none is typed.
 * - A digit typed where the date is whole takes the place of the one after it; after the last, it is not typed.
 * - Deleting a dash deletes the digit before it (the one after it, deleting forward): the dash is the field's own.
 * - A separator typed after a day or a month of one digit gives that digit its zero: «5-» is «05-».
 * - A whole date pasted year first (2026-05-20) is turned day first.
 * The cursor stays after the digits it was after, past the dash that follows them; at the end of the text when the
 * edit ended there. An edit that changes no text
 * (the cursor moved) is kept as it is.
 */
internal fun dateOnly(now: TextFieldValue, next: TextFieldValue): TextFieldValue {
    val yearFirst = ISO_DATE.matchEntire(next.text)?.destructured
    return when {
        // The cursor moved, nothing typed: it goes where it is put.
        next.text == now.text -> next
        yearFirst != null -> {
            val (year, month, day) = yearFirst
            dateShown(day + month + year).let { TextFieldValue(it, TextRange(it.length)) }
        }
        else -> dateEdited(now, next)
    }
}

/** [dateOnly] of an edit that changed the text and is not a whole date year first. */
private fun dateEdited(now: TextFieldValue, next: TextFieldValue): TextFieldValue {
    val edit = textEdit(now, next)
    var before = digitsOf(now.text.substring(0, edit.from))
    var after = digitsOf(now.text.substring(edit.until))
    val removed = now.text.substring(edit.from, edit.until)
    if (edit.put.isEmpty() && removed.isNotEmpty() && digitsOf(removed).isEmpty()) {
        // Only a dash was deleted: backwards when the cursor was after it, forwards when before it.
        val forwards = now.selection.collapsed && now.selection.start == edit.from
        if (forwards) after = after.drop(1) else before = before.dropLast(1)
    }
    val oneDigit = before.length == DAY_DIGITS - 1 || before.length == MONTH_END - 1
    if (oneDigit && edit.put.firstOrNull()?.let { it in SEPARATORS } == true) {
        before = before.dropLast(1) + "0" + before.last()
    }
    val put = digitsOf(edit.put)
    val room = DATE_DIGITS - before.length - after.length
    val kept = (before + put + after.drop(maxOf(0, put.length - room))).take(DATE_DIGITS)
    val shown = dateShown(kept)
    // What ends at the end of the text (typed there, or all of it pasted) leaves the cursor at the end.
    val atEnd = next.selection.collapsed && next.selection.start == next.text.length
    val cursor = if (atEnd) shown.length else minOf(dateCursor(before.length + put.length), shown.length)
    return TextFieldValue(shown, TextRange(cursor))
}
