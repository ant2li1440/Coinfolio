package com.coinfolio.portfolio

import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.history.HistoryControlRows
import com.coinfolio.portfolio.ui.history.HistoryControls
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.OptionColors
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitBackground
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier
import kotlin.math.roundToInt

/**
 * The history panel of a page (a coin's, «История», «Аналитика»), drawn by Compose, laid out as
 * HistoryCharts laid it out with a view for each: at its head the page's [title] over it, if it has one («История»,
 * «История портфеля», drawn as ViewKit.addNote drew a title), 8dp over the [controls] (the periods and the chart types,
 * in [colors]); under them a [note] in place of the chart (the amounts hidden, the portfolio or its chart still being
 * prepared, a history that could not be calculated) drawn as ViewKit.addNote drew one, or the chart's [block] (when the
 * history has a value to show) and the [status] lines under it; at its end, the lines [after] them (the warning of a
 * damaged history, the quotes' status). On the «История» page all of it is drawn in a [card], as ViewKit.card drew
 * one around the panel. All of it is given before the panel is placed on the page (HistoryCharts fills it); the
 * controls, the chart and its status are given again as two fingers stretch the chart.
 *
 * The panel is a part of a page drawn as one Compose view ([PagePart]), [top] dp under what is over it, always or
 * while its page says ([shownWhen]). It says where it is in the view that draws it ([bounds]).
 */
internal class HistoryPanel(
    controls: HistoryControlRows,
    private val colors: OptionColors,
    private val motion: BooleanSupplier,
) : PagePart {
    /**
     * The periods and the chart types. Given anew, with the chart ([chart]), as two fingers stretch the chart: the
     * panel then draws them in its place, the page around it as it is.
     */
    var controls by mutableStateOf(controls)

    /** A line of [size] sp in [color]. */
    private class Line(val text: String, val size: Int, val color: Int)

    private var titleLine: Line? = null
    private var note: Line? = null
    private var surface: Drawable? = null
    private var topDp = 0

    /** Whether the panel is drawn: always, until its page says when ([shownWhen]). */
    private var shown = BooleanSupplier { true }

    /** Where the panel and its inside are in the view that draws it, in its pixels, once they are laid out. */
    private var outer: Rect? = null
    private var inner: Rect? = null

    /**
     * Where the panel is in the view that draws it (the page it is a part of), in its pixels, once it is laid out;
     * the whole of it, also where the page has scrolled it out of sight.
     */
    val bounds: Rect?
        get() = outer?.let(::Rect)

    /** Where the inside of the panel is in it, in its pixels, once it is laid out: within its card, or all of it. */
    val inside: Rect?
        get() {
            val panel = outer ?: return null
            return inner?.let { Rect(it).apply { offset(-panel.left, -panel.top) } }
        }

    /** The title over the panel; null without one. */
    val title: String?
        get() = titleLine?.text

    /** The chart with its readout and explanation; null while the panel has none. */
    var block by mutableStateOf<ChartBlock?>(null)
        private set

    /** The lines under the chart; null while the panel has none. */
    var status by mutableStateOf<HistoryStatus?>(null)
        private set

    /** The lines at the end of the panel, under the chart's: the page's own (HistoryPage). */
    val after = mutableListOf<HistoryStatus>()

    /** The title over the panel, in [color]. */
    fun title(text: String, color: Int) {
        titleLine = Line(text, TITLE_SP, color)
    }

    /**
     * The panel drawn in a card on [surface]: 16dp inside its edges, the controls 8dp lower still, as ViewKit.card
     * drew one with the panel placed 8dp under its top.
     */
    fun card(surface: Drawable) {
        this.surface = surface
    }

    /** The panel, as a part of a page drawn as one Compose view, [dp] under what is over it (as a View's margin). */
    fun top(dp: Int) {
        topDp = dp
    }

    /**
     * The panel drawn only while [shown] says so (on its tab of «Аналитика»): otherwise it takes no room on its
     * page and is nowhere in it ([bounds] is null).
     */
    fun shownWhen(shown: BooleanSupplier) {
        this.shown = shown
    }

    /** A note under the controls, in place of the chart. */
    fun note(text: String, size: Int, color: Int) {
        note = Line(text, size, color)
    }

    /** The chart's [block] (null when the history has no value to show) and the [status] lines under it. */
    fun chart(block: ChartBlock?, status: HistoryStatus) {
        this.block = block
        this.status = status
    }

    @Composable override fun Content() {
        if (!shown.asBoolean) {
            SideEffect {
                outer = null
                inner = null
            }
            return
        }
        val card = surface
        val place = if (card == null) Modifier else Modifier.kitBackground(card).padding(kitPixels(CARD_INSET_DP))
        val above = if (topDp > 0) Modifier.padding(top = kitPixels(topDp)) else Modifier
        Column(
            above.fillMaxWidth().onGloballyPositioned { outer = it.rect() }.then(place)
                .onGloballyPositioned { inner = it.rect() },
        ) {
            if (card != null) Spacer(Modifier.height(kitPixels(CARD_TOP_DP)))
            titleLine?.let {
                KitSpaced(it.text, it.size.sp, it.color, bold = true)
                Spacer(Modifier.height(kitPixels(TITLE_GAP_DP)))
            }
            HistoryControls(controls, colors, motion)
            note?.let { KitSpaced(it.text, it.size.sp, it.color) }
            block?.Content()
            status?.Content()
            for (lines in after) lines.Content()
        }
    }

    private companion object {
        /** Where [this] is in the view that draws it, in its pixels: all of it, also what is out of sight. */
        fun LayoutCoordinates.rect(): Rect {
            val at = positionInRoot()
            val left = at.x.roundToInt()
            val top = at.y.roundToInt()
            return Rect(left, top, left + size.width, top + size.height)
        }

        const val TITLE_SP = 21

        /** Between the title and the controls, as HistoryCharts placed the panel under the title. */
        const val TITLE_GAP_DP = 8

        /** Between a card's edges and what is in it, as ViewKit.card's padding. */
        const val CARD_INSET_DP = 16

        /** Over the controls in a card, as HistoryCharts placed the panel under the card's top. */
        const val CARD_TOP_DP = 8
    }
}
