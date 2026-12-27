package com.coinfolio.portfolio.ui.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The first year the calendar shows: the first bitcoin was made in January 2009. */
internal const val FIRST_YEAR = 2009

/** What the calendar lets choose from now: a day of the month shown, one of the twelve months, or a year. */
enum class CalendarSide { DAYS, MONTHS, YEARS }

/**
 * What the calendar says: the twelve [months] and the seven [weekdays] from Monday, as they stand alone; what a screen
 * reader calls the arrows to the month before and after ([earlier], [later]), what it says before the month and the
 * year in the heading ([month], [year]) and of today ([today]); [locale] is what a day's whole date is written in.
 */
class CalendarWords(
    val months: List<String>,
    val weekdays: List<String>,
    val arrows: Pair<String, String>,
    val heading: Pair<String, String>,
    val today: String,
    locale: Locale,
) {
    private val spoken = DateTimeFormatter.ofPattern("d MMMM yyyy", locale)

    /** [day] as a screen reader says it: «20 мая 2026». */
    fun say(day: LocalDate): String = spoken.format(day)
}

/**
 * A calendar to choose a day in ([KitCalendars.part]): a month's days, with arrows to the month before and after; a
 * tap on the month in the heading shows the twelve months, a tap on the year the years since [FIRST_YEAR]. Nothing
 * after [latest] can be chosen. It opens on the month of [chosen], or of [latest] when nothing the calendar has is
 * chosen. A tap on a day gives it to [choose].
 */
class KitCalendar(
    chosen: LocalDate?,
    internal val latest: LocalDate,
    internal val today: LocalDate,
    internal val words: CalendarWords,
    private val choose: (LocalDate) -> Unit,
) {
    /** The day chosen before, or null when there is none between the calendar's first and its last. */
    internal val chosen: LocalDate? = chosen?.takeIf { it.year >= FIRST_YEAR && it <= latest }

    /** The month whose days are shown. */
    internal var month: YearMonth by mutableStateOf(YearMonth.from(this.chosen ?: latest))
        private set

    internal var side: CalendarSide by mutableStateOf(CalendarSide.DAYS)
        private set

    private val lastMonth = YearMonth.from(latest)

    /** The years there are to choose from. */
    internal val years: List<Int> = (FIRST_YEAR..latest.year).toList()

    /**
     * The days of the month shown as weeks from Monday, always six of them, so that the calendar is as high for every
     * month: null where a day of another month would be.
     */
    internal fun weeks(): List<List<LocalDate?>> {
        val before = month.atDay(1).dayOfWeek.value - 1
        return List(WEEKS * WEEK) { place ->
            (place - before + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
        }.chunked(WEEK)
    }

    internal fun allows(day: LocalDate): Boolean = day <= latest

    /** Whether month [number] (1–12) of the year shown has a day to choose. */
    internal fun allowsMonth(number: Int): Boolean = month.withMonth(number) <= lastMonth

    /** The month [by] months away from the one shown, or null when the calendar has none there. */
    internal fun beside(by: Long): YearMonth? =
        month.plusMonths(by).takeIf { it <= lastMonth && it >= Year.of(FIRST_YEAR).atMonth(1) }

    /** Shows the days of [month], or of the last one there is when it is later. */
    internal fun open(month: YearMonth) {
        this.month = minOf(month, lastMonth)
        side = CalendarSide.DAYS
    }

    /** Shows [side], or the days again when it is shown. */
    internal fun turn(side: CalendarSide) {
        this.side = if (this.side == side) CalendarSide.DAYS else side
    }

    internal fun pick(day: LocalDate) {
        if (allows(day)) choose(day)
    }

    internal companion object {
        const val WEEK = 7
        const val WEEKS = 6
    }
}
