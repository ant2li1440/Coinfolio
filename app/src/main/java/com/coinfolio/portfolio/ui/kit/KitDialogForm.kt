package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import java.util.function.BooleanSupplier

/*
 * A dialog round a form, drawn by Compose as the platform's AlertDialog drew a dialog with a view of its own
 * (setView): the title, the form under it with no gap, and the buttons, in a window as wide as they are.
 */

/** The form's place is at least 48dp high, however short the form is (AlertDialog's customPanel). */
private const val FORM_MIN_DP = 48

/** In a column of buttons, 16dp of the second shows under the first (ButtonBarLayout's PEEK_BUTTON_DP). */
private const val PEEK_DP = 16

/** The sizes of the row of buttons, pixels: in from the sides, above and below it, a button's padding at the top. */
private class BarSizes(val side: Int, val edge: Int, val buttonTop: Int, val peek: Int)

/** The buttons laid out: each as measured, where it goes in the row, and the row's height. */
private class Bar(val buttons: List<Placeable>, val places: List<IntOffset>, val height: Int)

/**
 * A dialog of [parts]'s title, [form] (a View of fields) and buttons, as AlertDialog lays out a dialog with a view of
 * its own. Its window is as wide as its content (the title, the form as it wraps and the row of buttons), no narrower
 * than the window lets it be: so it is laid out at most as wide as the screen, and as wide as what it shows.
 *
 * The buttons are in a row; when the row is wider than the dialog, they go into a column at its end, the positive at
 * the top, as ButtonBarLayout stacks them. The platform measures a window as wide as its content first at its
 * preferred dialog width and then at its narrowest ([window]'s): a row wider than that is stacked there, and
 * in a dialog wider than the narrowest it is a row again but keeps the height of the column's peek (the first button
 * and 16dp of the second), its buttons at the bottom. This is how the platform drew «Выберите монету» in Russian.
 */
@Composable
internal fun KitDialogForm(
    parts: KitDialogParts,
    form: View,
    look: KitDialogLook,
    motion: BooleanSupplier,
    window: KitDialogWindow,
) {
    val context = LocalContext.current
    val place = remember(form) { formPlace(context, form) }
    val fit = rememberTitleFit(window.wraps)
    val sizes = with(LocalDensity.current) {
        BarSizes(
            kitPixels(BAR_SIDE_DP).roundToPx(),
            kitPixels(BAR_TOP_DP).roundToPx(),
            kitPixels(BUTTON_TOP_DP).roundToPx(),
            kitPixels(PEEK_DP).roundToPx(),
        )
    }
    val title = parts.title
    val wide = title?.let { { widest: Int -> fit.natural(it, widest) } }
    Layout(
        content = {
            title?.let { DialogTitle(it, look.ink, fit) }
            AndroidView({ place })
            parts.buttons.forEach { DialogButton(it, look, motion) }
        },
        measurePolicy = FormLayout(wide, place, parts.buttons.map { it.which == NEUTRAL }, sizes, window.narrowest),
    )
}

/**
 * Lays out the title (as wide as [title] says, in a frame at most so wide; none when null), the form's [place] and the
 * buttons ([starts] says which goes at the start of the row: the neutral one), as KitDialogForm tells.
 */
private class FormLayout(
    private val title: ((Int) -> Int)?,
    private val place: View,
    private val starts: List<Boolean>,
    private val sizes: BarSizes,
    private val narrowest: Int,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val heading = if (title != null) measurables[0] else null
        val fields = measurables[if (heading != null) 1 else 0]
        val buttons = measurables.drop(if (heading != null) 2 else 1)
        val lengths = buttons.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val row = if (buttons.isEmpty()) 0 else lengths.sum() + 2 * sizes.side
        val most = constraints.maxWidth
        // A row too wide for the screen is a column, as wide as its widest button.
        val column = (lengths.maxOrNull() ?: 0).coerceAtMost(most - 2 * sizes.side) + 2 * sizes.side
        val wide = maxOf(title?.invoke(most) ?: 0, wraps(place, constraints), if (row > most) column else row)
        val fixed = constraints.hasFixedWidth
        val width = if (fixed) most else wide.coerceIn(constraints.minWidth, most)
        val top = heading?.measure(Constraints.fixedWidth(width))
        val bar = layBar(buttons, width, row, !fixed && narrowest in 1 until row)
        val above = top?.height ?: 0
        val high = constraints.maxHeight
        val room = if (constraints.hasBoundedHeight) (high - above - bar.height).coerceAtLeast(0) else high
        // Measured as AndroidView measures it, so the form is laid out at the width it is shown at (see wraps).
        place.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec(room))
        val middle = fields.measure(Constraints(width, width, 0, room))
        val under = above + middle.height
        return layout(width, (under + bar.height).coerceAtMost(high)) {
            top?.place(0, 0)
            middle.place(0, above)
            bar.buttons.forEachIndexed { i, button -> button.place(bar.places[i].x, under + bar.places[i].y) }
        }
    }

    /**
     * The [buttons] in a dialog [width] wide, as ButtonBarLayout lays them out: in a row when the row ([row] pixels
     * wide) fits, else in a column (see KitDialogForm); a row that [peeks] keeps the height of a column's peek.
     */
    private fun layBar(buttons: List<Measurable>, width: Int, row: Int, peeks: Boolean): Bar {
        val placed = buttons.map { it.measure(Constraints(maxWidth = (width - 2 * sizes.side).coerceAtLeast(0))) }
        return when {
            placed.isEmpty() -> Bar(emptyList(), emptyList(), 0)
            row > width -> column(placed, width, sizes)
            else -> row(placed, starts, width, peeks, sizes)
        }
    }
}

/**
 * The form's place, as AlertDialog's customPanel: at least 48dp high, the form filling it ([form] is taken from any
 * place it was in before). It has the id of AlertDialog's place for a view of its own, android.R.id.custom, so the
 * form is found in either dialog alike.
 */
private fun formPlace(context: Context, form: View): FrameLayout {
    (form.parent as? ViewGroup)?.removeView(form)
    return FrameLayout(context).apply {
        id = android.R.id.custom
        minimumHeight = (FORM_MIN_DP * resources.displayMetrics.density).toInt()
        addView(form, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }
}

/**
 * How wide [place] wraps the form in [constraints], as a window as wide as its content measures it: at most as wide.
 * It is measured again at the width it is shown at before it is laid out.
 */
private fun wraps(place: View, constraints: Constraints): Int {
    val most = MeasureSpec.makeMeasureSpec(constraints.maxWidth, MeasureSpec.AT_MOST)
    place.measure(most, heightSpec(constraints.maxHeight))
    return place.measuredWidth
}

/** As AndroidView asks a View that wraps its height: at most [max] high, or as high as it likes when unbounded. */
private fun heightSpec(max: Int): Int =
    if (max == Constraints.Infinity) MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
    else MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST)

/** The buttons in a column at the end of a dialog [width] wide: the positive one at the top, the neutral one under. */
private fun column(placed: List<Placeable>, width: Int, sizes: BarSizes): Bar {
    val places = MutableList(placed.size) { IntOffset.Zero }
    var y = sizes.edge
    for (i in placed.indices.reversed()) {
        places[i] = IntOffset(width - sizes.side - placed[i].width, y)
        y += placed[i].height
    }
    return Bar(placed, places, y + sizes.edge)
}

/**
 * The buttons in a row along the bottom of a dialog [width] wide: the neutral one at the start, the others at the end.
 * A row that [peeks] keeps the height of a column's peek (see KitDialogForm).
 */
private fun row(placed: List<Placeable>, starts: List<Boolean>, width: Int, peeks: Boolean, sizes: BarSizes): Bar {
    val peek = sizes.edge + placed.last().height + sizes.buttonTop + sizes.peek
    val height = maxOf(placed.maxOf { it.height } + 2 * sizes.edge, if (peeks && placed.size > 1) peek else 0)
    var end = width - sizes.side - placed.filterIndexed { i, _ -> !starts[i] }.sumOf { it.width }
    val places = placed.mapIndexed { i, button ->
        val x = if (starts[i]) sizes.side else end.also { end += button.width }
        IntOffset(x, height - sizes.edge - button.height)
    }
    return Bar(placed, places, height)
}
