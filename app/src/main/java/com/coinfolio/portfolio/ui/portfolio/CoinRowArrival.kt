package com.coinfolio.portfolio.ui.portfolio

import android.graphics.Rect
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import com.coinfolio.portfolio.ui.kit.Settles
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.IntSupplier
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** As AuroraMotion moved the rows when they were Views: how long, how faint at first, how far apart the rows start. */
private const val ENTER_MILLIS = 220
private const val SLIDE_MILLIS = 235
private const val ORDER_DELAY_MILLIS = 12
private const val ENTER_ALPHA = .72f
private val Ease = CubicBezierEasing(a = .2f, b = 0f, c = 0f, d = 1f)

/**
 * How a coin row drawn in the page's column or a list comes on screen, as AuroraMotion moved the rows when they were
 * Views. Among the first rows it enters: it fades up from a little faint and rises [liftPx], one after another in the
 * order the rows are placed ([order] gives each its turn, or -1 when it does not enter). After a new sort it slides
 * from [fromY], where its top was on screen, when that is at most [maxSlidePx] away. Only a row at least partly on
 * screen when it is first placed moves, and only when [allowed] then; [moving] is told of each row that moves, so
 * motion can put it at rest at once.
 */
class CoinRowArrival private constructor(
    val fromY: Int?,
    val order: IntSupplier?,
    val liftPx: Float,
    val maxSlidePx: Int,
    val allowed: BooleanSupplier,
    val moving: Consumer<Settles>,
) {
    companion object {
        @JvmStatic
        fun enter(order: IntSupplier, liftPx: Float, allowed: BooleanSupplier, moving: Consumer<Settles>) =
            CoinRowArrival(null, order, liftPx, 0, allowed, moving)

        @JvmStatic
        fun slide(fromY: Int, maxSlidePx: Int, allowed: BooleanSupplier, moving: Consumer<Settles>) =
            CoinRowArrival(fromY, null, 0f, maxSlidePx, allowed, moving)
    }
}

/** The row comes on screen as [arrival] says; null: it is simply there. */
internal fun Modifier.arrival(arrival: CoinRowArrival?): Modifier =
    if (arrival == null) this else this then ArrivalElement(arrival)

private class ArrivalElement(val arrival: CoinRowArrival) : ModifierNodeElement<ArrivalNode>() {
    override fun create() = ArrivalNode(arrival)

    override fun update(node: ArrivalNode) {
        node.arrival = arrival
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "arrival"
        properties["arrival"] = arrival
    }

    override fun equals(other: Any?) = other is ArrivalElement && other.arrival === arrival

    override fun hashCode() = System.identityHashCode(arrival)
}

/**
 * Draws the row faded and moved while it arrives. Where it starts is set as the row is first placed, so the first
 * frame that shows the row already shows it there.
 */
private class ArrivalNode(var arrival: CoinRowArrival) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode, Settles {
    private var shownAlpha by mutableFloatStateOf(1f)
    private var shownOffset by mutableFloatStateOf(0f)
    private var placed = false
    private var job: Job? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (!placed) {
                placed = true
                coordinates?.let { arrive(it) }
            }
            placeable.placeWithLayer(0, 0) {
                alpha = shownAlpha
                translationY = shownOffset
            }
        }
    }

    private fun arrive(coordinates: LayoutCoordinates) {
        val arrival = arrival
        if (!arrival.allowed.asBoolean || !onScreen(coordinates)) return
        val from = arrival.fromY
        if (from != null) {
            val delta = from - top(coordinates)
            if (delta != 0 && abs(delta) <= arrival.maxSlidePx) play(1f, delta.toFloat(), SLIDE_MILLIS, 0)
        } else {
            val order = arrival.order?.asInt ?: -1
            if (order >= 0) play(ENTER_ALPHA, arrival.liftPx, ENTER_MILLIS, order * ORDER_DELAY_MILLIS)
        }
    }

    /** Whether the row is at least partly on screen, as View.getGlobalVisibleRect tells of a View. */
    private fun onScreen(coordinates: LayoutCoordinates): Boolean {
        val view = currentValueOf(LocalView)
        val visible = Rect()
        if (!view.getGlobalVisibleRect(visible)) return false
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        val left = at[0] + coordinates.positionInRoot().x.roundToInt()
        val top = at[1] + coordinates.positionInRoot().y.roundToInt()
        return Rect.intersects(visible, Rect(left, top, left + coordinates.size.width, top + coordinates.size.height))
    }

    /** The row's top on screen, in px, as View.getLocationOnScreen gives a View's. */
    private fun top(coordinates: LayoutCoordinates): Int {
        val root = IntArray(2).also { currentValueOf(LocalView).getLocationOnScreen(it) }
        return root[1] + coordinates.positionInRoot().y.roundToInt()
    }

    private fun play(fromAlpha: Float, fromOffset: Float, millis: Int, delayMillis: Int) {
        shownAlpha = fromAlpha
        shownOffset = fromOffset
        arrival.moving.accept(this)
        job = coroutineScope.launch {
            val spec = tween<Float>(millis, delayMillis, Ease)
            launch { animate(fromAlpha, 1f, animationSpec = spec) { value, _ -> shownAlpha = value } }
            animate(fromOffset, 0f, animationSpec = spec) { value, _ -> shownOffset = value }
        }
    }

    override fun settle() {
        job?.cancel()
        job = null
        shownAlpha = 1f
        shownOffset = 0f
        Snapshot.sendApplyNotifications()
    }
}
