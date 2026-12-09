@file:JvmName("Headings")

package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.sp
import java.util.function.BooleanSupplier

/*
 * The heading row of an inner page: the back button, a decorative icon, the title, the eye and the
 * page's own icon buttons, laid out as the View row (ViewKit.horizontal) laid them out. A coin's page
 * has no title: its back button and eye stand at the two ends of the row.
 */

/** The decorative icon before a title takes this much room (the settings page's cog). */
private const val GLYPH_WIDTH_DP = 30
private const val GLYPH_HEIGHT_DP = 32

/** An icon button of a heading: icon [name], what a screen reader hears ([label]) and what a tap does. */
class HeadingButton(val name: String, val label: String, val action: Runnable)

/** The eye of a heading: how it [look]s and what a tap does. */
class HeadingEye(val look: EyeLook, val toggle: Runnable)

/**
 * A page's heading: its [title] at [size] (ViewKit.text's sp) in bold, after the [back] button and a
 * decorative [glyph], and before the [eye] and the page's [buttons]; each is left out when null or empty,
 * the room of a left-out title staying empty.
 */
class Heading(
    val title: String?,
    val size: Int,
    val back: HeadingButton?,
    val glyph: String?,
    val eye: HeadingEye?,
    val buttons: List<HeadingButton>,
)

/** A heading's colours: the title's [ink], the icons' [accent] and a held button's [raised] square. */
data class HeadingColors(val ink: Int, val accent: Int, val raised: Int)

/**
 * The heading row: as wide as the page, as high as its tallest part (a 48dp button), every part
 * centred in its height, the title taking the room the buttons leave.
 */
@Composable
fun KitHeading(heading: Heading, colors: HeadingColors, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        heading.back?.let { HeadingIcon(it, colors, motion) }
        heading.glyph?.let {
            KitIcon(it, colors.accent, Modifier.size(kitPixels(GLYPH_WIDTH_DP), kitPixels(GLYPH_HEIGHT_DP)))
        }
        val room = Modifier.weight(1f)
        heading.title?.let { KitLabel(it, kitType(heading.size.sp, bold = true), colors.ink, room) } ?: Spacer(room)
        heading.eye?.let { eye -> KitEye(eye.look, motion) { eye.toggle.run() } }
        for (button in heading.buttons) HeadingIcon(button, colors, motion)
    }
}

@Composable
private fun HeadingIcon(button: HeadingButton, colors: HeadingColors, motion: BooleanSupplier) =
    KitIconButton(IconLook(button.name, colors.accent, colors.raised), button.label, motion) { button.action.run() }

/** The heading as a part of a page drawn as one Compose view. */
fun headingPart(heading: Heading, colors: HeadingColors, motion: BooleanSupplier): PagePart = object : PagePart {
    @Composable
    override fun Content() = KitHeading(heading, colors, motion)
}

/** The heading for pages built from Views. */
fun headingView(context: Context, heading: Heading, colors: HeadingColors, motion: BooleanSupplier): View =
    ComposeView(context).apply { setContent { KitHeading(heading, colors, motion) } }
