package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Canvas as NativeCanvas
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.ui.kit.LocalPinchZoom
import com.coinfolio.portfolio.ui.kit.PinchZoom
import com.coinfolio.portfolio.ui.kit.Settles
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One chart of a [frame] in one of the styles of [ChartType], as [HistoryChart] draws it with
 * [PerformanceChartPainter]: the date picked on it, which [listener] hears (the first one at once), how much of
 * its series is drawn in ([animateIn]) and how opaque it is ([startFaint], [fadeIn]; [settle] puts the fade at
 * rest at once).
 */
internal class ChartState(
    context: Context,
    private val frame: PerformanceSeries.Frame,
    type: ChartType,
    palette: AuroraTheme.Palette,
    selectedAt: Long,
    listener: Listener,
) : Settles {
    /** Hears the date picked. */
    fun interface Listener {
        fun selected(point: PerformanceSeries.Point)
    }

    /** A draw-in of [millis] asked for; a new one restarts it. */
    class DrawIn(val millis: Long)

    private val painter = PerformanceChartPainter(context, frame, type, palette)
    private val dates = ChartDates(frame, painter, listener)

    /** What a screen reader hears: what the chart shows and how to pick a date. */
    val spoken = description(context, type, frame.prices)

    /** Share of the plot already drawn; below 1 while the draw-in runs. */
    var progress by mutableFloatStateOf(1f)
    var drawIn by mutableStateOf<DrawIn?>(null)

    /** How opaque the chart is drawn; below 1 while it fades in. */
    var opacity by mutableFloatStateOf(1f)
        private set
    private var fading: Job? = null

    /** Where the fade runs: the composition's, so it moves with the frames that draw the chart. */
    var scope: CoroutineScope? = null

    init {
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

    /** Places the plot inside a chart of [width] by [height] pixels: [HistoryChart] does, at its size. */
    fun layout(width: Int, height: Int) = painter.layout(width, height)

    /** Picks the date under [position], a distance in pixels from the chart's left edge. */
    fun pickAt(position: Float) = dates.pick(painter.indexAt(position))

    /** How far along its dates [position] is, a distance in pixels from the chart's left edge: 0 first, 1 last. */
    fun share(position: Float): Float = painter.share(position)

    /** Picks the date [steps] after the one picked (before it, when negative). */
    fun step(steps: Int) = dates.pick(dates.index + steps)

    /** Draws the chart, [height] pixels tall, with the date picked marked, as far as it is drawn in. */
    fun draw(canvas: NativeCanvas, height: Int) = painter.draw(canvas, height, dates.index, progress)

    private companion object {
        /** The fade's curve: AuroraMotion's, a PathInterpolator through (.2, 0) and (0, 1). */
        val Ease = CubicBezierEasing(a = .2f, b = 0f, c = 0f, d = 1f)

        /** What a screen reader hears: what the chart shows and how to pick a date. */
        fun description(context: Context, type: ChartType, prices: Boolean): String {
            val name = when (type) {
                ChartType.PROFIT -> R.string.profit_chart_said
                ChartType.RETURN -> R.string.return_chart_said
                // A chart of prices alone (a coin without records) has no break-even and no purchases to speak of.
                ChartType.PRICE -> if (prices) R.string.prices_chart_said else R.string.price_chart_said
                ChartType.VALUE -> R.string.value_chart_said
            }
            return Texts.get(context, R.string.chart_spoken, Texts.get(context, name))
        }
    }
}

/** Twice the factor of the old DecelerateInterpolator (1.6). */
private const val DECELERATION = 3.2f

/** Quick at first, then slowing down: the draw-in's curve. */
private val Decelerate = Easing { 1f - (1f - it).pow(DECELERATION) }

/**
 * The [chart] as wide and tall as [modifier] makes it, its plot placed at that size: its series drawn in from the
 * left once asked, at its opacity. Every finger that comes down on it is told to [fingerDown] first. A sideways
 * drag or a tap picks the date under the finger (the page keeps still meanwhile); a lifted finger and a screen
 * reader's click [click] it. It takes the keyboard's focus, as one control, under Android's focus highlight (drawn
 * at full strength while the chart fades in, as over a View), and the left and right arrows step through the
 * dates. On a page, two fingers spread or pinched over it [stretch] it (PinchZoom), around the date their middle is
 * over.
 */
@Composable
internal fun HistoryChart(
    chart: ChartState,
    modifier: Modifier,
    fingerDown: () -> Unit,
    stretch: PinchZoom.Stretch? = null,
    click: () -> Boolean,
) {
    chart.scope = rememberCoroutineScope()
    val pinch = LocalPinchZoom.current
    val stretchNow by rememberUpdatedState(stretch)
    val chartNow by rememberUpdatedState(chart)
    val target = remember {
        PinchZoom.Target(
            object : PinchZoom.Stretch {
                override fun stretch(apart: Float, from: Float, at: Float) =
                    stretchNow?.stretch(apart, from, at) ?: false

                override fun rest() {
                    stretchNow?.rest()
                }
            },
        ) { chartNow.share(it) }
    }
    if (pinch != null) {
        DisposableEffect(pinch, target) {
            pinch.hold(target)
            onDispose { pinch.release(target) }
        }
    }
    val request = chart.drawIn
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(request.millis.toInt(), easing = Decelerate)) { value, _ ->
            chart.progress = value
        }
        chart.drawIn = null
    }
    Canvas(
        modifier
            .onSizeChanged { chart.layout(it.width, it.height) }
            .onGloballyPositioned { target.place = it.boundsInWindow() }
            .focusHighlight()
            .graphicsLayer { alpha = chart.opacity }
            .semantics {
                contentDescription = chart.spoken
                onClick { click() }
            }
            .pointerInput(chart) { awaitEachGesture { awaitFingerDown(fingerDown) } }
            .pointerInput(chart) { followFinger({ click() }) { chart.pickAt(it) } }
            .onKeyEvent { event -> stepped(chart, event) }
            .focusable(),
    ) {
        drawIntoCanvas { chart.draw(it.nativeCanvas, size.height.toInt()) }
    }
}

/** An arrow key pressed steps the date picked on [chart]; any other key is left to the page. */
private fun stepped(chart: ChartState, event: KeyEvent): Boolean {
    val steps = when (event.key) {
        Key.DirectionLeft -> -1
        Key.DirectionRight -> 1
        else -> return false
    }
    if (event.type == KeyEventType.KeyDown) chart.step(steps)
    return true
}

/** The first finger down, seen before the chart answers it (as a page's touch listener saw it), is told. */
private suspend fun AwaitPointerEventScope.awaitFingerDown(told: () -> Unit) {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    told()
}

/** A finger has moved sideways once it has gone this far (dp), more across than down. */
private const val SLOP = 8

/**
 * A finger moving sideways picks the dates under it ([pick] hears where) and keeps the page from
 * scrolling; lifted, it picks the date where it is and [click]s the chart. A touch the page takes over
 * picks nothing, nor does one that a second finger joins (a pinch, PinchZoom, takes it).
 */
private suspend fun PointerInputScope.followFinger(click: () -> Unit, pick: (x: Float) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val slop = SLOP.dp.toPx()
    var sideways = false
    while (true) {
        val event = awaitPointerEvent()
        val finger = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        if (event.changes.count { it.pressed } > 1) return@awaitEachGesture
        if (!finger.pressed) {
            if (!finger.isConsumed) {
                pick(finger.position.x)
                click()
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

/** The date picked on a chart. [listener] hears every one. */
private class ChartDates(
    private val frame: PerformanceSeries.Frame,
    private val painter: PerformanceChartPainter,
    private val listener: ChartState.Listener,
) {
    /** The point picked; -1 before the first. */
    var index by mutableIntStateOf(-1)
        private set

    /** Picks the latest valued date, or the one nearest [selectedAt]. */
    fun first(selectedAt: Long) = pick(
        if (selectedAt != 0L && frame.points.isNotEmpty()) frame.nearest(selectedAt) else painter.lastIndex(),
    )

    fun pick(at: Int) {
        if (frame.points.isEmpty()) return
        index = at.coerceIn(0, frame.points.size - 1)
        listener.selected(frame.points[index])
    }

    /** The point picked. */
    fun point(): PerformanceSeries.Point? = if (index < 0 || index >= frame.points.size) null else frame.points[index]
}
