package com.coinfolio.portfolio.ui.kit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.VogueType
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * ViewKit's tappable rows and buttons for pages moved to Compose: the same surfaces, sizes and press
 * motion as ViewKit.ledgerRow, the kit's platform Button and AuroraMotion.press.
 */

/** A held row or button shrinks to this (AuroraMotion.press), when the app's motion is on. */
private const val PRESSED_SCALE = .97f
private const val PRESS_MILLIS = 120
private const val RELEASE_MILLIS = 150

/** Every ViewKit surface has 14dp corners (ViewKit.lightSurface caps the radius at 14). */
private val SURFACE = RoundedCornerShape(14.dp)

/** The colours ViewKit took from the palette for its rows and buttons (ViewKit.setPalette). */
data class KitColors(
    val ink: Int,
    val muted: Int,
    val line: Int,
    val raised: Int,
    val accent: Int,
    val primaryStart: Int,
    val primaryEnd: Int,
    val primaryPressed: Int,
    val primaryText: Int,
) {
    companion object {
        @JvmStatic fun from(p: AuroraTheme.Palette) = KitColors(
            ink = p.text, muted = kitMuted(p.dark, p.muted), line = p.border, raised = p.raised, accent = p.accent,
            primaryStart = p.primaryStart, primaryEnd = p.primaryEnd, primaryPressed = p.primaryPressed,
            primaryText = p.primaryText,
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
internal fun pressScale(press: Boolean, pressed: Boolean): Float {
    val scale by animateFloatAsState(
        if (press && pressed) PRESSED_SCALE else 1f,
        tween(if (pressed) PRESS_MILLIS else RELEASE_MILLIS),
        label = "press",
    )
    return scale
}

/**
 * What makes a row drawn elsewhere one that a tap opens, as [KitLedgerRow] is one: held, it is raised with an accent
 * edge and, with [press], a little smaller; focused, it keeps the edge. The row is as large as without it.
 */
fun Modifier.kitRowTap(c: KitColors, press: Boolean, open: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = pressScale(press, pressed)
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
        .background(if (pressed) Color(c.raised) else Color.Transparent, SURFACE)
        .border(edge(), if (pressed || focused) Color(c.accent) else Color.Transparent, SURFACE)
        .clickable(interaction, indication = null, onClick = open)
}

/** The sign of an exchange or of a wallet before the two lines of its row, and the space between them (dp). */
private const val ROW_SIGN_DP = 32
private const val ROW_SIGN_GAP_DP = 12

/**
 * A tappable two-line row followed by a rule (ViewKit.ledgerRow). Held, it is raised with an accent
 * edge (ViewKit.interactiveSurface); focused, it keeps the edge. The row of an exchange or of a wallet's address
 * begins with its sign ([brand]).
 */
@Composable
fun KitLedgerRow(line: LedgerLine, c: KitColors, press: Boolean, brand: KitBrand? = null, open: () -> Unit) {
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
            .semantics { contentDescription = line.description }
            .padding(vertical = 10.dp),
        verticalAlignment = KitCenterVertically,
    ) {
        if (brand != null) {
            KitBrandSign(brand, ROW_SIGN_DP, c.line, c.muted)
            Spacer(Modifier.width(ROW_SIGN_GAP_DP.dp))
        }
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

/**
 * The filled primary button (ViewKit.pageButtonLook, kind 1): full width, at least 48dp high, 4dp
 * above and below, the primary gradient that darkens while held, and its title centred as a
 * Button centres it (with the font's own padding, which a Button keeps).
 */
@Composable
fun KitButton(title: String, c: KitColors, press: Boolean, action: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = pressScale(press, pressed)
    val fill = if (pressed) {
        SolidColor(Color(c.primaryPressed))
    } else {
        Brush.linearGradient(listOf(Color(c.primaryStart), Color(c.primaryEnd)))
    }
    val style = VogueType.text(14.sp, FontWeight.SemiBold).copy(
        fontFeatureSettings = null,
        letterSpacing = spaced(0.02.em),
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )
    Box(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(fill, SURFACE)
            .border(edge(), if (focused && !pressed) Color(c.accent) else Color.Transparent, SURFACE)
            .clickable(interaction, indication = null, role = Role.Button, onClick = action)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        KitLabel(title, style, c.primaryText, Modifier.align(KitCenter), align = TextAlign.Center)
    }
}

/** Gravity.CENTER as a TextView applies it: an odd pixel of free space goes below and to the right. */
internal val KitCenter = Alignment { size, space, _ ->
    IntOffset((space.width - size.width) / 2, (space.height - size.height) / 2)
}
