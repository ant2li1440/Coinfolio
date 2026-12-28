package com.coinfolio.portfolio

import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** The app as «NFT» sees it: notes what it opens and keeps the rows it was given. */
internal class TestNftHost(private val kit: () -> ViewKit) : NftHost {
    var redraws = 0
    val opened = mutableListOf<String>()
    var rows = emptyList<DrawnRow>()
    var footer: PagePart? = null

    override fun look() = kit().let { kit ->
        WalletsLook(
            ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative),
            KitColors.from(kit.palette), kit.motion(),
        )
    }

    override fun open(section: String) {
        opened += section
    }

    override fun showRows(rows: List<DrawnRow>, footer: PagePart) {
        this.rows = rows
        this.footer = footer
    }

    override fun scope() = CoroutineScope(Dispatchers.Unconfined)
    override fun redraw() {
        redraws++
    }
}
