package com.coinfolio.portfolio.ui.others

import android.graphics.drawable.Drawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitIcon
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.breaksBetweenWords
import com.coinfolio.portfolio.ui.kit.kitBackground
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier

/**
 * What the row «Другие активы» on the home page shows, worked out by OtherAssetsScreen: [detail] under its title
 * (how many assets, or what they can be) and [amount] in [tone] (their total, or the offer to add one).
 */
class OtherEntryLook(val detail: String, val amount: String, val tone: Int, val ink: Int, val muted: Int)

/**
 * The rest of the row: its [frame] (ViewKit.lightSurface); a tap [opens] the page «Другие активы», and a screen
 * reader hears [spoken].
 */
class OtherEntryFrame(val frame: Drawable, val spoken: String, val opens: Runnable)

/** The row «Другие активы» on the home page, drawn by Compose as a part of the page. */
object OtherAssetsEntry {
    @JvmStatic
    fun part(look: OtherEntryLook, frame: OtherEntryFrame, motion: BooleanSupplier): PagePart = object : PagePart {
        @Composable
        override fun Content() = Entry(look, frame, motion)
    }
}

/** The row's room around its text: 14dp at the sides, 12dp above and below. */
private const val SIDE_DP = 14
private const val ENDS_DP = 12

/**
 * As the row's Views were: the frame drawn behind the whole row and the text in it. Held, the whole row shrinks a
 * little while the app's [motion] is on (AuroraMotion.press).
 */
@Composable
private fun Entry(look: OtherEntryLook, frame: OtherEntryFrame, motion: BooleanSupplier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val spoken = kitSpoken(frame.spoken)
    val row = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .kitBackground(frame.frame)
        .clickable(interaction, indication = null) { frame.opens.run() }
        .semantics { contentDescription = spoken }
        .padding(horizontal = kitPixels(SIDE_DP), vertical = kitPixels(ENDS_DP))
    EntryText(look, row)
}

/** ViewKit's place for the arrow (a glyph): the icon is drawn in its middle. */
private const val ARROW_WIDTH_DP = 20
private const val ARROW_HEIGHT_DP = 28

/**
 * As the row's Views were, centred on each other: the title over the detail, taking what the amount (as wide as
 * its text, as a wrap_content TextView) and the arrow leave. When that room would break a word of the title or of
 * the detail — a long amount with large type — the amount goes under them instead, and they take all the room the
 * arrow leaves.
 */
@Composable
private fun EntryText(look: OtherEntryLook, modifier: Modifier) {
    val title = kitType(15.sp, bold = true)
    val detail = kitType(12.sp)
    val measurer = rememberTextMeasurer()
    val arrow = with(LocalDensity.current) { ARROW_WIDTH_DP.dp.roundToPx() }
    val name = appText(R.string.other_assets)
    BoxWithConstraints(modifier) {
        // What the Row leaves the title and the detail beside the amount and the arrow, in pixels. With no bound to
        // the width (measured for how wide it would be) they always have room beside it.
        val amount = remember(look.amount, measurer) { measurer.measure(shown(look.amount), title).size.width }
        val beside = constraints.maxWidth - amount - arrow
        val wordsFit = !constraints.hasBoundedWidth || remember(name, look.detail, beside, measurer) {
            measurer.breaksBetweenWords(name, title, beside) &&
                measurer.breaksBetweenWords(shown(look.detail), detail, beside)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
            Column(Modifier.weight(1f)) {
                KitLabel(name, title, look.ink)
                KitLabel(look.detail, detail, look.muted)
                if (!wordsFit) KitLabel(look.amount, title, look.tone)
            }
            if (wordsFit) KitLabel(look.amount, title, look.tone, Modifier.width(IntrinsicSize.Max))
            KitIcon("chevron", look.ink, Modifier.size(ARROW_WIDTH_DP.dp, ARROW_HEIGHT_DP.dp))
        }
    }
}

/** [text] as KitLabel shows it: translated. */
private fun shown(text: String) = I18n.tr(text) ?: text
