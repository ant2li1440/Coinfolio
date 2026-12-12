package com.coinfolio.portfolio

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.KitAssetRow
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook
import com.coinfolio.portfolio.ui.kit.KitDropDown
import com.coinfolio.portfolio.ui.kit.KitDropDownRows
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer

/** The chosen coin's name, and each coin's name in the open list, as CoinPicker's spinner showed them. */
private const val CLOSED_SP = 15
private const val OPEN_SP = 14

/** Round a coin's row: 6dp above and below; in the open list 12dp at the sides as well. */
private val CLOSED = PaddingValues(vertical = 6.dp)
private val OPEN = PaddingValues(horizontal = 12.dp, vertical = 6.dp)

/**
 * The list of [coins] in «Выберите монету», drawn by Compose (KitDropDown) as the platform's Spinner drew it, as a part
 * of the dialog's form ([part]): the chosen coin's row, its sign (of [signs], in the form's colours) and
 * «name · symbol»; a tap opens the list of every coin, each with its ID under its name. The coin at [first] is chosen
 * at first (the first coin if there is none there); [chosen] is the one chosen now, and [heard] is told of each coin
 * chosen in the list.
 */
class CoinChoice @JvmOverloads constructor(
    val coins: List<Portfolio.Asset>,
    private val signs: List<KitCoinSignLook>,
    first: Int = 0,
    private val heard: IntConsumer = IntConsumer { },
) {
    /** The coin chosen now: its place in [coins], or -1 when there are none. */
    var chosen by mutableIntStateOf(if (coins.isEmpty()) -1 else if (first in coins.indices) first else 0)
        private set

    private fun choose(at: Int) {
        chosen = at
        heard.accept(at)
    }

    /**
     * The list as a part of a form drawn as one Compose view, as wide as the form, no margins. When the theme changes
     * under it (the form is restyled), the arrow and the window the list opens are made from it again, and the rows
     * take its colours; a list open then keeps its look until it closes, as Spinner's did.
     */
    fun part(): FormPart = object : FormPart(0, 0) {
        @Composable
        override fun Content(look: FormLook, motion: BooleanSupplier) {
            val rows = remember(look) {
                KitDropDownRows(
                    coins.size,
                    closed = { at -> Row(at, look, CLOSED_SP, false) },
                    open = { at -> Row(at, look, OPEN_SP, true) },
                )
            }
            KitDropDown(rows, chosen, ::choose, look)
        }
    }

    /** The row of coin [at] in [look]: its sign in the colours of a coin's sign in a form, its name at [size] sp. */
    @Composable
    private fun Row(at: Int, look: FormLook, size: Int, open: Boolean) {
        val sign = signs[at].recolored(look.raised, look.accent)
        KitAssetRow(sign, ViewKit.assetTitle(coins[at], open), size, look.ink, if (open) OPEN else CLOSED)
    }
}
