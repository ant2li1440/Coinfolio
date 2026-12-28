package com.coinfolio.portfolio

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * How a language writes numbers: [group] between the thousands, [decimal] before the decimals, how a number becomes
 * a [percent], whether the digits above the first thousand go in [pairs] (12,34,567) and whether an amount is
 * [marked] as written from left to right, so that a text written from right to left does not turn its sign over.
 */
class NumberStyle(
    val group: Char,
    val decimal: Char,
    private val percent: String = "%s%%",
    private val pairs: Boolean = false,
    private val marked: Boolean = false,
) {
    /** [digits] with the sign of percent. */
    fun percent(digits: String): String = percent.format(digits)

    /** [text], an amount complete with its signs, as it stands in a sentence of the language. */
    fun placed(text: String): String = if (marked) "$FROM_LEFT$text$TO_HERE" else text

    /** Writes numbers by [pattern] («0.00») with this style's marks, a minus as [minus]. */
    fun format(pattern: String, minus: Char): DecimalFormat {
        val symbols = DecimalFormatSymbols(Locale.ROOT).apply {
            groupingSeparator = group
            decimalSeparator = decimal
            minusSign = minus
        }
        return DecimalFormat("#,##$pattern", symbols).apply { isGroupingUsed = true }
    }

    /** [number], written by [format], with the groups the language makes. */
    fun grouped(number: String): String {
        val whole = number.substringBefore(decimal)
        val digits = whole.filter(Char::isDigit)
        if (!pairs || digits.length <= PAIRS_FROM) return number
        val high = digits.dropLast(THOUSAND).reversed().chunked(PAIR).joinToString("$group").reversed()
        val sign = whole.takeWhile { !it.isDigit() }
        return sign + high + group + digits.takeLast(THOUSAND) + number.drop(whole.length)
    }

    companion object {
        /** The narrow no-break space: a number never wraps at it. */
        const val THIN = '\u202F'

        /** A percent sign set off from its number. */
        const val SPACED = "%s\u202F%%"

        /** A percent sign before its number, held to the plus or minus before it: a line never wraps between them. */
        const val BEFORE = "\u2060%%%s"

        /** The invisible marks round a part that is read from left to right, whatever stands beside it. */
        private const val FROM_LEFT = '\u2066'
        private const val TO_HERE = '\u2069'
        private const val PAIR = 2
        private const val THOUSAND = 3
        private const val PAIRS_FROM = 5
    }
}
