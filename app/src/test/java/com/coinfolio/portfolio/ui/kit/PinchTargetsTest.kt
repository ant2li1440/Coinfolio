package com.coinfolio.portfolio.ui.kit

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Which chart of a page two fingers stretch (PinchZoom): of the charts of one kind the one held last, so a chart
 * drawn anew takes the place of the one before it whichever of the two comes or goes first; charts of another kind
 * (the bars of the months beside the history's chart) are told apart.
 */
class PinchTargetsTest {
    private val pinch = PinchZoom()

    private fun chart(kind: String = PinchZoom.CHART) = PinchZoom.Target(
        object : PinchZoom.Stretch {
            override fun stretch(apart: Float, from: Float, at: Float) = false

            override fun rest() = Unit
        },
        kind,
    ) { it }

    @Test fun theChartHeldLastIsTheOneThatStretches() {
        val first = chart()
        val second = chart()
        assertNull(pinch.held(PinchZoom.CHART))
        pinch.hold(first)
        pinch.hold(second)
        assertSame(second, pinch.held(PinchZoom.CHART))
        // The one before it goes only now: the new one stays.
        pinch.release(first)
        assertSame(second, pinch.held(PinchZoom.CHART))
        pinch.release(second)
        assertNull(pinch.held(PinchZoom.CHART))
    }

    @Test fun aChartHeldAgainIsTheLastAgain() {
        val first = chart()
        val second = chart()
        pinch.hold(first)
        pinch.hold(second)
        pinch.hold(first)
        assertSame(first, pinch.held(PinchZoom.CHART))
        pinch.release(first)
        assertSame("Held once, however often it asked", second, pinch.held(PinchZoom.CHART))
    }

    @Test fun chartsOfAnotherKindAreToldApart() {
        val history = chart()
        val bars = chart(BARS)
        pinch.hold(history)
        pinch.hold(bars)
        assertSame(history, pinch.held(PinchZoom.CHART))
        assertSame(bars, pinch.held(BARS))
        pinch.release(history)
        assertNull(pinch.held(PinchZoom.CHART))
        assertSame(bars, pinch.held(BARS))
    }

    private companion object {
        const val BARS = "months"
    }
}
