package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLedgerRow
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/**
 * What «Биржи» on the home page shows: a row for each exchange counted in the open portfolio ([rows]: its name, when
 * its balances were read and what they are worth; a tap opens the page of that exchange), or the [note] that takes
 * their place (none is connected, none is counted here, or the portfolio still loads). Under them, apart and under
 * their own title ([othersTitle]), the exchanges counted in other portfolios ([others]: the name and the portfolio,
 * no amount, for none of it is this portfolio's). Then the button that opens where exchanges are connected
 * ([settings]), or none.
 */
class HomeExchangesLook @JvmOverloads constructor(
    val rows: List<SectionRow>,
    val note: String?,
    val settings: PageAction?,
    val others: List<SectionRow> = emptyList(),
    val othersTitle: String? = null,
)

/** «Биржи» on the home page, drawn by Compose as a part of the page, under the row of the tabs. */
object HomeExchanges {
    /** [look] in the page's [colors]; [motion] (the app's motion) shrinks what is held. */
    @JvmStatic
    fun part(look: HomeExchangesLook, colors: KitColors, motion: BooleanSupplier): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                val room = Modifier.padding(vertical = NOTE_DP.dp)
                look.note?.let { KitLabel(it, kitType(NOTE_SP.sp), colors.muted, room) }
                for (row in look.rows) KitLedgerRow(row.line, colors, motion.asBoolean, row.brand) { row.open.run() }
                if (look.others.isNotEmpty()) {
                    look.othersTitle?.let { KitOverline(it, colors.muted, Modifier.padding(top = OTHERS_TOP_DP.dp)) }
                    for (row in look.others) {
                        KitLedgerRow(row.line, colors, motion.asBoolean, row.brand) { row.open.run() }
                    }
                }
                look.settings?.let { KitPageAction(it, motion, Modifier.padding(top = BUTTON_TOP_DP.dp)) }
            }
        }
    }
}

/** The note's size, the room above and below it, and the room above the button (dp). */
private const val NOTE_SP = 14
private const val NOTE_DP = 8
private const val BUTTON_TOP_DP = 14

/** The room above the title of the exchanges of other portfolios (dp). */
private const val OTHERS_TOP_DP = 16
