package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.WalletPrices
import com.coinfolio.portfolio.data.wallets.moves.AddressMoves
import com.coinfolio.portfolio.data.wallets.moves.WalletMove
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.wallets.WalletMovesLook
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * «Последние операции» on the page of a wallet: what came to its addresses and what left them, the newest first, with
 * the day and the network of each. What went from one address of the wallet to another is no operation of its own, and
 * what came and is worth less than a cent is left out: such payments are sent to thousands of addresses to be noticed.
 * While amounts are [hidden], none is shown.
 */
internal class WalletMoveRows(private val context: Context, private val hidden: () -> Boolean) {
    /**
     * What is [known] of the wallet's [addresses], whose coins now cost [prices]; the first [SHORT] of it unless [all]
     * is wanted. Null until something was asked for: the page says nothing of it then.
     */
    fun look(
        addresses: List<FollowedAddress>,
        known: Map<String, AddressMoves>,
        prices: WalletPrices?,
        all: Boolean,
    ): WalletMovesLook? {
        val own = addresses.mapNotNull { address -> known[address.address]?.let { address to it } }
        if (own.isEmpty()) return null
        val (dust, moves) = whole(own.flatMap { it.second.moves }).partition { it.isDust(prices) }
        val silent = own.filter { it.second.failed }.map { (address, _) -> address.title() }
        val notes = listOfNotNull(
            text(R.string.wallet_moves_none).takeIf { moves.isEmpty() && silent.isEmpty() },
            text(R.string.wallet_moves_seen).takeIf { own.any { (_, last) -> !last.told && !last.failed } },
            text(R.string.wallet_moves_dust).takeIf { dust.isNotEmpty() },
            silent.takeIf { it.isNotEmpty() }?.let { text(R.string.wallet_moves_failed, it.joinToString(", ")) },
        )
        val shown = if (all) moves else moves.take(SHORT)
        return WalletMovesLook(shown.map(::line), notes, moves.size - shown.size)
    }

    /** [moves], the newest first, those of one transaction in one coin as one; what comes to nothing is left out. */
    private fun whole(moves: List<WalletMove>): List<WalletMove> {
        val (named, seen) = moves.partition { it.id != null }
        val joined = named.groupBy { Triple(it.network, it.id, it.coin) }.values.map { same ->
            same.first().copy(quantity = same.fold(BigDecimal.ZERO) { sum, move -> sum + move.quantity })
        }
        return (joined + seen).filter { it.quantity.signum() != 0 }.sortedByDescending { it.time }
    }

    private fun WalletMove.isDust(prices: WalletPrices?): Boolean {
        val price = prices?.usd?.get(coin.priceId) ?: return false
        return quantity.signum() > 0 && quantity.toDouble() * price < CENT
    }

    private fun line(move: WalletMove): BalanceLine {
        val came = move.quantity.signum() > 0
        val what = text(if (came) R.string.move_came else R.string.move_left)
        val quantity = Formats.quantity(move.quantity.abs().toDouble())
        val amount = if (hidden()) ExchangesScreen.PRIVATE_VALUE else (if (came) "+" else "−") + quantity
        val day = DAY.format(Instant.ofEpochMilli(move.time).atZone(ZoneId.systemDefault()))
        val ticker = move.coin.ticker
        val network = move.network?.title.orEmpty()
        val spoken = listOf("$what: $amount $ticker", day, network).filter { it.isNotEmpty() }.joinToString(", ")
        return BalanceLine(what, day, "$amount $ticker", network, spoken)
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        /** How many are shown until the rest is asked for. */
        const val SHORT = 5
        const val CENT = 0.01
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.ROOT)
    }
}
