package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What ends a day or a month typed in one digit, as «5.» or «5-»: the next box is typed in after it. */
private const val SEPARATORS = "-./, "

/** The last day a month can have, and the last month of a year. */
private const val LAST_DAY = 31
private const val LAST_MONTH = 12

private const val TENS = 10
private const val YEAR_DIGITS = 4

/** A date written day first or year first, as it is pasted from elsewhere, and one of eight digits alone. */
private val DAY_FIRST = Regex("""\s*(\d{1,2})[-./ ](\d{1,2})[-./ ](\d{1,4})\s*""")
private val YEAR_FIRST = Regex("""\s*(\d{4})[-./ ](\d{1,2})[-./ ](\d{1,2})\s*""")
private val DIGITS_ALONE = Regex("""\s*(\d{2})(\d{2})(\d{4})\s*""")

/** The three boxes a date is typed in, each of at most so many [digits]. */
internal enum class DatePart(val digits: Int) {
    DAY(2),
    MONTH(2),
    YEAR(YEAR_DIGITS),
    ;

    /**
     * Whether a box of this part can hold [typed]: a whole day of 1 to 31, a whole month of 1 to 12, a year no later
     * than [lastYear], or the start of one.
     */
    fun allows(typed: String, lastYear: Int): Boolean = when {
        typed.isEmpty() -> true
        typed.length > digits -> false
        this == YEAR -> typed[0] != '0' && firstOf(typed) <= lastYear
        typed.length < digits -> true
        else -> typed.toInt() in 1..if (this == DAY) LAST_DAY else LAST_MONTH
    }

    /** The first year that starts with the digits [typed]. */
    private fun firstOf(typed: String): Int = (typed.length until digits).fold(typed.toInt()) { year, _ -> year * TENS }

    /**
     * Whether nothing more can be typed after [typed]: all its digits are there, or its one digit starts no day or
     * month of two (a day of 4 to 9, a month of 2 to 9).
     */
    fun whole(typed: String): Boolean = when {
        typed.isEmpty() || this == YEAR -> typed.length == digits
        typed.length == digits -> true
        else -> typed.toInt() * TENS > if (this == DAY) LAST_DAY else LAST_MONTH
    }

    /** [typed] as a date holds it: a day or a month of one digit with its zero before it. */
    fun padded(typed: String): String = if (this == YEAR || typed.isEmpty()) typed else typed.padStart(digits, '0')
}

/**
 * What a box of [part] keeps of [next], an edit of [now] ([textEdit]): of what is typed only the digits, and only
 * those the box can hold ([DatePart.allows]); a digit typed where the box is full takes the place of the one after it.
 * What is deleted is deleted; what the box takes nothing of changes nothing, also where it was to take the place of
 * what is chosen.
 */
internal fun datePartEdited(part: DatePart, lastYear: Int, now: TextFieldValue, next: TextFieldValue): TextFieldValue {
    if (next.text == now.text) return next
    val edit = textEdit(now, next)
    val after = now.text.substring(edit.until)
    fun around(before: String) = before + after.drop((before.length + after.length - part.digits).coerceAtLeast(0))
    var before = now.text.substring(0, edit.from)
    for (digit in plainDigits(edit.put)) {
        if (digit in '0'..'9' && part.allows(around(before + digit), lastYear)) before += digit
    }
    val refused = edit.put.isNotEmpty() && before.length == edit.from
    return if (refused) now else TextFieldValue(around(before), TextRange(before.length))
}

/** What the edit of [now] to [next] typed: nothing when only the cursor moved. */
private fun put(now: TextFieldValue, next: TextFieldValue): String =
    if (next.text == now.text) "" else textEdit(now, next).put

/** The digits the edit of [now] to [next] types. */
internal fun typedDigits(now: TextFieldValue, next: TextFieldValue): String =
    plainDigits(put(now, next)).filter { it in '0'..'9' }

/** Whether the edit of [now] to [next] ends a box that already holds something: a separator typed after it. */
internal fun endsPart(now: TextFieldValue, next: TextFieldValue): Boolean =
    now.text.isNotEmpty() && put(now, next).let { it.length == 1 && it[0] in SEPARATORS }

/** The day, the month and the year of a whole date the edit of [now] to [next] pastes, or null when it pastes none. */
internal fun pastedDate(now: TextFieldValue, next: TextFieldValue): List<String>? =
    if (next.text == now.text) null else dateParts(plainDigits(next.text)) ?: dateParts(plainDigits(put(now, next)))

/** The day, the month and the year of the whole date [text], or null when it is not one. */
private fun dateParts(text: String): List<String>? {
    YEAR_FIRST.matchEntire(text)?.let { return it.groupValues.drop(1).reversed() }
    return (DAY_FIRST.matchEntire(text) ?: DIGITS_ALONE.matchEntire(text))?.groupValues?.drop(1)
}
