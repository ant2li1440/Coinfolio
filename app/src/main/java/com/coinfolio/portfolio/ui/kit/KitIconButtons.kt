@file:JvmName("IconButtons")

package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.function.BooleanSupplier

/*
 * The line icons of the pages built from Views: icon buttons (ViewKit.icon) and decorative icons
 * (ViewKit.glyph), drawn by KitIcon.
 */

/** An icon button is a 48dp square at least. */
private const val BUTTON_DP = 48

/** Held, the button sits on a raised square with corners of this size (ViewKit.lightSurface's largest). */
private const val HELD_CORNER_DP = 14

/** An icon button's look: icon [name] in [color], on a square of [raised] while held. */
data class IconLook(val name: String, val color: Int, val raised: Int)

/**
 * An icon button, at least 48dp: [action] runs on a tap, and a screen reader hears [label] (in the
 * app's language) and that it is a button. While held it sits on a raised rounded square and, while
 * [motion] (the app's motion) is on, shrinks a little.
 */
@Composable
fun KitIconButton(look: IconLook, label: String, motion: BooleanSupplier, action: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val spoken = kitSpoken(label)
    val held = if (pressed) Color(look.raised) else Color.Transparent
    Box(
        Modifier
            .defaultMinSize(kitPixels(BUTTON_DP), kitPixels(BUTTON_DP))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(held, RoundedCornerShape(kitPixels(HELD_CORNER_DP)))
            .clickable(interaction, indication = null, role = Role.Button, onClick = action)
            .semantics { contentDescription = spoken },
    ) {
        Canvas(Modifier.matchParentSize()) { drawKitIcon(look.name, look.color) }
    }
}

/** The icon button for pages built from Views, which give it its place: see [KitIconButtonView]. */
fun iconButtonView(
    context: Context,
    look: IconLook,
    label: String,
    motion: BooleanSupplier,
    action: Runnable,
): KitIconButtonView = KitIconButtonView(context, look, label, motion, action)

/**
 * An icon button ([KitIconButton]) for pages built from Views. [recolor] gives it the colours of a theme that changed
 * while it is shown (a dialog restyled). Only made from code (ViewKit.icon), never from a layout file, so it needs no
 * layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitIconButtonView(
    context: Context,
    look: IconLook,
    private val label: String,
    private val motion: BooleanSupplier,
    private val action: Runnable,
) : AbstractComposeView(context) {
    private var look by mutableStateOf(look)

    /** Draws the icon in [color] from now on, on a square of [raised] while held. */
    fun recolor(color: Int, raised: Int) {
        look = look.copy(color = color, raised = raised)
    }

    @Composable override fun Content() = KitIconButton(look, label, motion) { action.run() }
}

/**
 * A decorative icon for pages built from Views: icon [name] drawn in [color] in the middle of its
 * place, which screen readers and touches pass over. Its colour can change while it is shown (an
 * open form takes a new theme's accent).
 */
class KitGlyphView(context: Context, private val name: String, color: Int) : AbstractComposeView(context) {
    /** The icon's colour. */
    var color by mutableIntStateOf(color)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    @Composable override fun Content() = KitIcon(name, color, Modifier.fillMaxSize())
}
