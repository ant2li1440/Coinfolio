package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How many days two fingers leave on the chart of the value history ([ChartZoom]): fewer as they spread, more as
 * they close, by the square of their distance, between 7 days and the whole history; a period offered where the
 * days are its own; and the 24 hours past the 7 days.
 */
class ChartZoomTest {
    private val zoom = ChartZoom()

    /** What the chart shows: a period offered, or the last [days] days. */
    private var period = "all"
    private var days = 0

    /** The fingers move [apart] over the chart shown, which takes what they leave on it; null when it stays. */
    private fun pinch(apart: Float, spans: Map<String, Int> = LONG): ChartZoom.Shown? {
        val shown = zoom.pinch(apart, period, days, spans) ?: return null
        shown.period?.let { period = it }
        days = shown.days
        return shown
    }

    /** What the chart shows, as words: the period, or the days. */
    private fun shown() = if (days > 0) "$days days" else period

    @Test fun fingersTwiceAsFarApartLeaveAQuarterOfTheDays() {
        val quarter = pinch(2f)!!
        assertNull("No period is 375 days", quarter.period)
        assertEquals(375, quarter.days)
        assertTrue("Three years were passed on the way", quarter.tick)
        val sixteenth = pinch(2f)!!
        assertEquals("375 / 4, rounded", 94, sixteenth.days)
        assertTrue("A year was passed", sixteenth.tick)
        assertTrue("Three months were passed", pinch(1.25f)!!.tick)
        assertEquals("60 days", shown())
        assertFalse("No period between 60 and 42 days", pinch(1.2f)!!.tick)
        assertEquals("42 days", shown())
    }

    @Test fun fingersHalfAsFarApartLeaveFourTimesTheDays() {
        period = "1m"
        val more = pinch(.5f)!!
        assertEquals("31 × 4", 124, more.days)
        assertTrue("Three months were passed", more.tick)
        assertEquals("124 × 4", 496, pinch(.5f)!!.days)
    }

    @Test fun smallMovesAddUp() {
        period = "1m"
        days = 10
        // A hundredth farther apart leaves 9.8 days, then 9.6: still 10 when rounded. The third leaves 9.4.
        assertNull(pinch(1.01f))
        assertNull(pinch(1.01f))
        val third = pinch(1.01f)!!
        assertEquals(9, third.days)
        assertFalse(third.tick)
    }

    @Test fun theDaysOfAPeriodOfferedAreThatPeriod() {
        // 1500 days stretched to 365: the square root of 1500 / 365 times farther apart.
        val year = pinch(2.0272f)!!
        assertEquals("1y", year.period)
        assertEquals(0, year.days)
        assertTrue("A period reached is felt", year.tick)
        assertEquals("1y", shown())
    }

    @Test fun theWholeHistoryIsTheMostAndPinchingOnDoesNothing() {
        period = "3y"
        val all = pinch(.1f)!!
        assertEquals("all", all.period)
        assertEquals(0, all.days)
        assertTrue(all.tick)
        assertNull("Nothing longer than all", pinch(.5f))
        // What the fingers asked for past the whole history is not owed back: spreading shortens at once.
        assertEquals("1500 / 1.21, rounded", 1240, pinch(1.1f)!!.days)
    }

    @Test fun sevenDaysAreTheFewestAndFingersSpreadOnStepToThe24Hours() {
        period = "1m"
        assertEquals("31 / 4, rounded", 8, pinch(2f)!!.days)
        val week = pinch(1.1f)!!
        assertEquals("7d", week.period)
        assertTrue(week.tick)
        assertNull("Under 7 days the chart stays, until half of them would be left", pinch(1.2f))
        val hours = pinch(1.2f)!!
        assertEquals("1d", hours.period)
        assertEquals(0, hours.days)
        assertTrue(hours.tick)
        assertNull("Nothing shorter than the 24 hours", pinch(3f))
    }

    @Test fun fingersPinchedOverThe24HoursStepBackToSevenDaysAndOn() {
        period = "1d"
        assertNull("Not twice as long yet", pinch(.8f))
        val week = pinch(.8f)!!
        assertEquals("7d", week.period)
        assertTrue(week.tick)
        val more = pinch(.5f)!!
        assertEquals("On from 7 days in the same pinch", 28, more.days)
        assertFalse(more.tick)
    }

    @Test fun fingersLiftedStartFromTheChartOnScreen() {
        period = "1m"
        days = 10
        assertNull(pinch(1.01f))
        assertNull(pinch(1.01f))
        zoom.rest()
        assertNull("The 9.6 days asked for before are forgotten: 9.8 again", pinch(1.01f))
        assertEquals("10 days", shown())
    }

    /** A period chosen in the row while the fingers are lifted, though they were not told to have lifted. */
    @Test fun anotherChartThanTheOneTheFingersLeftIsStretchedFromItself() {
        period = "7d"
        assertEquals("1d", pinch(2f)!!.period)
        period = "all"
        assertEquals("From the whole history, not from the 24 hours left before", 375, pinch(2f)!!.days)
    }

    /** A history of three days: every period shows all of it, and it only steps to the 24 hours and back. */
    @Test fun aHistoryShorterThanSevenDaysOnlyStepsToThe24HoursAndBack() {
        period = "1y"
        assertNull("Nothing longer", pinch(.5f, SHORT))
        assertNull("Not half of the three days yet", pinch(1.2f, SHORT))
        assertEquals("1d", pinch(1.3f, SHORT)!!.period)
        val back = pinch(.5f, SHORT)!!
        assertEquals("all", back.period)
        assertEquals(0, back.days)
    }

    @Test fun aPeriodLongerThanTheHistoryStretchesFromTheWholeHistory() {
        period = "3y"
        val shorter = pinch(2f, MIDDLE)
        assertNotNull(shorter)
        assertEquals("200 / 4", 50, shorter!!.days)
    }

    @Test fun fingersThatAreNowhereChangeNothing() {
        assertNull(pinch(0f))
        assertNull(pinch(-1f))
        assertNull(pinch(Float.NaN))
        assertNull(pinch(Float.POSITIVE_INFINITY))
        assertNull("No history to stretch", pinch(2f, emptyMap()))
        assertEquals("all", shown())
    }

    private companion object {
        /** The days of each period of a history of 1500 days. */
        val LONG = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 1500)

        /** A history of 200 days: a year and three years are more than there is. */
        val MIDDLE = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 200)

        /** A history of three days: every period is more than there is. */
        val SHORT = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 3)
    }
}
