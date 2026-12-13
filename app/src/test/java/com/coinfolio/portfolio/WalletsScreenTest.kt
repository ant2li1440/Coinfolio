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
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import java.math.BigDecimal
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The «Адреса» part of the «Биржи» page on its own, with the networks' nodes and the prices replaced by fakes: what a
 * followed address shows, when it is read again, what hidden amounts hide, and the forms that follow, rename and forget
 * an address (drawn by Compose, KitDialog, and read as a person sees them, UiNodes and UiDialogs); and the rows the
 * home page has for the addresses.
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

    /** The addresses the nodes were asked about, in turn, and the price ids asked for. */
    private val read = mutableListOf<String>()
    private val asked = mutableListOf<Set<String>>()
    private var prices: Map<String, Double>? = mapOf("bitcoin" to BTC_USD, "ethereum" to ETH_USD)

    /** Whether the Solana node does not answer. */
    private var solanaFails = false

    /** Where the nodes are asked: they answer only when the test lets them. */
    private val nodes = StandardTestDispatcher()
    private val screen = WalletsScreen(activity, host) { now }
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
        AddressKind.BITCOIN -> AddressReading(now, listOf(read(Network.BITCOIN, Network.BITCOIN.coin to "0.5")))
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
            listOf(if (solanaFails) NetworkReading.Failed(Network.SOLANA, "HTTP 503") else read(Network.SOLANA, NONE)),
        )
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

    private fun page(): View {
        val page = LinearLayout(activity).also { it.addPart(screen.part()) }
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        return page
    }

    /** The texts of the part on the screen now, as a screen reader finds them. */
    private fun shown(): List<String> = UiNodes.texts(page()).map { it.value }

    private fun follow(address: String, name: String = "") =
        (repository.follow(address, name) as WalletBook.Follow.Followed).address

    @Test fun withNoAddressThePartOffersToAddOneAndReadsNothing() {
        val root = page()
        val shown = UiNodes.texts(root).map { it.value }
        assertTrue(shown.toString(), shown.contains("Адреса"))
        assertTrue(shown.contains("ТОЛЬКО ЧТЕНИЕ"))
        assertTrue(shown.any { it.startsWith("Публичные адреса Bitcoin") })
        assertTrue(shown.last().startsWith("Балансы адресов показаны для сверки и не прибавляются"))
        assertTrue(UiNodes.find(root, "Добавить адрес")!!.enabled)
        assertFalse("Nothing to refresh", UiNodes.find(root, "Обновить адреса")!!.enabled)
        answer()
        assertEquals(emptyList<String>(), read)
    }

    @Test fun anAddressNeverReadIsReadWhenShownAndShowsItsCoinsAndWorth() {
        follow(EVM, "Ledger")
        assertTrue("Read first", shown().contains("Загружаем балансы…"))
        answer()
        assertEquals(listOf(EVM), read)
        assertEquals(listOf(setOf("ethereum", "arbitrum")), asked)
        val shown = shown()
        assertTrue(shown.toString(), shown.contains("Ledger"))
        assertTrue(shown.toString(), shown.contains("ETHEREUM · ARBITRUM · BASE · BNB SMART CHAIN"))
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

    /** The follow form, opened by its button on the page, once Compose has drawn it. */
    private fun followForm(): Dialog {
        assertTrue(UiNodes.find(page(), "Добавить адрес")!!.click())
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

    /** On the home page each address has a row: its title, what it is worth, when it was read; a tap opens «Биржи». */
    @Test fun eachAddressHasAHomeRowWithItsWorthAndWhenItWasRead() {
        follow(GENESIS, "Cold")
        follow(EVM, "Ledger")
        follow(SOLANA)
        shown()
        answer()
        var opened = 0
        val rows = screen.homeRows { opened++ }.map { it.line }
        val read = "обновлено ${ExchangesScreen.clock(AT)}"
        assertEquals(listOf("Cold", "Ledger", "EPjFWd…Dt1v"), rows.map { it.title })
        val worth = listOf(Formats.money(0.5 * BTC_USD), Formats.money(1.75 * ETH_USD), Formats.money(0.0))
        assertEquals(worth, rows.map { it.amount })
        assertEquals("Base was not read", listOf(read, "$read · прочитаны не все сети", read), rows.map { it.date })
        assertEquals("Cold: ${worth[0]}. $read", rows[0].description)
        assertEquals(kit.ink, rows[0].tone)
        screen.homeRows { opened++ }[1].open.run()
        assertEquals(1, opened)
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
        const val AT = 1_765_641_600_000L
        const val FIVE_MINUTES = 5 * 60_000L
        const val ROUNDS = 3
        const val BTC_USD = 92_480.5
        const val ETH_USD = 3_150.25
        const val EUR_PER_USD = 0.92
        const val GENESIS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val WORDS = "abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon about"
        val USDC = Coin("USDC", "usd-coin", 6)
        val ARB = Coin("ARB", "arbitrum", 18)
        val NONE = Network.SOLANA.coin to "0"
    }
}
