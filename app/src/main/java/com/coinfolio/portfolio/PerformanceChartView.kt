package com.coinfolio.portfolio

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.ui.kit.Settles

/**
 * One chart of a [PerformanceSeries.Frame] as a view: [HistoryChart] draws it ([ChartState] holds what it shows).
 * A sideways drag or a tap picks the date under the finger (the page keeps still meanwhile), the arrow keys step
 * through the dates, and a screen reader hears what the chart shows and how to use it. [listener] hears every date
 * picked, the first one at once. When it comes on screen it can be drawn faint and fade in ([startFaint],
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
    private var touches: OnTouchListener? = null

    init {
        // The chart itself takes the keyboard's focus, as one control; a screen reader meets its
        // Compose node, which says what the chart shows.
        isFocusable = true
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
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
        HistoryChart(chart, Modifier.fillMaxSize()) { performClick() }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        chart.layout(width, height)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return super.onKeyDown(keyCode, event)
        }
        chart.step(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
        return true
    }

    /** A page's touch listener sees every touch first, as with any View, before the chart answers it. */
    override fun setOnTouchListener(listener: OnTouchListener?) {
        touches = listener
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        touches?.onTouch(this, event) == true || super.dispatchTouchEvent(event)

    companion object {
        /** A round step for an axis of [range] with about [count] steps. */
        @JvmStatic fun niceStep(range: Double, count: Int) = PerformanceChartPainter.niceStep(range, count)
    }
}
