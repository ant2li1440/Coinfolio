package com.coinfolio.portfolio.ui.analytics

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which months the bars of «Прибыль по месяцам» show as two fingers stretch them: fewer or more by the square of the
 * fingers' distance, from the fewest (three) to the whole history, around the month under the fingers, an end near
 * them held, slid with fingers moved sideways; a tick at the fewest, every half a year and all. And where the months'
 * names go under more bars than a year's.
 */
class MonthsZoomTest {
    private val zoom = MonthsZoom()

    /** What the bars show, of a history of [whole] months. */
    private var shown = MonthsWindow.LAST_YEAR
    private var whole = FOUR_YEARS

    /** How far along the bars the fingers' middle was at their last move; null while they are lifted. */
    private var middle: Float? = null

    /**
     * The fingers move [apart] over the bars, their middle going to [at] this far along them from where it was (at
     * the right end unless told: the latest month stays), and the bars take what they leave; null when they stay.
     */
    private fun pinch(apart: Float, at: Float = RIGHT): MonthsZoom.Left? {
        val from = middle ?: at
        middle = at
        return zoom.pinch(apart, from, at, shown, whole)?.also { shown = it.window }
    }

    /** The fingers lift: the next ones come down wherever they are told to be. */
    private fun lift() {
        zoom.rest()
        middle = null
    }

    @Test fun fingersSpreadApartLeaveFewerMonthsByTheSquareOfTheirDistance() {
        shown = MonthsWindow(24, 0)
        assertEquals(MonthsWindow(6, 0), pinch(2f)?.window)
        lift()
        shown = MonthsWindow(24, 0)
        assertEquals("Half as far again: 24 / 2.25", MonthsWindow(11, 0), pinch(1.5f)?.window)
    }

    @Test fun noFewerThanThreeMonthsAreLeft() {
        assertEquals(MonthsWindow(3, 0), pinch(10f)?.window)
        assertNull("They stay as they are", pinch(2f))
        assertEquals(MonthsWindow(3, 0), shown)
    }

    @Test fun fingersPinchedTogetherLeaveMoreMonthsUpToTheWholeHistory() {
        whole = 30
        assertEquals("A quarter as far: sixteen times, but there are thirty", MonthsWindow(30, 0), pinch(.25f)?.window)
        assertNull(pinch(.5f))
        lift()
        shown = MonthsWindow.LAST_YEAR
        assertEquals("Half as far apart: four times, were there as many", MonthsWindow(30, 0), pinch(.5f)?.window)
    }

    @Test fun aShortHistoryShowsAllItHas() {
        whole = 2
        assertEquals(MonthsWindow(2, 0), MonthsWindow.LAST_YEAR.within(2))
        assertNull("Two months stay two", pinch(3f))
        assertNull(pinch(.3f))
        assertEquals(listOf(2), MonthsWindow.marks(2))
    }

    @Test fun smallMovesAddUp() {
        // Each move 2% farther apart: 12 / 1.0404 is 11.53, still twelve bars; then 11.09: eleven.
        assertNull(pinch(1.02f))
        assertEquals(MonthsWindow(11, 0), pinch(1.02f)?.window)
        assertNull("10.66", pinch(1.02f))
        assertEquals(MonthsWindow(10, 0), pinch(1.02f)?.window)
    }

    @Test fun newFingersStartFromTheBarsOnScreen() {
        assertNull(pinch(1.02f))
        lift()
        assertNull("Not from the 11.53 the fingers before had asked for", pinch(1.02f))
        assertEquals(MonthsWindow.LAST_YEAR, shown)
    }

    @Test fun barsChangedMeanwhileAreWhereTheFingersGoOnFrom() {
        assertEquals(MonthsWindow(11, 0), pinch(1.05f)?.window)
        // A step made by a screen reader's action while the fingers are down.
        shown = MonthsWindow(24, 0)
        assertEquals("24 / 1.0404", MonthsWindow(23, 0), pinch(1.02f)?.window)
    }

    @Test fun theBarsStretchAroundTheMonthUnderTheFingers() {
        shown = MonthsWindow(24, 0)
        // The middle of 24 bars is 12 months before the end; of the 6 left, 3 are after it.
        assertEquals(MonthsWindow(6, 9), pinch(2f, at = HALFWAY)?.window)
        lift()
        // Pinched back there: the 24 again, where they were.
        assertEquals(MonthsWindow(24, 0), pinch(.5f, at = HALFWAY)?.window)
    }

    @Test fun anEndNearTheFingersStaysWhereItIs() {
        shown = MonthsWindow(24, 12)
        assertEquals("The last month shown stays the last", MonthsWindow(6, 12), pinch(2f, at = .9f)?.window)
        lift()
        shown = MonthsWindow(24, 12)
        assertEquals("The first month shown stays the first", MonthsWindow(6, 30), pinch(2f, at = .1f)?.window)
    }

    @Test fun pinchedTogetherTheBarsGoNoFartherThanTheHistory() {
        shown = MonthsWindow(12, 36)
        // At their left, where the history starts: the bars grow to the right.
        assertEquals(MonthsWindow(48, 0), pinch(.5f, at = .1f)?.window)
        lift()
        shown = MonthsWindow(12, 34)
        // Twice as many around their middle would start four months before the history does.
        assertEquals(MonthsWindow(24, 24), pinch(sqrt(.5f), at = HALFWAY)?.window)
    }

    @Test fun fingersMovedSidewaysSlideTheMonths() {
        pinch(1f, at = HALFWAY)
        // A quarter of twelve bars to the right: three earlier months come in.
        assertEquals(MonthsWindow(12, 3), pinch(1f, at = .75f)?.window)
        assertEquals("And back", MonthsWindow(12, 0), pinch(1f, at = HALFWAY)?.window)
        assertNull("No later months than the latest", pinch(1f, at = .3f))
    }

    @Test fun anEndHeldAtTheEndOfTheHistoryDoesNotSlide() {
        pinch(1f, at = .85f)
        assertNull(pinch(1f, at = .95f))
        assertEquals(MonthsWindow.LAST_YEAR, shown)
    }

    @Test fun aTickIsFeltAtTheFewestEveryHalfAYearAndAll() {
        assertEquals(listOf(3, 6, 12, 18, 24, 30), MonthsWindow.marks(30))
        assertEquals(listOf(3, 6, 7), MonthsWindow.marks(7))
        assertFalse("Eleven is no mark", pinch(1.05f)!!.tick)
        assertTrue("Six is passed on the way to five", pinch(sqrt(11f / 5))!!.tick)
        assertTrue("The fewest are reached", pinch(4f)!!.tick)
        lift()
        whole = 30
        shown = MonthsWindow(13, 0)
        assertFalse(pinch(sqrt(13f / 17))!!.tick)
        assertTrue("Eighteen is passed", pinch(sqrt(17f / 19))!!.tick)
        assertTrue("All of them are reached", pinch(.1f)!!.tick)
    }

    @Test fun fingersThatAreNowhereChangeNothing() {
        assertNull(zoom.pinch(0f, HALFWAY, HALFWAY, shown, whole))
        assertNull(zoom.pinch(Float.NaN, HALFWAY, HALFWAY, shown, whole))
        assertNull(zoom.pinch(2f, Float.NaN, HALFWAY, shown, whole))
        assertNull(zoom.pinch(2f, HALFWAY, Float.POSITIVE_INFINITY, shown, whole))
        assertNull("No history", zoom.pinch(2f, HALFWAY, HALFWAY, shown, 0))
        assertEquals("Then real fingers start from the bars", MonthsWindow(3, 0), pinch(2f)?.window)
    }

    @Test fun theMonthsShownAreThoseTheHistoryHas() {
        assertEquals(MonthsWindow(12, 0), MonthsWindow(12, 0).within(FOUR_YEARS))
        assertEquals("No more than all", MonthsWindow(30, 0), MonthsWindow(60, 5).within(30))
        assertEquals("No fewer than three", MonthsWindow(3, 10), MonthsWindow(1, 10).within(30))
        assertEquals("No farther back than the first month", MonthsWindow(12, 18), MonthsWindow(12, 40).within(30))
        assertEquals("Nor ahead of the latest", MonthsWindow(12, 0), MonthsWindow(12, -4).within(30))
    }

    @Test fun aStepGoesToTheNextMark() {
        assertEquals(MonthsWindow(18, 0), MonthsWindow.LAST_YEAR.stepped(30, more = true))
        assertEquals(MonthsWindow(6, 0), MonthsWindow.LAST_YEAR.stepped(30, more = false))
        assertEquals(MonthsWindow(12, 0), MonthsWindow(7, 0).stepped(30, more = true))
        assertEquals(MonthsWindow(6, 0), MonthsWindow(7, 0).stepped(30, more = false))
        assertEquals("All there are", MonthsWindow(30, 0), MonthsWindow(24, 0).stepped(30, more = true))
        assertNull(MonthsWindow(30, 0).stepped(30, more = true))
        assertNull(MonthsWindow(3, 0).stepped(30, more = false))
        assertEquals("The months end where they did, as far as there is room", MonthsWindow(18, 12),
            MonthsWindow(12, 18).stepped(30, more = true))
        assertEquals(MonthsWindow(6, 18), MonthsWindow(12, 18).stepped(30, more = false))
    }

    @Test fun moreBarsThanAYearsHaveFewerNames() {
        assertEquals(listOf(1, 1, 3, 3, 6, 6, 12), listOf(3, 12, 13, 36, 37, 72, 73).map(MonthsWindow::labelStep))
        // November to May, a name a quarter: the first bars have none, then January and April start a run each.
        val months = listOf(11, 12, 1, 2, 3, 4, 5)
        assertEquals(listOf(2, 3, 2), MonthsWindow.labelRuns(months, 3))
        assertEquals(listOf(false, true, true), listOf(11, 1, 4).map { MonthsWindow.labelled(it, 3) })
        assertEquals("A name a bar", List(7) { 1 }, MonthsWindow.labelRuns(months, 1))
        assertEquals("A name a year: only January", listOf(2, 5), MonthsWindow.labelRuns(months, 12))
        assertEquals("A name half a year: January and July", listOf(true, true, false),
            listOf(1, 7, 4).map { MonthsWindow.labelled(it, 6) })
    }

    /**
     * A mark is felt when the months reach it or pass it, growing or shrinking, not when they leave it: in two years
     * the marks are 3, 6, 12, 18 and 24 months.
     */
    @Test fun aMarkIsFeltWhenReachedOrPassedNotWhenLeft() {
        assertTrue(MonthsWindow.marked(5, 6, TWO_YEARS))
        assertTrue(MonthsWindow.marked(5, 7, TWO_YEARS))
        assertTrue(MonthsWindow.marked(7, 6, TWO_YEARS))
        assertTrue(MonthsWindow.marked(8, 5, TWO_YEARS))
        assertFalse(MonthsWindow.marked(6, 7, TWO_YEARS))
        assertFalse(MonthsWindow.marked(6, 5, TWO_YEARS))
        assertFalse(MonthsWindow.marked(7, 8, TWO_YEARS))
    }

    private companion object {
        const val FOUR_YEARS = 48
        const val TWO_YEARS = 24
        const val RIGHT = 1f
        const val HALFWAY = .5f
    }
}
