package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import com.coinfolio.portfolio.I18n
import java.util.function.IntConsumer
import kotlin.math.max

/*
 * Controls with a mark at their start, drawn by Compose as the platform's CompoundButton drew a radio button or a
 * check box in the app's theme: the theme's mark (the button of radioButtonStyle or checkboxStyle) at the start,
 * centred in the height, and the text after it, at 14sp, centred in a row at least as high as it is asked to be and
 * as the mark; as wide as the mark and the text, or as the row is given.
 */

private const val CHOICE_SP = 14

/**
 * The [labels] (translated) in [ink], one under another, as a RadioGroup of RadioButtons showed them: the one
 * [checked] chosen (none when it is -1), each in a row at least [least] dp high, as wide as it needs. A tap on a row
 * tells [tap] which, whether it was chosen or not, as a RadioButton's click listener heard it. A screen reader hears
 * each as one choice of the group.
 */
@Composable
fun KitChoices(labels: List<String>, checked: Int, ink: Int, least: Int, tap: (Int) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.selectableGroup()) {
        labels.forEachIndexed { row, label ->
            val mark = remember(context) {
                KitThemeDrawables.of(context.theme, android.R.attr.radioButtonStyle, android.R.attr.button)
            }
            val interactions = remember { MutableInteractionSource() }
            MarkedRow(
                label,
                ink,
                least,
                mark,
                row == checked,
                interactions,
                Modifier.selectable(row == checked, interactions, null, role = Role.RadioButton) { tap(row) },
            )
        }
    }
}

/**
 * A row saying [label] (translated) in [ink] after [mark], in its [checked] state, at least [least] dp high; a press
 * spreads round the mark, as the control's own background spread round it. [modifier] tells what a tap does.
 */
@Composable
@Suppress("LongParameterList") // each is a part of the row, as CompoundButton held them
internal fun MarkedRow(
    label: String,
    ink: Int,
    least: Int,
    mark: Drawable,
    checked: Boolean,
    interactions: MutableInteractionSource,
    modifier: Modifier,
) {
    val drawn = remember(mark) { KitThemeDrawables(mark) }
    DisposableEffect(drawn) { onDispose(drawn::release) }
    SideEffect { drawn.show(KitThemeDrawables.state(checked)) }
    val said = I18n.tr(label) ?: label
    val lowest = kitPixels(least)
    Layout(
        {
            BasicText(said, style = platformType(CHOICE_SP).copy(color = Color(ink)))
            Spacer(Modifier.indication(interactions, ripple(bounded = false)))
        },
        modifier.drawWithContent {
            drawContent()
            // Read here, so each frame of the mark's change draws the row again.
            drawn.tick
            mark.bounds = markBounds(mark, size.width.toInt(), size.height.toInt(), layoutDirection)
            drawIntoCanvas { mark.draw(it.nativeCanvas) }
        },
    ) { measurables, constraints ->
        val side = max(0, mark.intrinsicWidth)
        val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - side) else Constraints.Infinity
        val text = measurables[0].measure(Constraints(maxWidth = room))
        val width = constraints.constrainWidth(side + text.width)
        val height = constraints.constrainHeight(maxOf(text.height, lowest.roundToPx(), mark.intrinsicHeight))
        val at = markBounds(mark, width, height, layoutDirection)
        val spot = measurables[1].measure(Constraints.fixed(at.width(), at.height()))
        layout(width, height) {
            text.placeRelative(side, (height - text.height) / 2)
            spot.place(at.left, at.top)
        }
    }
}

/** Where CompoundButton draws its [mark] in a row [width] by [height]: at the start, centred in the height. */
private fun markBounds(mark: Drawable, width: Int, height: Int, direction: LayoutDirection): android.graphics.Rect {
    val side = max(0, mark.intrinsicWidth)
    val tall = max(0, mark.intrinsicHeight)
    val top = (height - tall) / 2
    val left = if (direction == LayoutDirection.Rtl) width - side else 0
    return android.graphics.Rect(left, top, left + side, top + tall)
}

/**
 * Choices for a dialog's form ([KitChoices]): [labels] in [ink], the one [checked] chosen, each in a row at least
 * [least] dp high. A tap chooses its row and tells [setOnChoose] which, chosen before or not; [recolor] gives the text
 * the colour of a new theme. Only made from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitChoicesView(
    context: Context,
    private val labels: List<String>,
    checked: Int,
    private val least: Int,
    ink: Int,
) : AbstractComposeView(context) {
    private var chosen by mutableIntStateOf(checked)
    private var tone by mutableIntStateOf(ink)
    private var listener: IntConsumer? = null

    /** The row chosen now (-1 when none is). */
    val checked: Int get() = chosen

    fun setOnChoose(choose: IntConsumer) {
        listener = choose
    }

    /** The dialog was restyled for a new theme: the text takes its [ink]. */
    fun recolor(ink: Int) {
        Snapshot.withMutableSnapshot { tone = ink }
    }

    @Composable
    override fun Content() = KitChoices(labels, chosen, tone, least, { row ->
        chosen = row
        listener?.accept(row)
    })
}
