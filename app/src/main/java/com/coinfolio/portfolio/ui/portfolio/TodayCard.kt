package com.coinfolio.portfolio.ui.portfolio

import android.graphics.drawable.Drawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.LivingArt
import com.coinfolio.portfolio.LivingArtPicture
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitBackground
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier
import kotlin.math.ceil

/** A coin that moved the portfolio today, as «Что произошло сегодня» lists it: texts and colour as shown. */
class TodayMover(val symbol: String, val percent: String, val tone: Int, val change: String)

/**
 * What «Что произошло сегодня» on the home page shows, worked out by HomeSummary: the day's [change] and its
 * [percent] (null when unknown) in [tone], then the coins that moved it most; with no [change], the note that
 * yesterday's quotes are awaited. Texts and colours come as shown: masked and muted while the amounts are hidden.
 */
class TodayLook(
    val ink: Int,
    val muted: Int,
    val change: String?,
    val percent: String?,
    val tone: Int,
    val movers: List<TodayMover>,
)

/**
 * The rest of the card: its [frame] (ViewKit.lightSurface), its artwork ([art], none when null) [artWidth] pixels
 * wide at the end; a tap [opens] the day's summary, and a screen reader hears [spoken].
 */
class TodayFrame(
    val frame: Drawable,
    val art: LivingArt.Art?,
    val artWidth: Int,
    val spoken: String,
    val opens: Runnable,
)

/** The card «Что произошло сегодня» on the home page, drawn by Compose as a part of the page. */
object TodayCard {
    @JvmStatic
    fun part(look: TodayLook, frame: TodayFrame, motion: BooleanSupplier): PagePart = object : PagePart {
        @Composable
        override fun Content() = Card(look, frame, motion)
    }
}

/** The card's room around its text: 16dp at the sides, 14dp above and below. */
private const val SIDE_DP = 16
private const val ENDS_DP = 14

/**
 * As the card's Views were: the frame drawn behind the whole card, the artwork at the top of the end, exactly as
 * high as the text with its room (as the frame of Views laid it, it never makes the card higher), and the text over
 * it. Held, the whole card shrinks a little while the app's [motion] is on (AuroraMotion.press).
 */
@Composable
private fun Card(look: TodayLook, frame: TodayFrame, motion: BooleanSupplier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val card = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .kitBackground(frame.frame)
        .clickable(interaction, indication = null) { frame.opens.run() }
        .semantics { contentDescription = frame.spoken }
    Box(card) {
        frame.art?.let { art ->
            val width = with(LocalDensity.current) { frame.artWidth.toDp() }
            Box(Modifier.matchParentSize()) {
                LivingArtPicture(art, true, Modifier.align(Alignment.TopEnd).width(width).fillMaxHeight())
            }
        }
        val room = Modifier.padding(horizontal = kitPixels(SIDE_DP), vertical = kitPixels(ENDS_DP))
        Box(room) { TodayText(look) }
    }
}

/** ViewKit's widths of a mover's ticker and percent: its change follows them. */
private const val TICKER_DP = 64
private const val PERCENT_DP = 72

/** The least room between a mover's column and the next. */
private const val COLUMN_GAP_DP = 8

/**
 * The width of a column of the movers' [texts] in [style]: [least] dp as ViewKit had it, or wider when one of them
 * needs more (with the system's type made larger), so a percent is never broken before its «%».
 */
@Composable
private fun columnWidth(texts: List<String>, style: TextStyle, least: Int): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = remember(texts, style, measurer, density) {
        texts.maxOfOrNull { ceil(measurer.measure(it, style, softWrap = false).size.width.toFloat()) } ?: 0f
    }
    return with(density) { max(least.dp, widest.toDp() + COLUMN_GAP_DP.dp) }
}

/**
 * As the card's column of Views was: the overline, the title (2dp above, 6dp below), then the day's change and
 * percent side by side, centred on each other, and a row for each mover 6dp below the last; or the note.
 */
@Composable
private fun TodayText(look: TodayLook) {
    Column(Modifier.fillMaxWidth()) {
        KitOverline(appText(R.string.last_24_hours), look.muted)
        KitLabel(
            appText(R.string.what_happened_today), kitType(20.sp), look.ink,
            Modifier.padding(top = 2.dp, bottom = 6.dp),
        )
        val change = look.change
        if (change == null) {
            KitSpaced(appText(R.string.today_waiting), 13.sp, look.muted)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
            // As wide as its text, as a wrap_content TextView: the percent follows it.
            KitLabel(change, kitType(17.sp, bold = true), look.tone, Modifier.width(IntrinsicSize.Max))
            look.percent?.let { KitLabel(it, kitType(13.sp, bold = true), look.tone) }
        }
        val ticker = kitType(13.sp, bold = true)
        val figure = kitType(13.sp)
        val tickers = columnWidth(look.movers.map { it.symbol }, ticker, TICKER_DP)
        val percents = columnWidth(look.movers.map { it.percent }, figure, PERCENT_DP)
        for (mover in look.movers) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = KitCenterVertically) {
                KitLabel(mover.symbol, ticker, look.ink, Modifier.width(tickers))
                KitLabel(mover.percent, figure, mover.tone, Modifier.width(percents))
                KitOneLine(mover.change, figure, look.muted)
            }
        }
    }
}
