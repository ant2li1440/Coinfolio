package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.StakeReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletRepository
import com.coinfolio.portfolio.data.wallets.moves.MoveTeller
import com.coinfolio.portfolio.data.wallets.moves.SilentTeller
import com.coinfolio.portfolio.ui.kit.PagePart
import java.math.BigDecimal
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/**
 * The wallets' screens on their own, with the networks' nodes and the prices replaced by fakes: what a test of them
 * starts from. The nodes answer only when the test lets them ([answer]); the pages and dialogs are drawn by Compose
 * and read as a person sees them (UiNodes, UiDialogs).
 */
abstract class WalletsTestBase {
    @get:Rule val compose = createEmptyComposeRule()

    protected val activity: ComponentActivity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    protected var hidden = false
    protected var redraws = 0
    protected var now = AT

    internal val session = AccountSession(activity) { null }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    internal val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { hidden }
    internal val host = object : TestWalletsHost(kit, dialogs, session) {
        override fun amountsHidden() = hidden
        override fun redraw() {
            redraws++
        }
    }

    /** The addresses the nodes were asked about, in turn, and the price ids asked for. */
    protected val read = mutableListOf<String>()
    protected val asked = mutableListOf<Set<String>>()
    protected var prices: Map<String, Double>? = mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD)

    /** Whether the Solana node does not answer, and how much SOL it says the address holds when it does. */
    protected var solanaFails = false
    protected var solana = "0"
    protected var solanaStakes: StakeReading? = null
    protected var unlisted = 0
    protected var accountAddresses = emptyList<String>()

    /** Tells the last transfers of the addresses: nobody does, unless a test says who. */
    protected open val transfers: MoveTeller get() = SilentTeller

    /** Where the nodes are asked: they answer only when the test lets them. */
    private val nodes = StandardTestDispatcher()
    internal val screen = WalletsScreen(activity, host) { now }
    protected val repository: WalletRepository get() = AppContainer.of(activity).walletRepository

    @Before fun fakeNetwork() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceWalletNetwork(
            { address ->
                read += address.address
                shows(address)
            },
            { ids ->
                asked += ids
                val known = prices
                if (known == null) {
                    PriceChain.Answer(null, "HTTP 429")
                } else {
                    PriceChain.Answer(CoinGeckoClient.MarketSnapshot(known.filterKeys { it in ids }, emptyMap()), null)
                }
            },
            nodes,
            transfers,
        )
    }

    @After fun drain() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    /** What each address holds: Bitcoin some BTC, the Ethereum kind ETH on two networks, ARB without a price, an empty
     * USDC balance, and Base not answering; Solana nothing at all. */
    protected open fun shows(address: FollowedAddress): AddressReading = when (address.kind) {
        AddressKind.BITCOIN -> AddressReading(
            now,
            listOf(read(Network.BITCOIN, Network.BITCOIN.coin to "0.5").copy(used = accountAddresses)),
        )
        AddressKind.EVM -> AddressReading(
            now,
            listOf(
                read(Network.ETHEREUM, Network.ETHEREUM.coin to "1.25", USDC to "0"),
                read(Network.ARBITRUM, Network.ARBITRUM.coin to "0.5", ARB to "12"),
                NetworkReading.Failed(Network.BASE, "Timed out"),
                read(Network.BSC),
            ),
        )
        AddressKind.SOLANA -> AddressReading(
            now,
            listOf(
                if (solanaFails) {
                    NetworkReading.Failed(Network.SOLANA, "HTTP 503")
                } else {
                    read(Network.SOLANA, Network.SOLANA.coin to solana).copy(unlisted = unlisted, stakes = solanaStakes)
                },
            ),
        )
        else -> AddressReading(now, Network.of(address.kind).map { read(it) })
    }

    protected fun read(network: Network, vararg holdings: Pair<Coin, String>) =
        NetworkReading.Read(network, holdings.map { (coin, amount) -> Holding(coin, BigDecimal(amount)) })

    /** The nodes and the price providers answer what was asked so far, and the page hears it. */
    protected fun answer() {
        repeat(ROUNDS) {
            nodes.scheduler.advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** [part] on the screen, as the page it is a part of. */
    protected fun onScreen(part: PagePart): View {
        val page = LinearLayout(activity).also { it.addPart(part) }
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        return page
    }

    /** The tab of [group] on the screen. */
    protected fun tab(group: WalletGroup = WalletGroup.APP): View = onScreen(screen.part(group))

    /** The page of the wallet [id] on the screen, as the app shows it. */
    protected fun page(id: String = "1"): View = onScreen(screen.page(id)!!)

    /** The page that connects a wallet of [wallet]'s kind on the screen. */
    protected fun connection(wallet: Wallet = Wallet.OTHER): View = onScreen(screen.pages.connection(wallet))

    /** Every text of the page [root] shows, also what it has scrolled out of sight. */
    protected fun texts(root: View): List<String> = UiNodes.texts(root, whole = true).map { it.value }

    /** The texts of the page of the wallet [id], on the screen now. */
    protected fun shown(id: String = "1"): List<String> = texts(page(id))

    /** Follows [address] under [name] as one of the wallet of [wallet]'s kind, connected if it is not yet. */
    protected fun follow(address: String, name: String = "", wallet: Wallet = Wallet.OTHER): FollowedAddress =
        repository.followed(address, name, wallet)

    /** The follow form of a new «Другой кошелёк», opened by the button of the page that connects one. */
    protected fun followForm(wallet: Wallet = Wallet.OTHER): Dialog {
        assertTrue(UiNodes.find(connection(wallet), "Добавить адрес вручную")!!.click())
        return question()
    }

    /** The dialog opened last, once Compose has drawn it. */
    protected fun question(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    internal fun press(button: UiDialogs.Button) {
        assertTrue(button.press())
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** Chooses the item [index] of [dialog]'s list. */
    protected fun choose(dialog: Dialog, index: Int) {
        assertTrue(UiDialogs.choose(dialog, index))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Taps the button of [root] said as [said]. */
    protected fun tap(root: View, said: String) {
        val button = UiNodes.all(root, whole = true).firstOrNull { it.description == said }
        assertTrue("$said is among ${UiNodes.all(root, whole = true).map { it.description }}", button?.click() == true)
        shadowOf(Looper.getMainLooper()).idle()
    }

    protected fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    protected companion object {
        const val AT = 1_765_641_600_000L
        const val ROUNDS = 3
        const val BTC_USD = 92_480.5
        const val ETH_USD = 3_150.25
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        val USDC = Coin("USDC", "usd-coin", 6)
        val ARB = Coin("ARB", "arbitrum", 18)
    }
}
