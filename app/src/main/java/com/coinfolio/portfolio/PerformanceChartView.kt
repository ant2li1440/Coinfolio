package com.coinfolio.portfolio

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.ui.kit.Settles

/**
 * One chart of a [PerformanceSeries.Frame] as a view: [HistoryChart] draws it ([ChartState] holds what it
 * shows), answers the finger and the arrow keys and tells a screen reader what it shows. [listener] hears every
 * date picked, the first one at once; [onFingerDown] hears every finger that comes down on it, before the chart
 * answers it. When it comes on screen it can be drawn faint and fade in ([startFaint],
 * [fadeIn]), and draw its series in ([animateIn]); motion puts the fade at rest at once ([settle]).
 */
internal class PerformanceChartView(
    context: Context,
    // The emulator tests read the frame drawn here by name.
    private val frame: PerformanceSeries.Frame,
    type: Type,
    palette: AuroraTheme.Palette,
    selectedAt: Long,
    listener: Listener,
) : AbstractComposeView(context), Settles {
    enum class Type {
        /** Market value with the invested amount as a step line; the gap is profit or loss. */
        VALUE,

        /** Total profit in USD around zero. */
        PROFIT,

        /** Return on invested money and the time-weighted return of the period, in percent. */
        RETURN,

        /** Coin price, the break-even price and purchase markers. */
        PRICE,
    }

    /** Hears the date picked. */
    fun interface Listener {
        fun selected(point: PerformanceSeries.Point)
    }

    private val chart = ChartState(context, frame, type, palette, selectedAt, listener)
    private var fingerDown: Runnable? = null

    init {
        // A screen reader and the keyboard meet the chart's Compose node, which says what the chart shows, not
        // this clickable view around it.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [action] runs whenever a finger comes down on the chart, before the chart answers it. */
    fun onFingerDown(action: Runnable) {
        fingerDown = action
    }

    /** Draws the series from left to right once, the first time this chart is shown. */
    fun animateIn(millis: Long) = chart.animateIn(millis)

    /** Drawn [faint] from its first frame, until it fades in or is put at rest. */
    fun startFaint(faint: Float) = chart.startFaint(faint)

    /** Becomes opaque within [millis], from the next frame on, as a view's animation does. */
    fun fadeIn(millis: Long) = chart.fadeIn(millis)

    /** Opaque at once, from the next frame drawn. */
    override fun settle() = chart.settle()

    fun selectedPoint(): PerformanceSeries.Point? = chart.selectedPoint()

    @Composable override fun Content() {
        HistoryChart(chart, Modifier.fillMaxSize(), { fingerDown?.run() }) { performClick() }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        chart.layout(width, height)
    }

    companion object {
        /** A round step for an axis of [range] with about [count] steps. */
        @JvmStatic fun niceStep(range: Double, count: Int) = PerformanceChartPainter.niceStep(range, count)
    }
}
