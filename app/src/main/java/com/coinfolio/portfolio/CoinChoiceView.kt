package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitAssetRow
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook
import com.coinfolio.portfolio.ui.kit.KitDropDown
import com.coinfolio.portfolio.ui.kit.KitDropDownRows

/** The chosen coin's name, and each coin's name in the open list, as CoinPicker's spinner showed them. */
private const val CLOSED_SP = 15
private const val OPEN_SP = 14

/** Round a coin's row: 6dp above and below; in the open list 12dp at the sides as well. */
private val CLOSED = PaddingValues(vertical = 6.dp)
private val OPEN = PaddingValues(horizontal = 12.dp, vertical = 6.dp)

/** How «Выберите монету» shows its coins: their names in [ink], and the sign of each in [signs], in their order. */
class CoinChoiceLook(val ink: Int, val signs: List<KitCoinSignLook>)

/**
 * The list of [coins] in «Выберите монету», drawn by Compose (KitDropDown) as the platform's Spinner drew it: the
 * chosen coin's row, its sign and «name · symbol»; a tap opens the list of every coin, each with its ID under its name.
 * The first coin is chosen at first; [chosen] is the one chosen now. [restyle] gives it the look of a new theme. Only
 * made from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class CoinChoiceView(
    context: Context,
    val coins: List<Portfolio.Asset>,
    look: CoinChoiceLook,
) : AbstractComposeView(context) {
    private var picked by mutableIntStateOf(if (coins.isEmpty()) -1 else 0)
    private var look by mutableStateOf(look)
    private var themeChanges by mutableIntStateOf(0)

    /** The coin chosen now: its place in [coins], or -1 when there are none. */
    val chosen: Int get() = picked

    /**
     * The theme changed: the arrow and the window the list opens are made from it again, and the rows take its [look].
     * A list open now keeps its look until it closes, as Spinner's did.
     */
    fun restyle(look: CoinChoiceLook) {
        Snapshot.withMutableSnapshot {
            this.look = look
            themeChanges++
        }
    }

    @Composable
    override fun Content() {
        val shown = look
        val rows = remember(shown) {
            KitDropDownRows(
                coins.size,
                closed = { at -> Row(at, shown, CLOSED_SP, false) },
                open = { at -> Row(at, shown, OPEN_SP, true) },
            )
        }
        KitDropDown(rows, picked, { picked = it }, themeChanges)
    }

    @Composable
    private fun Row(at: Int, look: CoinChoiceLook, size: Int, open: Boolean) {
        val coin = coins[at]
        KitAssetRow(look.signs[at], ViewKit.assetTitle(coin, open), size, look.ink, if (open) OPEN else CLOSED)
    }
}
