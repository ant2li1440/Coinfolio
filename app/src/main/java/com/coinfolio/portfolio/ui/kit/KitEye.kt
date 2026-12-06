@file:JvmName("Eyes")

package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.function.BooleanSupplier

/*
 * The eye that shows or hides every amount: an outlined eye with its pupil, slashed while the amounts
 * are hidden, drawn as EyeButton drew it.
 */

/** Half the eye's width and height, and the pupil's radius, in dp: the home header's eye is smaller. */
private const val HALF_WIDTH_DP = 13f
private const val HALF_HEIGHT_DP = 8f
private const val PUPIL_DP = 3.6f
private const val COMPACT_HALF_WIDTH_DP = 9f
private const val COMPACT_HALF_HEIGHT_DP = 5.5f
private const val COMPACT_PUPIL_DP = 2.3f
private const val STROKE_DP = 2f

/** The slash reaches a pixel past the eye at both ends. */
private const val SLASH_OVERHANG_PX = 1f

/** The eye is a 48dp button at least. */
private const val BUTTON_DP = 48

/** The ripple while held: the eye's colour at this opacity (EyeButton's RippleDrawable, 0x30). */
private const val RIPPLE_ALPHA = 0x30 / 255f

/** An eye: whether the amounts are [hidden], the smaller [compact] eye of the home header, its [color]. */
data class EyeLook(val hidden: Boolean, val compact: Boolean, val color: Int)

/** Draws the eye in [color] in the middle of the drawing; slashed when [hidden], smaller when [compact]. */
fun DrawScope.drawEye(color: Color, hidden: Boolean, compact: Boolean) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val w = (if (compact) COMPACT_HALF_WIDTH_DP else HALF_WIDTH_DP) * density
    val h = (if (compact) COMPACT_HALF_HEIGHT_DP else HALF_HEIGHT_DP) * density
    val line = Stroke(STROKE_DP * density)
    val outline = Path().apply {
        moveTo(cx - w, cy)
        cubicTo(cx - w / 2, cy - h, cx + w / 2, cy - h, cx + w, cy)
        cubicTo(cx + w / 2, cy + h, cx - w / 2, cy + h, cx - w, cy)
    }
    drawPath(outline, color, style = line)
    drawCircle(color, (if (compact) COMPACT_PUPIL_DP else PUPIL_DP) * density, Offset(cx, cy), style = line)
    if (hidden) {
        val start = Offset(cx - w - SLASH_OVERHANG_PX, cy - h - SLASH_OVERHANG_PX)
        val end = Offset(cx + w + SLASH_OVERHANG_PX, cy + h + SLASH_OVERHANG_PX)
        drawLine(color, start, end, line.width)
    }
}

/**
 * The eye button, at least 48dp: [toggle] runs on a tap, and a screen reader hears what the tap will
 * do. While held it ripples in its colour and, while [motion] (the app's motion) is on, shrinks a little.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KitEye(look: EyeLook, motion: BooleanSupplier, toggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val spoken = kitSpoken(if (look.hidden) "Показать все суммы" else "Скрыть все суммы")
    val ink = Color(look.color)
    val ripple = RippleConfiguration(ink, RippleAlpha(RIPPLE_ALPHA, RIPPLE_ALPHA, RIPPLE_ALPHA, RIPPLE_ALPHA))
    CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
        Box(
            Modifier
                .defaultMinSize(kitPixels(BUTTON_DP), kitPixels(BUTTON_DP))
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clickable(interaction, ripple(), onClick = toggle)
                .semantics { contentDescription = spoken },
        ) {
            Canvas(Modifier.matchParentSize()) { drawEye(ink, look.hidden, look.compact) }
        }
    }
}

/** The eye for pages built from Views, which place it in a 48dp square. */
fun eyeView(context: Context, look: EyeLook, motion: BooleanSupplier, toggle: Runnable): View =
    ComposeView(context).apply { setContent { KitEye(look, motion) { toggle.run() } } }
