package com.coinfolio.portfolio.ui.wallets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLedgerRow
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import java.util.function.BooleanSupplier

/*
 * A tab of wallets on the «Биржи и кошельки» page («Аппаратные», «Криптокошельки»): the connected ones, each a row that
 * opens its page, then every kind of wallet there is, each a row that opens the page that connects one. It only draws:
 * WalletsScreen works out what the rows say and open.
 */

/** Space above a list's heading, and above and below a button that has a row of its own (dp). */
internal const val HEADING_DP = 18
internal const val BUTTON_MARGIN_DP = 4

/**
 * The top of a tab: what it says of its wallets ([intro]), the button that reads every address again ([refresh], none
 * while the tab has no address), what a refresh under way says ([note]), and why the last refresh could not price the
 * coins ([error]).
 */
class WalletsTop(val intro: String, val refresh: PageAction?, val note: String?, val error: String?)

/** What the wallets' pages are drawn in: the page's [text] colours, those of its [rows], and the app's [motion]. */
class WalletsLook(val text: ExchangesColors, val rows: KitColors, val motion: BooleanSupplier)

/** A tab of wallets, or the wallets a search found, for the page's Compose view. */
object WalletsPage {
    /**
     * The part: its [top] (none over what a search found), the [connected] wallets, then the [kinds] of wallets to
     * connect, each list under its heading when it is not empty, then what is said under them ([footer]).
     */
    fun part(
        top: WalletsTop?,
        connected: List<SectionRow>,
        kinds: List<SectionRow>,
        footer: List<String>,
        look: WalletsLook,
    ): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                top?.let { Top(it, look) }
                Rows(appText(R.string.connected_wallets), connected, look)
                Rows(appText(R.string.connect_wallet), kinds, look)
                for (line in footer) KitSpaced(line, 12.sp, look.text.muted)
            }
        }
    }
}

@Composable
private fun Top(top: WalletsTop, look: WalletsLook) {
    val c = look.text
    KitSpaced(top.intro, 13.sp, c.muted)
    top.refresh?.let { KitPageAction(it, look.motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
    top.note?.let { KitSpaced(it, 12.sp, c.muted) }
    top.error?.let { KitSpaced(it, 12.sp, c.error) }
}

/** [rows] under the heading [title]: nothing at all when there is none. */
@Composable
internal fun Rows(title: String, rows: List<SectionRow>, look: WalletsLook) {
    if (rows.isEmpty()) return
    WalletsHeading(title, look)
    for (row in rows) KitLedgerRow(row.line, look.rows, look.motion.asBoolean, row.brand) { row.open.run() }
}

/** The heading of a list on a wallets' page: [title] in small capitals. */
@Composable
internal fun WalletsHeading(title: String, look: WalletsLook) =
    KitOverline(title, look.text.muted, Modifier.padding(top = kitPixels(HEADING_DP), bottom = kitPixels(GAP_DP)))
