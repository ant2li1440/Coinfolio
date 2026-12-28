package com.coinfolio.portfolio.ui.kit

import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.TypedValue
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.max

/*
 * A dialog's list of choices drawn by Compose as the platform's AlertDialog drew it in the app's theme: a row for each
 * choice, to tap (select_dialog_item_material) or to pick one of with a radio button (select_dialog_singlechoice_
 * material), in a list that scrolls when the dialog has no room for all of it.
 */

/** The list: 8dp of room above it when no title is over it, and below it when no buttons are under it. */
private const val LIST_EDGE_DP = 8

/** A row is at least 48dp high, its text centred in it. */
private const val ROW_MIN_DP = 48

/** A row to tap: its text 24dp in from either side, at 16sp. */
private const val ACTION_SIDE_DP = 24
private const val ACTION_SP = 16

/** A row to pick: its radio button 20dp in from the start and 20dp before the text, which ends 24dp in; 18sp. */
private const val PICK_START_DP = 20
private const val PICK_GAP_DP = 20
private const val PICK_END_DP = 24
private const val PICK_SP = 18

/**
 * A dialog's list: its [rows]; [checked] is the row checked in a list to pick one of (-1 when none is), or null in a
 * list of actions, where no row is checked; a tap on a row tells [tap] which.
 */
class KitDialogChoices(val rows: List<String>, val checked: Int?, val tap: (Int) -> Unit)

/** The tag of the row [row] of a dialog's list, where tests find it (UiDialogs). */
fun kitDialogRowTag(row: Int): String = "kit-dialog-row$row"

/**
 * The list of [choices] in [ink], in a place that scrolls when the dialog has no room for all of it: 8dp of room above
 * it when it is at the [top] of the dialog, below it when it is at the [bottom]. A row checked when the dialog opens is
 * scrolled to the top of the place, as far as the list goes, as AlertDialog's ListView shows it (setSelection).
 */
@Composable
internal fun ColumnScope.DialogChoices(choices: KitDialogChoices, ink: Int, top: Boolean, bottom: Boolean) {
    val scroll = rememberScrollState()
    val edge = kitPixels(LIST_EDGE_DP)
    Box(Modifier.weight(1f, fill = false)) {
        ChoiceRows(
            choices.checked ?: -1,
            scroll,
            Modifier.fillMaxWidth().verticalScroll(scroll)
                .padding(top = if (top) edge else 0.dp, bottom = if (bottom) edge else 0.dp),
        ) {
            choices.rows.forEachIndexed { row, label ->
                if (choices.checked == null) {
                    ActionRow(row, label, ink, choices.tap)
                } else {
                    PickRow(row, label, ink, row == choices.checked, choices.tap)
                }
            }
        }
    }
}

/**
 * The rows one under another, as a Column puts them; the first time they are laid out, the place scrolls the row
 * [checked] (when there is one) to its top: the list scrolls as far as it goes, no further (ScrollState stops it).
 */
@Composable
private fun ChoiceRows(checked: Int, scroll: ScrollState, modifier: Modifier, rows: @Composable () -> Unit) {
    val scrolled = remember { BooleanArray(1) }
    Layout(rows, modifier) { measurables, constraints ->
        val placed = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        if (!scrolled[0] && checked > 0) {
            scrolled[0] = true
            scroll.dispatchRawDelta(placed.take(checked).sumOf { it.height }.toFloat())
        }
        layout(constraints.maxWidth, placed.sumOf { it.height }) {
            var y = 0
            for (row in placed) {
                row.placeRelative(0, y)
                y += row.height
            }
        }
    }
}

/** A row's text as a TextView centres it in its height (Gravity.CENTER_VERTICAL): an odd pixel to spare goes below. */
private val StartCentred = Alignment { size, space, direction ->
    IntOffset(startOf(size.width, space.width, direction), (space.height - size.height) / 2)
}

/** As a TextView centres a line and its drawable (Gravity.CENTER_VERTICAL): an odd pixel to spare goes below. */
private val Centred = Alignment.Vertical { size, space -> (space - size) / 2 }

/** A row of a list of actions: its text at 16sp, 24dp in from either side; a tap tells [tap] the row. */
@Composable
private fun ActionRow(row: Int, label: String, ink: Int, tap: (Int) -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = kitPixels(ROW_MIN_DP)).testTag(kitDialogRowTag(row))
            .clickable(remember { MutableInteractionSource() }, ripple()) { tap(row) }
            .padding(horizontal = kitPixels(ACTION_SIDE_DP)),
        contentAlignment = StartCentred,
    ) {
        BasicText(label, Modifier.fillMaxWidth(), platformType(ACTION_SP).copy(color = Color(ink)))
    }
}

/**
 * A row of a list to pick one of: the platform's radio button, checked when the row is ([checked]), and its text at
 * 18sp; a screen reader hears it as a radio button. A tap tells [tap] the row.
 */
@Composable
private fun PickRow(row: Int, label: String, ink: Int, checked: Boolean, tap: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = kitPixels(ROW_MIN_DP)).testTag(kitDialogRowTag(row))
            .selectable(checked, remember { MutableInteractionSource() }, ripple(), role = Role.RadioButton) {
                tap(row)
            }
            .padding(start = kitPixels(PICK_START_DP), end = kitPixels(PICK_END_DP)),
        verticalAlignment = Centred,
    ) {
        RadioMark(checked)
        Spacer(Modifier.width(kitPixels(PICK_GAP_DP)))
        BasicText(label, Modifier.weight(1f), platformType(PICK_SP).copy(color = Color(ink)))
    }
}

/**
 * The radio button of the theme (listChoiceIndicatorSingle), drawn as it is, in the colours the theme gives it: the
 * same picture the platform's row showed. Its state is set at once, without the platform's motion between the two.
 */
@Composable
private fun RadioMark(checked: Boolean) {
    val context = LocalContext.current
    val mark = remember(context) { radioMark(context.theme) }
    val side = with(LocalDensity.current) { max(mark.intrinsicWidth, 0).toDp() }
    val tall = with(LocalDensity.current) { max(mark.intrinsicHeight, 0).toDp() }
    Spacer(
        Modifier.size(side, tall).drawBehind {
            mark.state = if (checked) CHECKED else UNCHECKED
            mark.jumpToCurrentState()
            mark.setBounds(0, 0, mark.intrinsicWidth, mark.intrinsicHeight)
            drawIntoCanvas { mark.draw(it.nativeCanvas) }
        },
    )
}

/** The theme's radio button, its own copy (its state is this row's). */
private fun radioMark(theme: Resources.Theme): Drawable {
    val value = TypedValue().also { theme.resolveAttribute(android.R.attr.listChoiceIndicatorSingle, it, true) }
    return requireNotNull(theme.resources.getDrawable(value.resourceId, theme)).mutate()
}

/** The states of a row the user can use, checked or not, in a window that has the focus. */
private val UNCHECKED = intArrayOf(android.R.attr.state_window_focused, android.R.attr.state_enabled)
private val CHECKED = UNCHECKED + android.R.attr.state_checked
