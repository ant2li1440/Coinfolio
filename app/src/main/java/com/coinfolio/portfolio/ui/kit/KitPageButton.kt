package com.coinfolio.portfolio.ui.kit

import android.R.attr.state_enabled
import android.R.attr.state_focused
import android.R.attr.state_pressed
import android.graphics.drawable.Drawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.VogueType
import java.util.function.BooleanSupplier
import kotlin.math.roundToInt

/*
 * The buttons on pages, dialogs and forms: «Купить», «Операция», «Найти», «✓  Добавить» and the like,
 * drawn by Compose as the platform Button drew them.
 */

private const val MIN_HEIGHT_DP = 48
private const val SIDE_DP = 14
private const val TOP_DP = 10
private const val TITLE_SP = 14
private const val TITLE_SPACING = .02

/** What a button shows ([title]) and what a screen reader says of it: [description], or the title when null. */
class ButtonLabel(val title: String, val description: String?)

/**
 * A button's look: its [surface] for each state (ViewKit.primarySurface or interactiveSurface, a
 * StateListDrawable) and its title's colour, [text] when it can be used and [muted] when not. A dialog's button is
 * [viewSized]: sized as the Button sized itself there, its title as a TextView sizes it ([titleType]) and, where it
 * is only given room (a dialog finding how wide to be), as wide as its title needs, not all the room.
 */
class ButtonLook @JvmOverloads constructor(
    val surface: Drawable,
    val text: Int,
    val muted: Int,
    val viewSized: Boolean = false,
)

/**
 * The Button's title: Manrope semibold 14sp, slightly spaced, with the font's own padding a Button keeps. [viewSized]:
 * 14sp as a TextView sizes it, at large system type too (a dialog's button, recorded so), not as Compose does.
 */
@Composable
private fun titleType(viewSized: Boolean) =
    VogueType.text(if (viewSized) kitViewSize(TITLE_SP) else TITLE_SP.sp, FontWeight.SemiBold).copy(
    fontFeatureSettings = null,
    letterSpacing = TITLE_SPACING.em,
    platformStyle = PlatformTextStyle(includeFontPadding = true),
)

/** The surface's states as a Button's drawable state shows them: unusable, held or focused. */
private fun states(usable: Boolean, pressed: Boolean, focused: Boolean): IntArray = when {
    !usable -> intArrayOf()
    pressed -> intArrayOf(state_enabled, state_pressed)
    focused -> intArrayOf(state_enabled, state_focused)
    else -> intArrayOf(state_enabled)
}

/**
 * A page button: [label]'s title centred on [look]'s surface, at least 48dp high, 14dp in from the sides and
 * 10dp from the top and bottom. A screen reader hears it as a button said by the label's description, or by
 * its title when there is none, each translated. Unless it is [usable], it is drawn so, is said to be
 * unavailable and ignores a tap. Held, it shows the surface's held state once the page lets a tap begin and,
 * while [motion] (the app's motion) is on, shrinks a little at once (AuroraMotion.press).
 */
@Composable
fun KitPageButton(label: ButtonLabel, look: ButtonLook, usable: Boolean, motion: BooleanSupplier, tap: () -> Unit) {
    val description = label.description
    val said = if (description == null) Modifier else Modifier.semantics { contentDescription = kitSpoken(description) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    var held by remember { mutableStateOf(false) }
    val scale = pressScale(motion.asBoolean && usable, held)
    val state = states(usable, pressed, focused)
    Box(
        Modifier.fillMaxWidth().heightIn(min = kitPixels(MIN_HEIGHT_DP))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                // As a page cuts a shrunk View to its shrunk bounds in whole pixels (at rest that cuts nothing).
                clip = scale != 1f
            }
            .drawBehind {
                look.surface.state = state
                look.surface.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                drawIntoCanvas { look.surface.draw(it.nativeCanvas) }
            }
            .pointerInput(usable) {
                if (!usable) return@pointerInput
                // As AuroraMotion.press: held from the finger's touch, even before a scrolling page lets
                // a tap begin, until it lifts, is taken by the page or leaves the button.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    waitForUpOrCancellation(PointerEventPass.Initial)
                    held = false
                }
            }
            .clickable(interaction, indication = null, enabled = usable, role = Role.Button, onClick = tap)
            .then(said)
            .padding(horizontal = kitPixels(SIDE_DP), vertical = kitPixels(TOP_DP)),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (usable) look.text else look.muted
        KitLabel(label.title, titleType(look.viewSized), color, Modifier.align(KitCenter), align = TextAlign.Center)
    }
}

/** A page button as a page holds it: what it says, its look, whether it can be [usable] now and what a [tap] does. */
class PageAction(val label: ButtonLabel, val look: ButtonLook, val usable: Boolean, val tap: Runnable)

/**
 * [action]'s button on a page drawn by Compose, [cut] at its edges as a layout of Views cuts each of its Views:
 * where the surface's rounded edge meets them it is smoothed as it was there. Where the button's View stood in
 * a layout that did not cut its Views (setClipChildren(false)), it is not cut. [modifier] places it (its
 * margins first).
 */
@Composable
fun KitPageAction(action: PageAction, motion: BooleanSupplier, modifier: Modifier = Modifier, cut: Boolean = true) {
    Box(if (cut) modifier.clipToBounds() else modifier) {
        KitPageButton(action.label, action.look, action.usable, motion) { action.tap.run() }
    }
}
