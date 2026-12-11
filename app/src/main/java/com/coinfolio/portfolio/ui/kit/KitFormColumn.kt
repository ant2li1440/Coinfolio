package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer
import kotlin.math.roundToInt

/*
 * A form of a dialog drawn as one Compose view: what was a column of Views (a vertical LinearLayout 20dp in from the
 * sides and 8dp from the top and bottom, in a ScrollView), each View drawn by Compose on its own.
 */

/** The column is this far in from its sides, and from its top and bottom. */
private const val SIDE_DP = 20
private const val ENDS_DP = 8

/** A field is this far above what follows; a field without a label of its own this far under the label above it. */
private const val FIELD_BELOW_DP = 10
private const val FIELD_ABOVE_DP = 3

/** A button is this far above and below what is round it (PageButtonView's margins). */
private const val BUTTON_ENDS_DP = 4

/** A row naming a coin has this much above and below it (ViewKit.assetRow). */
private const val ASSET_ENDS_DP = 6

/** What a text of a form is drawn in: a role of the palette, as the role tag of its TextView was. */
enum class FormTone { INK, MUTED, ACCENT, POSITIVE, NEGATIVE }

/**
 * The colours of a form drawn as one Compose view (ViewKit.formLook), as a dialog of the app gave its Views: its texts
 * by their [FormTone] (a gain and a loss muted while the amounts are hidden), the disc of a coin's sign [raised] and
 * its letter in the [accent], its fields' look ([field]), its buttons', outlined ([button]) and filled ([primary]),
 * and its rows of options' colours ([options]).
 */
data class FormLook(
    val ink: Int,
    val muted: Int,
    val accent: Int,
    val positive: Int,
    val negative: Int,
    val raised: Int,
    val field: KitFormFieldLook,
    val button: ButtonLook,
    val primary: ButtonLook,
    val options: OptionColors,
) {
    /** The colour of a text in [tone]. */
    fun color(tone: FormTone): Int = when (tone) {
        FormTone.INK -> ink
        FormTone.MUTED -> muted
        FormTone.ACCENT -> accent
        FormTone.POSITIVE -> positive
        FormTone.NEGATIVE -> negative
    }
}

/**
 * A part of a form drawn as one Compose view: what one View of the form's column was, [above] and [below] it its
 * margins in dp. A part that is [typed] in (a field) makes the form one a keyboard is opened for.
 */
abstract class FormPart internal constructor(
    internal val above: Int,
    internal val below: Int,
    internal val typed: Boolean = false,
) {
    /** The part in [look]; a held button shrinks while [motion] says the app's motion is on. */
    @Composable
    internal abstract fun Content(look: FormLook, motion: BooleanSupplier)
}

/**
 * A button of a form: what it says ([title], translated as it is drawn), whether it is the filled [primary] one, and
 * what a tap does ([action]). The form can change what it says and does while it is open, as a Button's text and
 * click listener were set.
 */
class FormButton(title: String, val primary: Boolean, action: Runnable) {
    var title by mutableStateOf(title)
    var action: Runnable = action
}

/**
 * A row of options of a form: their [labels], what a screen reader hears before each ([prefix]) and the [chosen] one,
 * which a tap on another changes, telling [choose] its index (as ViewKit.options, drawn anew with the new choice).
 */
class FormChoice(val labels: List<String>, chosen: Int, val prefix: String, private val choose: IntConsumer) {
    var chosen by mutableStateOf(chosen)
        private set

    /** Chooses option [index]: the row shows it, and [choose] hears of it. */
    internal fun pick(index: Int) {
        chosen = index
        choose.accept(index)
    }
}

/**
 * What a field of a form says ([KitFieldWords]: its hint, what a screen reader calls it), changed when the form says
 * so ([reword]), as EditText.setHint changed it.
 */
class FormWords(words: KitFieldWords) {
    internal var said by mutableStateOf(words)
        private set

    /** Says [words] from now on. */
    fun reword(words: KitFieldWords) {
        said = words
    }
}

/** The parts a form is made of, each drawn as the View it replaces was in the form's column. */
object KitForm {
    /** A note: [value] at [size] sp in [tone], 5dp above and below, only as wide as it needs (ViewKit.addFormNote). */
    @JvmStatic
    fun note(value: String, size: Int, tone: FormTone): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = KitFormNote(value, size, look.color(tone))
    }

    /**
     * A field with [label] above it (ViewKit.field): what [state] holds, asking for [keyboard], said by [words], 10dp
     * above what follows. Without a label (null: the form puts one above it apart) it is 3dp under what is above it.
     */
    @JvmStatic
    fun field(label: String?, state: KitFieldState, words: KitFieldWords, keyboard: KitKeyboard): FormPart =
        field(label, state, FormWords(words), keyboard)

    /** A field as [field] makes it, saying what [words] says now: the form can change it while it is open. */
    @JvmStatic
    fun field(label: String?, state: KitFieldState, words: FormWords, keyboard: KitKeyboard): FormPart =
        object : FormPart(if (label == null) FIELD_ABOVE_DP else 0, FIELD_BELOW_DP, typed = true) {
            @Composable
            override fun Content(look: FormLook, motion: BooleanSupplier) =
                KitFormField(label, state, words.said, look.field, keyboard)
        }

    /**
     * The [button] (ViewKit.dialogButton) in the look of a dialog's button, 4dp above and below: as wide as the form,
     * and, while the dialog finds how wide to be, only as wide as its title needs.
     */
    @JvmStatic
    fun button(button: FormButton): FormPart = object : FormPart(BUTTON_ENDS_DP, BUTTON_ENDS_DP) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            val drawn = if (button.primary) look.primary else look.button
            KitPageButton(ButtonLabel(button.title, null), drawn, true, motion) { button.action.run() }
        }
    }

    /**
     * A line that changes as the form is used ([line]: what the form works out, what is wrong), at [size] sp in [tone],
     * semi-bold when [bold]; a line high while it says nothing (ViewKit.formLine).
     */
    @JvmStatic
    fun line(line: KitLineText, size: Int, tone: FormTone, bold: Boolean): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitFormText(line.text, size, look.color(tone), bold)
    }

    /** A row of options, the [choice]'s chosen one filled ([KitOptions], as ViewKit.options drew it), no margins. */
    @JvmStatic
    fun options(choice: FormChoice): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitOptions(OptionRow(choice.labels, choice.chosen, choice.prefix), look.options, motion) { choice.pick(it) }
    }

    /**
     * A row naming a coin (ViewKit.assetRow): its [sign] in the form's colours and [title] at [size] sp beside it, 6dp
     * above and below.
     */
    @JvmStatic
    fun asset(sign: KitCoinSignLook, title: String, size: Int): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = KitAssetRow(
            sign.recolored(look.raised, look.accent),
            title,
            size,
            look.ink,
            PaddingValues(vertical = ASSET_ENDS_DP.dp),
        )
    }
}

/**
 * A form of [parts] drawn as one Compose view, in [look] (the theme's, as the dialog it is in has it: [restyle] gives
 * it the new one when the theme changes under it). It scrolls when it is higher than its place, as its ScrollView
 * did. Only made from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class FormColumnView(
    context: Context,
    private val parts: List<FormPart>,
    look: FormLook,
    private val motion: BooleanSupplier,
) : AbstractComposeView(context) {
    private var drawn by mutableStateOf(look)

    /** Draws the form in [look] from now on. */
    fun restyle(look: FormLook) {
        drawn = look
    }

    /**
     * Says that a text is typed here when a part is a field: a dialog lets the keyboard open only when its view holds a
     * text editor as it is made (AlertController.canTextInput), and a field drawn by Compose is no such view until it
     * has the cursor.
     */
    override fun onCheckIsTextEditor(): Boolean = parts.any { it.typed }

    @Composable
    override fun Content() {
        // The column scrolls itself: as wide as the form is laid out, as the LinearLayout in its ScrollView was.
        FormColumn(parts, drawn, motion, Modifier.verticalScroll(rememberScrollState()))
    }
}

/**
 * The [parts] one under another, as a vertical LinearLayout laid out its Views: 20dp in from the sides, 8dp from the
 * top and bottom, each with its margins, exactly as wide as the column. Where the column is only given room (a dialog
 * finding how wide to be), it is as wide as its widest part needs, as the LinearLayout was. [modifier] goes
 * round it (its scrolling).
 */
@Composable
private fun FormColumn(parts: List<FormPart>, look: FormLook, motion: BooleanSupplier, modifier: Modifier) {
    val density = LocalDensity.current.density

    // In whole pixels as ViewKit.dp gives them: a margin of 0 is none.
    fun px(dp: Int) = (dp * density).roundToInt()

    val side = px(SIDE_DP)
    val ends = px(ENDS_DP)
    val above = parts.map { px(it.above) }
    val below = parts.map { px(it.below) }
    Layout(
        modifier = modifier,
        content = {
            // Each part cut at its edges, as a LinearLayout cuts each of its Views.
            parts.forEach { Box(Modifier.clipToBounds(), propagateMinConstraints = true) { it.Content(look, motion) } }
        },
    ) { measurables, constraints ->
        // Only given room, it is as wide as its widest part needs (a part measured in such room takes what it needs).
        val wraps = !constraints.hasFixedWidth
        val most = constraints.maxWidth
        val widest = if (wraps) measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0 else 0
        val width = if (wraps) (widest + 2 * side).coerceIn(constraints.minWidth, most) else most
        val inside = (width - 2 * side).coerceAtLeast(0)
        val placed = measurables.map { it.measure(Constraints(inside, inside, 0, Constraints.Infinity)) }
        val height = ends + placed.indices.sumOf { above[it] + placed[it].height + below[it] } + ends
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            var y = ends
            placed.forEachIndexed { i, part ->
                y += above[i]
                part.place(side, y)
                y += part.height + below[i]
            }
        }
    }
}
