package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletPrices
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.wallets.AddressActions
import com.coinfolio.portfolio.ui.wallets.AddressBlock
import com.coinfolio.portfolio.ui.wallets.AddressHead
import com.coinfolio.portfolio.ui.wallets.AddressWorth
import com.coinfolio.portfolio.ui.wallets.WalletBlock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What a wallet and a followed address show on a wallets' tab of «Биржи и кошельки». A wallet: its name, how many
 * addresses are followed as its own, and the button that follows one more. An address, worked out from what it showed
 * when last read and the last prices: its title, networks and address, the networks that could not be read, what it is
 * worth, when it was read, its buttons (WalletForms) and its coins; and its row on the home page. While amounts are
 * hidden, no quantity or value is shown.
 */
internal class WalletBlocks(
    private val context: Context,
    private val host: WalletsHost,
    private val forms: WalletForms,
) {
    /**
     * What [wallet] shows: its name, that [followed] addresses are followed as its own, those of them shown
     * ([addresses]: all, or the ones a search found), and the button that follows one more. A screen reader tells the
     * button of a wallet without a name of its own from the other tab's by the wallet's title.
     */
    fun wallet(wallet: Wallet, followed: Int, addresses: List<AddressBlock>): WalletBlock {
        val title = wallet.shownTitle(context)
        val state = if (followed == 0) {
            text(R.string.no_addresses)
        } else {
            Texts.plural(context, R.plurals.addresses_followed, followed, followed)
        }
        val label = wallet.followLabel(context)
        val said = if (wallet.title == null) "$label: $title" else null
        val follow = PageAction(ButtonLabel(label, said), host.buttonLook(), true) { forms.follow(wallet) }
        return WalletBlock(title, state, followed > 0, addresses, follow, BrandLogos.wallet(wallet, title))
    }

    /** What [address] shows: its last [reading], if it was read, at [prices]; [busy] while a refresh is under way. */
    fun block(address: FollowedAddress, reading: AddressReading?, prices: WalletPrices?, busy: Boolean): AddressBlock {
        val priced = prices ?: NO_PRICES
        return AddressBlock(
            AddressHead(address.title(), address.networks(context, reading), address.shown()),
            AddressWorth(
                silent(reading),
                reading?.let { total(it, priced) },
                note(reading, priced, busy),
            ),
            AddressActions(
                action(R.string.rename, true, text(R.string.rename_named, address.title())) { forms.rename(address) },
                action(R.string.stop_following, true, text(R.string.stop_following_named, address.title())) {
                    forms.forget(address)
                },
                action(R.string.move_address, true, text(R.string.move_address_named, address.title())) {
                    forms.move(address)
                },
            ),
            held(reading).map { (network, holding) -> balance(network, holding, priced) },
        )
    }

    /**
     * The home page's row for [address], from its last [reading] at [prices]: its title, when it was read (and that
     * some network was not) or that it is still to be read, and what it was worth, or «—» when that would say nothing.
     * A screen reader hears the title, the worth, then when, as an exchange's row.
     */
    fun line(address: FollowedAddress, reading: AddressReading?, prices: WalletPrices?): LedgerLine {
        val title = address.title()
        val amount = reading?.let { total(it, prices ?: NO_PRICES) } ?: NO_WORTH
        val read = if (reading == null) {
            text(R.string.not_loaded_yet)
        } else {
            text(R.string.updated_at, ExchangesScreen.clock(reading.at)) +
                (if (failed(reading).isEmpty()) "" else text(R.string.then_networks_missing))
        }
        return LedgerLine(title, read, amount, "", host.colors().ink, "$title: $amount. $read")
    }

    /**
     * A page button titled [title], which runs [tap]; greyed out unless [usable]. A screen reader says it as [said],
     * or by its title: «Обновить» of the addresses is told from an exchange's, an address's buttons by its name.
     */
    fun action(@StringRes title: Int, usable: Boolean, said: String? = null, tap: () -> Unit) =
        PageAction(ButtonLabel(text(title), said), host.buttonLook(), usable) { tap() }

    /**
     * The networks that did not answer for [reading]: the ones never read, and the ones whose last known coins are
     * shown instead, each with the day and time they were read; null when all answered.
     */
    private fun silent(reading: AddressReading?): String? {
        val (kept, unknown) = failed(reading).partition { it.last != null }
        val lines = listOfNotNull(
            unknown.takeIf { it.isNotEmpty() }
                ?.let { text(R.string.networks_not_read, it.joinToString(", ") { failed -> failed.network.title }) },
            kept.takeIf { it.isNotEmpty() }?.let { failed ->
                text(R.string.networks_kept, failed.joinToString(", ") { "${it.network.title} (${day(it.last?.at)})" })
            },
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** The day and time of [at] in this phone's zone: «26.12 09:05». */
    private fun day(at: Long?): String =
        DAY.format(Instant.ofEpochMilli(at ?: 0).atZone(ZoneId.systemDefault()))

    /**
     * What [reading] is worth at [prices]: shown when some coin it holds has a price, or when it holds none and every
     * network is known. A sum of only coins without a price, or of no network at all, would say nothing.
     */
    private fun total(reading: AddressReading, prices: WalletPrices): String? {
        val held = held(reading)
        val priced = held.any { prices.usd.containsKey(it.second.coin.priceId) }
        if (!priced && (held.isNotEmpty() || failed(reading).any { it.last == null })) return null
        return if (host.amountsHidden()) ExchangesScreen.PRIVATE_VALUE else Formats.money(prices.worth(reading).usd)
    }

    /**
     * When [reading] was taken, the coins it holds without a price and how many tokens the app does not know; or that
     * the address is still to be read.
     */
    private fun note(reading: AddressReading?, prices: WalletPrices, busy: Boolean): String {
        if (reading == null) return text(if (busy) R.string.loading_balances else R.string.address_not_read_yet)
        val unpriced = prices.worth(reading).unpriced
        val unlisted = reading.networks.filterIsInstance<NetworkReading.Read>().sumOf { it.unlisted }
        val empty = held(reading).isEmpty() && failed(reading).isEmpty() && unlisted == 0
        return (if (busy) text(R.string.refreshing_then) else "") +
            text(R.string.updated_at, ExchangesScreen.clock(reading.at)) +
            (if (unpriced.isEmpty()) "" else text(R.string.then_no_price, unpriced.joinToString(", "))) +
            (if (unlisted == 0) "" else Texts.plural(context, R.plurals.then_unlisted, unlisted, unlisted)) +
            (if (empty) text(R.string.then_empty) else "")
    }

    /** A coin [holding] on [network] at [prices]; a screen reader hears its ticker and network first. */
    private fun balance(network: Network, holding: Holding, prices: WalletPrices): BalanceLine {
        val hidden = host.amountsHidden()
        val price = prices.usd[holding.coin.priceId]
        val amount = holding.amount.toDouble()
        val quantity = if (hidden) ExchangesScreen.PRIVATE_VALUE else Formats.quantity(amount)
        val value = when {
            hidden -> ExchangesScreen.PRIVATE_VALUE
            price == null -> text(R.string.no_price)
            else -> Formats.money(amount * price)
        }
        val ticker = holding.coin.ticker
        val spoken = "$ticker, ${network.title}: " + if (hidden) ExchangesScreen.PRIVATE_VALUE else "$quantity, $value"
        return BalanceLine(ticker, quantity, value, network.title, spoken)
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        /** The prices before any were fetched. */
        val NO_PRICES = WalletPrices(0, emptyMap())

        /** What a row says an address is worth when it cannot say. */
        const val NO_WORTH = "—"

        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT)

        /**
         * The coins [reading] holds, more than nothing of each, with their networks, in the order they were read: the
         * last known ones of a network that did not answer.
         */
        fun held(reading: AddressReading?): List<Pair<Network, Holding>> =
            reading?.networks.orEmpty().flatMap { read ->
                read.held.filter { it.amount.signum() > 0 }.map { read.network to it }
            }

        /** The networks that did not answer for [reading]. */
        fun failed(reading: AddressReading?): List<NetworkReading.Failed> =
            reading?.networks.orEmpty().filterIsInstance<NetworkReading.Failed>()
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

/** What the button that follows an address of the wallet says: «Добавить адрес Ledger», or «Добавить адрес». */
internal fun Wallet.followLabel(context: Context): String =
    title?.let { Texts.get(context, R.string.follow_address_of, it) } ?: Texts.get(context, R.string.follow_address)

/** The address's name, or the address cut to its first six and last four characters, as wallets show one. */
internal fun FollowedAddress.title(): String = name.ifEmpty { cut(if (isAccount) key() else address, HEAD) }

/** The networks of the address; of an account, with how many of its addresses were ever paid to. */
private fun FollowedAddress.networks(context: Context, reading: AddressReading?): String {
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

private fun cut(text: String, head: Int): String =
    if (text.length <= head + TAIL + 1) text else text.take(head) + "…" + text.takeLast(TAIL)
