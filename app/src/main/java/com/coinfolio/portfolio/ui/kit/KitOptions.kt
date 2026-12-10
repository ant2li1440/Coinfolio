@file:JvmName("Options")

package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer
import kotlin.math.roundToInt

/*
 * A row of options with one chosen (the coin page's tabs, the history panel's periods, chart types and
 * profit units, the currencies of «Внешний вид» and of the «Другой актив» form), drawn as the row of Views
 * (ViewKit.segmented) drew it before.
 */

/** Every option is this high; the row's ground shows this much around them. */
private const val OPTION_DP = 40
private const val EDGE_DP = 3

/** The row's corners, and the chosen option's (ViewKit.lightSurface). */
private const val ROW_CORNER_DP = 12
private const val CHOSEN_CORNER_DP = 10

private const val LABEL_SP = 12

/** What a screen reader hears after the chosen option. */
private const val CHOSEN = ", выбрано"

/**
 * A ViewKit.lightSurface of one [color] with [corner] dp corners behind the content: the same platform
 * drawable, so its rounded edges are smoothed exactly as on the pages built from Views (a Compose rounded
 * background differs there by a step of one in a colour channel).
 */
@Composable
private fun Modifier.surface(color: Int, corner: Int): Modifier {
    val radius = with(LocalDensity.current) { kitPixels(corner).toPx() }
    val drawable = remember(color, radius) {
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color, color)).apply { cornerRadius = radius }
    }
    return drawBehind {
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }
}

/** A row: its options' [labels], the [chosen] one, and what a screen reader hears before each ([prefix]). */
class OptionRow(val labels: List<String>, val chosen: Int, val prefix: String)

/** A row's colours: its [ground], the chosen option's [fill] and [chosenText], and the others' [text]. */
data class OptionColors(val ground: Int, val fill: Int, val chosenText: Int, val text: Int)

/**
 * The row: options of equal width side by side on a rounded ground, the chosen one filled and its label
 * bold. A screen reader hears each option as the [OptionRow.prefix] and its label, «выбрано» after the
 * chosen one, each part translated. A tap on another option ticks and passes its index to [choose]; a tap
 * on the chosen one does nothing. Held, an option shrinks a little while [motion] (the app's motion) is on.
 * The row is as wide as [modifier] lets it be.
 */
@Composable
fun KitOptions(
    row: OptionRow,
    colors: OptionColors,
    motion: BooleanSupplier,
    modifier: Modifier = Modifier,
    choose: (Int) -> Unit,
) {
    val view = LocalView.current
    SharedRow(
        modifier.fillMaxWidth()
            .surface(colors.ground, ROW_CORNER_DP)
            .padding(kitPixels(EDGE_DP)),
    ) {
        for (index in row.labels.indices) {
            Option(row, index, colors, motion) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                choose(index)
            }
        }
    }
}

/** Option [index] of [row]; [tap] runs on a tap unless it is the chosen one. */
@Composable
private fun Option(row: OptionRow, index: Int, colors: OptionColors, motion: BooleanSupplier, tap: () -> Unit) {
    val label = row.labels[index]
    val chosen = index == row.chosen
    val said = kitSpoken(row.prefix) + kitSpoken(label) + if (chosen) kitSpoken(CHOSEN) else ""
    var held by remember { mutableStateOf(false) }
    val scale = pressScale(motion.asBoolean, held)
    Box(
        Modifier.height(kitPixels(OPTION_DP))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (chosen) Modifier.surface(colors.fill, CHOSEN_CORNER_DP) else Modifier)
            .pointerInput(Unit) {
                // As AuroraMotion.press: held from the finger's touch, even before a scrolling page lets
                // a tap begin, until it lifts, is taken by the page or leaves the option.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    waitForUpOrCancellation(PointerEventPass.Initial)
                    held = false
                }
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (!chosen) tap() }
            .semantics {
                contentDescription = said
                selected = chosen
            },
    ) {
        val color = if (chosen) colors.chosenText else colors.text
        KitLabel(label, kitType(LABEL_SP.sp, bold = chosen), color, Modifier.align(KitCenter), align = TextAlign.Center)
    }
}

/**
 * Options side by side sharing the width as a LinearLayout shares it by equal weights: each in turn takes
 * its part of what is left, rounded down, so the last ones get the odd pixels. Measured without a width
 * (a LinearLayout's first look at a weighted child), each option takes its own.
 */
@Composable
private fun SharedRow(modifier: Modifier, content: @Composable () -> Unit) = Layout(
    content,
    modifier,
) { options, room ->
    var left = room.maxWidth
    var count = options.size
    val placed = options.map { option ->
        if (!room.hasBoundedWidth) return@map option.measure(Constraints(maxHeight = room.maxHeight))
        val share = left / count
        left -= share
        count--
        option.measure(Constraints(share, share, 0, room.maxHeight))
    }
    val width = if (room.hasBoundedWidth) room.maxWidth else placed.sumOf { it.width }
    val height = placed.maxOfOrNull { it.height } ?: 0
    layout(width, height) {
        var x = 0
        for (option in placed) {
            option.place(x, (height - option.height) / 2)
            x += option.width
        }
    }
}

/** The row as a part of a page drawn as one Compose view; [choose] gets the index of a newly chosen option. */
fun optionsPart(row: OptionRow, colors: OptionColors, motion: BooleanSupplier, choose: IntConsumer): PagePart =
    object : PagePart {
        @Composable
        override fun Content() = KitOptions(row, colors, motion) { choose.accept(it) }
    }

/**
 * The row for pages and dialogs built from Views, which give it its width. A dialog's row takes new [colors]
 * when the dialog is restyled (AccountDialogs): the theme changed while it was on screen. Only made from code
 * (ViewKit.options), never from a layout file, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class OptionsView(
    context: Context,
    row: OptionRow,
    colors: OptionColors,
    private val motion: BooleanSupplier,
    private val choose: IntConsumer,
) : AbstractComposeView(context) {
    var colors by mutableStateOf(colors)
    private var row by mutableStateOf(row)

    /** Shows option [index] as chosen: a dialog stays open after a choice, while a page draws its rows anew. */
    fun showChosen(index: Int) {
        row = OptionRow(row.labels, index, row.prefix)
    }

    @Composable
    override fun Content() {
        KitOptions(row, colors, motion) { choose.accept(it) }
    }
}
