package com.coinfolio.portfolio.ui.asset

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
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import java.util.function.BooleanSupplier

/**
 * «На биржах» on a coin's page: a row for each exchange or wallet counted in the portfolio that holds the coin ([rows]:
 * its name, how much it holds and what that is worth at its price; a tap opens its page), then the [note] of how that
 * is counted. The heading says [where] they lie: «на биржах», «в кошельках» or both.
 */
class CoinHeldLook(val where: String, val rows: List<SectionRow>, val note: String)

/** «На биржах» on a coin's page, drawn by Compose as a part of the page, under the coin's figures. */
object CoinHeld {
    /** [look] in the page's [colors]; [motion] (the app's motion) shrinks what is held. */
    @JvmStatic
    fun part(look: CoinHeldLook, colors: KitColors, motion: BooleanSupplier): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                val heading = Modifier.padding(top = HEADING_GAP_DP.dp)
                KitLabel(look.where.replaceFirstChar { it.uppercase() }, kitType(HEADING_SP.sp), colors.ink, heading)
                for (row in look.rows) KitLedgerRow(row.line, colors, motion.asBoolean, row.brand) { row.open.run() }
                KitSpaced(look.note, NOTE_SP.sp, colors.muted)
            }
        }
    }
}

/** The heading's size and how far it is under the figures, as a section's heading on the home page; the note's size. */
private const val HEADING_SP = 19
private const val HEADING_GAP_DP = 22
private const val NOTE_SP = 12
