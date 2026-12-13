package com.coinfolio.portfolio.data.imports

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Times of trades as exchanges' files and spreadsheets write them, and the day each was in [zone]: the user's own, as
 * the app's forms date a purchase. A time written without a zone is in UTC, as exchanges write their files; a day
 * written without a time is that day. A date with its year last is read in [order] (10/03/2024), except one written
 * with points, which is always day first (10.03.2024).
 *
 * Read: 2024-03-10, 2024/03/10, 2024.03.10, 10.03.2024, 10/03/2024 and 10-03-2024, each with a time or without one;
 * a time as 14:05, 14:05:09, 14:05:09.123 or 2:05:09 PM, after a space or a T; a zone after it as Z, UTC, GMT,
 * +03:00, +0300 or +3; seconds or milliseconds since 1970 (1710079509, 1710079509123).
 */
class FileDates(private val zone: ZoneId, private val order: Order = Order.DAY_FIRST) {
    /** Which comes first in a date written with its year last. */
    enum class Order { DAY_FIRST, MONTH_FIRST }

    /** The ISO day of [text]; null when it is not a day or time this reads. */
    fun dayOf(text: String): String? {
        val trimmed = text.trim()
        return try {
            (if (EPOCH.matches(trimmed)) ofEpoch(trimmed) else ofText(trimmed))?.toString()
        } catch (ignored: DateTimeException) {
            null
        }
    }

    private fun ofEpoch(text: String): LocalDate {
        val millis = if (text.length == MILLIS_DIGITS) text.toLong() else text.toLong() * MILLIS
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }

    private fun ofText(text: String): LocalDate? {
        val (day, rest) = dateOf(text) ?: return null
        val time = TIME.matchEntire(rest)
        return when {
            rest.isEmpty() -> day
            time == null -> null
            else -> at(day, time.groupValues)
        }
    }

    /** The date [text] starts with, and what follows it. */
    private fun dateOf(text: String): Pair<LocalDate, String>? {
        val first = YEAR_FIRST.find(text)
        return (first ?: YEAR_LAST.find(text))?.let { found ->
            val parts = found.groupValues
            val day = if (found === first) {
                LocalDate.of(parts.number(A), parts.number(B), parts.number(C))
            } else {
                yearLast(parts.number(A), parts[SEPARATOR], parts.number(B), parts.number(C))
            }
            day to text.substring(found.range.last + 1)
        }
    }

    private fun yearLast(a: Int, separator: String, b: Int, year: Int): LocalDate =
        if (separator == "." || order == Order.DAY_FIRST) LocalDate.of(year, b, a) else LocalDate.of(year, a, b)

    /** [day] at the time [written] (hours, minutes, seconds, their fraction, AM or PM, offset): its day in [zone]. */
    private fun at(day: LocalDate, written: List<String>): LocalDate {
        val hour = hourOf(written.number(HOUR), written[HALF])
        val nanos = written[FRACTION].padEnd(NANO_DIGITS, '0').toInt()
        val seconds = written[SECONDS].ifEmpty { "0" }.toInt()
        val time = LocalTime.of(hour, written.number(MINUTES), seconds, nanos)
        val offset = if (written[OFFSET].isEmpty()) ZoneOffset.UTC else ZoneOffset.of(offsetOf(written[OFFSET]))
        return day.atTime(time).atOffset(offset).atZoneSameInstant(zone).toLocalDate()
    }

    private fun hourOf(hour: Int, half: String): Int {
        if (half.isNotEmpty() && hour !in 1..HALF_DAY) throw DateTimeException("No hour $hour $half")
        return when {
            half.isEmpty() -> hour
            half.equals("AM", ignoreCase = true) -> hour % HALF_DAY
            else -> hour % HALF_DAY + HALF_DAY
        }
    }

    /** [written] (+3, +03, +0300, +03:00) as ZoneOffset reads it. */
    private fun offsetOf(written: String): String {
        val digits = written.drop(1).replace(":", "")
        val hours = digits.take(digits.length - if (digits.length > 2) 2 else 0).padStart(2, '0')
        val minutes = if (digits.length > 2) ":" + digits.takeLast(2) else ""
        return written.take(1) + hours + minutes
    }

    companion object {
        private const val MILLIS_DIGITS = 13
        private const val MILLIS = 1000L
        private const val NANO_DIGITS = 9
        private const val HALF_DAY = 12
        private const val MONTHS = 12

        // Groups of a date: its first, second and third number and the separator between them.
        private const val A = 1
        private const val SEPARATOR = 2
        private const val B = 3
        private const val C = 4

        // Groups of a time.
        private const val HOUR = 1
        private const val MINUTES = 2
        private const val SECONDS = 3
        private const val FRACTION = 4
        private const val HALF = 5
        private const val OFFSET = 6

        private fun List<String>.number(group: Int): Int = this[group].toInt()

        private val EPOCH = Regex("\\d{10}|\\d{13}")
        private val YEAR_FIRST = Regex("^(\\d{4})([-/.])(\\d{1,2})\\2(\\d{1,2})")
        private val YEAR_LAST = Regex("^(\\d{1,2})([-/.])(\\d{1,2})\\2(\\d{4})")
        private val TIME = Regex(
            "(?:T|\\s+)(\\d{1,2}):(\\d{2})(?::(\\d{2})(?:[.,](\\d{1,9}))?)?\\s*([AaPp][Mm])?" +
                "\\s*(?:\\(?(?:Z|UTC|GMT)\\)?)?\\s*([+-]\\d{1,2}(?::?\\d{2})?)?",
        )

        /**
         * The order [cells] write their dates with the year last in: day first when one of them has a day over 12
         * first (25/03/2024), month first when one has it second (03/25/2024); null when they disagree. When none
         * tells, [fallback] if either order gives each date the same day (05/05/2024), and null if a date is another
         * day by each (03/04/2024 is the 3rd of April day first, the 4th of March month first): only the user knows
         * which. Dates written with points are day first and do not count.
         */
        fun orderOf(cells: Iterable<String>, fallback: Order): Order? {
            val dates = cells.mapNotNull { yearLastOf(it) }
            val dayFirst = dates.any { (a, _) -> a > MONTHS }
            val monthFirst = dates.any { (_, b) -> b > MONTHS }
            val twoWays = dates.any { (a, b) -> a != b && a in 1..MONTHS && b in 1..MONTHS }
            return when {
                dayFirst && monthFirst -> null
                dayFirst -> Order.DAY_FIRST
                monthFirst -> Order.MONTH_FIRST
                twoWays -> null
                else -> fallback
            }
        }

        /** The first two numbers of [cell] when it is a date with its year last, not written with points. */
        private fun yearLastOf(cell: String): Pair<Int, Int>? {
            val found = YEAR_LAST.find(cell.trim())?.groupValues ?: return null
            return if (found[SEPARATOR] == ".") null else found.number(A) to found.number(B)
        }
    }
}
