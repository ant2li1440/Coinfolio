package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.imports.FileDates.Order
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Times of trades as files write them, and the day each was for the user. */
class FileDatesTest {
    /** UTC+3 all year. */
    private val moscow = FileDates(ZoneId.of("Europe/Moscow"))

    /** UTC-5 until the second Sunday of March 2024 (2:00 there), UTC-4 after it. */
    private val newYork = FileDates(ZoneId.of("America/New_York"))

    private val utc = FileDates(ZoneOffset.UTC)

    @Test fun daysWrittenYearFirst() {
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10"))
        assertEquals("2024-03-10", moscow.dayOf("2024/03/10"))
        assertEquals("2024-03-09", moscow.dayOf("2024.3.9"))
        assertEquals("2024-03-10", moscow.dayOf("  2024-03-10 "))
    }

    /** A day without a time is the day the file says, wherever the user is. */
    @Test fun aDayWithoutATimeStaysThatDay() {
        assertEquals("2024-03-10", newYork.dayOf("2024-03-10"))
        assertEquals("2024-03-10", moscow.dayOf("10.03.2024"))
    }

    /** Exchanges write their times in UTC: late in the evening there is the next morning in Moscow. */
    @Test fun aTimeWithoutAZoneIsUtc() {
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10 20:59:59"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 21:00:00"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 22:30"))
        assertEquals("2024-03-09", newYork.dayOf("2024-03-10 03:00:00"))
        assertEquals("2024-03-10", newYork.dayOf("2024-03-10 07:00:00"))
        assertEquals("2024-03-10", utc.dayOf("2024-03-10T23:59:59.999"))
    }

    @Test fun aTimeWithItsZone() {
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10T22:30:00Z"))
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10T22:30:00+03:00"))
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10T02:00:00.123456+3"))
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10T22:30:00+3:30"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 21:00:00,5"))
        assertEquals("2024-03-09", newYork.dayOf("2024-03-10 01:30:00 +0300"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 23:00 UTC"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 23:00:00 (UTC)"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 20:00 GMT-5"))
        // Minutes of an offset count: 23:30 at UTC-4:30 is midnight in New York, at UTC-4 it would be 23:30.
        assertEquals("2024-03-11", newYork.dayOf("2024-03-10T23:30:00-04:30"))
    }

    @Test fun twelveHourClock() {
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10 12:00:00 AM"))
        assertEquals("2024-03-09", newYork.dayOf("2024-03-10 12:30 AM"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 11:30 PM"))
        assertEquals("2024-03-10", moscow.dayOf("2024-03-10 8:59:59 pm"))
        assertEquals("2024-03-09", newYork.dayOf("2024-03-10 12:30 am"))
        assertEquals("2024-03-11", moscow.dayOf("2024-03-10 9:00:00 PM"))
        val monthFirst = FileDates(ZoneId.of("America/New_York"), Order.MONTH_FIRST)
        assertEquals("2024-03-10", monthFirst.dayOf("3/10/2024 1:34:56 PM"))
    }

    @Test fun datesWrittenYearLast() {
        assertEquals("2024-03-10", moscow.dayOf("10/03/2024"))
        assertEquals("2024-03-10", moscow.dayOf("10-03-2024"))
        val monthFirst = FileDates(ZoneId.of("Europe/Moscow"), Order.MONTH_FIRST)
        assertEquals("2024-10-03", monthFirst.dayOf("10/03/2024"))
        assertEquals("2024-10-03", monthFirst.dayOf("10-03-2024 14:05"))
        // Points are never month first.
        assertEquals("2024-03-10", monthFirst.dayOf("10.03.2024"))
        assertEquals("2024-03-10", monthFirst.dayOf("10.03.2024 20:05"))
        assertEquals("2024-03-11", moscow.dayOf("10.03.2024 21:05"))
    }

    @Test fun secondsAndMillisecondsSince1970() {
        assertEquals("2024-03-10", moscow.dayOf("1710079509"))
        assertEquals("2024-03-10", moscow.dayOf("1710079509123"))
        assertEquals("2024-03-11", moscow.dayOf("1710111600"))
        assertEquals("2024-03-10", newYork.dayOf("1710111600000"))
    }

    @Test fun whatIsNoDayIsNot() {
        val texts = listOf(
            "", "abc", "2024-13-01", "2024-02-30", "2023-02-29", "2024-03-10 24:00", "2024-03-10 12:60",
            "2024-03-10 12", "2024-03-10X", "2024-03-10 12:00 XYZ", "2024-03-10 13:00 PM", "2024-03-10 0:30 AM",
            "03/10/24", "12345", "171007950", "2024-03/10", "10/03-2024", "32.01.2024", "2024-03-10T12:00:00+25",
        )
        for (text in texts) assertNull(text, moscow.dayOf(text))
    }

    @Test fun leapDays() {
        assertEquals("2024-02-29", moscow.dayOf("2024-02-29"))
        assertEquals("2024-03-01", moscow.dayOf("2024-02-29 21:00"))
    }

    @Test fun theOrderIsTheOneSomeDatesCanOnlyBeWrittenIn() {
        assertEquals(Order.DAY_FIRST, FileDates.orderOf(listOf("01/02/2024", "25/03/2024"), Order.MONTH_FIRST))
        assertEquals(Order.MONTH_FIRST, FileDates.orderOf(listOf("03/25/2024 1:00 PM", "01/02/2024"), Order.DAY_FIRST))
        assertEquals(Order.DAY_FIRST, FileDates.orderOf(listOf(" 13-01-2024 "), Order.MONTH_FIRST))
    }

    /**
     * 05/05/2024 is the same day in either order, and 00/05/2024 no day in either: the order matters to no date, so
     * the fallback is taken.
     */
    @Test fun datesTheSameDayEitherWayLeaveTheOrderToTheFallback() {
        val alike = listOf("05/05/2024", "12-12-2024", "00/05/2024", "2024-03-25", "1710079509", "BUY")
        assertEquals(Order.MONTH_FIRST, FileDates.orderOf(alike, Order.MONTH_FIRST))
        assertEquals(Order.DAY_FIRST, FileDates.orderOf(alike, Order.DAY_FIRST))
    }

    /** 01/02/2024 is the 1st of February day first, the 2nd of January month first: only the user knows which. */
    @Test fun aDateThatIsAnotherDayByEachOrderLeavesTheOrderToTheUser() {
        val either = listOf("01/02/2024", "12/11/2024", "2024-03-25", "1710079509", "BUY")
        assertNull(FileDates.orderOf(either, Order.MONTH_FIRST))
        assertNull(FileDates.orderOf(either, Order.DAY_FIRST))
        assertEquals(
            "One date that tells decides",
            Order.DAY_FIRST,
            FileDates.orderOf(listOf("01/02/2024", "13/02/2024"), Order.MONTH_FIRST),
        )
    }

    @Test fun datesWithPointsDoNotCountForTheOrder() {
        assertEquals(Order.MONTH_FIRST, FileDates.orderOf(listOf("25.03.2024", "04/04/2024"), Order.MONTH_FIRST))
        assertNull(FileDates.orderOf(listOf("25.03.2024", "03/04/2024"), Order.MONTH_FIRST))
    }

    @Test fun datesThatDisagreeHaveNoOrder() {
        assertNull(FileDates.orderOf(listOf("25/03/2024", "03/25/2024"), Order.DAY_FIRST))
    }
}
