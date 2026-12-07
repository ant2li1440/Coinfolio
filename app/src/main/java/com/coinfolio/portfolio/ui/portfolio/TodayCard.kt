package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitType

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

/** The text of the card «Что произошло сегодня», drawn by Compose; its frame, artwork and tap stay Views. */
object TodayCard {
    @JvmStatic
    fun view(context: Context, look: TodayLook): View = ComposeView(context).apply { setContent { TodayText(look) } }
}

/** ViewKit's widths of a mover's ticker and percent: its change follows them. */
private const val TICKER_DP = 64
private const val PERCENT_DP = 72

private const val WAITING = "Ждём вчерашние котировки — сводка появится, как только загрузится история цен."

/**
 * As the card's column of Views was: the overline, the title (2dp above, 6dp below), then the day's change and
 * percent side by side, centred on each other, and a row for each mover 6dp below the last; or the note.
 */
@Composable
private fun TodayText(look: TodayLook) {
    Column(Modifier.fillMaxWidth()) {
        KitOverline("За 24 часа", look.muted)
        KitLabel("Что произошло сегодня", kitType(20.sp), look.ink, Modifier.padding(top = 2.dp, bottom = 6.dp))
        val change = look.change
        if (change == null) {
            KitSpaced(WAITING, 13.sp, look.muted)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
            // As wide as its text, as a wrap_content TextView: the percent follows it.
            KitLabel(change, kitType(17.sp, bold = true), look.tone, Modifier.width(IntrinsicSize.Max))
            look.percent?.let { KitLabel(it, kitType(13.sp, bold = true), look.tone) }
        }
        for (mover in look.movers) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = KitCenterVertically) {
                KitLabel(mover.symbol, kitType(13.sp, bold = true), look.ink, Modifier.width(TICKER_DP.dp))
                KitLabel(mover.percent, kitType(13.sp), mover.tone, Modifier.width(PERCENT_DP.dp))
                KitLabel(mover.change, kitType(13.sp), look.muted)
            }
        }
    }
}
