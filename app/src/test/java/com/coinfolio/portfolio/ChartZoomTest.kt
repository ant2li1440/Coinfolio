package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which days two fingers leave on the chart of the value history ([ChartZoom]): fewer as they spread, more as they
 * close, by the square of their distance, between 7 days and the whole history; a period offered where the days are
 * its own and end today; and the 24 hours past the last 7 days. The days are those around the fingers: at the right
 * end of the chart today stays, at the left its first day, between them the day under the fingers, and fingers
 * moved sideways slide the days with them.
 */
class ChartZoomTest {
    private val zoom = ChartZoom()

    /** What the chart shows: a period offered, or [days] days that end [back] days before today. */
    private var period = "all"
    private var days = 0
    private var back = 0

    /** How far along the chart the fingers' middle was at their last move; null while they are lifted. */
    private var middle: Float? = null

    /**
     * The fingers move [apart] over the chart shown, their middle going to [at] this far along it from where it was
     * (at the right end of the chart unless told: today stays), and the chart takes what they leave on it; null
     * when it stays.
     */
    private fun pinch(apart: Float, spans: Map<String, Int> = LONG, at: Float = TODAY): ChartZoom.Shown? {
        val from = middle ?: at
        middle = at
        val shown = zoom.pinch(apart, from, at, ChartZoom.Over(period, days, back), spans) ?: return null
        shown.period?.let { period = it }
        days = shown.days
        back = shown.back
        return shown
    }

    /** The fingers lift: the next ones come down wherever they are told to be. */
    private fun lift() {
        zoom.rest()
        middle = null
    }

    /** What the chart shows, as words: the period, or the days and how long before today they end. */
    private fun shown() = when {
        days == 0 -> period
        back == 0 -> "$days days"
        else -> "$days days, $back back"
    }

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
        assertNull("No place along the chart", pinch(2f, at = Float.NaN))
        middle = null
        assertNull("No history to stretch", pinch(2f, emptyMap()))
        assertEquals("all", shown())
    }

    /**
     * Fingers spread between the ends of the chart leave the days around them: the day under their middle stays
     * under it, so the chart ends before today, and no period is felt on the way (none is shown).
     */
    @Test fun fingersSpreadOverThePastLeaveThePastOnTheChart() {
        // Over 1500 days, 0.4 along: 899.4 days before today. A quarter of the days around it: 375 from 1049 days
        // ago to 675 days ago, where 0.4 along is that day again.
        val past = pinch(2f, at = .4f)!!
        assertNull(past.period)
        assertEquals(375, past.days)
        assertEquals(675, past.back)
        assertFalse("Three years were passed, but these are not the last ones", past.tick)
        // On in the same place: 94 days around the same day.
        val closer = pinch(2f, at = .4f)!!
        assertEquals("375 / 4, rounded", 94, closer.days)
        assertEquals("899.4 - 0.6 × 92.75, rounded", 844, closer.back)
        assertEquals("94 days, 844 back", shown())
    }

    /** Pinched together again, the chart grows around the fingers until it is the whole history: «all», felt. */
    @Test fun fingersPinchedOverThePastGrowTheChartAroundThemUpToTheWholeHistory() {
        days = 375
        back = 675
        // 1.5625 times the days, around the day 0.4 along (899.4 days ago): 586 of them, ending 548.4 days ago.
        val more = pinch(.8f, at = .4f)!!
        assertEquals(586, more.days)
        assertEquals(548, more.back)
        assertFalse(more.tick)
        val all = pinch(.5f, at = .4f)!!
        assertEquals("all", all.period)
        assertEquals(0, all.days)
        assertEquals(0, all.back)
        assertTrue("The whole history is a period reached", all.tick)
    }

    /** In the last fifth of the chart the fingers hold its right end: the days end where they did. */
    @Test fun fingersNearTheRightEndKeepTheLastDayInPlace() {
        val last = pinch(2f, at = .85f)!!
        assertEquals(375, last.days)
        assertEquals("Today stays", 0, last.back)
        assertTrue("Three years were passed, of the last days: felt", last.tick)
        // A chart of the past keeps its last day too.
        back = 300
        val past = pinch(2f, at = .85f)!!
        assertEquals(94, past.days)
        assertEquals(300, past.back)
    }

    /** In the first fifth of the chart the fingers hold its left end: the days start where they did. */
    @Test fun fingersNearTheLeftEndKeepTheFirstDayInPlace() {
        val first = pinch(2f, at = .1f)!!
        assertEquals(375, first.days)
        assertEquals("The first 375 days of 1500", 1125, first.back)
        val on = pinch(2f, at = .1f)!!
        assertEquals(94, on.days)
        assertEquals("The first 94", 1406, on.back)
    }

    /**
     * Fingers moved sideways together slide the days with them, by as much of the chart as they have moved: to the
     * right, earlier days come in. Back where the days end today and are a period's, that period is shown, felt.
     */
    @Test fun fingersMovedSidewaysSlideTheDays() {
        period = "1m"
        assertNull("Where the fingers come down nothing moves", pinch(1f, at = .5f))
        val earlier = pinch(1f, at = .7f)!!
        assertNull(earlier.period)
        assertEquals(31, earlier.days)
        assertEquals("A fifth of the 30 days between the first and the last", 6, earlier.back)
        assertFalse(earlier.tick)
        val again = pinch(1f, at = .5f)!!
        assertEquals("1m", again.period)
        assertEquals(0, again.days)
        assertEquals(0, again.back)
        assertTrue("The month is shown again", again.tick)
    }

    @Test fun smallSlidesAddUp() {
        period = "1m"
        assertNull(pinch(1f, at = .5f))
        assertNull("A hundredth of the chart: 0.3 of a day", pinch(1f, at = .51f))
        val second = pinch(1f, at = .52f)!!
        assertEquals("0.6 of a day, rounded", 1, second.back)
        assertEquals(31, second.days)
    }

    /** The days slide as far as the history goes and no farther, and the whole history does not slide at all. */
    @Test fun theDaysSlideNoFartherThanTheHistoryGoes() {
        assertNull(pinch(1f, at = .3f))
        assertNull("All of it is on the chart", pinch(1f, at = .7f))
        lift()
        days = 375
        back = 1100
        assertNull(pinch(1f, at = .4f))
        val first = pinch(1f, at = .6f)!!
        assertEquals("74.8 days more would start before the history: its first 375 days", 1125, first.back)
        assertNull("No farther", pinch(1f, at = .8f))
        lift()
        back = 20
        assertNull(pinch(1f, at = .6f))
        val today = pinch(1f, at = .4f)!!
        assertEquals("74.8 days less would end after today", 0, today.back)
        assertEquals(375, today.days)
        assertFalse("375 days are no period", today.tick)
        lift()
        // Days kept from a longer history: over this one they are its first 375 days, and nothing has moved.
        back = 5000
        assertNull("Its first days already", pinch(1f, at = .5f))
    }

    /** An end the fingers hold where the history ends stays there, though they move sideways as they spread. */
    @Test fun anEndHeldAtTheEndOfTheHistoryDoesNotSlide() {
        period = "1m"
        assertNull(pinch(1f, at = .85f))
        assertNull("Today stays under fingers at the right end", pinch(1f, at = .95f))
        val week = pinch(2f, at = .82f)!!
        assertEquals("31 / 4, rounded", 8, week.days)
        assertEquals("And as they spread", 0, week.back)
        lift()
        days = 375
        back = 1125
        assertNull(pinch(1f, at = .15f))
        assertNull("The first day stays under fingers at the left end", pinch(1f, at = .05f))
        lift()
        // Held ends that are not the history's slide like any other place.
        back = 500
        assertNull(pinch(1f, at = .9f))
        assertEquals("A tenth of 374 days later", 463, pinch(1f, at = .8f)!!.back)
    }

    /** The 24 hours are the last ones: days that end before today stay 7 at the least. */
    @Test fun daysThatEndBeforeTodayDoNotStepToThe24Hours() {
        days = 7
        back = 100
        assertNull(pinch(3f, at = .4f))
        assertNull(pinch(3f, at = .4f))
        assertEquals("7 days, 100 back", shown())
        // Nothing under 7 days was asked for, so nothing is owed back: half as far apart, four times the days,
        // around the day 0.4 along (103.6 days ago).
        assertEquals(28, pinch(.5f, at = .4f)!!.days)
        assertEquals("28 days, 87 back", shown())
        lift()
        // The last 7 days do, wherever the fingers are over them.
        back = 0
        days = 0
        period = "7d"
        assertNull(pinch(1.2f, at = .5f))
        assertEquals("1d", pinch(1.2f, at = .5f)!!.period)
    }

    /** A place past an end of the chart is that end. */
    @Test fun fingersPastAnEndOfTheChartAreAtThatEnd() {
        assertEquals(0, pinch(2f, at = 1.4f)!!.back)
        lift()
        period = "all"
        days = 0
        back = 0
        assertEquals(1125, pinch(2f, at = -.3f)!!.back)
    }

    private companion object {
        /** Fingers at the right end of the chart: its last day stays where it is. */
        const val TODAY = 1f

        /** The days of each period of a history of 1500 days. */
        val LONG = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 1500)

        /** A history of 200 days: a year and three years are more than there is. */
        val MIDDLE = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 200)

        /** A history of three days: every period is more than there is. */
        val SHORT = linkedMapOf("7d" to 7, "1m" to 31, "3m" to 92, "1y" to 365, "3y" to 1096, "all" to 3)
    }
}
