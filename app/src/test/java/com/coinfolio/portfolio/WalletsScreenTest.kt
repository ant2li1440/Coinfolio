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
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import java.util.function.Consumer
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The wallets' tabs of «Биржи и кошельки» on their own, with the networks' nodes and the prices replaced by fakes: the
 * wallets of a tab, what a followed address shows under its wallet, when it is read again, what hidden amounts hide,
 * what a search finds, and the forms that follow, rename, move and forget an address (drawn by Compose, KitDialog,
 * and read as a person sees them, UiNodes and UiDialogs); and the rows the home page has for the addresses. An address
 * followed without a wallet is «Другой кошелёк»'s, on the tab of the wallet apps.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private var redraws = 0
    private var now = AT

    private val session = AccountSession(activity) { null }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { hidden }
    private val host = object : WalletsHost {
        override fun amountsHidden() = hidden
        override fun colors() = ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative)
        override fun buttonLook() = kit.pageButtonLook(0)
        override fun formLook() = kit.formLook()
        override fun motion() = kit.motion()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = session.scope()
        override fun redraw() {
            redraws++
        }
        override fun forms() = FormMemory()
    }

    /** The tabs the screen asked to be shown, as an address was marked as a wallet of theirs. */
    private val shownTabs = mutableListOf<WalletGroup>()

    /** The addresses the nodes were asked about, in turn, and the price ids asked for. */
    private val read = mutableListOf<String>()
    private val asked = mutableListOf<Set<String>>()
    private var prices: Map<String, Double>? = mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD)

    /** Whether the Solana node does not answer, and how much SOL it says the address holds when it does. */
    private var solanaFails = false
    private var solana = "0"
    private var unlisted = 0
    private var accountAddresses = emptyList<String>()

    /** Where the nodes are asked: they answer only when the test lets them. */
    private val nodes = StandardTestDispatcher()
    private val screen = WalletsScreen(activity, host) { now }
        .apply { moved = Consumer { group -> shownTabs += group } }
    private val repository get() = AppContainer.of(activity).walletRepository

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
    private fun shows(address: FollowedAddress): AddressReading = when (address.kind) {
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
                    read(Network.SOLANA, Network.SOLANA.coin to solana).copy(unlisted = unlisted)
                },
            ),
        )
        else -> AddressReading(now, Network.of(address.kind).map { read(it) })
    }

    private fun read(network: Network, vararg holdings: Pair<Coin, String>) =
        NetworkReading.Read(network, holdings.map { (coin, amount) -> Holding(coin, BigDecimal(amount)) })

    /** The nodes and the price providers answer what was asked so far, and the page hears it. */
    private fun answer() {
        repeat(ROUNDS) {
            nodes.scheduler.advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** The tab of [group] on the screen. */
    private fun page(group: WalletGroup = WalletGroup.APP): View = onScreen(screen.part(group))

    private fun onScreen(part: com.coinfolio.portfolio.ui.kit.PagePart): View {
        val page = LinearLayout(activity).also { it.addPart(part) }
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        return page
    }

    /** The texts of the tab of [group] on the screen now, as a screen reader finds them. */
    private fun shown(group: WalletGroup = WalletGroup.APP): List<String> = UiNodes.texts(page(group)).map { it.value }

    /** The texts of what the search finds for [query] among the wallets of [group]; null when it finds none. */
    private fun found(group: WalletGroup, query: String): List<String>? =
        screen.found(group, query)?.let { part -> UiNodes.texts(onScreen(part)).map { it.value } }

    private fun follow(address: String, name: String = "", wallet: Wallet = Wallet.OTHER) =
        (repository.follow(address, name, wallet) as WalletBook.Follow.Followed).address

    /** The buttons of [root] that follow an address, as a screen reader says them, in order. */
    private fun followButtons(root: View): List<String> =
        UiNodes.all(root, whole = true).map { it.description }.filter { it.startsWith("Добавить адрес") }

    @Test fun withNoAddressATabListsItsWalletsEachOfferingToAddAnAddressAndReadsNothing() {
        val root = page(WalletGroup.HARDWARE)
        val shown = UiNodes.texts(root, whole = true).map { it.value }
        assertTrue(shown.toString(), shown.first().startsWith("Аппаратный кошелёк добавляется публичным адресом"))
        val wallets = listOf("Ledger", "Trezor", "Tangem", "SafePal", "Keystone", "BitBox", "Другой аппаратный кошелёк")
        assertEquals(wallets, shown.filter { it in wallets })
        assertEquals("Each without an address", wallets.size, shown.count { it == "НЕТ АДРЕСОВ" })
        assertEquals(
            wallets.dropLast(1).map { "Добавить адрес $it" } + "Добавить адрес: Другой аппаратный кошелёк",
            followButtons(root),
        )
        val footer = shown.takeLast(FOOTER)
        assertTrue(footer[0].startsWith("Балансы адресов показаны для сверки и не прибавляются"))
        assertTrue(footer[1].startsWith("Coinfolio читает балансы двадцати сетей — Bitcoin, Litecoin"))
        assertTrue(footer[2].startsWith("Bitcoin-кошелёк часто держит монеты на нескольких адресах"))
        assertFalse("The top says it once and shortly", shown.first().contains("Coinfolio читает"))
        assertNull("Nothing to refresh", UiNodes.find(root, "Обновить адреса"))

        val apps = UiNodes.texts(page(WalletGroup.APP), whole = true).map { it.value }
        assertTrue(apps.toString(), apps.first().startsWith("Кошелёк-приложение добавляется публичным адресом"))
        val names = listOf("MetaMask", "Trust Wallet", "Phantom", "Exodus", "Rabby", "OKX Wallet", "Другой кошелёк")
        assertEquals(names, apps.filter { it in names })
        assertFalse("No hardware wallet among the apps", apps.contains("Ledger"))
        answer()
        assertEquals(emptyList<String>(), read)
    }

    /** An address is shown under its wallet, on its wallet's tab only, and the wallet says how many it has. */
    @Test fun anAddressIsShownUnderItsWalletOnItsTab() {
        follow(GENESIS, "Cold", Wallet.TREZOR)
        follow(EVM, "Deep", Wallet.TREZOR)
        follow(SOLANA, "Hot", Wallet.PHANTOM)
        val hardware = shown(WalletGroup.HARDWARE)
        answer()
        assertTrue(hardware.toString(), hardware.contains("2 АДРЕСА"))
        val order = listOf("Ledger", "Trezor", "Cold", "Deep", "Tangem").map { hardware.indexOf(it) }
        assertEquals("Under Trezor, before the next wallet: $hardware", order.sorted(), order)
        assertFalse(order.contains(-1))
        assertFalse("Phantom's is not here", hardware.contains("Hot"))
        assertEquals(1, hardware.count { it == "2 АДРЕСА" })
        assertEquals("The other wallets have none", WALLETS_A_TAB - 1, hardware.count { it == "НЕТ АДРЕСОВ" })
        assertNotNull(UiNodes.find(page(WalletGroup.HARDWARE), "Обновить адреса"))

        val apps = shown(WalletGroup.APP)
        assertTrue(apps.toString(), apps.contains("1 АДРЕС"))
        assertTrue(apps.indexOf("Hot") > apps.indexOf("Phantom") && apps.indexOf("Hot") < apps.indexOf("Exodus"))
        assertFalse(apps.contains("Cold"))
    }

    /** A wallet's own button follows an address as that wallet's: the form is titled so. */
    @Test fun anAddressFollowedByAWalletsButtonIsThatWallets() {
        assertTrue(UiNodes.find(page(WalletGroup.HARDWARE), "Добавить адрес Ledger")!!.click())
        val form = question()
        assertEquals("Добавить адрес Ledger", UiDialogs.title(form))
        val fields = UiFields.all(form.window!!.decorView)
        fields[0].type(GENESIS)
        fields[1].type("Cold")
        press(UiDialogs.positive(form))

        assertFalse(form.isShowing)
        assertEquals(listOf(Wallet.LEDGER), repository.state.value.addresses.map { it.wallet })
        answer()
        val shown = shown(WalletGroup.HARDWARE)
        val place = shown.indexOf("Cold")
        assertTrue(shown.toString(), place in (shown.indexOf("Ledger") + 1) until shown.indexOf("Trezor"))
        assertTrue(shown.contains(Formats.money(0.5 * BTC_USD)))
    }

    /**
     * «Перенести в другой кошелёк» asks which wallet the address is of, its own checked; the one tapped is its wallet
     * from then on, and the page is told to show that wallet's tab. Its name and what it showed stay.
     */
    @Test fun anAddressIsMarkedAsAnotherWalletsByItsButton() {
        follow(EVM, "Hot")
        shown()
        answer()
        assertTrue(UiNodes.find(page(), "Перенести «Hot» в другой кошелёк")!!.click())
        val ask = question()
        assertEquals("Какой это кошелёк?", UiDialogs.title(ask))
        val titles = UiDialogs.items(ask)
        assertEquals(Wallet.entries.size, titles.size)
        assertEquals(listOf("Ledger", "Trezor"), titles.take(2))
        val around = titles.subList(WALLETS_A_TAB - 1, WALLETS_A_TAB + 1)
        assertEquals(listOf("Другой аппаратный кошелёк", "MetaMask"), around)
        assertEquals("Its own is checked", "Другой кошелёк", titles[UiDialogs.chosen(ask)])
        press(UiDialogs.negative(ask))
        assertEquals("Nothing on «Отмена»", listOf(Wallet.OTHER), repository.state.value.addresses.map { it.wallet })
        assertEquals(emptyList<WalletGroup>(), shownTabs)

        assertTrue(UiNodes.find(page(), "Перенести «Hot» в другой кошелёк")!!.click())
        val again = question()
        assertTrue(UiDialogs.choose(again, titles.indexOf("Trezor")))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(again.isShowing)
        assertEquals(listOf(Wallet.TREZOR), repository.state.value.addresses.map { it.wallet })
        assertEquals(listOf(WalletGroup.HARDWARE), shownTabs)
        assertFalse("No longer among the apps", shown(WalletGroup.APP).contains("Hot"))
        val hardware = shown(WalletGroup.HARDWARE)
        assertTrue(hardware.toString(), hardware.contains("Hot"))
        assertTrue("What it showed stays", hardware.contains(Formats.money(1.75 * ETH_USD)))
        assertEquals("Not read again for it", listOf(EVM), read)
    }

    @Test fun anAddressOfAnAccountClosedIsNotMarked() {
        follow(EVM, "Hot")
        assertTrue(UiNodes.find(page(), "Перенести «Hot» в другой кошелёк")!!.click())
        val ask = question()
        session.next()
        assertTrue(UiDialogs.choose(ask, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(Wallet.OTHER), repository.state.value.addresses.map { it.wallet })
        assertEquals(emptyList<WalletGroup>(), shownTabs)
    }

    /**
     * The search finds a wallet by its name, with all its addresses, and by an address's name or text, with those
     * addresses only; letter case aside. What it finds has no introduction and no notes, and reads nothing.
     */
    @Test fun theSearchFindsWalletsByNameAndByTheirAddresses() {
        follow(GENESIS, "Cold", Wallet.LEDGER)
        follow(SOLANA, "Deep", Wallet.LEDGER)
        follow(EVM, "Hot", Wallet.METAMASK)

        val named = found(WalletGroup.HARDWARE, " lEdG ")!!
        assertEquals("Ledger", named.first())
        assertTrue(named.toString(), named.containsAll(listOf("2 АДРЕСА", "Cold", "Deep")))
        assertFalse(named.contains("Trezor"))
        assertFalse(named.any { it.startsWith("Аппаратный кошелёк") || it.startsWith("Балансы адресов") })

        val byName = found(WalletGroup.HARDWARE, "deep")!!
        assertEquals("Ledger", byName.first())
        assertTrue("Still says how many it has", byName.contains("2 АДРЕСА"))
        assertTrue(byName.contains("Deep"))
        assertFalse("Only the address found", byName.contains("Cold"))

        val byText = found(WalletGroup.APP, EVM.lowercase().take(8))!!
        assertEquals("MetaMask", byText.first())
        assertTrue(byText.contains("Hot"))
        assertNull(found(WalletGroup.HARDWARE, EVM.take(8)))
        assertNull(found(WalletGroup.APP, "ledger"))

        val others = found(WalletGroup.APP, "кошел")!!
        assertEquals(listOf("Другой кошелёк", "НЕТ АДРЕСОВ"), others.take(2))
        val trust = found(WalletGroup.APP, "wallet")!!.take(2)
        assertEquals("Trust Wallet too", listOf("Trust Wallet", "НЕТ АДРЕСОВ"), trust)
        answer()
        assertEquals("A search reads nothing", emptyList<String>(), read)
    }

    @Test fun anAddressNeverReadIsReadWhenShownAndShowsItsCoinsAndWorth() {
        follow(EVM, "Ledger")
        assertTrue("Read first", shown().contains("Загружаем балансы…"))
        answer()
        assertEquals(listOf(EVM), read)
        assertEquals(listOf(setOf("ethereum", "arbitrum")), asked)
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("Ledger"))
        val networks = "ETHEREUM · ARBITRUM · BASE · BNB SMART CHAIN · POLYGON · OPTIMISM · AVALANCHE · LINEA · ZKSYNC"
        assertTrue(shown.toString(), shown.contains(networks))
        assertTrue(shown.contains(EVM))
        assertTrue(shown.contains("Не удалось прочитать: Base"))
        assertTrue("ETH on two networks, ARB without a price", shown.contains(Formats.money(1.75 * ETH_USD)))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · без цены: ARB"))
        assertTrue(shown.contains(Formats.quantity(1.25)))
        assertTrue(shown.contains(Formats.money(1.25 * ETH_USD)))
        assertTrue(shown.contains("Arbitrum"))
        assertTrue(shown.contains("нет цены"))
        assertFalse("An empty balance is not shown", shown.contains("USDC"))
        assertTrue(UiNodes.find(page(), "Обновить адреса")!!.enabled)
    }

    @Test fun aReadingIsReadAgainOnlyOnceItIsOlderThanFiveMinutes() {
        follow(GENESIS)
        shown()
        answer()
        now += FIVE_MINUTES
        shown()
        answer()
        assertEquals("Five minutes old: not read again", 1, read.size)
        now += 1
        val reading = shown()
        assertTrue(reading.toString(), reading.contains("Обновляем адреса…"))
        assertTrue("The last reading stays", reading.contains("Обновляем… · обновлено ${ExchangesScreen.clock(AT)}"))
        assertFalse("No second refresh meanwhile", UiNodes.find(page(), "Обновить адреса")!!.enabled)
        answer()
        assertEquals(2, read.size)
    }

    @Test fun drawingThePageAgainWhileItIsReadReadsTheAddressOnce() {
        follow(GENESIS)
        shown()
        shown()
        answer()
        assertEquals(listOf(GENESIS), read)
    }

    @Test fun hiddenAmountsHideQuantitiesAndValuesButNotTheNetworks() {
        follow(EVM, "Ledger")
        shown()
        answer()
        hidden = true
        val shown = shown()
        assertFalse(shown.contains(Formats.money(1.75 * ETH_USD)))
        assertFalse(shown.contains(Formats.quantity(1.25)))
        assertFalse(shown.contains("нет цены"))
        assertTrue(shown.count { it == ExchangesScreen.PRIVATE_VALUE } >= 5)
        assertTrue(shown.contains("Ethereum"))
    }

    @Test fun withoutPricesNoTotalIsShownAndThePageSaysSo() {
        prices = null
        follow(GENESIS, "Cold")
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.contains("Цены не обновились: показаны прежние."))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · без цены: BTC"))
        assertFalse("No sum of nothing", shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains(Formats.quantity(0.5)))
    }

    @Test fun dollarsAreShownInTheChosenCurrency() {
        follow(GENESIS)
        shown()
        answer()
        Formats.rates = mapOf("EUR" to EUR_PER_USD)
        try {
            Formats.currency = "EUR"
            val shown = shown()
            assertTrue(shown.toString(), shown.contains("€42\u202F541,03"))
            assertTrue("The coins stay coins", shown.contains(Formats.quantity(0.5)))
        } finally {
            Formats.currency = "USD"
            Formats.rates = emptyMap()
        }
    }

    @Test fun anEmptyAddressIsWorthNothingAndSaysSo() {
        follow(SOLANA)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("EPjFWd…Dt1v"))
        assertTrue(shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)} · монет нет"))
        assertEquals("Nothing to price", emptyList<Set<String>>(), asked)
    }

    @Test fun anAddressReadNowhereHasNoWorthAndIsNotSaidEmpty() {
        solanaFails = true
        follow(SOLANA)
        shown()
        answer()
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("Не удалось прочитать: Solana"))
        assertFalse("Not worth nothing: unknown", shown.contains(Formats.money(0.0)))
        assertTrue(shown.contains("обновлено ${ExchangesScreen.clock(AT)}"))
    }

    /** A node that stops answering takes nothing away: the coins it gave last are shown, and since when. */
    @Test fun aNetworkThatStopsAnsweringKeepsItsLastBalances() {
        follow(SOLANA)
        solana = "3"
        prices = mapOf("solana" to SOL_USD)
        shown()
        answer()
        assertTrue(shown().contains(Formats.money(3 * SOL_USD)))

        solanaFails = true
        now += 10 * 60_000L
        shown()
        answer()

        val shown = shown()
        val day = SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(Date(AT))
        assertTrue(shown.toString(), shown.contains("Сейчас не отвечают, показаны прежние балансы: Solana ($day)"))
        assertTrue(shown.contains(Formats.money(3 * SOL_USD)))
        assertTrue("The coins stay on the list", shown.contains(Formats.quantity(3.0)))
        assertFalse(shown.any { it.startsWith("Не удалось прочитать") })
    }

    /** A network known to hold nothing is known still when its node fails: the address is worth nothing, not «—». */
    @Test fun anEmptyNetworkThatStopsAnsweringIsStillWorthNothing() {
        follow(SOLANA)
        shown()
        answer()
        assertTrue(shown().contains(Formats.money(0.0)))

        solanaFails = true
        now += 10 * 60_000L
        shown()
        answer()

        assertTrue(shown().contains(Formats.money(0.0)))
    }

    /** Tokens the app does not know, often sent unasked, are told of but not counted: with them it is not empty. */
    @Test fun unknownTokensAreToldOfAndNotCounted() {
        follow(SOLANA)
        unlisted = 3
        shown()
        answer()
        val updated = "обновлено ${ExchangesScreen.clock(AT)}"
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("$updated · ещё 3 неизвестных токена не учтены"))
        assertTrue(shown.contains(Formats.money(0.0)))

        unlisted = 0
        now += 10 * 60_000L
        shown()
        answer()
        assertTrue(shown().contains("обновлено ${ExchangesScreen.clock(now)} · монет нет"))
    }

    /** The list of tokens the app is shipped with is where the app looks for it. */
    @Test fun theAppHasItsOwnListOfTokens() {
        val catalogue = AppContainer.of(activity).tokenCatalogue
        assertEquals(26, catalogue.of(Network.LINEA).size)
        assertEquals("usd-coin", catalogue.find(Network.LINEA, LINEA_USDC)?.coin?.priceId)
    }

    /** The follow form of «Другой кошелёк», opened by its button on the page, once Compose has drawn it. */
    private fun followForm(): Dialog {
        assertTrue(UiNodes.find(page(), "Добавить адрес: Другой кошелёк")!!.click())
        return question()
    }

    private fun question(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    private fun press(button: UiDialogs.Button) {
        assertTrue(button.press())
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun texts(dialog: Dialog) = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    @Test fun recoveryWordsAreRefusedAndWipedFromTheField() {
        val form = followForm()
        assertEquals("Добавить адрес", UiDialogs.title(form))
        UiFields.all(form.window!!.decorView)[0].type(WORDS)
        press(UiDialogs.positive(form))
        assertTrue("The form stays open", form.isShowing)
        assertTrue(texts(form).any { it.startsWith("Это секретная фраза, а не адрес") })
        assertEquals("", UiFields.all(form.window!!.decorView)[0].text)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aPublicAddressIsFollowedUnderItsNameAndRead() {
        val form = followForm()
        val fields = UiFields.all(form.window!!.decorView)
        fields[0].type("  $GENESIS ")
        fields[1].type("Cold")
        press(UiDialogs.positive(form))
        assertFalse(form.isShowing)
        assertTrue("The page is drawn again", redraws > 0)
        assertEquals(listOf("Cold"), repository.state.value.addresses.map { it.name })
        answer()
        assertEquals(listOf(GENESIS), read)
        assertTrue(shown().contains(Formats.money(0.5 * BTC_USD)))
    }

    /** The key of a whole account shows only its ends, and how many of its addresses were ever paid to. */
    @Test fun anAccountIsShownByTheEndsOfItsKeyAndTheNumberOfItsAddresses() {
        follow(ACCOUNT, wallet = Wallet.TREZOR)
        accountAddresses = listOf("bc1qannfxke2tfd4l7vhepehpvt05y83v3qsf6nfkk", GENESIS)
        val before = shown(WalletGroup.HARDWARE)
        assertTrue(before.toString(), before.containsAll(listOf("zpub6r…GagT", "BITCOIN · СЧЁТ", "zpub6rsz…GagT")))
        answer()
        val after = shown(WalletGroup.HARDWARE)
        assertTrue(after.toString(), after.contains("BITCOIN · СЧЁТ, 2 АДРЕСА"))
        assertTrue(after.toString(), (before + after).none { ACCOUNT in it })

        assertTrue(UiNodes.find(page(WalletGroup.HARDWARE), "Переименовать «zpub6r…GagT»")!!.click())
        assertEquals("zpub6rsz…GagT", DialogForms.texts(question()).first())
    }

    /** A text that is an address on Sui, Aptos or Starknet, or a private key, is followed only as its owner says. */
    @Test fun anAddressThatMayBeAKeyIsFollowedOnTheNetworkChosen() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(LONG_HEX)
        press(UiDialogs.positive(form))
        val network = question()
        assertEquals("Какой сети этот адрес?", UiDialogs.title(network))
        assertTrue(DialogForms.texts(network).toString(), DialogForms.texts(network).first().contains("приватный ключ"))
        assertEquals(listOf("Sui", "Aptos", "Starknet"), DialogForms.texts(network).drop(1))
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)

        assertTrue(UiNodes.find(network.window!!.decorView, "Aptos")!!.click())
        question()
        assertFalse(network.isShowing)
        assertFalse(form.isShowing)
        val followed = repository.state.value.addresses.single()
        assertEquals(AddressKind.APTOS to LONG_HEX, followed.kind to followed.address)
    }

    /** It may have been a key: when no network is chosen the field is wiped, as after a private key. */
    @Test fun anAddressOfNoNetworkChosenIsWiped() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(LONG_HEX)
        press(UiDialogs.positive(form))
        val network = question()
        press(UiDialogs.negative(network))
        assertFalse(network.isShowing)
        assertTrue("The form stays open", form.isShowing)
        assertEquals("", UiFields.all(form.window!!.decorView)[0].text)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aFormLeftOpenWhileAnotherAccountOpenedFollowsNothing() {
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        session.next()
        press(UiDialogs.positive(form))
        assertFalse(form.isShowing)
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aNameTooLongIsSaidAndTheOldOneKept() {
        follow(EVM, "Ledger")
        assertTrue(UiNodes.find(page(), "Переименовать «Ledger»")!!.click())
        val rename = question()
        UiFields.all(rename.window!!.decorView)[0].type("x".repeat(WalletBook.MAX_NAME + 1))
        press(UiDialogs.positive(rename))
        assertTrue(rename.isShowing)
        assertTrue(texts(rename).contains("Название — не длиннее 40 знаков."))
        assertEquals(listOf("Ledger"), repository.state.value.addresses.map { it.name })
    }

    @Test fun anAddressFollowedAlreadyIsSaidSo() {
        follow(GENESIS)
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        press(UiDialogs.positive(form))
        assertTrue(form.isShowing)
        assertTrue(texts(form).contains("Этот адрес уже в списке."))
        assertEquals(1, repository.state.value.addresses.size)
    }

    @Test fun aTwentyFirstAddressIsSaidToBeOneTooMany() {
        repeat(WalletBook.MAX_ADDRESSES) { follow("0x" + "%040x".format(it + 1)) }
        val form = followForm()
        UiFields.all(form.window!!.decorView)[0].type(GENESIS)
        press(UiDialogs.positive(form))
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Можно следить не больше чем за 20 адресами."))
        assertEquals(WalletBook.MAX_ADDRESSES, repository.state.value.addresses.size)
    }

    @Test fun anAddressIsRenamedAndForgottenOnlyOnYes() {
        follow(EVM, "Ledger")
        assertTrue(UiNodes.find(page(), "Переименовать «Ledger»")!!.click())
        val rename = question()
        assertEquals("Название адреса", UiDialogs.title(rename))
        UiFields.all(rename.window!!.decorView)[0].type("Trezor")
        press(UiDialogs.positive(rename))
        assertEquals(listOf("Trezor"), repository.state.value.addresses.map { it.name })

        assertTrue(UiNodes.find(page(), "Не следить за «Trezor»")!!.click())
        val ask = question()
        assertEquals("Не следить за «Trezor»?", UiDialogs.title(ask))
        press(UiDialogs.negative(ask))
        assertEquals(1, repository.state.value.addresses.size)

        assertTrue(UiNodes.find(page(), "Не следить за «Trezor»")!!.click())
        press(UiDialogs.positive(question()))
        assertEquals(emptyList<FollowedAddress>(), repository.state.value.addresses)
    }

    @Test fun aRefreshOfAnAccountClosedReadsNothingMore() {
        follow(GENESIS)
        follow(EVM)
        shown()
        session.next()
        answer()
        assertTrue("At most the first address", read.size <= 1)
        assertFalse(repository.state.value.refreshing)
    }

    /**
     * On the home page each address has a row: its title, what it is worth, when it was read; a tap opens «Биржи и
     * кошельки» on the tab of its wallet.
     */
    @Test fun eachAddressHasAHomeRowWithItsWorthAndWhenItWasRead() {
        follow(GENESIS, "Cold", Wallet.TREZOR)
        follow(EVM, "Ledger")
        follow(SOLANA)
        shown()
        answer()
        val opened = mutableListOf<WalletGroup>()
        val rows = screen.homeRows { opened += it }.map { it.line }
        val read = "обновлено ${ExchangesScreen.clock(AT)}"
        assertEquals(listOf("Cold", "Ledger", "EPjFWd…Dt1v"), rows.map { it.title })
        val worth = listOf(Formats.money(0.5 * BTC_USD), Formats.money(1.75 * ETH_USD), Formats.money(0.0))
        assertEquals(worth, rows.map { it.amount })
        assertEquals("Base was not read", listOf(read, "$read · прочитаны не все сети", read), rows.map { it.date })
        assertEquals("Cold: ${worth[0]}. $read", rows[0].description)
        assertEquals(kit.ink, rows[0].tone)
        screen.homeRows { opened += it }[1].open.run()
        screen.homeRows { opened += it }[0].open.run()
        assertEquals(listOf(WalletGroup.APP, WalletGroup.HARDWARE), opened)
        val signs = screen.homeRows {}.map { it.brand!! }
        assertEquals("Each row begins with the sign of its wallet", R.drawable.brand_wallet_trezor, signs[0].logo)
        val named = signs.take(2).map { it.name }
        assertEquals("The wallet's name, not the address's", listOf("Trezor", "Другой кошелёк"), named)
        assertNull("«Другой кошелёк» has no logo: its letter stands for it", signs[1].logo)
        assertEquals("Д", signs[2].letter)
    }

    /**
     * An address not read yet has a row without a sum, and the home page does not have it read; nor has an address
     * whose every network failed: its sum would say nothing.
     */
    @Test fun anAddressNotReadOrReadNowhereHasAHomeRowWithoutASum() {
        follow(GENESIS, "Cold")
        assertEquals("Cold: —. ещё не загружено", screen.homeRows {}.single().line.description)
        answer()
        assertEquals("Not read for the home page", emptyList<String>(), read)
        solanaFails = true
        follow(SOLANA, "Phantom")
        shown()
        answer()
        val phantom = screen.homeRows {}.last().line
        assertEquals("—", phantom.amount)
        assertEquals("обновлено ${ExchangesScreen.clock(AT)} · прочитаны не все сети", phantom.date)
    }

    @Test fun homeRowsHideTheirSumsWithTheAmounts() {
        follow(GENESIS, "Cold")
        shown()
        answer()
        hidden = true
        val line = screen.homeRows {}.single().line
        assertEquals(ExchangesScreen.PRIVATE_VALUE, line.amount)
        assertEquals("Cold: ••••. обновлено ${ExchangesScreen.clock(AT)}", line.description)
    }

    private companion object {
        const val LONG_HEX = "0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
        const val AT = 1_765_641_600_000L
        const val FIVE_MINUTES = 5 * 60_000L
        const val ROUNDS = 3

        /** Each tab has seven wallets, the last «another one». */
        const val WALLETS_A_TAB = 7
        const val FOOTER = 3
        const val BTC_USD = 92_480.5
        const val ETH_USD = 3_150.25
        const val SOL_USD = 210.5
        const val EUR_PER_USD = 0.92
        const val ACCOUNT = "zpub6rszzdAK6RuafeRwyN8z1cgWcXCuKbLmjjfnrW4fWKtcoXQ8787214pNJjnBG5UATyghuNzjn6L" +
            "fp5k5xymrLFJnCy46bMYJPyZsbpFGagT"
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val WORDS = "abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about"
        val USDC = Coin("USDC", "usd-coin", 6)
        const val LINEA_USDC = "0x176211869cA2b568f2A7D4EE941E073a821EE1ff"
        val ARB = Coin("ARB", "arbitrum", 18)
    }
}
