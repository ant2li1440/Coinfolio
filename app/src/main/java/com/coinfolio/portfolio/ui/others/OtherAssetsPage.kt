package com.coinfolio.portfolio.ui.others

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
import com.coinfolio.portfolio.ui.kit.KitButton
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLedgerRow
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.kitType

/** An asset's row and what tapping it does (opens the asset's form). */
class AssetRow(val line: LedgerLine, val open: Runnable)

/**
 * What the «Другие активы» page shows, worked out by OtherAssetsScreen: the assets' rows and the
 * total capital, or null when it is not known (a rate or a coin price is missing).
 */
class OtherAssetsState(val rows: List<AssetRow>, val total: String?)

/** The «Другие активы» page in Compose. It only draws: the rows and the total come ready. */
class OtherAssetsPage(private val context: Context, private val add: Runnable) {
    /** The page's view for the activity's content column; [press] shrinks what is held. */
    fun view(state: OtherAssetsState, colors: KitColors, press: Boolean): View =
        ComposeView(context).apply { setContent { Page(state, colors, press, add) } }

    companion object {
        const val DESCRIPTION =
            "Наличные, вклады, золото, недвижимость. Входят в общий капитал, но не в криптоаналитику."
        const val ADD = "+  Добавить актив"
    }
}

@Composable
private fun Page(state: OtherAssetsState, c: KitColors, press: Boolean, add: Runnable) {
    Column(Modifier.fillMaxWidth()) {
        KitSpaced(OtherAssetsPage.DESCRIPTION, 13.sp, c.muted)
        KitButton(OtherAssetsPage.ADD, c, press) { add.run() }
        for (row in state.rows) KitLedgerRow(row.line, c, press) { row.open.run() }
        state.total?.let { Total(it, c) }
    }
}

/** «Общий капитал» and the sum, on one line below the rows. */
@Composable
private fun Total(total: String, c: KitColors) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = KitCenterVertically) {
        Column(Modifier.weight(1f)) { KitOverline("Общий капитал", c.muted) }
        // As wide as the sum (a wrap_content TextView).
        Column(Modifier.width(IntrinsicSize.Max)) { KitLabel(total, kitType(17.sp, bold = true), c.ink) }
    }
}
