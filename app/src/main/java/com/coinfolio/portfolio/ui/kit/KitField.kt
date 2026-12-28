package com.coinfolio.portfolio.ui.kit

import android.R.attr.state_enabled
import android.R.attr.state_focused
import android.R.attr.state_pressed
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.InputType
import android.text.StaticLayout
import android.text.TextPaint
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.VogueType
import java.util.function.Consumer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A field's colours: what is typed in it ([ink]), its hint ([muted]), its cursor and what is selected ([accent]); its
 * [surface] for each state (ViewKit.interactiveSurface, a StateListDrawable): at rest, and with the cursor in it or
 * while it is held; and how it sits in its place ([fit]).
 */
class KitFieldLook @JvmOverloads constructor(
    val ink: Int,
    val muted: Int,
    val accent: Int,
    val surface: Drawable,
    val fit: KitFieldFit = KitFieldFit.FORM,
)

/** A form field's look: its label's colour ([muted]) and the [field]'s own. */
class KitFormFieldLook(val muted: Int, val field: KitFieldLook)

/**
 * What a field says: its [hint] while it is empty, and what a screen reader calls it ([spoken]); either can be empty
 * (no hint; the screen reader reads the field as it is).
 */
class KitFieldWords(val hint: String, val spoken: String)

/** The keyboard a field asks for, as an EditText's input type asked for it. */
enum class KitKeyboard(internal val options: KeyboardOptions) {
    /** Plain text: no capitals of its own, no corrections (TYPE_CLASS_TEXT). */
    TEXT(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text)),

    /** Text whose sentences start with a capital, no corrections (and TYPE_TEXT_FLAG_CAP_SENTENCES). */
    SENTENCES(
        KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
        ),
    ),

    /**
     * Plain text the keyboard suggests no words for (and TYPE_TEXT_FLAG_NO_SUGGESTIONS, which no keyboard of Compose
     * asks for: the field adds it, [input]), as an id is typed.
     */
    NO_SUGGESTIONS(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text)),

    /** Text in capital letters, no corrections (and TYPE_TEXT_FLAG_CAP_CHARACTERS), as a ticker is typed. */
    CAPITALS(
        KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
        ),
    ),

    /**
     * Digits with a decimal point (TYPE_CLASS_NUMBER and TYPE_NUMBER_FLAG_DECIMAL); the field takes only the digits
     * and one point of what is typed ([take]).
     */
    DECIMAL(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Decimal)),

    /** Digits alone (TYPE_CLASS_NUMBER): a date's boxes, which say themselves what they take ([KitDate]). */
    DIGITS(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Number)),

    /**
     * Digits with a decimal point and a sign (and TYPE_NUMBER_FLAG_SIGNED, which no keyboard of Compose asks for: the
     * field adds it, [input]); the field takes only the digits, one point, and a sign at the very start of what is
     * typed ([take]).
     */
    SIGNED(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Decimal)),

    /**
     * A key shown as it is typed, as a password one may see: the keyboard suggesting no words for it
     * (TYPE_TEXT_VARIATION_VISIBLE_PASSWORD and TYPE_TEXT_FLAG_NO_SUGGESTIONS, which no keyboard of Compose asks for:
     * the field adds them, [input]); in letters all as wide ([fixedWidth]).
     */
    VISIBLE_PASSWORD(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text)),

    /**
     * A secret hidden as it is typed, a dot for each letter ([showing]), as a password (TYPE_TEXT_VARIATION_PASSWORD);
     * in letters all as wide ([fixedWidth]).
     */
    PASSWORD(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)),

    /** An email address: the keyboard with «@», no capitals, no corrections (TYPE_TEXT_VARIATION_EMAIL_ADDRESS). */
    EMAIL(KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email)),
    ;

    /**
     * What a field asking for this keyboard keeps of [next], an edit of [now]: all of it, but for [DECIMAL] and
     * [SIGNED] ([numberOnly]).
     */
    internal fun take(now: TextFieldValue, next: TextFieldValue): TextFieldValue = when (this) {
        DECIMAL -> numberOnly(now, next, signed = false)
        SIGNED -> numberOnly(now, next, signed = true)
        else -> next
    }

    /** The field of [state] is edited to [next]: it keeps what a box of a date says, or what this keyboard takes. */
    internal fun edit(state: KitFieldState, next: TextFieldValue) {
        state.typing?.invoke(next) ?: state.edit(take(state.value, next))
    }

    /**
     * What the system's keyboard is asked for besides what Compose asks it for: the sign of [SIGNED], no suggestions
     * for [NO_SUGGESTIONS], a password shown as it is typed and no suggestions for [VISIBLE_PASSWORD].
     */
    internal val input: Int get() = when (this) {
        SIGNED -> InputType.TYPE_NUMBER_FLAG_SIGNED
        NO_SUGGESTIONS -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        VISIBLE_PASSWORD -> InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        else -> 0
    }

    /** How what is typed is shown: as it is, or for [PASSWORD] a dot for each letter, as an EditText hid a password. */
    internal val showing: VisualTransformation get() = if (this == PASSWORD) DOTS else VisualTransformation.None

    /** [text] as the field shows it, and so lays it out: a hidden one's dots, as an EditText laid out a password's. */
    internal fun shown(text: String): String = showing.filter(AnnotatedString(text)).text.text

    /**
     * Whether what is typed is shown in letters all as wide (monospace), as an EditText showed a password, seen or not
     * (TextView.setInputType).
     */
    internal val fixedWidth: Boolean get() = secret

    /** Whether a key or a password is typed: the keyboard is asked to remember nothing of it. */
    internal val secret: Boolean get() = this == PASSWORD || this == VISIBLE_PASSWORD
}

/** A password's dots ([KitKeyboard.showing]). */
private val DOTS = PasswordVisualTransformation()

/** An edit of a field's text: what was there from [from] until [until] replaced by [put]. */
internal class TextEdit(val from: Int, val until: Int, val put: String)

/**
 * The edit that made [next] of [now]. Typing makes it at the cursor: what was chosen (or nothing, where the cursor
 * was) replaced, the cursor after what was put. An edit that fits that is read so, as an EditText's filter is told of
 * it: a point typed just before a point is the one typed, not the one after it. Any other (all of the text put at
 * once, as pasted) is read as the least that changed.
 */
internal fun textEdit(now: TextFieldValue, next: TextFieldValue): TextEdit {
    val was = now.text
    val text = next.text
    val from = now.selection.min
    val until = now.selection.max
    val put = text.length - (was.length - (until - from))
    val typed = put >= 0 && next.selection.collapsed && next.selection.start == from + put &&
        text.startsWith(was.substring(0, from)) && text.endsWith(was.substring(until))
    if (typed) return TextEdit(from, until, text.substring(from, from + put))
    val start = was.commonPrefixWith(text).length
    val end = minOf(was.commonSuffixWith(text).length, was.length - start, text.length - start)
    return TextEdit(start, was.length - end, text.substring(start, text.length - end))
}

/** The signs a number may start with. */
private const val SIGNS = "+-"

/**
 * What a number field keeps of [put], put in between [before] and [after], as an EditText of TYPE_NUMBER_FLAG_DECIMAL
 * (and TYPE_NUMBER_FLAG_SIGNED where [signed]) kept it (DigitsKeyListener, a key at a time or a piece pasted): the
 * digits, and its last point where the rest of the text has none; where [signed], a sign put in at the very start of
 * the text (the first of what is kept), and nothing at all put in before a sign.
 */
private fun numberKept(put: String, before: String, after: String, signed: Boolean): String {
    if (signed && after.any { it in SIGNS }) return ""
    val taken = put.filter { it in '0'..'9' || it == '.' || signed && it in SIGNS }
    val point = if ('.' in before || '.' in after) -1 else taken.lastIndexOf('.')
    return taken.filterIndexed { i, c -> c in '0'..'9' || i == point || i == 0 && before.isEmpty() && c in SIGNS }
}

/**
 * [next], an edit of [now] ([textEdit]), keeping of what the edit put in only what a number is typed with
 * ([numberKept]). The cursor after what was put in stays after what was kept of it.
 */
private fun numberOnly(now: TextFieldValue, next: TextFieldValue, signed: Boolean): TextFieldValue {
    val edit = textEdit(now, next)
    val before = now.text.substring(0, edit.from)
    val after = now.text.substring(edit.until)
    val kept = numberKept(edit.put, before, after, signed)
    if (kept.length == edit.put.length) return next
    val dropped = edit.put.length - kept.length
    val end = edit.from + edit.put.length
    fun moved(at: Int) = if (at >= end) at - dropped else minOf(at, edit.from + kept.length)
    val selection = TextRange(moved(next.selection.start), moved(next.selection.end))
    return TextFieldValue(before + kept + after, selection)
}

/**
 * What is typed in a field and where its cursor is, kept outside what shows the field: a page drawn again
 * (composed anew) shows the field as it was, and [takeCursor] puts the cursor back in it. [changed] hears each new
 * text as it is typed, and so does what [hear] is given.
 */
class KitFieldState @JvmOverloads constructor(text: String, changed: Consumer<String> = Consumer {}) {
    private val heard = mutableListOf(changed)

    internal var value by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
        private set

    /** Hears of the cursor coming to the field (true) and leaving it (false). */
    internal var cursorMoved: (Boolean) -> Unit = {}

    /** Whether the field has the cursor. */
    var hasCursor = false
        internal set(value) {
            field = value
            cursorMoved(value)
        }

    /** Set while [takeCursor] gives the field the cursor, so taking it keeps the cursor where it was. */
    internal var placing = false
        private set

    private var focus: FocusRequester? = null

    /**
     * What takes each edit in place of the keyboard's rule, in a box of a date ([KitDate]). The cursor, when it comes
     * to such a box, chooses all that is typed there, so what is typed next takes its place.
     */
    internal var typing: ((TextFieldValue) -> Unit)? = null

    /**
     * The cursor was asked for and no field showing this state has taken it since: a field shown later takes it as
     * it is shown. So a page drawn anew, which shows its old fields until its new ones are composed, puts the cursor
     * in the new field, as it does when no field showed this state yet.
     */
    private var cursorAsked = false

    /** What is typed in the field. */
    val text: String get() = value.text

    /** [changed] hears each new text from now on too, after what heard it before. */
    fun hear(changed: Consumer<String>) {
        heard += changed
    }

    /**
     * Fills the field with [text] in place of what is typed, as a form fills it (EditText.setText): as it is, by no
     * keyboard's rule, the cursor at the start of it. What hears the field hears it.
     */
    fun fill(text: String) {
        edit(TextFieldValue(text, TextRange.Zero))
    }

    /**
     * Gives the field shown now the cursor after its text, wherever it was, as a tap on a purchase form's row put it
     * in the row's EditText (PurchaseForm).
     */
    fun takeCursorAtEnd() {
        takeCursor()
        toEnd()
    }

    /**
     * Gives the field shown now the cursor, where it was (after the text when nothing moved it); until a field takes
     * it (with no field shown yet, or one that already has it about to be shown anew), the field shown next takes it
     * as it is shown.
     */
    fun takeCursor() {
        cursorAsked = true
        focus?.let(::give)
    }

    /** A field showing this state took the cursor: it is asked for no more. */
    internal fun cursorTaken() {
        cursorAsked = false
    }

    private fun give(requester: FocusRequester) {
        placing = true
        try {
            requester.requestFocus()
        } finally {
            placing = false
        }
    }

    internal fun edit(next: TextFieldValue) {
        val was = value.text
        value = next
        if (next.text != was) heard.forEach { it.accept(next.text) }
    }

    /**
     * The cursor is at the very start of a text, nothing chosen: delete there deletes what is after it, as a
     * NumberField's delete did (a thumb that put the cursor there still deletes).
     */
    internal val atStart: Boolean
        get() = value.selection.collapsed && value.selection.start == 0 && value.text.isNotEmpty()

    /**
     * Deletes the first character, the cursor staying at the start: a delete key pressed at the start. What is left
     * is kept as a field asking for [keyboard] keeps an edit ([KitKeyboard.take]).
     */
    internal fun deleteFirst(keyboard: KitKeyboard) {
        keyboard.edit(this, TextFieldValue(value.text.substring(1), TextRange.Zero))
    }

    /** The cursor after the text, as the first tap on a field puts it (NumberField); a date's box has it all chosen. */
    internal fun toEnd() {
        val end = value.text.length
        value = value.copy(selection = TextRange(if (typing == null) end else 0, end))
    }

    /** What gives the cursor to the field that shows this state, while it is shown ([takeCursor]). */
    @Composable
    internal fun cursorRequester(): FocusRequester {
        val requester = remember { FocusRequester() }
        DisposableEffect(this, requester) {
            focus = requester
            onDispose { if (focus === requester) focus = null }
        }
        // Once the field is in place, it takes the cursor asked for before it was shown.
        LaunchedEffect(this, requester) {
            if (cursorAsked && focus === requester) {
                cursorAsked = false
                give(requester)
            }
        }
        return requester
    }
}

/** How strongly a selection is tinted with the accent (the theme's highlight colour, #66 of the accent). */
private const val SELECTION_ALPHA = .4f

/** How wide an EditText lays out its one line (TextView's VERY_WIDE): never so narrow that it breaks. */
private const val VERY_WIDE = 1024 * 1024

/**
 * An EditText's type in [fit]: Manrope at its size, in the interface's ordinary figures, with the font's own padding;
 * for a password, seen or not ([KitKeyboard.fixedWidth]), the system's monospace in its place, as setInputType gave a
 * password's EditText. A form's field takes its 18sp from the theme, in whole pixels; a purchase row's value has its
 * 15sp set (setTextSize), in pixels as they come, and ends at the end of its line (Gravity.RIGHT); the words searched
 * for are sized as a row's value and start at the start of their line.
 */
@Composable
private fun fieldType(fit: KitFieldFit, keyboard: KitKeyboard): TextStyle = TextStyle(
    fontFamily = if (keyboard.fixedWidth) FontFamily.Monospace else VogueType.body,
    fontWeight = FontWeight.Normal,
    fontSize = if (fit == KitFieldFit.FORM) kitStyleSize(fit.sp) else kitViewSize(fit.sp),
    textAlign = when (fit) {
        KitFieldFit.ROW -> TextAlign.End
        KitFieldFit.BOX -> TextAlign.Center
        else -> TextAlign.Unspecified
    },
    platformStyle = PlatformTextStyle(includeFontPadding = true),
)

/**
 * How an EditText laid out what is typed in it ([editableLine]): one line [height] high, its baseline [baseline] below
 * its top, [width] wide.
 */
private class EditableLine(val height: Int, val baseline: Int, val width: Float)

/**
 * How an EditText lays out [text] typed in it, in [style] ([EditableLine]): a DynamicLayout, made by StaticLayout's
 * rules (the fonts' own heights rounded), which at some sizes is a pixel or two lower than the one-line layout
 * Compose draws the text in, and with nothing typed lower still (one empty line, by the first font's heights alone).
 * The EditText puts what is typed in the middle by that height, so the field does too. (Its hint it lays out as
 * Compose does.)
 */
@Composable
private fun editableLine(text: String, style: TextStyle): EditableLine {
    val typeface = LocalFontFamilyResolver.current.resolve(style.fontFamily, FontWeight.Normal).value as Typeface
    val size = with(LocalDensity.current) { style.fontSize.toPx() }
    return remember(text, typeface, size) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
            it.typeface = typeface
            it.textSize = size
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, VERY_WIDE).setIncludePad(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layout.setUseLineSpacingFromFallbacks(true)
        val laid = layout.build()
        EditableLine(laid.height, laid.getLineBaseline(0), laid.getLineWidth(0))
    }
}

/**
 * Where a field's text sits ([line], for [startMiddle] and [placing]; at the end of its place: [atEnd]), how high its
 * surface is ([height]), the space inside it ([inside]), whether its hint shows ([hinting]) and whether what is typed
 * is as wide as its place ([across]: at the end of it, or in the middle).
 */
private class FieldSize(
    val line: EditableLine?,
    val height: Modifier,
    val inside: Modifier,
    val hinting: Boolean,
    val atEnd: Boolean,
    private val across: Boolean,
) {
    /** As wide as the place where what is typed ends at its end ([placing]); else as wide as what it holds. */
    val filling: Modifier get() = if (across) Modifier.fillMaxWidth() else Modifier

    /**
     * Places a text field as its EditText laid out its line. What is typed stands on the line's baseline: Compose lays
     * the same line out with its baseline there too, but at some sizes (Android 14's largest type) a pixel lower.
     *
     * [atEnd], what is typed ends at the end of the place, as the EditText put it while it fitted there or while it
     * was being typed ([focused]: the field has the cursor). What does not fit, the field without the cursor shows
     * from its start, as the EditText showed what a form filled in. Compose's text field is at least ten letters wide,
     * wider than a row's place with large type, and would scroll within that width by how it was measured before
     * (a dialog measures it at several widths): so the field is laid out as wide as it likes, scrolling nothing, and
     * placed so.
     */
    fun Modifier.placing(focused: Boolean): Modifier = layout { measurable, constraints ->
        val wide = atEnd && constraints.hasBoundedWidth
        val placeable = measurable.measure(if (wide) constraints.copy(maxWidth = Constraints.Infinity) else constraints)
        val drawn = placeable[FirstBaseline]
        val lower = if (line == null || drawn == AlignmentLine.Unspecified) 0 else drawn - line.baseline
        val width = if (wide) constraints.maxWidth else placeable.width
        val typed = line?.width ?: 0f
        val x = when {
            !wide -> 0
            typed <= width || focused -> width - placeable.width
            else -> ceil(typed).toInt() - placeable.width
        }
        layout(width, placeable.height) { placeable.placeRelative(x, -lower) }
    }
}

/**
 * The [FieldSize] of a field's EditText with [typed] in it, in [type], sitting as [fit] says. It put what is typed in
 * the middle by how high it laid it out ([editableLine]) and was as high as that, the fit's space above and below,
 * at least the fit's height. While its [hint] (if it had one) showed, it put the hint in the middle by the hint's own
 * height. With a hint it was as high as the hint where that was higher, which is as high as Compose makes the field:
 * then the surface takes Compose's height.
 */
@Composable
private fun fieldSize(typed: String, hint: String, type: TextStyle, fit: KitFieldFit): FieldSize {
    val least = kitPixels(fit.leastDp)
    val atEnd = fit == KitFieldFit.ROW
    val across = atEnd || fit == KitFieldFit.BOX
    // kitPixels gives at least a pixel, as ViewKit.dp does; a row's EditText had no space at its sides at all.
    val side = if (fit.sideDp == 0) 0.dp else kitPixels(fit.sideDp)
    val inside = Modifier.padding(horizontal = side, vertical = kitPixels(fit.endsDp))
    if (hint.isNotEmpty()) {
        val line = if (typed.isEmpty()) null else editableLine(typed, type)
        return FieldSize(line, Modifier.heightIn(min = least), inside, hinting = typed.isEmpty(), atEnd, across)
    }
    val line = editableLine(typed, type)
    val high = with(LocalDensity.current) { maxOf(least, line.height.toDp() + kitPixels(fit.endsDp) * 2) }
    return FieldSize(line, Modifier.height(high), inside, hinting = false, atEnd, across)
}

/**
 * Gravity.START | CENTER_VERTICAL by a [line] this high (or the content's own height when null), an odd pixel of
 * free space going below ([KitCenterVertically]).
 */
private fun startMiddle(line: Int?) =
    Alignment { size, space, direction ->
        IntOffset(startOf(size.width, space.width, direction), (space.height - (line ?: size.height)) / 2)
    }

/**
 * The system keyboard's connection to a field, with delete at the very start ([KitFieldState.atStart]) deleting what
 * is after the cursor, as NumberField's connection did: asked to delete the text before the cursor, or sent the
 * delete key.
 */
private class DeletesAtStart(base: InputConnection, private val state: KitFieldState) :
    InputConnectionWrapper(base, false) {
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        if (beforeLength > 0 && afterLength == 0 && state.atStart) {
            super.deleteSurroundingText(0, minOf(beforeLength, state.text.length))
        } else {
            super.deleteSurroundingText(beforeLength, afterLength)
        }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_DEL || !state.atStart) return super.sendKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) super.deleteSurroundingText(0, 1)
        return true
    }
}

/**
 * Gives the system keyboard [state]'s field through [DeletesAtStart], asking it for [keyboard] with what Compose does
 * not ask for ([KitKeyboard.input]).
 */
@OptIn(ExperimentalComposeUiApi::class)
private class FieldInput(private val state: KitFieldState, private val keyboard: KitKeyboard) :
    PlatformTextInputInterceptor {
    override suspend fun interceptStartInputMethod(
        request: PlatformTextInputMethodRequest,
        nextHandler: PlatformTextInputSession,
    ): Nothing = nextHandler.startInputMethod(
        object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                val connection = request.createInputConnection(outAttributes)
                outAttributes.inputType = outAttributes.inputType or keyboard.input
                if (keyboard.secret) outAttributes.imeOptions =
                    outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                return DeletesAtStart(connection, state)
            }
        },
    )
}

/** A key's delete at the very start of [state]'s text deletes what is after the cursor, as NumberField's did. */
private fun Modifier.deletingAtStart(state: KitFieldState, keyboard: KitKeyboard) = onPreviewKeyEvent { event ->
    val atStart = event.key == Key.Backspace && state.atStart
    if (atStart && event.type == KeyEventType.KeyDown) state.deleteFirst(keyboard)
    atStart
}

/** The surface's states as an EditText's drawable state shows them: held, or with the cursor in it. */
private fun states(pressed: Boolean, focused: Boolean): IntArray = when {
    pressed -> intArrayOf(state_enabled, state_pressed)
    focused -> intArrayOf(state_enabled, state_focused)
    else -> intArrayOf(state_enabled)
}

/**
 * A one-line form field drawn by Compose as the forms drew their EditTexts (NumberFields): what is typed, at 18sp,
 * 12dp in from the sides and 10dp from the top and bottom, in the middle of a surface at least 52dp high; the hint in
 * the muted colour while it is empty. With large type the surface is as high as the EditText's: what it lays out
 * ([editableLine]) or its hint, whichever is higher, and 10dp above and below. That is a form's field
 * ([KitFieldFit.FORM]); a value in a row of the purchase form sits as that row's EditText did ([KitFieldFit.ROW]):
 * 15sp, flush with the sides, 4dp above and below, at least 48dp, at its end. A screen reader calls it by [words]'
 * spoken name. It asks for the [keyboard] its EditText's input type asked for, and shows what is typed as that
 * EditText showed it: a password in monospace, a hidden one as dots. The cursor, when it comes, goes after the text,
 * as the first tap put it in a NumberField, but where it was when [state] puts it back after a redraw. Delete with
 * the cursor at the very start deletes what is after it, as in a NumberField, however the keyboard deletes.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KitField(
    state: KitFieldState,
    words: KitFieldWords,
    look: KitFieldLook,
    modifier: Modifier = Modifier,
    keyboard: KitKeyboard = KitKeyboard.TEXT,
) {
    val requester = state.cursorRequester()
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val surface = states(pressed, focused)
    val accent = Color(look.accent)
    val selection = TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = SELECTION_ALPHA))
    val type = fieldType(look.fit, keyboard)
    val sizing = fieldSize(keyboard.shown(state.value.text), words.hint, type, look.fit)
    val input = remember(state, keyboard) { FieldInput(state, keyboard) }
    CompositionLocalProvider(LocalTextSelectionColors provides selection) {
        InterceptPlatformTextInput(input) {
            BasicTextField(
                value = state.value,
                onValueChange = { keyboard.edit(state, it) },
                modifier = modifier.fillMaxWidth().focusRequester(requester)
                    .onFocusChanged {
                        val gained = it.isFocused && !focused
                        focused = it.isFocused
                        state.hasCursor = it.isFocused
                        if (gained) state.cursorTaken()
                        // As NumberField: after the tap that gave the cursor has put it where the finger landed.
                        if (gained && !state.placing) view.post { if (state.hasCursor) state.toEnd() }
                    }
                    .deletingAtStart(state, keyboard)
                    .semantics { if (words.spoken.isNotEmpty()) contentDescription = words.spoken },
                textStyle = type.copy(color = Color(look.ink)),
                keyboardOptions = keyboard.options,
                visualTransformation = keyboard.showing,
                singleLine = true,
                interactionSource = interaction,
                cursorBrush = SolidColor(accent),
                decorationBox = { field ->
                    Box(
                        Modifier.fillMaxWidth().then(sizing.height)
                            .drawBehind {
                                look.surface.state = surface
                                look.surface.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                                drawIntoCanvas { look.surface.draw(it.nativeCanvas) }
                            }
                            .then(sizing.inside),
                        contentAlignment = startMiddle(sizing.line?.height),
                    ) {
                        // A row's value ends at the right edge of its place, as its EditText's line did (a RIGHT
                        // gravity): the line's start where its width, fractions and all, takes it. So the field is
                        // laid out at least as wide as the place, what is typed at its end ([FieldSize.placing]).
                        if (sizing.hinting) {
                            // A row's hint wider than its place shows its start, cut at the end, as its EditText
                            // showed it, not its first words.
                            val hintType = type.copy(color = Color(look.muted))
                            BasicText(words.hint, sizing.filling, hintType, softWrap = !sizing.atEnd, maxLines = 1)
                        }
                        Box(with(sizing) { filling.placing(focused) }, propagateMinConstraints = true) { field() }
                    }
                },
            )
        }
    }
}
