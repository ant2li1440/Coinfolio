package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletCoin
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletHoldings
import com.coinfolio.portfolio.data.wallets.WalletPrices
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import com.coinfolio.portfolio.ui.wallets.CoinChoice
import com.coinfolio.portfolio.ui.wallets.WalletWorth
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What a connected wallet shows, worked out from what its addresses showed when last read and the last prices: its row
 * on the home page and on the tabs of «Биржи и кошельки»; and, on its own page, what it is worth, when it was read, the
 * networks that could not be read and its coins, the dearest first. While amounts are [hidden], no quantity or value
 * is shown.
 */
internal class WalletBlocks(private val context: Context, private val hidden: () -> Boolean) {
    /**
     * The row of [wallet]: its title, when it was read (and that something of it was not) or that it is still to be
     * read, then the [note] of its portfolio if any, and what it was worth, or «—» when that would say nothing; tapped,
     * it runs [open]. A screen reader hears the title, the worth, then when, as an exchange's row.
     */
    fun row(state: WalletsState, wallet: ConnectedWallet, note: String?, tone: Int, open: Runnable): SectionRow {
        val title = state.title(context, wallet)
        val holdings = state.holdings(wallet.id)
        val amount = total(holdings, state.prices) ?: NO_WORTH
        val seen = if (holdings.readAt == null) {
            text(R.string.not_loaded_yet)
        } else {
            val whole = holdings.failed.isEmpty() && !holdings.unread
            text(R.string.updated_at, ExchangesScreen.clock(holdings.readAt)) +
                (if (whole) "" else text(R.string.then_networks_missing))
        }
        val read = if (note == null) seen else "$seen · $note"
        val line = LedgerLine(title, read, amount, "", tone, "$title: $amount. $read")
        return SectionRow(line, open, BrandLogos.wallet(wallet.wallet, wallet.wallet.shownTitle(context)))
    }

    /**
     * What [wallet] is worth and holds, as its page shows it; [busy] while a refresh is under way. Its owner marks the
     * coins that are counted with it: [choose] gets the coin and whether it is.
     */
    fun worth(
        state: WalletsState,
        wallet: ConnectedWallet,
        busy: Boolean,
        choose: (WalletCoin, Boolean) -> Unit,
    ): WalletWorth {
        val holdings = state.holdings(wallet.id)
        val usd = state.prices?.usd.orEmpty()
        val dearest = holdings.coins.sortedByDescending { coin ->
            usd[coin.coin.priceId]?.let { it * coin.amount.toDouble() } ?: NO_PRICE
        }
        return WalletWorth(
            silent(holdings),
            total(holdings, state.prices),
            note(holdings, state.prices, busy) + found(state, wallet),
            dearest.map { held ->
                CoinChoice(balance(held, holdings, state.prices), held.key !in wallet.left) { choose(held, it) }
            },
        )
    }

    /**
     * What was found of [wallet]: how many addresses and coins it has here, and how many of its networks were read;
     * nothing until something was.
     */
    private fun found(state: WalletsState, wallet: ConnectedWallet): String {
        val holdings = state.holdings(wallet.id)
        if (holdings.readAt == null) return ""
        val own = state.of(wallet.id)
        val networks = own.flatMap { Network.of(it.kind) }.toSet()
        val silent = holdings.failed.map { it.network }.toSet()
        val read = own.flatMap { state.readings[it.id]?.networks.orEmpty() }.map { it.network }.toSet() - silent
        return "\n" + text(R.string.wallet_found, own.size, holdings.coins.size, read.size, networks.size)
    }

    /**
     * What [holdings] are worth at [prices], or null when that would say nothing ([WalletHoldings.worth]).
     */
    fun total(holdings: WalletHoldings, prices: WalletPrices?): String? =
        holdings.worth(prices)?.let { if (hidden()) ExchangesScreen.PRIVATE_VALUE else Formats.money(it) }

    /**
     * The networks that did not answer: the ones never read, and the ones whose last known coins are shown instead,
     * each with the day and time they were read; and those that did not tell only what is staked. Null when all told.
     */
    private fun silent(holdings: WalletHoldings): String? {
        val failed = holdings.failed
        val (kept, unknown) = failed.partition { it.last != null }
        val stakes = holdings.stakes.filter { it.reading.failure != null }.map { it.network }
        val never = unknown.map { it.network.title }.distinct()
        val before = kept.map { "${it.network.title} (${day(it.last?.at)})" }.distinct()
        val lines = listOfNotNull(
            never.takeIf { it.isNotEmpty() }?.let { text(R.string.networks_not_read, it.joinToString(", ")) },
            before.takeIf { it.isNotEmpty() }?.let { text(R.string.networks_kept, it.joinToString(", ")) },
            (stakes - failed.map { it.network }.toSet()).takeIf { it.isNotEmpty() }?.let { silent ->
                text(R.string.stakes_not_read, silent.distinct().joinToString(", ") { it.title })
            },
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** The day and time of [at] in this phone's zone: «26.12 09:05». */
    private fun day(at: Long?): String =
        DAY.format(Instant.ofEpochMilli(at ?: 0).atZone(ZoneId.systemDefault()))

    /**
     * When the wallet was read, that an address of it was not yet, the coins it holds without a price and how many
     * tokens the app does not know; or that it is still to be read.
     */
    private fun note(holdings: WalletHoldings, prices: WalletPrices?, busy: Boolean): String {
        if (holdings.readAt == null) return text(if (busy) R.string.loading_balances else R.string.address_not_read_yet)
        val unpriced = holdings.unpriced(prices)
        val unlisted = holdings.unlisted
        val empty = holdings.coins.isEmpty() && holdings.failed.isEmpty() && unlisted == 0 && !holdings.unread
        return (if (busy) text(R.string.refreshing_then) else "") +
            text(R.string.updated_at, ExchangesScreen.clock(holdings.readAt)) +
            (if (holdings.unread) text(R.string.then_addresses_unread) else "") +
            (if (unpriced.isEmpty()) "" else text(R.string.then_no_price, unpriced.joinToString(", "))) +
            (if (unlisted == 0) "" else Texts.plural(context, R.plurals.then_unlisted, unlisted, unlisted)) +
            (if (empty) text(R.string.then_empty) else "")
    }

    /**
     * The coin [held] at [prices], with how much of it is staked by [holdings]; a screen reader hears its ticker and
     * network first.
     */
    private fun balance(held: WalletCoin, holdings: WalletHoldings, prices: WalletPrices?): BalanceLine {
        val hidden = hidden()
        val price = prices?.usd?.get(held.coin.priceId)
        val amount = held.amount.toDouble()
        val quantity = if (hidden) ExchangesScreen.PRIVATE_VALUE else Formats.quantity(amount)
        val value = when {
            hidden -> ExchangesScreen.PRIVATE_VALUE
            price == null -> text(R.string.no_price)
            else -> Formats.money(amount * price)
        }
        val ticker = held.coin.ticker
        val staked = if (held.contract == null) holdings.staked(held.network) else BigDecimal.ZERO
        val part = if (hidden) ExchangesScreen.PRIVATE_VALUE else Formats.quantity(staked.toDouble())
        val network = held.network.title +
            if (staked.signum() == 0) "" else " · " + text(R.string.staked_part, part)
        val spoken = "$ticker, $network: " + if (hidden) ExchangesScreen.PRIVATE_VALUE else "$quantity, $value"
        return BalanceLine(ticker, quantity, value, network, spoken)
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        /** What a row says a wallet is worth when it cannot say. */
        const val NO_WORTH = "—"

        /** Where a coin without a price stands among the others: after all of them. */
        const val NO_PRICE = -1.0

        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT)
    }
}

private const val HEAD = 6
private const val KEY_HEAD = 8
private const val TAIL = 4

/** The wallet's name; of the one without a name of its own, «Другой аппаратный кошелёк» or «Другой кошелёк». */
internal fun Wallet.shownTitle(context: Context): String = title ?: Texts.get(
    context,
    if (group == WalletGroup.HARDWARE) R.string.other_hardware_wallet else R.string.other_wallet,
)

/**
 * What the pages call [wallet]: the name its owner gave it, or its kind; the second of a kind and the ones after it are
 * numbered («MetaMask 2»), so that two without a name are told apart.
 */
internal fun WalletsState.title(context: Context, wallet: ConnectedWallet): String = wallet.name.ifEmpty {
    val before = wallets.takeWhile { it.id != wallet.id }.count { it.wallet == wallet.wallet }
    wallet.wallet.shownTitle(context) + if (before == 0) "" else " ${before + 1}"
}

/** What the form that follows an address of the wallet is titled: «Добавить адрес Ledger», or «Добавить адрес». */
internal fun Wallet.followLabel(context: Context): String =
    title?.let { Texts.get(context, R.string.follow_address_of, it) } ?: Texts.get(context, R.string.follow_address)

/** The address's name, or the address cut to its first six and last four characters, as wallets show one. */
internal fun FollowedAddress.title(): String = name.ifEmpty { cut(if (isAccount) key() else address, HEAD) }

/** The networks of the address; of an account, with how many of its addresses were ever paid to. */
internal fun FollowedAddress.networks(context: Context, reading: AddressReading?): String {
    val networks = Network.of(kind).joinToString(" · ") { it.title }
    val used = reading?.networks.orEmpty().sumOf { it.used.size }
    return when {
        !isAccount -> networks
        used == 0 -> "$networks · " + Texts.get(context, R.string.account)
        else -> "$networks · " + Texts.plural(context, R.plurals.account_addresses, used, used)
    }
}

/**
 * The address as the pages show it: whole, but the key of an account only by its ends, since whoever copies it off the
 * screen sees every payment of the account.
 */
internal fun FollowedAddress.shown(): String = if (isAccount) cut(key(), KEY_HEAD) else address

/** The account's key without what tells how its addresses are written. */
private fun FollowedAddress.key(): String = address.substringAfterLast('(').trimEnd(')')

internal fun cut(text: String, head: Int): String =
    if (text.length <= head + TAIL + 1) text else text.take(head) + "…" + text.takeLast(TAIL)
