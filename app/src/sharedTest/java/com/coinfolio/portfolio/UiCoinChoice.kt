package com.coinfolio.portfolio

import android.view.View

/**
 * The coins a window lists to choose from, as a test finds them under its [View]: the rows of «Выберите монету»
 * (CoinChoicePageView) and of what the CoinGecko search found. Each is known by what a screen reader says of its row,
 * which ends with the coin's CoinGecko id («Выбрать Bitcoin, BTC, ID bitcoin»). Robolectric and device tests use it
 * on the main thread.
 */
object UiCoinChoice {
    private val ROW = Regex(""".*, ID (\S+)""")

    private fun id(node: UiNodes.Node): String? = ROW.matchEntire(node.description)?.groupValues?.get(1)

    /** The ids of the coins listed under [root], from the top: those in sight (a long list draws only these). */
    @JvmStatic fun listed(root: View): List<String> = UiNodes.all(root).mapNotNull(::id)

    /** Taps the row of the coin [id] under [root]; false when it is not listed in sight. */
    @JvmStatic fun pick(root: View, id: String): Boolean =
        UiNodes.all(root).firstOrNull { id(it) == id }?.click() ?: false
}
