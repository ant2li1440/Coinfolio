package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * A drop-down list drawn by Compose as the platform's Spinner drew it in the app's theme (spinnerStyle): the chosen
 * row on the theme's background, with its arrow, measured and placed as Spinner measures and places them; a tap opens
 * the list of every row over it, in the theme's pop-up window, as Spinner opens its list (DropDownWindow).
 */

/** Spinner finds how wide it and its list are from at most this many rows, from the chosen one (MAX_ITEMS_MEASURED). */
private const val MEASURED_ROWS = 15

/**
 * The rows of a drop-down list: [count] of them, each drawn [closed], as the closed list shows the chosen one, and
 * [open], as the open list shows it.
 */
class KitDropDownRows(
    val count: Int,
    val closed: @Composable (Int) -> Unit,
    val open: @Composable (Int) -> Unit,
)

/** The slots of what the list measures: the row it shows, and rows measured only to find its sizes. */
private object Shown

private data class Measured(val open: Boolean, val row: Int)

/**
 * A drop-down list of [rows], showing the row [chosen]; a tap opens the list of them all, and a tap on a row there
 * tells [choose] which and closes it, as Back and a tap outside it close it. A screen reader hears it as a drop-down
 * list saying the chosen row. It is as wide as Spinner is: as its widest row of those it measures (up to 15, from the
 * chosen one), or as wide as it is told to be. Asked how wide it would be (a form finding how wide to be), it says how
 * wide it is with all the room it likes, as a Spinner measured «at most». [theme] is the look of the theme it is drawn
 * in: when it changes (the theme changed under it), its arrow and the window it opens are made again from the theme, as
 * a Spinner made then has them.
 */
@Composable
fun KitDropDown(
    rows: KitDropDownRows,
    chosen: Int,
    choose: (Int) -> Unit,
    theme: Any,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val parts = remember(context, theme) { DropDownParts(context) }
    DisposableEffect(parts) { onDispose(parts.drawn::release) }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    SideEffect { parts.drawn.show(parts.state(pressed, focused)) }
    // A press spreads from where the finger is, as on a View's background.
    LaunchedEffect(interactions, parts) {
        interactions.interactions.collect { press ->
            val at = (press as? PressInteraction.Press)?.pressPosition ?: return@collect
            parts.background.setHotspot(at.x, at.y)
        }
    }
    val anchor = LocalView.current
    val composition = rememberCompositionContext()
    val list = remember(anchor) { DropDownWindow(anchor, composition) }
    DisposableEffect(list) { onDispose(list::close) }
    val sizes = remember { DropDownSizes() }
    val width = remember(parts) { DropDownWidth(parts) }
    Layout(
        content = {
            // The list itself: the chosen row on the theme's background, measured as Spinner measures itself.
            SubcomposeLayout(
                Modifier
                    .onPlaced { at ->
                        val place = at.positionInRoot()
                        sizes.left = place.x.roundToInt()
                        sizes.top = place.y.roundToInt()
                    }
                    .clickable(interactions, indication = null, role = Role.DropdownList) {
                        list.open(parts.popupContext, sizes) { close ->
                            DropDownRows(rows, chosen) { row ->
                                choose(row)
                                close()
                            }
                        }
                    }
                    .drawBehind {
                        // Read here, so each frame of the background's change draws the list again.
                        parts.drawn.tick
                        parts.background.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawIntoCanvas { parts.background.draw(it.nativeCanvas) }
                    },
            ) { constraints -> measure(rows, chosen, constraints, parts, sizes) }
            // The rows Spinner measures, made only to say how wide the list would be: a SubcomposeLayout cannot be
            // asked. They are never measured, placed, drawn or said.
            for (at in measuredRows(rows.count, chosen)) {
                key(at) { Box(Modifier.clearAndSetSemantics { }) { rows.closed(at) } }
            }
        },
        modifier,
        width,
    )
}

/**
 * Lays out the list (the first of the measurables) as it measures itself. Asked how wide it would be, it says how wide
 * Spinner measured «at most» with all the room it likes is: as the widest of the rows it measures (the rest of the
 * measurables) with its background's padding, and at least its least width.
 */
private class DropDownWidth(private val parts: DropDownParts) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val list = measurables.first().measure(constraints)
        return layout(list.width, list.height) { list.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val widest = measurables.drop(1).maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
        return max(widest + parts.padding.left + parts.padding.right, parts.minWidth)
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        maxIntrinsicWidth(measurables, height)
}

/**
 * Measures the list as Spinner measures itself (AbsSpinner.onMeasure, Spinner.onMeasure) and its open list as Spinner
 * works it out (DropdownPopup.computeContentWidth, ListPopupWindow.buildDropDown), into [sizes]; places the chosen
 * row at the start, centred in the height as Spinner centres it.
 */
private fun SubcomposeMeasureScope.measure(
    rows: KitDropDownRows,
    chosen: Int,
    constraints: Constraints,
    parts: DropDownParts,
    sizes: DropDownSizes,
): MeasureResult {
    val padding = parts.padding
    val sides = padding.left + padding.right
    val ends = padding.top + padding.bottom
    val unseen = UnseenRows(this, rows)
    // Spinner measures its own width from the rows it shows closed (its adapter's getView)...
    val content = widest(rows.count, chosen) { unseen.row(open = false, it) }
    val shown = if (chosen in 0 until rows.count) subcompose(Shown) { rows.closed(chosen) }.single() else null
    val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - sides) else Constraints.Infinity
    // As wide as the chosen row needs, in the room there is (a row of Views measured «at most»).
    val preferred = max(min(shown?.maxIntrinsicWidth(Constraints.Infinity) ?: 0, room) + sides, parts.minWidth)
    val most = constraints.maxWidth
    val width = constraints.constrainWidth(
        when {
            constraints.hasFixedWidth -> most
            // Spinner told «at most»: as wide as its widest row, in the room there is.
            constraints.hasBoundedWidth -> min(max(min(preferred, most), content + sides), most)
            else -> preferred
        },
    )
    val tall = if (constraints.hasBoundedHeight) max(0, constraints.maxHeight - ends) else Constraints.Infinity
    val row = shown?.measure(Constraints(minWidth = width - sides, maxWidth = width - sides, maxHeight = tall))
    val height = constraints.constrainHeight(max((row?.height ?: 0) + ends, parts.minHeight))
    // ...and its open list's from the rows it shows open (its list's adapter gives getDropDownView for getView).
    val listContent = widest(rows.count, chosen) { unseen.row(open = true, it) }
    measureList(unseen, listContent, width - sides, parts, sizes)
    return layout(width, height) {
        row?.place(padding.left, padding.top + (height - ends - row.height) / 2)
    }
}

/**
 * The rows measured only to find the list's sizes, each made once a measure ([row]): unseen and unsaid, open as the
 * open list shows them or closed.
 */
private class UnseenRows(private val scope: SubcomposeMeasureScope, private val rows: KitDropDownRows) {
    /** How many rows there are. */
    val count get() = rows.count

    private val made = HashMap<Measured, List<Measurable>>()

    fun row(open: Boolean, at: Int): List<Measurable> = made.getOrPut(Measured(open, at)) {
        scope.subcompose(Measured(open, at)) {
            Box(Modifier.clearAndSetSemantics { }) { if (open) rows.open(at) else rows.closed(at) }
        }
    }
}

/**
 * How wide the widest of the rows Spinner measures is ([measuredRows] of [count], from the [chosen] one), each as wide
 * as it would be (Spinner.measureContentWidth); each made by [row].
 */
private fun widest(count: Int, chosen: Int, row: (Int) -> List<Measurable>): Int =
    measuredRows(count, chosen).maxOfOrNull { at -> row(at).maxOf { it.maxIntrinsicWidth(Constraints.Infinity) } } ?: 0

/** The rows Spinner measures: of [count] rows, up to 15 from the [chosen] one, or the last 15 when fewer follow it. */
private fun measuredRows(count: Int, chosen: Int): IntRange {
    val from = max(0, chosen)
    val to = min(count, from + MEASURED_ROWS)
    val start = max(0, from - (MEASURED_ROWS - (to - from)))
    return start until to
}

/**
 * The open list's sizes, as Spinner's list works them out, into [sizes]: as wide as its widest row ([content]) with
 * its window's padding, no wider than the screen, and at least as wide as the closed list's room for its row ([inner]);
 * and the heights of its rows (made open by [unseen]) from the first, at that width, as far as they reach down the
 * screen.
 */
private fun measureList(unseen: UnseenRows, content: Int, inner: Int, parts: DropDownParts, sizes: DropDownSizes) {
    val around = parts.listPadding
    val screen = parts.popupContext.resources.displayMetrics
    val widest = min(content + around.left + around.right, screen.widthPixels - around.left - around.right)
    val rowWidth = max(widest, inner)
    sizes.width = rowWidth + around.left + around.right
    sizes.across = parts.padding.left - around.left
    sizes.down = -around.top
    sizes.around = around.top + around.bottom
    val heights = mutableListOf<Int>()
    var reach = 0
    var at = 0
    while (at < unseen.count && reach < screen.heightPixels) {
        val height = unseen.row(open = true, at).maxOf { it.measure(Constraints.fixedWidth(rowWidth)).height }
        heights += height
        reach += height
        at++
    }
    sizes.rows = heights.toIntArray()
}
