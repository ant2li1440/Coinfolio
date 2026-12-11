@file:JvmName("IconButtons")

package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.function.BooleanSupplier

/*
 * The icon buttons of the app's pages and forms, drawn by KitIcon.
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
