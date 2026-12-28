package com.coinfolio.portfolio.ui.kit

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the calendar shows and lets choose: a month as weeks from Monday, its twelve months, its years. */
class KitCalendarTest {
    private val picked = mutableListOf<LocalDate>()
    private val words = CalendarWords(
        List(12) { "m${it + 1}" }, List(7) { "d$it" }, "<" to ">", "Month" to "Year", "today", said(Locale.ENGLISH),
    )

    private fun calendar(chosen: String?, latest: String = LATEST) =
        KitCalendar(chosen?.let(LocalDate::parse), LocalDate.parse(latest), LocalDate.parse(LATEST), words) {
            picked += it
        }

    @Test fun aMonthIsSixWeeksFromMonday() {
        val weeks = calendar("2026-05-20").weeks()
        assertEquals(listOf(7, 7, 7, 7, 7, 7), weeks.map { it.size })
        assertEquals("1 May 2026 is a Friday", listOf(null, null, null, null, 1, 2, 3), weeks[0].map { it?.dayOfMonth })
        assertEquals((1..31).toList(), weeks.flatten().mapNotNull { it?.dayOfMonth })
        assertTrue("Only that month", weeks.flatten().filterNotNull().all { YearMonth.from(it) == MAY })
        val february = calendar("2024-02-29").weeks().flatten().mapNotNull { it?.dayOfMonth }
        assertEquals("A leap year", 29, february.last())
        assertEquals("From Monday, no place before it", 1, calendar("2026-06-01").weeks()[0][0]?.dayOfMonth)
        assertEquals("On Sunday, last of its week", 1, calendar("2026-11-01").weeks()[0][6]?.dayOfMonth)
    }

    @Test fun itOpensOnTheDayChosenOrOnTheLastMonth() {
        assertEquals(MAY, calendar("2026-05-20").month)
        assertEquals(LocalDate.parse("2026-05-20"), calendar("2026-05-20").chosen)
        assertEquals("The last day itself", LocalDate.parse(LATEST), calendar(LATEST).chosen)
        for (none in listOf(null, "2026-12-28", "2008-12-31")) {
            assertEquals("$none", YearMonth.of(2026, 12), calendar(none).month)
            assertEquals("$none", null, calendar(none).chosen)
        }
        assertEquals("The first there is", LocalDate.parse("2009-01-01"), calendar("2009-01-01").chosen)
    }

    @Test fun nothingAfterTheLastDayIsChosen() {
        val calendar = calendar(null, "2026-03-05")
        calendar.pick(LocalDate.parse("2026-03-06"))
        assertEquals(emptyList<LocalDate>(), picked)
        calendar.pick(LocalDate.parse("2026-03-05"))
        assertEquals(listOf(LocalDate.parse("2026-03-05")), picked)
        assertTrue(calendar.allowsMonth(3))
        assertFalse(calendar.allowsMonth(4))
        calendar.open(YearMonth.of(2025, 12))
        assertTrue("Every month of a year before", (1..12).all(calendar::allowsMonth))
        calendar.open(YearMonth.of(2026, 12))
        assertEquals("December of the last year: its last month", YearMonth.of(2026, 3), calendar.month)
    }

    @Test fun theArrowsStopAtTheFirstMonthAndTheLast() {
        val calendar = calendar(LATEST)
        assertEquals(null, calendar.beside(1))
        assertEquals(YearMonth.of(2026, 11), calendar.beside(-1))
        calendar.open(YearMonth.of(2009, 1))
        assertEquals(null, calendar.beside(-1))
        assertEquals(YearMonth.of(2009, 2), calendar.beside(1))
    }

    @Test fun theMonthsAndTheYearsOpenAndCloseAgain() {
        val calendar = calendar(LATEST)
        assertEquals(CalendarSide.DAYS, calendar.side)
        calendar.turn(CalendarSide.MONTHS)
        assertEquals(CalendarSide.MONTHS, calendar.side)
        calendar.turn(CalendarSide.YEARS)
        assertEquals(CalendarSide.YEARS, calendar.side)
        calendar.turn(CalendarSide.YEARS)
        assertEquals(CalendarSide.DAYS, calendar.side)
        calendar.turn(CalendarSide.MONTHS)
        calendar.open(MAY)
        assertEquals("A month chosen: its days", CalendarSide.DAYS to MAY, calendar.side to calendar.month)
        assertEquals((2009..2026).toList(), calendar.years)
    }

    @Test fun aDayIsSaidWhole() {
        assertEquals("20 May 2026", words.say(LocalDate.parse("2026-05-20")))
        val russian = with(words) { CalendarWords(months, weekdays, arrows, heading, today, said(Locale("ru"))) }
        assertEquals("20 мая 2026", russian.say(LocalDate.parse("2026-05-20")))
    }

    private companion object {
        fun said(locale: Locale): DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", locale)

        const val LATEST = "2026-12-27"
        val MAY: YearMonth = YearMonth.of(2026, 5)
    }
}
