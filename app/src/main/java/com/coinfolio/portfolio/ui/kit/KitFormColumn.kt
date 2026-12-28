package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer
import kotlin.math.roundToInt

/*
 * A form of a dialog drawn by Compose in the dialog's own view ([DialogForm]): what was a column of Views (a vertical
 * LinearLayout 20dp in from the sides and 8dp from the top and bottom, in a ScrollView), each View drawn by Compose on
 * its own, and then one Compose view in the dialog's.
 */

/** The column is this far in from its sides, and from its top and bottom, unless the form says otherwise. */
private const val SIDE_DP = 20
private const val ENDS_DP = 8

/** A field is this far above what follows; a field without a label of its own this far under the label above it. */
internal const val FIELD_BELOW_DP = 10
private const val FIELD_ABOVE_DP = 3

/** A button is this far above and below what is round it, as the Button's margins were. */
private const val BUTTON_ENDS_DP = 4

/** The button beside a field is this far from it. */
private const val BESIDE_GAP_DP = 8

/** A row naming a coin has this much above and below it, as the row of Views had. */
private const val ASSET_ENDS_DP = 6

/**
 * A coin listed to be chosen is on a surface with corners this round (ViewKit.background), this far in from its sides
 * and from its top and bottom, its title at this size.
 */
private const val FOUND_CORNER_DP = 14
private const val FOUND_SIDE_DP = 8
private const val FOUND_ENDS_DP = 10
private const val FOUND_SP = 14

/** What a text of a form is drawn in: a role of the palette, as the role tag of its TextView was. */
enum class FormTone { INK, MUTED, ACCENT, POSITIVE, NEGATIVE }

/**
 * The colours of a form drawn by Compose (ViewKit.formLook), as a dialog of the app gave its Views: its texts
 * by their [FormTone] (a gain and a loss muted while the amounts are hidden), the disc of a coin's sign [raised] and
 * its letter in the [accent], its fields' look ([field]) and a date's boxes' ([date]), its buttons', outlined
 * ([button]) and filled ([primary]), its rows of options' colours ([options]), and those of the example of a page
 * with the eye closed ([sample]).
 */
data class FormLook(
    val ink: Int,
    val muted: Int,
    val accent: Int,
    val positive: Int,
    val negative: Int,
    val raised: Int,
    val field: KitFormFieldLook,
    val date: KitFormFieldLook,
    val button: ButtonLook,
    val primary: ButtonLook,
    val options: OptionColors,
    val sample: EyeSampleLook,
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
 * A part of a form drawn by Compose: what one View of the form's column was, [above] and [below] it its margins
 * in dp. A part that is [typed] in (a field) makes the form one a keyboard is opened for.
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
 * A button of a form: what it says ([title]), whether it is the filled [primary] one, and
 * what a tap does ([action]). The form can change what it says and does while it is open, as a Button's text and
 * click listener were set, and whether it can be used ([usable], muted while it cannot), as it was enabled.
 */
class FormButton(title: String, val primary: Boolean, action: Runnable) {
    var title by mutableStateOf(title)
    var action: Runnable = action
    var usable by mutableStateOf(true)
}

/**
 * A row of options of a form: their [labels], what a screen reader hears before each ([prefix]) and the [chosen] one,
 * which a tap on another changes, telling [choose] its index (as a page's row of options, drawn anew with the choice).
 */
class FormChoice(val labels: List<String>, chosen: Int, val prefix: String, private val choose: IntConsumer) {
    var chosen by mutableStateOf(chosen)
        private set

    /** Chooses option [index]: the row shows it, and [choose] hears of it. */
    internal fun pick(index: Int) {
        chosen = index
        choose.accept(index)
    }

    /** Shows option [index] as chosen, no one told: a dialog stays open after a choice. */
    fun show(index: Int) {
        chosen = index
    }
}

/**
 * A coin's row a form shows or not: what was a box of the form it filled with the coin's row ([show]) or emptied
 * ([hide]). Shown, the row is drawn as [KitForm.asset] draws it.
 */
class FormCoin {
    internal var shown by mutableStateOf<Pair<KitCoinSignLook, String>?>(null)
        private set

    /** Shows the row of a coin: its [sign] and [title]. */
    fun show(sign: KitCoinSignLook, title: String) {
        shown = sign to title
    }

    /** Shows no row: the place of it is empty, no higher than nothing. */
    fun hide() {
        shown = null
    }
}

/**
 * The tone a line of a form is drawn in ([tone]), changed when the form says so, as the line's View was recoloured:
 * what is being done muted, what is wrong in the loss colour.
 */
class FormTint(tone: FormTone) {
    var tone by mutableStateOf(tone)
}

/**
 * A coin a form lists to be chosen: its [sign] and [title] (drawn as [KitForm.found] draws it), what a screen reader
 * calls it ([said]) and what a tap on it does ([choose]).
 */
class FormFind(val sign: KitCoinSignLook, val title: String, val said: String, val choose: Runnable)

/**
 * The coins a form lists to be chosen: what was a box of the form it filled with a row for each ([list]) or emptied
 * ([clear]). Each is drawn as [KitForm.found] draws it.
 */
class FormFinds {
    internal var listed by mutableStateOf<List<FormFind>>(emptyList())
        private set

    /** Lists [finds], in their order, in place of those listed before. */
    fun list(finds: List<FormFind>) {
        listed = finds.toList()
    }

    /** Lists none: the place of them is empty, no higher than nothing. */
    fun clear() {
        listed = emptyList()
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
@Suppress("TooManyFunctions") // each makes one kind of a form's parts
object KitForm {
    /** A note: [value] at [size] sp in [tone], 5dp above and below, only as wide as it needs ([KitFormNote]). */
    @JvmStatic
    fun note(value: String, size: Int, tone: FormTone): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = KitFormNote(value, size, look.color(tone))
    }

    /**
     * A note as a column of Views had it ([KitSpaced]): [value] at [size] sp in [tone], semi-bold when
     * [bold] (a title), 5dp above and below, as wide as the form.
     */
    @JvmStatic
    fun remark(value: String, size: Int, tone: FormTone, bold: Boolean): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitSpaced(value, size.sp, look.color(tone), bold)
    }

    /**
     * A field with [label] above it ([KitFormField]): what [state] holds, asking for [keyboard], said by [words], 10dp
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
     * A field as [field] makes it, with a button [beside] it, on the right of it and as high ([KitPageButton]), no
     * wider than what it says needs: it fills the field, say. Muted while it cannot be used.
     */
    @JvmStatic
    fun field(
        label: String,
        state: KitFieldState,
        words: KitFieldWords,
        keyboard: KitKeyboard,
        beside: FormButton,
    ): FormPart = object : FormPart(0, FIELD_BELOW_DP, typed = true) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitFormField(label, state, words, look.field, keyboard) {
                Spacer(Modifier.width(kitPixels(BESIDE_GAP_DP)))
                Box(Modifier.width(IntrinsicSize.Max)) {
                    val said = ButtonLabel(beside.title, null)
                    KitPageButton(said, look.button, beside.usable, motion) { beside.action.run() }
                }
            }
    }

    /**
     * The [button] ([KitPageButton]) in the look of a dialog's button, 4dp above and below: as wide as the form,
     * and, while the dialog finds how wide to be, only as wide as its title needs; muted while it cannot be used.
     */
    @JvmStatic
    fun button(button: FormButton): FormPart = object : FormPart(BUTTON_ENDS_DP, BUTTON_ENDS_DP) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            val drawn = if (button.primary) look.primary else look.button
            KitPageButton(ButtonLabel(button.title, null), drawn, button.usable, motion) { button.action.run() }
        }
    }

    /**
     * A line that changes as the form is used ([line]: what the form works out, what is wrong), at [size] sp in the
     * tone [tint] gives it now (the form can change it while it is open), semi-bold when [bold]; a line high while it
     * says nothing, as its TextView was.
     */
    @JvmStatic
    fun line(line: KitLineText, size: Int, tint: FormTint, bold: Boolean): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitFormText(line.text, size, look.color(tint.tone), bold)
    }

    /** A row of options, the [choice]'s chosen one filled ([KitOptions], as a page's row draws it), no margins. */
    @JvmStatic
    fun options(choice: FormChoice): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) =
            KitOptions(OptionRow(choice.labels, choice.chosen, choice.prefix), look.options, motion) { choice.pick(it) }
    }

    /**
     * A row naming a coin ([KitAssetRow]): its [sign] in the form's colours and [title] at [size] sp beside it, 6dp
     * above and below.
     */
    @JvmStatic
    fun asset(sign: KitCoinSignLook, title: String, size: Int): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) = FormAssetRow(sign, title, size, look)
    }

    /** The row of the coin [coin] shows now, as [asset] draws it; nothing (no height) while it shows none. */
    @JvmStatic
    fun asset(coin: FormCoin, size: Int): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            coin.shown?.let { (sign, title) -> FormAssetRow(sign, title, size, look) }
        }
    }

    /**
     * The coins [finds] lists now, one under another, no margins: each a coin's row (as [asset] draws it, at 14sp) on
     * the raised colour with 14dp corners, 8dp in from its sides and 10dp from its top and bottom, a tap on it running
     * its [FormFind.choose] (as the row of Views was padded, on its background); nothing while none is listed.
     */
    @JvmStatic
    fun found(finds: FormFinds): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            Column { finds.listed.forEach { FoundRow(it, look) } }
        }
    }
}

/** A coin listed to be chosen, as [KitForm.found] draws it. */
@Composable
private fun FoundRow(find: FormFind, look: FormLook) {
    val density = LocalDensity.current.density
    // The very drawable the row's background was (ViewKit.background), so its corners are drawn alike.
    val surface = remember(look.raised, density) {
        GradientDrawable().apply {
            setColor(look.raised)
            cornerRadius = (FOUND_CORNER_DP * density).roundToInt().toFloat()
        }
    }
    // A clickable LinearLayout on its background was drawn neither held nor focused.
    Box(
        Modifier.kitBackground(surface)
            .clickable(remember { MutableInteractionSource() }, indication = null) { find.choose.run() }
            .semantics { contentDescription = find.said },
    ) {
        KitAssetRow(
            find.sign.recolored(look.raised, look.accent),
            find.title,
            FOUND_SP,
            look.ink,
            PaddingValues(horizontal = FOUND_SIDE_DP.dp, vertical = FOUND_ENDS_DP.dp),
        )
    }
}

/** A row naming a coin in a form: its [sign] in the form's colours and [title] at [size] sp, 6dp above and below. */
@Composable
private fun FormAssetRow(sign: KitCoinSignLook, title: String, size: Int, look: FormLook) = KitAssetRow(
    sign.recolored(look.raised, look.accent),
    title,
    size,
    look.ink,
    PaddingValues(vertical = ASSET_ENDS_DP.dp),
)

/**
 * How far in a form's column is, as the LinearLayout of the form was padded: [side] dp from its sides, [top] dp from
 * its top and [bottom] dp from its bottom.
 */
class FormEdges(val side: Int, val top: Int, val bottom: Int) {
    /** [side] dp from its sides, [ends] dp from its top and bottom. */
    constructor(side: Int, ends: Int) : this(side, ends, ends)
}

/**
 * The form of a dialog (KitDialog.setForm): its [parts] one under another, in [look] (the theme's, as the dialog it is
 * in has it: [restyle] gives it the new one when the theme changes under it), as far in as [edges] say: 20dp from its
 * sides and 8dp from its top and bottom unless the form says otherwise. It is drawn in [context]'s theme, as a View
 * made in it was (its switches, checks, sliders and drop-down lists take their drawables from it), and scrolls when it
 * is higher than its place, as its ScrollView did ([DialogFormColumn]).
 */
class DialogForm @JvmOverloads constructor(
    internal val context: Context,
    internal val parts: List<FormPart>,
    look: FormLook,
    internal val edges: FormEdges = FormEdges(SIDE_DP, ENDS_DP),
) {
    internal var look by mutableStateOf(look)
        private set

    /** Draws the form in [look] from now on. */
    fun restyle(look: FormLook) {
        this.look = look
    }

    /**
     * Whether a text is typed in the form (a part is a field): a dialog lets the keyboard open only for such a form,
     * as AlertDialog lets it only for a view of its own that holds a text editor (AlertController.canTextInput).
     */
    val typed: Boolean get() = parts.any { it.typed }
}

/** Whether what is drawn is in a form that scrolls ([DialogFormColumn]): a slider there waits to see a drag across. */
internal val LocalInScrollingForm = staticCompositionLocalOf { false }

/**
 * [form] as a dialog shows it: in its context's theme, as wide as it is laid out (or, only given room, as wide as its
 * widest part needs), scrolling itself when it is higher than its place, as the LinearLayout in its ScrollView did.
 * A held button shrinks while [motion] says the app's motion is on. [modifier] goes round it.
 */
@Composable
internal fun DialogFormColumn(form: DialogForm, motion: BooleanSupplier, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalContext provides form.context, LocalInScrollingForm provides true) {
        FormColumn(form.parts, form.look, motion, form.edges, modifier.verticalScroll(rememberScrollState()))
    }
}

/**
 * The [parts] one under another, as a vertical LinearLayout laid out its Views: as far in from the sides and from the
 * top and bottom as [edges] say, each with its margins, exactly as wide as the column. Where the column is only given
 * room (a dialog finding how wide to be), it is as wide as its widest part needs, as the LinearLayout was. [modifier]
 * goes round it (its scrolling).
 */
@Composable
private fun FormColumn(
    parts: List<FormPart>,
    look: FormLook,
    motion: BooleanSupplier,
    edges: FormEdges,
    modifier: Modifier,
) {
    val density = LocalDensity.current.density

    // In whole pixels as ViewKit.dp gives them: a margin of 0 is none.
    fun px(dp: Int) = (dp * density).roundToInt()

    val side = px(edges.side)
    val top = px(edges.top)
    val bottom = px(edges.bottom)
    val above = parts.map { px(it.above) }
    val below = parts.map { px(it.below) }
    Layout(
        content = {
            // Each part cut at its edges, as a LinearLayout cuts each of its Views.
            parts.forEach { Box(Modifier.clipToBounds(), propagateMinConstraints = true) { it.Content(look, motion) } }
        },
        modifier = modifier,
        measurePolicy = ColumnLayout(side, top to bottom, above, below),
    )
}

/**
 * Lays out the parts of a form's column, as FormColumn tells: [side] pixels in from its sides, [ends] (its top and
 * bottom) pixels from its top and bottom, each part with [above] and [below] it. Asked how wide it would be, it is as
 * wide as its widest part needs, as it lays itself out where it is only given room: so a dialog finds how wide its form
 * wraps before laying it out at the width it is shown at.
 */
private class ColumnLayout(
    private val side: Int,
    private val ends: Pair<Int, Int>,
    private val above: List<Int>,
    private val below: List<Int>,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        // Only given room, it is as wide as its widest part needs (a part measured in such room takes what it needs).
        val most = constraints.maxWidth
        val width = if (constraints.hasFixedWidth) most else wraps(measurables).coerceIn(constraints.minWidth, most)
        val inside = (width - 2 * side).coerceAtLeast(0)
        val placed = measurables.map { it.measure(Constraints(inside, inside, 0, Constraints.Infinity)) }
        val height = ends.first + placed.indices.sumOf { above[it] + placed[it].height + below[it] } + ends.second
        return layout(width, height.coerceAtLeast(constraints.minHeight)) {
            var y = ends.first
            placed.forEachIndexed { i, part ->
                y += above[i]
                part.placeRelative(side, y)
                y += part.height + below[i]
            }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        wraps(measurables)

    /**
     * As wide as the widest of [parts] needs, and as far in from the sides as the column is; no wider than a layout
     * can be, where a part takes all the room it is offered (a slider): the dialog lays out what it is asked.
     */
    private fun wraps(parts: List<IntrinsicMeasurable>): Int =
        minOf((parts.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0) + 2 * side, KIT_WIDEST)
}
