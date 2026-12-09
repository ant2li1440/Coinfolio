package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PerformanceChartAxisTest {
    @Test public void axisStepsAreRoundNumbers() {
        assertEquals(2500, PerformanceChartPainter.niceStep(9000, 4), 1e-9);
        assertEquals(0.5, PerformanceChartPainter.niceStep(1.7, 4), 1e-12);
        assertEquals(20, PerformanceChartPainter.niceStep(61, 4), 1e-12);
        assertEquals(1, PerformanceChartPainter.niceStep(0, 4), 0);
        assertEquals(1, PerformanceChartPainter.niceStep(Double.NaN, 4), 0);
    }
}
