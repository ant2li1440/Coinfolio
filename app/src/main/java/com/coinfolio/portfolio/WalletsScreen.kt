package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import com.coinfolio.portfolio.ui.wallets.WalletsPage
import com.coinfolio.portfolio.ui.wallets.WalletsTop
import java.util.function.BooleanSupplier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** What the «Адреса» part of the «Биржи» page needs of the app. */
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

    /** Draws the page again soon, if it shows the addresses: the «Биржи» page, or the home page with their rows. */
    fun redraw()

    /** The open form and what is typed in it, kept across a recreation. */
    fun forms(): FormMemory
}

/**
 * The «Адреса» part of the «Биржи» page: the public addresses followed on this phone, what each holds and is worth at
 * the last prices (WalletBlocks), and the buttons that follow, rename, forget (WalletForms) and refresh them; and
 * their rows on the home page. What they are worth is shown beside the portfolio and is never added to it. A refresh
 * runs in the open account's work: signing out or opening another account stops it.
 */
internal class WalletsScreen @JvmOverloads constructor(
    private val activity: Activity,
    private val host: WalletsHost,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val page = WalletsPage()
    private val forms = WalletForms(activity, host) { refresh() }
    private val blocks = WalletBlocks(activity, host, forms)
    private var refreshing: Job? = null

    private val repository: WalletRepository get() = AppContainer.of(activity).walletRepository

    /**
     * The part under the exchanges. The addresses are refreshed first when one of them was never read, or was read more
     * than five minutes ago, unless a refresh is under way already.
     */
    fun part(): PagePart {
        val state = repository.state.value
        if (stale(state)) refresh()
        val busy = busy(state)
        val top = WalletsTop(
            blocks.action(R.string.follow_address, true) { forms.follow() },
            blocks.action(R.string.refresh, !busy && state.addresses.isNotEmpty(), said(R.string.refresh_addresses)) {
                refresh()
            },
            if (busy) said(R.string.wallets_refreshing) else null,
            state.priceFailure?.let { said(R.string.wallets_prices_failed) },
        )
        val shown = state.addresses.map { blocks.block(it, state.readings[it.id], state.prices, busy) }
        return page.part(top, shown, host.colors(), host.motion())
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
     * A row for each followed address under «Биржи» on the home page, with what it was worth when last read; tapping
     * one runs [open]. The home page does not read the addresses again: the «Биржи» page does.
     */
    fun homeRows(open: Runnable): List<SectionRow> {
        val state = repository.state.value
        return state.addresses.map { SectionRow(blocks.line(it, state.readings[it.id], state.prices), open) }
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
