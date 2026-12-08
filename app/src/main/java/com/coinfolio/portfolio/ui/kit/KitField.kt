package com.coinfolio.portfolio.ui.kit

import android.R.attr.state_enabled
import android.R.attr.state_focused
import android.R.attr.state_pressed
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * A field's colours: what is typed in it ([ink]), its hint ([muted]), its cursor and what is selected ([accent]); and
 * its [surface] for each state (ViewKit.interactiveSurface, a StateListDrawable): at rest, and with the cursor in it
 * or while it is held.
 */
class KitFieldLook(val ink: Int, val muted: Int, val accent: Int, val surface: Drawable)

/** What a field says: its [hint] while it is empty, and what a screen reader calls it ([spoken]); both translated. */
class KitFieldWords(val hint: String, val spoken: String)

/**
 * What is typed in a field and where its cursor is, kept outside the view that shows the field: a page drawn again
 * (with a new view) shows the field as it was, and [takeCursor] puts the cursor back in it. [changed] hears each new
 * text as it is typed.
 */
class KitFieldState(text: String, private val changed: Consumer<String>) {
    internal var value by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
        private set

    /** Whether the field has the cursor. */
    var hasCursor = false
        internal set

    /** Set while [takeCursor] gives the field the cursor, so taking it keeps the cursor where it was. */
    internal var placing = false
        private set

    private var focus: FocusRequester? = null

    /** What is typed in the field. */
    val text: String get() = value.text

    /** Gives the field shown now the cursor, where it was (after the text when nothing moved it). */
    fun takeCursor() {
        val requester = focus ?: return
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
        if (next.text != was) changed.accept(next.text)
    }

    /** The cursor after the text, as the first tap on a field puts it (NumberField). */
    internal fun toEnd() {
        value = value.copy(selection = TextRange(value.text.length))
    }

    internal fun shownBy(requester: FocusRequester?) {
        focus = requester
    }

    internal fun gone(requester: FocusRequester) {
        if (focus === requester) focus = null
    }
}

private const val MIN_HEIGHT_DP = 52
private const val SIDE_DP = 12
private const val ENDS_DP = 10
private const val TEXT_SP = 18

/** How strongly a selection is tinted with the accent (the theme's highlight colour, #66 of the accent). */
private const val SELECTION_ALPHA = .4f

/** How wide an EditText lays out its one line (TextView's VERY_WIDE): never so narrow that it breaks. */
private const val VERY_WIDE = 1024 * 1024

/**
 * An EditText's type: Manrope at 18sp, in the whole pixels an EditText takes it in from the theme, in the
 * interface's ordinary figures, with the font's own padding.
 */
@Composable
private fun fieldType(): TextStyle = TextStyle(
    fontFamily = VogueType.body,
    fontWeight = FontWeight.Normal,
    fontSize = kitStyleSize(TEXT_SP),
    platformStyle = PlatformTextStyle(includeFontPadding = true),
)

/**
 * How high an EditText lays out [text] typed in it, in [style]: a DynamicLayout, made by StaticLayout's rules (the
 * fonts' own heights rounded), which at some sizes is a pixel lower than the one-line layout Compose draws the text
 * in. The EditText puts what is typed in the middle by that height, so the field does too. (Its hint it lays out as
 * Compose does.)
 */
@Composable
private fun editableHeight(text: String, style: TextStyle): Int {
    val typeface = LocalFontFamilyResolver.current.resolve(style.fontFamily, FontWeight.Normal).value as Typeface
    val size = with(LocalDensity.current) { style.fontSize.toPx() }
    return remember(text, typeface, size) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
            it.typeface = typeface
            it.textSize = size
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, VERY_WIDE).setIncludePad(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layout.setUseLineSpacingFromFallbacks(true)
        layout.build().height
    }
}

/**
 * Gravity.START | CENTER_VERTICAL by a [line] this high (or the content's own height when null), an odd pixel of
 * free space going below ([KitCenterVertically]).
 */
private fun startMiddle(line: Int?) =
    Alignment { size, space, _ -> IntOffset(0, (space.height - (line ?: size.height)) / 2) }

/** The surface's states as an EditText's drawable state shows them: held, or with the cursor in it. */
private fun states(pressed: Boolean, focused: Boolean): IntArray = when {
    pressed -> intArrayOf(state_enabled, state_pressed)
    focused -> intArrayOf(state_enabled, state_focused)
    else -> intArrayOf(state_enabled)
}

/**
 * A one-line form field drawn by Compose as ViewKit.input drew its EditText (a NumberField): what is typed, at 18sp,
 * 12dp in from the sides and 10dp from the top and bottom, in the middle of a surface at least 52dp high; the hint in
 * the muted colour while it is empty. A screen reader calls it by [words]' spoken name. The cursor, when it comes, goes
 * after the text, as the first tap put it in a NumberField, but where it was when [state] puts it back after a redraw.
 */
@Composable
fun KitField(state: KitFieldState, words: KitFieldWords, look: KitFieldLook, modifier: Modifier = Modifier) {
    val requester = remember { FocusRequester() }
    DisposableEffect(state, requester) {
        state.shownBy(requester)
        onDispose { state.gone(requester) }
    }
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val surface = states(pressed, focused)
    val spoken = kitSpoken(words.spoken)
    val accent = Color(look.accent)
    val selection = TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = SELECTION_ALPHA))
    val type = fieldType()
    val typed = state.value.text
    val line = if (typed.isEmpty()) null else editableHeight(typed, type)
    CompositionLocalProvider(LocalTextSelectionColors provides selection) {
        BasicTextField(
            value = state.value,
            onValueChange = state::edit,
            modifier = modifier.fillMaxWidth().focusRequester(requester)
                .onFocusChanged {
                    val gained = it.isFocused && !focused
                    focused = it.isFocused
                    state.hasCursor = it.isFocused
                    // As NumberField: after the tap that gave the cursor has put it where the finger landed.
                    if (gained && !state.placing) view.post { if (state.hasCursor) state.toEnd() }
                }
                .semantics { contentDescription = spoken },
            textStyle = type.copy(color = Color(look.ink)),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text),
            singleLine = true,
            interactionSource = interaction,
            cursorBrush = SolidColor(accent),
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = kitPixels(MIN_HEIGHT_DP))
                        .drawBehind {
                            look.surface.state = surface
                            look.surface.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                            drawIntoCanvas { look.surface.draw(it.nativeCanvas) }
                        }
                        .padding(horizontal = kitPixels(SIDE_DP), vertical = kitPixels(ENDS_DP)),
                    contentAlignment = startMiddle(line),
                ) {
                    if (typed.isEmpty()) {
                        val hint = I18n.tr(words.hint) ?: words.hint
                        BasicText(hint, style = type.copy(color = Color(look.muted)), maxLines = 1)
                    }
                    field()
                }
            },
        )
    }
}
