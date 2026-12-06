package com.coinfolio.portfolio.ui.kit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * ViewKit's tappable rows for pages moved to Compose: the same surfaces, sizes and press motion as
 * ViewKit.ledgerRow and AuroraMotion.press.
 */

/** A held row shrinks to this (AuroraMotion.press), when the app's motion is on. */
private const val PRESSED_SCALE = .97f
private const val PRESS_MILLIS = 120
private const val RELEASE_MILLIS = 150

/** Every ViewKit surface has 14dp corners (ViewKit.lightSurface caps the radius at 14). */
private val SURFACE = RoundedCornerShape(14.dp)

/** The colours ViewKit took from the palette for its rows (ViewKit.setPalette). */
data class KitColors(
    val ink: Int,
    val muted: Int,
    val line: Int,
    val raised: Int,
    val accent: Int,
) {
    companion object {
        @JvmStatic fun from(p: AuroraTheme.Palette) = KitColors(
            ink = p.text, muted = kitMuted(p.dark, p.muted), line = p.border, raised = p.raised, accent = p.accent,
        )
    }
}

/**
 * One ViewKit.ledgerRow: [title] and [date] on the left, [amount] (in [tone]) and [detail] on the
 * right; a screen reader hears [description].
 */
data class LedgerLine(
    val title: String,
    val date: String,
    val amount: String,
    val detail: String,
    val tone: Int,
    val description: String,
)

/** The width of a surface's edge: three quarters of a dp, at least a pixel (ViewKit.lightSurface). */
@Composable
private fun edge(): Dp = with(LocalDensity.current) { max(1, 0.75.dp.toPx().roundToInt()).toDp() }

/** The press scale of AuroraMotion.press: down while held, back on release; none when [press] is off. */
@Composable
private fun pressScale(press: Boolean, pressed: Boolean): Float {
    val scale by animateFloatAsState(
        if (press && pressed) PRESSED_SCALE else 1f,
        tween(if (pressed) PRESS_MILLIS else RELEASE_MILLIS),
        label = "press",
    )
    return scale
}

/**
 * A tappable two-line row followed by a rule (ViewKit.ledgerRow). Held, it is raised with an accent
 * edge (ViewKit.interactiveSurface); focused, it keeps the edge.
 */
@Composable
fun KitLedgerRow(line: LedgerLine, c: KitColors, press: Boolean, open: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = pressScale(press, pressed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(if (pressed) Color(c.raised) else Color.Transparent, SURFACE)
            .border(edge(), if (pressed || focused) Color(c.accent) else Color.Transparent, SURFACE)
            .clickable(interaction, indication = null, onClick = open)
            .semantics { contentDescription = kitSpoken(line.description) }
            .padding(vertical = 10.dp),
        verticalAlignment = KitCenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            KitLabel(line.title, kitType(14.sp, bold = true), c.ink)
            KitLabel(line.date, kitType(12.sp), c.muted)
        }
        // As wide as its widest line (a wrap_content LinearLayout), each line aligned to the end.
        Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
            KitLabel(line.amount, kitType(14.sp, bold = true), line.tone, align = TextAlign.End)
            if (line.detail.isNotEmpty()) KitLabel(line.detail, kitType(12.sp), c.muted, align = TextAlign.End)
        }
    }
    KitHairline(c.line)
}
