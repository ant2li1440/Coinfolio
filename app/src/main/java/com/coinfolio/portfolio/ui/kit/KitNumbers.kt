package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.coinfolio.portfolio.AppLanguage

/** The signs a number may start with. */
private const val SIGNS = "+-"

/** What is written before the decimals, in one language or another. */
private const val MARKS = ".,"

private const val RADIX = 10

/** The marks a keyboard types in other forms: the Arabic decimal mark, the wide point and comma. */
private val OTHER_MARKS = mapOf('\u066B' to '.', '\uFF0E' to '.', '\uFF0C' to ',')

/** [typed] with the digits of any script (٣, ३, ３) as 0 to 9 and the other forms of the marks as «.» and «,». */
internal fun plainDigits(typed: String): String = typed.map { c ->
    if (c.isDigit()) Character.forDigit(Character.digit(c, RADIX), RADIX) else OTHER_MARKS[c] ?: c
}.joinToString("")

/**
 * Which of the marks of [put] stands before the decimals, or -1. Where both a point and a comma are there, the last
 * of them does (1,500.25 and 1.500,25 are the same number); of points alone the last one; a comma alone does where
 * the app's language writes it so, and is dropped elsewhere, as are commas between thousands.
 */
private fun decimalMark(put: String): Int {
    val commas = put.count { it == ',' }
    return when {
        commas == 0 -> put.lastIndexOf('.')
        '.' in put -> put.indexOfLast { it in MARKS }
        commas == 1 && AppLanguage.current.numbers.decimal == ',' -> put.indexOf(',')
        else -> -1
    }
}

/**
 * What a number field keeps of [put], put in between [before] and [after], as an EditText of TYPE_NUMBER_FLAG_DECIMAL
 * (and TYPE_NUMBER_FLAG_SIGNED where [signed]) kept it (DigitsKeyListener, a key at a time or a piece pasted): the
 * digits, and the mark before the decimals ([decimalMark]) as a point where the rest of the text has none; where
 * [signed], a sign put in at the very start of the text (the first of what is kept), and nothing at all put in before
 * a sign.
 */
private fun numberKept(put: String, before: String, after: String, signed: Boolean): String {
    if (signed && after.any { it in SIGNS }) return ""
    val taken = plainDigits(put).filter { it in '0'..'9' || it in MARKS || signed && it in SIGNS }
    val mark = if ('.' in before || '.' in after) -1 else decimalMark(taken)
    val kept = taken.filterIndexed { i, c ->
        c in '0'..'9' || i == mark || i == 0 && before.isEmpty() && c in SIGNS
    }
    return kept.replace(',', '.')
}

/**
 * [next], an edit of [now] ([textEdit]), keeping of what the edit put in only what a number is typed with
 * ([numberKept]). The cursor after what was put in stays after what was kept of it.
 */
internal fun numberOnly(now: TextFieldValue, next: TextFieldValue, signed: Boolean): TextFieldValue {
    val edit = textEdit(now, next)
    val before = now.text.substring(0, edit.from)
    val after = now.text.substring(edit.until)
    val kept = numberKept(edit.put, before, after, signed)
    if (kept == edit.put) return next
    val dropped = edit.put.length - kept.length
    val end = edit.from + edit.put.length
    fun moved(at: Int) = if (at >= end) at - dropped else minOf(at, edit.from + kept.length)
    val selection = TextRange(moved(next.selection.start), moved(next.selection.end))
    return TextFieldValue(before + kept + after, selection)
}
