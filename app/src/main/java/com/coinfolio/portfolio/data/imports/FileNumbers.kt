package com.coinfolio.portfolio.data.imports

import java.math.BigDecimal

/**
 * Numbers as exchanges' files and spreadsheets write them, with [mark] (a point or a comma) as the decimal mark:
 * the other one, or a space, between groups of thousands (1,234.5 or 1 234,5), a sign, a dollar, euro or pound sign
 * (-$1,234.50), an exponent (1.5E-7). Anything else in the text is not a number.
 */
class FileNumbers(val mark: Char) {
    private val pattern: Regex

    init {
        require(mark == '.' || mark == ',') { "A decimal mark is a point or a comma" }
        val group = Regex.escape(if (mark == '.') "," else ".")
        val point = Regex.escape(mark.toString())
        pattern = Regex(
            "([+-]?)[$CURRENCY_SIGNS]?([+-]?)" +
                "([1-9]\\d{0,2}(?:([$group$SPACES])\\d{3})(?:\\4\\d{3})*|\\d*)" +
                "(?:$point(\\d*))?(?:[eE]([+-]?\\d{1,3}))?",
        )
    }

    /** [text] as a number; null when it is not one written with this decimal mark. */
    fun of(text: String): BigDecimal? {
        val found = pattern.matchEntire(text.trim())?.groupValues ?: return null
        val signs = found[SIGN_BEFORE] + found[SIGN_AFTER]
        val digits = found[WHOLE].filter { it.isDigit() }
        val fraction = found[FRACTION]
        val exponent = found[EXPONENT]
        val sign = if (signs == "-") "-" else ""
        return if (signs.length > 1 || digits.isEmpty() && fraction.isEmpty()) {
            null
        } else {
            BigDecimal(sign + digits.ifEmpty { "0" } + "." + fraction.ifEmpty { "0" } + "E" + exponent.ifEmpty { "0" })
        }
    }

    companion object {
        private const val SIGN_BEFORE = 1
        private const val SIGN_AFTER = 2
        private const val WHOLE = 3
        private const val FRACTION = 5
        private const val EXPONENT = 6

        /** A dollar, euro and pound sign, as some files write money. */
        private const val CURRENCY_SIGNS = "\$\u20AC\u00A3"

        /** Spaces written between groups of thousands: plain, no-break, narrow no-break and thin. */
        private const val SPACES = " \u00A0\u202F\u2009"

        /**
         * The decimal mark [cells] are written with: the one each number that can be read only one way is written
         * with (1.5 and 1,234,567 are written with a point; 1,5 and 0,123 with a comma). Null when they disagree.
         * When none can be read only one way, [fallback] if either mark reads each number alike (12, 1 000), and null
         * if a number is not the same by both (1,234 is a thousand and more with a point, a little over one with a
         * comma): only the user knows which.
         */
        fun markOf(cells: Iterable<String>, fallback: Char): Char? {
            val point = FileNumbers('.')
            val comma = FileNumbers(',')
            val read = cells.map { point.of(it) to comma.of(it) }
            val points = read.any { (byPoint, byComma) -> byPoint != null && byComma == null }
            val commas = read.any { (byPoint, byComma) -> byComma != null && byPoint == null }
            val twoWays = read.any { (byPoint, byComma) ->
                byPoint != null && byComma != null && byPoint.compareTo(byComma) != 0
            }
            return when {
                points && commas -> null
                points -> '.'
                commas -> ','
                twoWays -> null
                else -> fallback
            }
        }
    }
}
