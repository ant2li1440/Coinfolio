package com.coinfolio.portfolio

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import com.coinfolio.portfolio.domain.PerformanceSeries

/**
 * One chart of a [PerformanceSeries.Frame] as a view: [HistoryChart] draws it ([state] holds what it shows
 * and how it moves), answers the finger and the arrow keys and tells a screen reader what it shows. [listener]
 * hears every date picked, the first one at once; [onFingerDown] hears every finger that comes down on it,
 * before the chart answers it. When it comes on screen motion fades [state] in and puts it at rest; the chart
 * can also be drawn faint and fade in here ([startFaint], [fadeIn], [settle]) and draw its series in
 * ([animateIn]).
 */
internal class PerformanceChartView(
    context: Context,
    // The emulator tests read the frame drawn here by name.
    private val frame: PerformanceSeries.Frame,
    type: ChartType,
    palette: AuroraTheme.Palette,
    selectedAt: Long,
    listener: Listener,
) : AbstractComposeView(context) {
    /** Hears the date picked. */
    fun interface Listener {
        fun selected(point: PerformanceSeries.Point)
    }

    /** What the chart shows and how it moves: motion fades it in and puts it at rest. */
    val state = ChartState(context, frame, type, palette, selectedAt, listener)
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
    fun animateIn(millis: Long) = state.animateIn(millis)

    /** Drawn [faint] from its first frame, until it fades in or is put at rest. */
    fun startFaint(faint: Float) = state.startFaint(faint)

    /** Becomes opaque within [millis], from the next frame on, as a view's animation does. */
    fun fadeIn(millis: Long) = state.fadeIn(millis)

    /** Opaque at once, from the next frame drawn. */
    fun settle() = state.settle()

    fun selectedPoint(): PerformanceSeries.Point? = state.selectedPoint()

    @Composable override fun Content() {
        HistoryChart(state, Modifier.fillMaxSize(), { fingerDown?.run() }) { performClick() }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        state.layout(width, height)
    }

    companion object {
        /** A round step for an axis of [range] with about [count] steps. */
        @JvmStatic fun niceStep(range: Double, count: Int) = PerformanceChartPainter.niceStep(range, count)
    }
}
