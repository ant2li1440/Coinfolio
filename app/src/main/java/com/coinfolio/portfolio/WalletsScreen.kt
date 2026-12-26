package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import com.coinfolio.portfolio.ui.wallets.WalletBlock
import com.coinfolio.portfolio.ui.wallets.WalletsPage
import com.coinfolio.portfolio.ui.wallets.WalletsTop
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** What the wallets' tabs of «Биржи и кошельки» need of the app. */
internal interface WalletsHost {
    /** Whether amounts are hidden (the eye): quantities and values are then not shown. */
    fun amountsHidden(): Boolean

    /** The page's colours now, as the exchanges above have them. */
    fun colors(): ExchangesColors

    /** The look of a page button and of a form, and the app's motion. */
    fun buttonLook(): ButtonLook

    fun formLook(): FormLook

    fun motion(): BooleanSupplier

    /** A question or form dialog, and how a form is shown. */
    fun question(): KitDialog.Builder

    fun showForm(dialog: Dialog)

    /** The open account's work: ended, and a refresh with it, when another account opens. */
    fun sessionScope(): CoroutineScope

    /**
     * Draws the page again soon, if it shows the addresses: «Биржи и кошельки», or the home page with their rows.
     */
    fun redraw()

    /** The open form and what is typed in it, kept across a recreation. */
    fun forms(): FormMemory
}

/**
 * The wallets' tabs of «Биржи и кошельки», «Аппаратные» and «Криптокошельки»: the wallets of each, and under a wallet
 * the public addresses followed on this phone as its own, what each holds and is worth at the last prices
 * (WalletBlocks), and the buttons that follow, rename, move, forget (WalletForms) and refresh them; and the addresses'
 * rows on the home page. What they are worth is shown beside the portfolio and is never added to it. A refresh runs in
 * the open account's work: signing out or opening another account stops it.
 */
internal class WalletsScreen @JvmOverloads constructor(
    private val activity: Activity,
    private val host: WalletsHost,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Told the tab of an address's new wallet, when the address is marked as another's: the page shows that tab. */
    var moved: Consumer<WalletGroup> = Consumer { }

    private val page = WalletsPage()
    private val forms = WalletForms(activity, host, { refresh() }) { group -> moved.accept(group) }
    private val blocks = WalletBlocks(activity, host, forms)
    private var refreshing: Job? = null

    private val repository: WalletRepository get() = AppContainer.of(activity).walletRepository

    /**
     * The tab of [group]: what it says of its wallets, then each wallet with its addresses. The addresses are
     * refreshed first when they are stale ([refreshStale]). The button that reads them again, and what a refresh says,
     * are there once the tab has an address.
     */
    fun part(group: WalletGroup): PagePart {
        refreshStale()
        val state = repository.state.value
        val busy = busy(state)
        val any = state.addresses.any { it.wallet.group == group }
        val refresh = blocks.action(R.string.refresh, !busy, said(R.string.refresh_addresses)) { refresh() }
        val top = WalletsTop(
            said(if (group == WalletGroup.HARDWARE) R.string.hardware_wallets_intro else R.string.wallet_apps_intro),
            refresh.takeIf { any },
            said(R.string.wallets_refreshing).takeIf { busy && any },
            state.priceFailure?.takeIf { any }?.let { said(R.string.wallets_prices_failed) },
        )
        val footer = listOf(R.string.wallets_footer, R.string.wallets_how_read, R.string.bitcoin_many_addresses)
            .map(::said)
        return page.part(top, wallets(group, "", state), footer, host.colors(), host.motion())
    }

    /**
     * What [query] finds among the wallets of [group], letter case aside: a wallet whose name has it, with all its
     * addresses, and a wallet that has an address whose name or text has it, with those addresses. Null when it finds
     * none. Nothing is read again for it.
     */
    fun found(group: WalletGroup, query: String): PagePart? {
        val wallets = wallets(group, query, repository.state.value)
        return if (wallets.isEmpty()) null else page.part(null, wallets, emptyList(), host.colors(), host.motion())
    }

    /**
     * Reads the addresses again when one of them was never read, or was read more than five minutes ago, unless a
     * refresh is under way already: the page does it when it is shown, whichever tab is open.
     */
    fun refreshStale() {
        if (stale(repository.state.value)) refresh()
    }

    /** The wallets of [group] that [query] finds (all of them for an empty one), each with its addresses found. */
    private fun wallets(group: WalletGroup, query: String, state: WalletsState): List<WalletBlock> {
        val busy = busy(state)
        return Wallet.of(group).mapNotNull { wallet ->
            val own = state.addresses.filter { it.wallet == wallet }
            val named = Found.has(wallet.shownTitle(activity), query)
            val shown = if (named) own else own.filter { Found.has(it.name, query) || Found.has(it.address, query) }
            if (!named && shown.isEmpty()) return@mapNotNull null
            blocks.wallet(wallet, own.size, shown.map { blocks.block(it, state.readings[it.id], state.prices, busy) })
        }
    }

    /** Reads every followed address again, then prices their coins; the page is drawn again as each one comes in. */
    fun refresh() {
        if (refreshing?.isActive == true) return
        val repository = repository
        refreshing = host.sessionScope().launch {
            val drawing = launch { repository.state.drop(1).collect { host.redraw() } }
            try {
                repository.refresh()
            } finally {
                drawing.cancel()
                host.redraw()
            }
        }
        host.redraw()
    }

    /**
     * A row for each followed address under «Адреса» on the home page, with what it was worth when last read; tapping
     * one tells [open] which tab its wallet is on. The home page does not read the addresses again: «Биржи и кошельки»
     * does.
     */
    fun homeRows(open: Consumer<WalletGroup>): List<SectionRow> {
        val state = repository.state.value
        return state.addresses.map { address ->
            val wallet = address.wallet
            SectionRow(
                blocks.line(address, state.readings[address.id], state.prices),
                { open.accept(wallet.group) },
                BrandLogos.wallet(wallet, wallet.shownTitle(activity)),
            )
        }
    }

    /** Opens the form kept before a recreation (FormMemory) again. */
    fun reopen(args: Bundle) = forms.reopen(args)

    private fun said(@StringRes id: Int): String = Texts.get(activity, id)

    private fun busy(state: WalletsState) = state.refreshing || refreshing?.isActive == true

    private fun stale(state: WalletsState): Boolean = state.addresses.any { address ->
        val reading = state.readings[address.id]
        reading == null || clock() - reading.at > STALE_MILLIS
    }

    private companion object {
        /** A reading older than this is read again when the page is shown. */
        const val STALE_MILLIS = 5 * 60_000L
    }
}
