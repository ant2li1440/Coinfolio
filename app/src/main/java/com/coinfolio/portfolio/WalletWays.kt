package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction

/**
 * The ways to connect a wallet of each kind, as its page offers them: through its own app ([connection]) where that can
 * be asked for the address, with a code for a wallet on another phone where it takes one, by the code of an address
 * that the wallet shows on a computer or another phone, where this one has a camera, and always by an address typed by
 * hand ([follow]). A way that is not there is not named; the main one is the way that works on this phone as it is.
 */
internal class WalletWays(
    private val context: Context,
    private val host: WalletsHost,
    private val follow: FollowForm,
    private val connection: AppConnection,
) {
    private val owners = OwnerQuestion(context, host)

    /** What the page says of the ways. */
    val words = ConnectionWords(context)

    /** Whether an address can be read with this phone's camera. */
    private val camera get() = AddressScan.possible(context)

    /**
     * Whether the main way to connect [wallet] is to scan its address: there is no app that tells of all of it, or the
     * app is not on this phone. Without a camera it never is.
     */
    private fun scansFirst(wallet: Wallet): Boolean {
        val app = words.app(wallet)?.takeIf { it.whole }
        return camera && (app == null || app.opens && !connection.here(app))
    }

    /** The buttons that connect a wallet of [wallet]'s kind, the main one first. */
    fun of(wallet: Wallet): List<PageAction> {
        val app = words.app(wallet)
        val scan = Way(R.string.scan_address) { connection.scan(wallet, it) }.takeIf { camera }
        val byHand = Way(R.string.add_address_by_hand) { follow.take(wallet, it, null) }
        val through = app?.takeIf { it.opens }?.let { Way(words.label(it)) { owner -> connection.open(it, owner) } }
        val code = app?.takeIf { it.protocol.remote }
            ?.let { Way(R.string.connect_by_qr) { owner -> connection.showCode(it, owner) } }
        val ways = when {
            app?.whole != true -> listOf(scan, byHand, through, code)
            scansFirst(wallet) -> listOf(scan, byHand, code, through)
            else -> listOf(through, code, scan, byHand)
        }
        return ways.filterNotNull().mapIndexed { index, way ->
            val look = host.buttonLook(index == 0)
            PageAction(ButtonLabel(way.title, null), look, true) { owners.ask(wallet, way.start) }
        }
    }

    /** What to do in turn by the main way ([ConnectWays.steps]). */
    fun steps(wallet: Wallet): List<String> = if (scansFirst(wallet)) words.scanned(wallet) else words.steps(wallet)

    /** What a wallet on a computer or another phone needs, when the main way is not for it. */
    fun elsewhere(wallet: Wallet): List<String> =
        if (camera && !scansFirst(wallet)) words.scanned(wallet) else emptyList()

    /** A way to connect a wallet: what its button says, and what it does for the connected wallet told or a new one. */
    private inner class Way(val title: String, val start: (String?) -> Unit) {
        constructor(@StringRes title: Int, start: (String?) -> Unit) : this(text(title), start)
    }

    /** That the answer of the wallet's app is waited for; null when it is not. */
    fun status(wallet: Wallet): String? =
        connection.waiting?.takeIf { it.wallet == wallet }?.let { text(R.string.waiting_for_wallet, words.named(it)) }

    /** What the button that adds an address to [wallet] does: asks which way when there are several. */
    fun add(wallet: ConnectedWallet) {
        val app = words.app(wallet.wallet)
        val byHand = Way(R.string.add_address_by_hand) { follow.take(wallet.wallet, it, null) }
        val scan = Way(R.string.scan_address) { connection.scan(wallet.wallet, it) }.takeIf { camera }
        val through = app?.let {
            if (it.opens) {
                Way(text(R.string.add_through_app, words.named(it))) { owner -> connection.open(it, owner) }
            } else {
                Way(R.string.connect_by_qr) { owner -> connection.showCode(it, owner) }
            }
        }
        val ways = (if (scansFirst(wallet.wallet)) listOf(scan, byHand, through) else listOf(through, scan, byHand))
            .filterNotNull()
        if (ways.size == 1) return byHand.start(wallet.id)
        host.question().setTitle(text(R.string.add_address_how))
            .setItems(ways.map { it.title }.toTypedArray()) { _, index -> ways[index].start(wallet.id) }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
