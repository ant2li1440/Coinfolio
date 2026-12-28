package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.data.wallets.moves.WalletMoves
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import com.coinfolio.portfolio.ui.wallets.WalletsPage
import com.coinfolio.portfolio.ui.wallets.WalletsTop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Where the pages of the wallets lead. */
internal interface WalletsWay {
    /** Opens the page of the connected wallet [id]: in place of the page of a wallet, or over any other. */
    fun openWallet(id: String)

    /** Opens the page that connects a wallet of [wallet]'s kind, over the page on display. */
    fun openConnection(wallet: Wallet)

    /** Leaves the page on display, as Back does: its wallet is connected no more. */
    fun back()
}

/** What the wallets' tabs of «Биржи и кошельки» and their pages need of the app. */
internal interface WalletsHost : WalletsWay {
    /** Whether amounts are hidden (the eye): quantities and values are then not shown. */
    fun amountsHidden(): Boolean

    /** What the pages are drawn in now: their colours and the app's motion. */
    fun look(): WalletsLook

    /** The look of a page button, of the page's main one or of another, and that of a form. */
    fun buttonLook(main: Boolean): ButtonLook

    fun formLook(): FormLook

    /** A question or form dialog, and how a form is shown. */
    fun question(): KitDialog.Builder

    fun showForm(dialog: Dialog)

    /** The open account's work: ended, and a refresh with it, when another account opens. */
    fun sessionScope(): CoroutineScope

    /** Draws the page again soon, if it shows the wallets: their tabs, a page of theirs, or the home page's rows. */
    fun redraw()

    /** The open form and what is typed in it, kept across a recreation. */
    fun forms(): FormMemory

    /** The open portfolio, which a wallet can be added to. */
    fun portfolio(): OpenPortfolio
}

/**
 * The wallets' tabs of «Биржи и кошельки», «Аппаратные» and «Криптокошельки»: the wallets connected on this phone, each
 * a row that opens its page, and every kind of wallet, a row that opens the page that connects one ([pages]); and the
 * connected wallets' rows on the home page. A wallet adds to a portfolio's value once its owner added it to one.
 * A refresh runs in the open account's work: signing out or opening another account stops it.
 */
internal class WalletsScreen @JvmOverloads constructor(
    private val activity: Activity,
    private val host: WalletsHost,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val blocks = WalletBlocks(activity) { host.amountsHidden() }
    private val counting = WalletCounting(activity, host, blocks)

    /** Asks the wallets' own apps for their owners' addresses. */
    val connection = AppConnection(activity, host)

    /** The page of a connected wallet, and the page that connects one. */
    val pages = WalletPages(
        activity,
        host,
        blocks,
        counting,
        WalletReading({ shown }, { refresh() }, { busy }, { transfers.state.value }),
        connection,
    )
    private var refreshing: Job? = null

    /** Asks for the last transfers of the wallet whose page is shown. */
    private var telling: Job? = null

    private val repository: WalletRepository get() = AppContainer.of(activity).walletRepository
    private val transfers: WalletMoves get() = AppContainer.of(activity).walletMoves

    /**
     * The tab of [group]: what it says of its wallets, the connected ones, then every kind. The addresses are read
     * again first when they are stale ([refreshStale]). The button that reads them again, and what a refresh says, are
     * there once a wallet of the tab is connected.
     */
    fun part(group: WalletGroup): PagePart {
        refreshStale()
        val state = shown
        val connected = state.wallets.filter { it.wallet.group == group }
        val any = connected.isNotEmpty()
        val refresh = PageAction(
            ButtonLabel(said(R.string.refresh), said(R.string.refresh_addresses)),
            host.buttonLook(false),
            !busy,
        ) { refresh() }
        val top = WalletsTop(
            said(if (group == WalletGroup.HARDWARE) R.string.hardware_wallets_intro else R.string.wallet_apps_intro),
            refresh.takeIf { any },
            said(R.string.wallets_refreshing).takeIf { busy && any },
            state.priceFailure?.takeIf { any }?.let { said(R.string.wallets_prices_failed) },
        )
        val footer = listOf(R.string.wallets_footer, R.string.wallets_how_read).map(::said)
        return WalletsPage.part(top, rows(connected), kinds(Wallet.of(group)), footer, host.look())
    }

    /**
     * The page of the wallet [id]; null when it is connected no more. Stale addresses are read again first, and then
     * their last transfers, which no other page needs.
     */
    fun page(id: String): PagePart? {
        refreshStale()
        val own = shown.of(id)
        if (!busy && telling?.isActive != true && transfers.stale(own)) {
            telling = host.sessionScope().launch {
                transfers.read(own)
                host.redraw()
            }
        }
        return pages.wallet(id)
    }

    /**
     * What [query] finds among the wallets of [group], letter case aside: a connected wallet whose title or kind has
     * it, or an address of which has it in its name or text, and a kind of wallet whose name has it. Null when it finds
     * none. Nothing is read again for it.
     */
    fun found(group: WalletGroup, query: String): PagePart? {
        val state = shown
        val connected = state.wallets.filter { wallet ->
            val names = listOf(state.title(activity, wallet), wallet.wallet.shownTitle(activity)) +
                state.of(wallet.id).flatMap { listOf(it.name, it.address) }
            wallet.wallet.group == group && names.any { Found.has(it, query) }
        }
        val kinds = Wallet.of(group).filter { Found.has(it.shownTitle(activity), query) }
        if (connected.isEmpty() && kinds.isEmpty()) return null
        return WalletsPage.part(null, rows(connected), kinds(kinds), emptyList(), host.look())
    }

    /**
     * Reads the addresses again when one of them was never read, or was read more than five minutes ago, unless a
     * refresh is under way already: the pages do it when they are shown, whichever tab is open.
     */
    fun refreshStale() {
        if (stale(shown)) refresh()
    }

    /**
     * Reads every followed address again, then prices their coins; the page is drawn again as each one comes in. From
     * now on they are read in the background too, if they were not yet.
     */
    fun refresh() {
        if (refreshing?.isActive == true) return
        WalletWork.schedule(activity)
        val repository = repository
        refreshing = host.sessionScope().launch {
            val drawing = launch { repository.state.drop(1).collect { host.redraw() } }
            try {
                repository.refresh()
            } finally {
                drawing.cancel()
                transfers.age()
                host.redraw()
            }
        }
        host.redraw()
    }

    /**
     * A row for each connected wallet under «Кошельки» on the home page, with what it was worth when last read; tapped,
     * it opens the wallet's page. The home page does not read the addresses again: the wallets' own pages do.
     */
    fun homeRows(): List<SectionRow> = rows(shown.wallets)

    /** The rows of the connected [wallets], each opening its page. */
    private fun rows(wallets: List<ConnectedWallet>): List<SectionRow> {
        val state = shown
        val tone = host.look().text.ink
        return wallets.map { wallet ->
            blocks.row(state, wallet, counting.note(wallet), tone) { host.openWallet(wallet.id) }
        }
    }

    /** The rows of the kinds [wallets], each opening the page that connects a wallet of it. */
    private fun kinds(wallets: List<Wallet>): List<SectionRow> {
        val tone = host.look().text.positive
        return wallets.map { wallet ->
            val title = wallet.shownTitle(activity)
            val connect = said(R.string.connect)
            val app = AppContainer.of(activity).walletConnector.app(wallet)
            val how = said(if (app == null) R.string.connect_by_address else R.string.connect_by_app)
            val line = LedgerLine(title, how, connect, "", tone, "$title: $connect. $how")
            SectionRow(line, { host.openConnection(wallet) }, BrandLogos.wallet(wallet, title))
        }
    }

    /** The wallets as they were last read. */
    val shown: WalletsState get() = repository.state.value

    private fun said(@StringRes id: Int): String = Texts.get(activity, id)

    /** Whether the addresses are being read. */
    private val busy: Boolean get() = shown.refreshing || refreshing?.isActive == true

    private fun stale(state: WalletsState): Boolean = state.addresses.any { address ->
        val reading = state.readings[address.id]
        reading == null || clock() - reading.at > STALE_MILLIS
    }

    private companion object {
        /** A reading older than this is read again when the page is shown. */
        const val STALE_MILLIS = 5 * 60_000L
    }
}
