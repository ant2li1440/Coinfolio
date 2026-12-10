package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.res.Resources
import android.util.TypedValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import com.coinfolio.portfolio.VogueType
import java.util.function.BooleanSupplier
import kotlin.math.floor
import kotlin.math.min

/*
 * The frame of a dialog drawn by Compose as the platform's AlertDialog drew it in the app's theme (Material, light):
 * the title, the message or the list of choices (KitDialogChoices) under it and the row of buttons, each placed, sized
 * and typed as there.
 */

/** The platform's title: 24dp in from the sides, 18dp from the top, 8dp above what follows it. */
private const val SIDE_DP = 24
private const val TITLE_TOP_DP = 18
private const val TITLE_GAP_DP = 8

/** Where a part above or below the message is missing, the message keeps 18dp from that edge. */
private const val EDGE_DP = 18

/** The message's place is at least 48dp high, however short it is. */
private const val MESSAGE_MIN_DP = 48

/** The row of buttons: 12dp in from the sides, 4dp above and below; a button 64dp wide and 48dp high at least. */
private const val BAR_SIDE_DP = 12
private const val BAR_TOP_DP = 4
private const val BUTTON_MIN_WIDTH_DP = 64
private const val BUTTON_MIN_HEIGHT_DP = 48

/** A button's title: 12dp in from its sides and 10dp from its top, its ripple 4dp and 6dp inside them, 2dp round. */
private const val BUTTON_SIDE_DP = 12
private const val BUTTON_TOP_DP = 10
private const val RIPPLE_SIDE_DP = 4
private const val RIPPLE_TOP_DP = 6
private const val RIPPLE_CORNER_DP = 2

/** The platform's sizes, sp: the title, the title on two lines, the message and a button. */
private const val TITLE_SP = 20
private const val LONG_TITLE_SP = 18
private const val MESSAGE_SP = 16
private const val BUTTON_SP = 14

/** The title on two lines at most when it does not fit on one, as the platform's DialogTitle does. */
private const val LONG_TITLE_LINES = 2

/** Where tests find the parts of a dialog (UiDialogs): its title, its message and the buttons by their place. */
const val KIT_DIALOG_TITLE = "kit-dialog-title"
const val KIT_DIALOG_MESSAGE = "kit-dialog-message"

/** The tag of the button in [which] place (DialogInterface.BUTTON_POSITIVE, _NEGATIVE or _NEUTRAL). */
fun kitDialogButtonTag(which: Int): String = "kit-dialog-button$which"

/** The colours of a dialog's texts: the title and message ([ink]), a button that can be used ([accent]) or not. */
class KitDialogLook(val ink: Int, val accent: Int, val muted: Int)

/** A button of a dialog: its place ([which]), what it says, whether it can be used and what a tap does. */
class KitDialogButton(val which: Int, val label: String, val usable: Boolean, val tap: () -> Unit)

/**
 * What a dialog shows: its [title] and [message] (either may be missing), its list of [choices] (shown only without a
 * message, as AlertDialog shows it) and its [buttons], in the order of a row.
 */
class KitDialogParts(
    val title: String?,
    val message: String?,
    val buttons: List<KitDialogButton>,
    val choices: KitDialogChoices? = null,
)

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
 * The frame of a dialog: the title, the message or the list of choices, and the buttons of [parts], in [look]'s
 * colours. A button held while [motion] (the app's motion) is on shrinks a little, as AuroraMotion.press shrinks a
 * View.
 */
@Composable
fun KitDialogFrame(parts: KitDialogParts, look: KitDialogLook, motion: BooleanSupplier) {
    val choices = parts.choices.takeIf { parts.message == null }
    Column(Modifier.fillMaxWidth()) {
        parts.title?.let { DialogTitle(it, look.ink) }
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
 * The title on one line at 20sp; one that does not fit goes on two at 18sp, cut short after them, as DialogTitle
 * does. DialogTitle decides once, at the narrowest it is laid out: a window as wide as its content is first laid out
 * at the platform's preferred dialog width when the screen is wider, so a title that fits the dialog but not that
 * width is on two lines at 18sp too. A screen reader hears it as the dialog's heading.
 */
@Composable
private fun DialogTitle(title: String, ink: Int) {
    val one = platformType(TITLE_SP)
    val two = platformType(LONG_TITLE_SP)
    val measurer = rememberTextMeasurer()
    val resources = LocalContext.current.resources
    val first = remember(resources) { preferredDialogWidth(resources) }
    val sides = 2 * with(LocalDensity.current) { kitPixels(SIDE_DP).roundToPx() }
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .padding(start = kitPixels(SIDE_DP), end = kitPixels(SIDE_DP), top = kitPixels(TITLE_TOP_DP)),
    ) {
        val narrowest = first > 0 && first < resources.displayMetrics.widthPixels
        val room = if (narrowest) min(constraints.maxWidth, first - sides) else constraints.maxWidth
        val cut = remember(title, one, room) {
            val line = Constraints(maxWidth = room)
            measurer.measure(title, one, TextOverflow.Ellipsis, maxLines = 1, constraints = line).isLineEllipsized(0)
        }
        BasicText(
            title,
            Modifier.fillMaxWidth().testTag(KIT_DIALOG_TITLE).semantics { heading() },
            (if (cut) two else one).copy(color = Color(ink)),
            overflow = TextOverflow.Ellipsis,
            maxLines = if (cut) LONG_TITLE_LINES else 1,
        )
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
                Modifier.fillMaxWidth().padding(horizontal = kitPixels(SIDE_DP)).testTag(KIT_DIALOG_MESSAGE),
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
 * 10dp from its top, 64dp wide and 48dp high at least. A screen reader hears it as a button said by its label.
 */
@Composable
private fun DialogButton(button: KitDialogButton, look: KitDialogLook, motion: BooleanSupplier) {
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
            ),
        contentAlignment = lineCentered(rememberTextMeasurer().measure(label, type)),
    ) {
        BasicText(label, Modifier.clearAndSetSemantics {}, type, maxLines = 1)
    }
}

/**
 * The width (pixels) ViewRootImpl first lays out a window as wide as its content at, when the screen is wider: the
 * platform's preferred dialog width (config_prefDialogWidth), cut to whole pixels as it reads it; 0 where the platform
 * names none.
 */
@SuppressLint("DiscouragedApi") // The platform's own preference has no public name.
private fun preferredDialogWidth(resources: Resources): Int {
    val id = resources.getIdentifier("config_prefDialogWidth", "dimen", "android")
    if (id == 0) return 0
    val value = TypedValue().also { resources.getValue(id, it, true) }
    return if (value.type == TypedValue.TYPE_DIMENSION) value.getDimension(resources.displayMetrics).toInt() else 0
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
private const val NEUTRAL = -3
