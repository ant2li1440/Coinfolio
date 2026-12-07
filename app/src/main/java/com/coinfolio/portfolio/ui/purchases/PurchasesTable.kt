package com.coinfolio.portfolio.ui.purchases

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier
import kotlin.math.max

/*
 * The table above the purchases (the count, «Покупок пока нет» or the columns' labels, and the button when it
 * goes above the rows) drawn by Compose, as the Views of PurchasesPage drew it before, to the pixel.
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

/** The columns: their labels and their share of the row. */
private val COLUMNS = listOf("Дата" to DATE_SHARE, "Цена, USD" to 1f, "Кол-во" to 1f, "Вложено" to 1f)

/**
 * What the table shows: while the portfolio [loading], only that it loads; then the [count] of purchases with
 * «Покупок пока нет» when there are none ([empty]) or the columns' labels, and the button [add] when it goes
 * above the rows (a long table).
 */
class PurchasesTableState(val loading: Boolean, val count: String, val empty: Boolean, val add: PageAction?)

/** The table for the page's column, where its Views were. */
class PurchasesTable(private val context: Context) {
    /** The table's view; [motion] (the app's motion) shrinks a held button. */
    fun view(state: PurchasesTableState, colors: KitColors, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { Table(state, colors, motion) } }

    companion object {
        const val LOADING = "Загружаем портфель…"
        const val EMPTY = "Покупок пока нет"
    }
}

@Composable
private fun Table(state: PurchasesTableState, c: KitColors, motion: BooleanSupplier) {
    if (state.loading) {
        KitSpaced(PurchasesTable.LOADING, 14.sp, c.muted)
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(TABLE_DP))) {
        KitOverline(state.count, c.muted, Modifier.padding(bottom = kitPixels(COUNT_DP)))
        if (state.empty) {
            KitSpaced(PurchasesTable.EMPTY, 14.sp, c.muted)
        } else {
            Labels(c)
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
            KitOverline(
                label,
                c.muted,
                Modifier.padding(horizontal = kitPixels(LABEL_SIDE_DP), vertical = kitPixels(LABEL_DP)),
                align = if (index == 0) TextAlign.Left else TextAlign.Right,
            )
        }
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
                child.place(x, (height - child.height) / 2)
                x += child.width
            }
        }
    }
}
