package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.IntConsumer

/*
 * The controls of a form drawn by Compose ([DialogForm]) that are turned or moved rather than typed in or tapped
 * once: a switch, choices, a check box and a slider.
 */

/**
 * A switch of a form saying [label], [on] or off: a tap turns it over and tells [change] its new state, as a
 * CompoundButton's listener heard it.
 */
class FormSwitch(val label: String, on: Boolean, private val change: Consumer<Boolean>) {
    var on by mutableStateOf(on)
        private set

    /** Turns it [to] on or off, as a tap does: [change] hears of it. */
    internal fun turn(to: Boolean) {
        on = to
        change.accept(to)
    }
}

/**
 * Choices of a form, one under another, saying [labels], the [chosen] one marked, each in a row at least [least] dp
 * high: a tap chooses its row and tells [choose] which, chosen before or not.
 */
class FormChoices(val labels: List<String>, chosen: Int, val least: Int, private val choose: IntConsumer) {
    var chosen by mutableIntStateOf(chosen)
        private set

    /** Row [row] tapped: it is chosen, and [choose] hears of it. */
    internal fun tap(row: Int) {
        chosen = row
        choose.accept(row)
    }
}

/**
 * A check box of a form saying [label], [checked] or not, in a row at least [least] dp high: a tap turns it over and
 * tells [change] its new state, as a CompoundButton's listener heard it.
 */
class FormCheck(val label: String, checked: Boolean, val least: Int, private val change: Consumer<Boolean>) {
    var checked by mutableStateOf(checked)
        private set

    /** Turns it [to] checked or not, as a tap does: [change] hears of it. */
    internal fun turn(to: Boolean) {
        checked = to
        change.accept(to)
    }
}

/**
 * A slider of a form from 0 to [most] at [value], said as [description] to a screen reader: [change] hears each value a
 * finger, a screen reader or a key moves it to, and [done] a finger lifted from it, as a SeekBar's listener heard them.
 */
class FormSlider(
    val description: String,
    value: Int,
    val most: Int,
    private val change: IntConsumer,
    private val done: Runnable,
) {
    var value by mutableIntStateOf(value.coerceIn(0, most))
        private set

    /** Moved [to] a value: [change] hears of it. */
    internal fun move(to: Int) {
        value = to
        change.accept(to)
    }

    /** A finger was lifted from it: [done] hears of it. */
    internal fun lift() = done.run()
}

/** The controls of a form, each drawn as the View it replaces was in the form's column. */
object KitFormControls {
    /**
     * The [switch] ([KitSwitch]) in the form's ink, at least 48dp high, no margins; a tap turns it over.
     */
    @JvmStatic
    fun toggle(switch: FormSwitch): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitSwitch(switch.label, switch.on, look.ink, { switch.turn(it) })
    }

    /**
     * The [choices] ([KitChoices]) in the form's ink, no margins: each row only as wide as it needs, as the RadioGroup
     * laid out its buttons.
     */
    @JvmStatic
    fun choices(choices: FormChoices): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitChoices(choices.labels, choices.chosen, look.ink, choices.least, { choices.tap(it) })
    }

    /**
     * The [check] box ([KitCheck]) in the form's ink, no margins: as wide as the form, as the column held the
     * CheckBox (a View of a vertical LinearLayout is as wide as it unless it says otherwise).
     */
    @JvmStatic
    fun check(check: FormCheck): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitCheck(check.label, check.checked, look.ink, check.least, { check.turn(it) })
    }

    /**
     * The [slider] ([KitSlider]) as wide as the form and 48dp high, no margins. It takes all the room it is offered
     * ([TakesAllRoom]), as its own Compose view in the column of Views did.
     */
    @JvmStatic
    fun slider(slider: FormSlider): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            Box(Modifier.fillMaxWidth().height(kitPixels(SLIDER_DP)).then(TakesAllRoom)) {
                KitSlider(slider.description, slider.value, slider.most, { slider.move(it) }, { slider.lift() })
            }
        }
    }
}

/**
 * Asked how wide it would be, as wide as anything may be: as the slider's own Compose view, whose content filled its
 * width, took all the room a column of Views offered it. So a form holding it is as wide as it may be, as that column
 * was, whatever its other parts need (in English, say, where they need less). A part that finds its own width as it is
 * laid out (BoxWithConstraints), and so cannot be asked, needs it too.
 */
internal object TakesAllRoom : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        KIT_WIDEST
}

/** The widest a layout can be: Compose holds no size wider. */
internal const val KIT_WIDEST = 0xFFFFFF

/** A slider in a form is this high, as the column's LayoutParams held the SeekBar. */
private const val SLIDER_DP = 48
