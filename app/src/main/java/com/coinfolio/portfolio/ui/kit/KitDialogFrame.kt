package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import com.coinfolio.portfolio.VogueType
import java.util.function.BooleanSupplier
import kotlin.math.floor

/*
 * The frame of a dialog drawn by Compose as the platform's AlertDialog drew it in the app's theme (Material, light):
 * the title, the message or the list of choices (KitDialogChoices) under it and the row of buttons, each placed, sized
 * and typed as there.
 */

/** The platform's title and message: 24dp in from the sides; 8dp between the title and a message or a list. */
internal const val DIALOG_SIDE_DP = 24
private const val TITLE_GAP_DP = 8

/** Where a part above or below the message is missing, the message keeps 18dp from that edge. */
private const val EDGE_DP = 18

/** The message's place is at least 48dp high, however short it is. */
private const val MESSAGE_MIN_DP = 48

/** The row of buttons: 12dp in from the sides, 4dp above and below; a button 64dp wide and 48dp high at least. */
internal const val BAR_SIDE_DP = 12
internal const val BAR_TOP_DP = 4
private const val BUTTON_MIN_WIDTH_DP = 64
private const val BUTTON_MIN_HEIGHT_DP = 48

/** A button's title: 12dp in from its sides and 10dp from its top, its ripple 4dp and 6dp inside them, 2dp round. */
private const val BUTTON_SIDE_DP = 12
internal const val BUTTON_TOP_DP = 10
private const val RIPPLE_SIDE_DP = 4
private const val RIPPLE_TOP_DP = 6
private const val RIPPLE_CORNER_DP = 2

/** The platform's sizes, sp: the message and a button. */
private const val MESSAGE_SP = 16
private const val BUTTON_SP = 14

/**
 * Where tests find the parts of a dialog (UiDialogs, DialogForms): its title, its message, its form's place and the
 * buttons by their place.
 */
const val KIT_DIALOG_TITLE = "kit-dialog-title"
const val KIT_DIALOG_MESSAGE = "kit-dialog-message"
const val KIT_DIALOG_FORM = "kit-dialog-form"

/** The tag of the button in [which] place (DialogInterface.BUTTON_POSITIVE, _NEGATIVE or _NEUTRAL). */
fun kitDialogButtonTag(which: Int): String = "kit-dialog-button$which"

/** The colours of a dialog's texts: the title and message ([ink]), a button that can be used ([accent]) or not. */
class KitDialogLook(val ink: Int, val accent: Int, val muted: Int)

/** A button of a dialog: its place ([which]), what it says, whether it can be used and what a tap does. */
class KitDialogButton(val which: Int, val label: String, val usable: Boolean, val tap: () -> Unit)

/**
 * What a dialog shows: its [title] and [message] (either may be missing), its list of [choices] (shown only without a
 * message, as AlertDialog shows it) or its [form] (its fields, shown in place of both: KitDialogForm) and its
 * [buttons], in the order of a row.
 */
class KitDialogParts(
    val title: String?,
    val message: String?,
    val buttons: List<KitDialogButton>,
    val choices: KitDialogChoices? = null,
    val form: DialogForm? = null,
)

/**
 * A dialog's window: no narrower than [narrowest] pixels (as its theme lets it be: KitDialogForm), and as wide as what
 * it shows ([wraps]), as a dialog's window is, or set across the screen, as a form's on the whole screen
 * (AccountDialogs.showForm). The title is fitted as the platform fits it in either (TitleFit).
 */
class KitDialogWindow(val narrowest: Int = 0, val wraps: Boolean = true)

/**
 * The type of a dialog's TextView at [sp], as it takes it from a style, with the font's own padding, in [family]
 * regular. The title and the buttons are in Manrope, since the app's theme gives them its font family over the one of
 * their text appearance; the message is in the platform's sans serif, since its own style names that family.
 */
@Composable
internal fun platformType(sp: Int, family: FontFamily = VogueType.body) = TextStyle(
    fontSize = kitStyleSize(sp),
    fontFamily = family,
    fontWeight = FontWeight.Normal,
    platformStyle = PlatformTextStyle(includeFontPadding = true),
    lineBreak = KitTextViewBreaks,
)

/**
 * The frame of a dialog: the title, the message, the list of choices or the form, and the buttons of [parts], in
 * [look]'s colours. A button held while [motion] (the app's motion) is on shrinks a little, as AuroraMotion.press
 * shrinks a View. A dialog with a form is as wide as what it shows, as AlertDialog's window with a view of its own,
 * no narrower than its [window] lets it be (KitDialogForm). The title is fitted as the platform fits it in [window]
 * (TitleFit).
 */
@Composable
fun KitDialogFrame(
    parts: KitDialogParts,
    look: KitDialogLook,
    motion: BooleanSupplier,
    window: KitDialogWindow = KitDialogWindow(),
) {
    parts.form?.let {
        KitDialogForm(parts, it, look, motion, window)
        return
    }
    val choices = parts.choices.takeIf { parts.message == null }
    Column(Modifier.fillMaxWidth()) {
        parts.title?.let { DialogTitle(it, look.ink, rememberTitleFit(window.wraps)) }
        when {
            parts.message == null && choices == null -> Unit
            parts.title != null -> Spacer(Modifier.height(kitPixels(TITLE_GAP_DP)))
            parts.message != null -> Spacer(Modifier.height(kitPixels(EDGE_DP)))
        }
        parts.message?.let { DialogMessage(it, look.ink, parts.buttons.isEmpty()) }
        choices?.let { DialogChoices(it, look.ink, top = parts.title == null, bottom = parts.buttons.isEmpty()) }
        if (parts.buttons.isNotEmpty()) ButtonBar(parts.buttons, look, motion)
    }
}

/**
 * The message, 24dp in from the sides, in a place at least 48dp high that scrolls when the dialog has no room for all
 * of it; 18dp under it when no buttons follow.
 */
@Composable
private fun ColumnScope.DialogMessage(message: String, ink: Int, last: Boolean) {
    Box(Modifier.weight(1f, fill = false).heightIn(min = kitPixels(MESSAGE_MIN_DP))) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            BasicText(
                message,
                Modifier.fillMaxWidth().padding(horizontal = kitPixels(DIALOG_SIDE_DP)).testTag(KIT_DIALOG_MESSAGE),
                platformType(MESSAGE_SP, FontFamily.SansSerif).copy(color = Color(ink)),
            )
            if (last) Spacer(Modifier.height(kitPixels(EDGE_DP)))
        }
    }
}

/** The buttons in a row along the bottom: the neutral one at the start, the others at the end, as the platform's. */
@Composable
private fun ButtonBar(buttons: List<KitDialogButton>, look: KitDialogLook, motion: BooleanSupplier) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = kitPixels(BAR_SIDE_DP), vertical = kitPixels(BAR_TOP_DP)),
        verticalAlignment = Alignment.Bottom,
    ) {
        buttons.filter { it.which == NEUTRAL }.forEach { DialogButton(it, look, motion) }
        Spacer(Modifier.weight(1f))
        for (which in intArrayOf(NEGATIVE, POSITIVE)) {
            buttons.filter { it.which == which }.forEach { DialogButton(it, look, motion) }
        }
    }
}

/**
 * A button: its label in capitals, centred, in the accent (muted while it cannot be used), 12dp from its sides and
 * 10dp from its top, 64dp wide and 48dp high at least; a letter that reaches past its sides' padding is cut there, as
 * a TextView cuts its text. A screen reader hears it as a button said by its label.
 */
@Composable
internal fun DialogButton(button: KitDialogButton, look: KitDialogLook, motion: BooleanSupplier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean && button.usable, pressed)
    val inset = Modifier.padding(horizontal = kitPixels(RIPPLE_SIDE_DP), vertical = kitPixels(RIPPLE_TOP_DP))
    val corner = with(LocalDensity.current) { RoundedCornerShape(kitPixels(RIPPLE_CORNER_DP).toPx()) }
    val label = button.label.uppercase(LocalConfiguration.current.locales[0])
    val type = platformType(BUTTON_SP).copy(color = Color(if (button.usable) look.accent else look.muted))
    Box(
        Modifier.widthIn(min = kitPixels(BUTTON_MIN_WIDTH_DP)).heightIn(min = kitPixels(BUTTON_MIN_HEIGHT_DP))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag(kitDialogButtonTag(button.which))
            .semantics { contentDescription = button.label }
            .then(inset)
            .clip(corner)
            .clickable(interaction, ripple(), enabled = button.usable, role = Role.Button, onClick = button.tap)
            .padding(
                horizontal = kitPixels(BUTTON_SIDE_DP - RIPPLE_SIDE_DP),
                vertical = kitPixels(BUTTON_TOP_DP - RIPPLE_TOP_DP),
            )
            .clipAcross(),
        contentAlignment = lineCentered(rememberTextMeasurer().measure(label, type)),
    ) {
        BasicText(label, Modifier.clearAndSetSemantics {}, type, maxLines = 1)
    }
}

/**
 * Cuts what is drawn at the sides of the place, but not above or below it: TextView.onDraw clips its text to its
 * padding across, and only to its own height down.
 */
private fun Modifier.clipAcross() = drawWithContent {
    clipRect(top = -size.height, bottom = 2 * size.height) { this@drawWithContent.drawContent() }
}

/**
 * Gravity.CENTER as a Button applies it to its one line of text ([line]): Layout centres the line by its advance (the
 * width before it is rounded up to whole pixels) cut to whole pixels and then to an even number, so a line often sits
 * a pixel further right than Compose's centring would put it; an odd pixel of free height goes below.
 */
private fun lineCentered(line: TextLayoutResult) = Alignment { size, space, _ ->
    val advance = line.getHorizontalPosition(line.getLineEnd(0), usePrimaryDirection = true)
    val extent = floor(advance).toInt() and 1.inv()
    IntOffset((space.width - extent) shr 1, (space.height - size.height) / 2)
}

/** The places of a dialog's buttons, as DialogInterface numbers them. */
private const val POSITIVE = -1
private const val NEGATIVE = -2
internal const val NEUTRAL = -3
