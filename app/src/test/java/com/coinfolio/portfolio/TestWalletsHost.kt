package com.coinfolio.portfolio

import android.app.Dialog
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.nav.PageRoute
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import kotlinx.coroutines.CoroutineScope

/**
 * What the wallets' screens need of the app, in a test that has them on their own: drawn with [kit], their dialogs
 * shown by [dialogs], in the account of [session]. The pages they open are kept in [opened], «back» when one is left.
 */
internal open class TestWalletsHost(
    private val kit: ViewKit,
    private val dialogs: AccountDialogs,
    private val session: AccountSession,
) : WalletsHost {
    val opened = mutableListOf<String>()
    val portfolio = TestPortfolio()

    override fun amountsHidden() = false
    override fun look() = WalletsLook(
        ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative),
        KitColors.from(kit.palette),
        kit.motion(),
    )
    override fun buttonLook(main: Boolean) = kit.pageButtonLook(if (main) 1 else 0)
    override fun formLook() = kit.formLook()
    override fun question(): KitDialog.Builder = dialogs.question()
    override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
    override fun sessionScope(): CoroutineScope = session.scope()
    override fun redraw() = Unit
    override fun forms() = FormMemory()
    override fun openWallet(id: String) {
        opened += PageRoute.wallet(id)
    }
    override fun openConnection(wallet: Wallet) {
        opened += PageRoute.connect(wallet)
    }
    override fun back() {
        opened += "back"
    }
    override fun portfolio(): OpenPortfolio = portfolio
}

/**
 * The open portfolio of a test: «Основной» unless [id] says another, with «Трейдинг» beside it, whose records hold the
 * coins [held].
 */
internal class TestPortfolio(
    override var id: String? = null,
    var held: Set<String> = emptySet(),
    var loaded: Boolean = true,
    val books: MutableMap<String?, String> = mutableMapOf(null to "Основной", "b1" to "Трейдинг"),
) : OpenPortfolio {
    override val title: String get() = books.getValue(id)
    override fun name(book: String?): String? = books[book]
    override fun others(): List<String?> = books.keys.filter { it != id }
    override fun recorded(): Set<String> = held
    override fun ready(): Boolean = loaded
}

/**
 * Follows [address] under [name] as one of the connected wallet of [wallet]'s kind, or of a new one when there is none:
 * the address followed.
 */
internal fun WalletRepository.followed(
    address: String,
    name: String = "",
    wallet: Wallet = Wallet.OTHER,
): FollowedAddress {
    val connected = state.value.wallets.firstOrNull { it.wallet == wallet }
    val choice = connected?.let { WalletChoice.Connected(it.id) } ?: WalletChoice.New(wallet)
    return (follow(address, name, choice) as WalletBook.Follow.Followed).address
}
