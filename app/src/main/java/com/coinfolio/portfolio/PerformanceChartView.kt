package com.coinfolio.portfolio

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.ui.kit.Settles
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One chart of a [PerformanceSeries.Frame], drawn in one of several styles by
 * [PerformanceChartPainter]. A sideways drag or a tap picks the date under the finger (the page
 * keeps still meanwhile), the arrow keys step through the dates, and a screen reader hears what the
 * chart shows and how to use it. [listener] hears every date picked, the first one at once. When it
 * comes on screen it can be drawn faint and fade in ([startFaint], [fadeIn]), and draw its series in
 * ([animateIn]); motion puts the fade at rest at once ([settle]).
 */
internal class PerformanceChartView(
    context: Context,
    private val frame: PerformanceSeries.Frame,
    private val type: Type,
    palette: AuroraTheme.Palette,
    selectedAt: Long,
    private val listener: Listener,
) : AbstractComposeView(context), Settles {
    enum class Type {
        /** Market value with the invested amount as a step line; the gap is profit or loss. */
        VALUE,

        /** Total profit in USD around zero. */
        PROFIT,

        /** Return on invested money and the time-weighted return of the period, in percent. */
        RETURN,

        /** Profit earned in each day, week or month of the period. */
        BARS,

        /** Coin price, the break-even price and purchase markers. */
        PRICE,
    }

    /** Hears the date picked: a point, or for bars a period with the last valuation in it. */
    fun interface Listener {
        fun selected(point: PerformanceSeries.Point?, bar: PerformanceSeries.Bar?)
    }

    /** A draw-in of [millis] asked for; a new one restarts it. */
    private class DrawIn(val millis: Long)

    private val painter = PerformanceChartPainter(context, frame, type, palette)
    private val dates = ChartDates(frame, type, painter, listener)
    private val spoken = description(type).let { I18n.tr(it) ?: it }

    /** Share of the plot already drawn; below 1 while the draw-in runs. */
    private var progress by mutableFloatStateOf(1f)
    private var drawIn by mutableStateOf<DrawIn?>(null)

    /** How opaque the chart is drawn; below 1 while it fades in. */
    private var opacity by mutableFloatStateOf(1f)
    private var fading: Job? = null

    /** Where the fade runs: the composition's, so it moves with the frames that draw the chart. */
    private var scope: CoroutineScope? = null
    private var touches: OnTouchListener? = null

    init {
        // The chart itself takes the keyboard's focus, as one control; a screen reader meets its
        // Compose node, which says what the chart shows.
        isFocusable = true
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        dates.first(selectedAt)
    }

    /** Draws the series from left to right once, the first time this chart is shown. */
    fun animateIn(millis: Long) {
        progress = 0f
        drawIn = DrawIn(millis)
    }

    /** Drawn [faint] from its first frame, until it fades in or is put at rest. */
    fun startFaint(faint: Float) {
        fading?.cancel()
        fading = null
        opacity = faint
    }

    /** Becomes opaque within [millis], from the next frame on, as a view's animation does. */
    fun fadeIn(millis: Long) {
        fading?.cancel()
        val from = opacity
        fading = scope?.launch {
            animate(from, 1f, animationSpec = tween(millis.toInt(), easing = Ease)) { value, _ -> opacity = value }
            fading = null
        }
        if (fading == null) settle()
    }

    /** Opaque at once, from the next frame drawn. */
    override fun settle() {
        fading?.cancel()
        fading = null
        opacity = 1f
    }

    fun selectedPoint(): PerformanceSeries.Point? = dates.point()

    @Composable override fun Content() {
        scope = rememberCoroutineScope()
        val request = drawIn
        LaunchedEffect(request) {
            if (request == null) return@LaunchedEffect
            animate(0f, 1f, animationSpec = tween(request.millis.toInt(), easing = Decelerate)) { value, _ ->
                progress = value
            }
            drawIn = null
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = opacity }
                .semantics {
                    contentDescription = spoken
                    onClick { performClick() }
                }
                .pointerInput(Unit) { followFinger(this@PerformanceChartView) { dates.pick(painter.indexAt(it)) } },
        ) {
            drawIntoCanvas { painter.draw(it.nativeCanvas, size.height.toInt(), dates.index, progress) }
        }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        painter.layout(width, height)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return super.onKeyDown(keyCode, event)
        }
        dates.pick(dates.index + if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
        return true
    }

    /** A page's touch listener sees every touch first, as with any View, before the chart answers it. */
    override fun setOnTouchListener(listener: OnTouchListener?) {
        touches = listener
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        touches?.onTouch(this, event) == true || super.dispatchTouchEvent(event)

    companion object {
        /** Twice the factor of the old DecelerateInterpolator (1.6). */
        private const val DECELERATION = 3.2f

        /** Quick at first, then slowing down. */
        private val Decelerate = Easing { 1f - (1f - it).pow(DECELERATION) }

        /** The fade's curve: AuroraMotion's, a PathInterpolator through (.2, 0) and (0, 1). */
        private val Ease = CubicBezierEasing(a = .2f, b = 0f, c = 0f, d = 1f)

        /** A round step for an axis of [range] with about [count] steps. */
        @JvmStatic fun niceStep(range: Double, count: Int) = PerformanceChartPainter.niceStep(range, count)

        /** What a screen reader hears, in Russian: what the chart shows and how to pick a date. */
        private fun description(type: Type): String {
            val name = when (type) {
                Type.PROFIT -> "График прибыли и убытка в долларах"
                Type.RETURN -> "График доходности в процентах"
                Type.BARS -> "Прибыль по периодам"
                Type.PRICE -> "График цены монеты с ценой безубыточности и покупками"
                Type.VALUE -> "График стоимости и вложенной суммы"
            }
            return "$name. Коснитесь графика или используйте стрелки, чтобы выбрать дату."
        }
    }
}

/** A finger has moved sideways once it has gone this far (dp), more across than down. */
private const val SLOP = 8

/**
 * A finger moving sideways picks the dates under it ([pick] hears where) and keeps the page from
 * scrolling; lifted, it picks the date where it is and clicks [chart]. A touch the page takes over
 * picks nothing.
 */
private suspend fun PointerInputScope.followFinger(chart: View, pick: (x: Float) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val slop = SLOP.dp.toPx()
    var sideways = false
    while (true) {
        val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        if (!finger.pressed) {
            if (!finger.isConsumed) {
                pick(finger.position.x)
                chart.performClick()
            }
            return@awaitEachGesture
        }
        val across = abs(finger.position.x - down.position.x)
        if (!sideways && across > slop && across > abs(finger.position.y - down.position.y)) sideways = true
        if (sideways) {
            pick(finger.position.x)
            // Compose then asks the page not to take the touch, so the page keeps still.
            finger.consume()
        }
    }
}

/** The date picked on a chart: a point, or for bars a period. [listener] hears every one. */
private class ChartDates(
    private val frame: PerformanceSeries.Frame,
    type: PerformanceChartView.Type,
    private val painter: PerformanceChartPainter,
    private val listener: PerformanceChartView.Listener,
) {
    private val byPeriod = type == PerformanceChartView.Type.BARS

    /** The point picked, or for bars the period; -1 before the first. */
    var index by mutableIntStateOf(-1)
        private set

    /** Picks the latest valued date, or the one nearest [selectedAt]; for bars the last period. */
    fun first(selectedAt: Long) = pick(
        when {
            byPeriod -> painter.bars().size - 1
            selectedAt != 0L && frame.points.isNotEmpty() -> frame.nearest(selectedAt)
            else -> painter.lastIndex()
        },
    )

    fun pick(at: Int) {
        val bars = painter.bars()
        val size = if (byPeriod) bars.size else frame.points.size
        if (size == 0) return
        index = at.coerceIn(0, size - 1)
        if (byPeriod) {
            listener.selected(lastValuationIn(index), bars[index])
        } else {
            listener.selected(frame.points[index], null)
        }
    }

    /** The point picked; none for bars. */
    fun point(): PerformanceSeries.Point? =
        if (byPeriod || index < 0 || index >= frame.points.size) null else frame.points[index]

    /** The last valuation inside the period at [at] of a bar chart. */
    private fun lastValuationIn(at: Int): PerformanceSeries.Point? {
        val bars = painter.bars()
        val next = if (at + 1 < bars.size) bars[at + 1].at else Long.MAX_VALUE
        return frame.points.lastOrNull { it.valued() && it.at < next }
    }
}
