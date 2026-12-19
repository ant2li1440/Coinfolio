package com.coinfolio.portfolio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chart's value axis: room past the values drawn, round marks, and no needless drama near zero. */
class ChartScaleTest {
    private fun returns(min: Double, max: Double) = ChartScale.of(min, max, true, -100.0, 2.0)

    @Test
    fun aFallOf80PercentReadsOnAnAxisDownToMinus100() {
        val scale = returns(-80.0, 0.0)
        assertEquals(-100.0, scale.low, 0.0)
        assertEquals(0.0, scale.high, 0.0)
        assertArrayEquals(doubleArrayOf(-100.0, -75.0, -50.0, -25.0, 0.0), scale.marks(), 1e-9)
    }

    @Test
    fun aGainOf90PercentReadsOnAnAxisUpTo100() {
        val scale = returns(0.0, 90.0)
        assertEquals(0.0, scale.low, 0.0)
        assertEquals(100.0, scale.high, 0.0)
    }

    @Test
    fun aReturnsAxisNeverGoesBelowMinus100() {
        val scale = returns(-95.0, 3.0)
        assertEquals(-100.0, scale.low, 0.0)
        assertTrue("Room above the highest", scale.high > 3.0)
        assertTrue("Zero is marked", scale.marks().any { it == 0.0 })
    }

    @Test
    fun theLineNeverRunsAlongTheTopOrBottomEdge() {
        for ((min, max) in listOf(-37.0 to 12.0, -3.2 to 41.0, -61.0 to -2.0)) {
            val scale = returns(min, max)
            assertTrue("Room under $min", scale.low < min)
            assertTrue("Room over $max", scale.high > max)
        }
    }

    @Test
    fun valuesHardlyChangingAroundZeroStayCalm() {
        val scale = returns(-0.3, 0.4)
        assertTrue("At least a point below", scale.low <= -1.0)
        assertTrue("At least a point above", scale.high >= 1.0)
        assertTrue("Zero is marked", scale.marks().any { it == 0.0 })
    }

    @Test
    fun aValueFitsItsRangeWithoutStartingAtZero() {
        val scale = ChartScale.of(50_000.0, 60_000.0, false, 0.0, 1_200.0)
        assertTrue("Near the lowest: ${scale.low}", scale.low > 48_000.0 && scale.low < 50_000.0)
        assertTrue("Near the highest: ${scale.high}", scale.high > 60_000.0 && scale.high < 62_000.0)
        assertArrayEquals(doubleArrayOf(50_000.0, 52_500.0, 55_000.0, 57_500.0, 60_000.0), scale.marks(), 1e-6)
    }

    @Test
    fun aFallFromJustAboveZeroLeavesNoEmptyStepOverZero() {
        val scale = returns(-80.4, 0.4)
        assertEquals(-100.0, scale.low, 0.0)
        assertTrue("Room over the highest, less than a step: ${scale.high}", scale.high > 0.4 && scale.high < 10.0)
        assertArrayEquals(doubleArrayOf(-100.0, -75.0, -50.0, -25.0, 0.0), scale.marks(), 1e-9)
    }

    @Test
    fun aGainOfAlmost100PercentEndsJustOverIt() {
        val scale = returns(0.0, 93.0)
        assertEquals(0.0, scale.low, 0.0)
        assertTrue("Just over the highest: ${scale.high}", scale.high > 93.0 && scale.high < 110.0)
        assertArrayEquals(doubleArrayOf(0.0, 25.0, 50.0, 75.0, 100.0), scale.marks(), 1e-9)
    }

    @Test
    fun theRoundStepNearestToFourStepsWins() {
        val scale = returns(-37.0, 12.0)
        assertArrayEquals(doubleArrayOf(-40.0, -20.0, 0.0, 20.0), scale.marks(), 1e-9)
        val loss = returns(-23.0, 15.0)
        assertArrayEquals(doubleArrayOf(-30.0, -20.0, -10.0, 0.0, 10.0, 20.0), loss.marks(), 1e-9)
    }

    @Test
    fun anAxisIsSplitIntoThreeToSixSteps() {
        for ((min, max) in listOf(-80.0 to 0.0, 0.0 to 90.0, -0.3 to 0.4, 1.0 to 1_000_000.0, -7.0 to -6.9)) {
            val steps = returns(min, max).marks().size - 1
            assertTrue("$min..$max: $steps steps", steps in 3..6)
        }
    }

    @Test
    fun aValueNeverGoesBelowZero() {
        assertEquals(0.0, ChartScale.of(10.0, 1_000.0, false, 0.0, 20.0).low, 0.0)
    }

    @Test
    fun aValueThatNeverChangesSitsInTheMiddle() {
        val scale = ChartScale.of(1_000.0, 1_000.0, false, 0.0, 20.0)
        assertTrue(scale.low < 1_000.0 && scale.high > 1_000.0)
        assertEquals("Halfway", 0.5, (1_000.0 - scale.low) / (scale.high - scale.low), 0.01)
    }

    @Test
    fun noValuesGiveAnAxisFromZeroToOne() {
        val scale = ChartScale.of(Double.NaN, Double.NaN, false, 0.0, 0.0)
        assertEquals(0.0, scale.low, 0.0)
        assertEquals(1.0, scale.high, 0.0)
    }

    @Test
    fun marksAreRoundMultiplesOfTheStep() {
        val scale = ChartScale.of(-1_234.0, 5_678.0, true, Double.NEGATIVE_INFINITY, 100.0)
        for (mark in scale.marks()) assertEquals(0.0, Math.IEEEremainder(mark, scale.step), 1e-6)
        assertTrue(scale.marks().first() >= scale.low && scale.marks().last() <= scale.high)
    }
}
