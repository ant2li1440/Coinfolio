package com.coinfolio.portfolio.ui.purchases

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitOverlineType
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier
import kotlin.math.max

/*
 * The table above the purchases (the count, «Покупок пока нет» or the columns' labels, and the button when it
 * goes above the rows) drawn by Compose, as the Views of PurchasesPage drew it before, to the pixel: a part of the
 * page under its heading, at the top of the purchases' list.
 */

/** Space above the table, under the count, round a label and round the row of labels (dp). */
private const val TABLE_DP = 10
private const val COUNT_DP = 8
private const val LABEL_SIDE_DP = 2
private const val LABEL_DP = 6
private const val LABELS_SIDE_DP = 4
private const val LABELS_DP = 3
private const val BUTTON_MARGIN_DP = 4

/** The date's share of the row, against 1 for each of the other columns (as in the rows). */
private const val DATE_SHARE = 1.1f

/** The columns: their labels (texts of the resources) and their share of the row. */
private val COLUMNS =
    listOf(R.string.date to DATE_SHARE, R.string.price_usd to 1f, R.string.qty to 1f, R.string.put_in to 1f)

/**
 * What the table shows: while the portfolio [loading], only that it loads; then the [count] of purchases with
 * «Покупок пока нет» when there are none ([empty]) or the columns' labels, and the button [add] when it goes
 * above the rows (a long table).
 */
class PurchasesTableState(val loading: Boolean, val count: String, val empty: Boolean, val add: PageAction?)

/** The table as a part of the page, under its heading. */
object PurchasesTable {
    /** The table in [state] as a part of the page; [motion] (the app's motion) shrinks a held button. */
    @JvmStatic
    fun part(state: PurchasesTableState, colors: KitColors, motion: BooleanSupplier): PagePart = object : PagePart {
        @Composable
        override fun Content() = Table(state, colors, motion)
    }
}

@Composable
private fun Table(state: PurchasesTableState, c: KitColors, motion: BooleanSupplier) {
    if (state.loading) {
        KitSpaced(appText(R.string.loading_portfolio), 14.sp, c.muted)
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(TABLE_DP))) {
        KitOverline(state.count, c.muted, Modifier.padding(bottom = kitPixels(COUNT_DP)))
        if (state.empty) {
            KitSpaced(appText(R.string.no_purchases_yet), 14.sp, c.muted)
        } else {
            if (purchasesStacked()) StackedLabels(c) else Labels(c)
            KitHairline(c.line)
        }
        state.add?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
    }
}

/** «Дата» on the left, «Цена, USD», «Кол-во» and «Вложено» on the right, over the rule. */
@Composable
private fun Labels(c: KitColors) {
    LinearRow(
        COLUMNS.map { it.second },
        Modifier.padding(horizontal = kitPixels(LABELS_SIDE_DP), vertical = kitPixels(LABELS_DP)),
    ) {
        COLUMNS.forEachIndexed { index, (label, _) ->
            // One line that shrinks rather than a word broken («КОЛ-В / О») when the system's type is much larger.
            KitOneLine(
                appText(label).uppercase(Texts.locale()),
                KitOverlineType,
                c.muted,
                Modifier.padding(horizontal = kitPixels(LABEL_SIDE_DP), vertical = kitPixels(LABEL_DP)),
                if (index == 0) TextAlign.Start else TextAlign.End,
            )
        }
    }
}

/** «Вложено» over the first line of each purchase, «Дата» and «Цена, USD × Кол-во» over its second. */
@Composable
private fun StackedLabels(c: KitColors) {
    val locale = Texts.locale()
    val putIn = appText(R.string.put_in).uppercase(locale)
    val date = appText(R.string.date).uppercase(locale)
    val priceQty = appText(R.string.price_usd).uppercase(locale) + " × " + appText(R.string.qty).uppercase(locale)
    val room = Modifier.padding(horizontal = kitPixels(LABEL_SIDE_DP), vertical = kitPixels(LABEL_DP))
    Column(Modifier.fillMaxWidth().padding(horizontal = kitPixels(LABELS_SIDE_DP), vertical = kitPixels(LABELS_DP))) {
        KitOneLine(putIn, KitOverlineType, c.muted, room.fillMaxWidth(), TextAlign.End)
        Ends(
            { KitOneLine(date, KitOverlineType, c.muted) },
            { KitOneLine(priceQty, KitOverlineType, c.muted) },
            room,
        )
    }
}

/**
 * Children side by side, sharing the row's width by [weights] as a horizontal LinearLayout shares it (each in
 * turn takes its share rounded down, so the last takes what is left; Compose's own weights round each share
 * to the nearest pixel instead), centred in the row's height (Gravity.CENTER_VERTICAL).
 */
@Composable
private fun LinearRow(weights: List<Float>, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth()) { children, constraints ->
        var excess = constraints.maxWidth
        var weightSum = weights.sum()
        val widths = weights.map { weight ->
            val share = (weight * excess / weightSum).toInt()
            excess -= share
            weightSum -= weight
            share
        }
        val placed = children.mapIndexed { index, child ->
            child.measure(Constraints(widths[index], widths[index], 0, constraints.maxHeight))
        }
        val height = max(constraints.minHeight, placed.maxOf { it.height })
        layout(constraints.maxWidth, height) {
            var x = 0
            for (child in placed) {
                child.placeRelative(x, (height - child.height) / 2)
                x += child.width
            }
        }
    }
}
