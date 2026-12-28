package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.DayPrice
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Coin
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Golden tests of the operation forms: what a filled form writes to the cloud, field by field,
 * and that a form refusing the input writes nothing. They pin the forms before they leave
 * MainActivity; the expected records must not change when the code moves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class OperationFormsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val cloud: CloudRepository = mock(CloudRepository::class.java)

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("repository", cloud)
        idle()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The form opened last: the platform's or drawn by Compose, once Compose shows it. */
    private fun opened(): Dialog {
        idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** The question the form asked last (drawn by Compose, so not an AlertDialog), once Compose has shown it. */
    private fun question(): Dialog {
        idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /**
     * Every text of [dialog], from a TextView or a Compose text alike, once Compose has shown its last change: the
     * form's error line is drawn by Compose, which shows a new text on its next frame.
     */
    private fun texts(dialog: Dialog): List<String> {
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.texts(dialog.window!!.decorView).map { it.value }
    }

    /** The form's text fields, an EditText or a Compose field alike; each is typed in as a person would. */
    private fun typing(dialog: Dialog) = UiDates.fields(dialog.window!!.decorView)

    private fun save(dialog: Dialog) {
        UiDialogs.positive(dialog).press()
        idle()
    }

    private fun savedOperation(): Portfolio.BalanceOperation {
        val captor = ArgumentCaptor.forClass(Portfolio.BalanceOperation::class.java)
        verify(cloud).upsertBalanceOperation(captor.capture(), any())
        return captor.value
    }

    private fun assertSame(expected: Portfolio.BalanceOperation, actual: Portfolio.BalanceOperation) {
        assertEquals(expected.id, actual.id)
        assertEquals(expected.coin, actual.coin)
        assertEquals(expected.type, actual.type)
        assertEquals(expected.quantity, actual.quantity, 0.0)
        assertEquals(expected.date, actual.date)
        assertEquals(expected.note, actual.note)
        assertEquals(expected.price, actual.price, 0.0)
        assertEquals(expected.proceeds, actual.proceeds, 0.0)
    }

    private fun assertSame(expected: Portfolio.Purchase, actual: Portfolio.Purchase) {
        assertEquals(expected.id, actual.id)
        assertEquals(expected.coin, actual.coin)
        assertEquals(expected.quantity, actual.quantity, 0.0)
        assertEquals(expected.price, actual.price, 0.0)
        assertEquals(expected.date, actual.date)
        assertEquals(expected.invested, actual.invested, 0.0)
    }

    /** A coin only a connected wallet holds is not in the portfolio's list yet: it is saved with its first purchase. */
    @Test fun aCoinAWalletHoldsIsSavedWithItsFirstPurchase() {
        val container = AppContainer.of(fixture.activity)
        val ondo = Holding(Coin("ONDO", "ondo-finance", 18), BigDecimal.TEN)
        container.replaceWalletNetwork(
            { AddressReading(1L, listOf(NetworkReading.Read(Network.ETHEREUM, listOf(ondo)))) },
            { PriceChain.Answer(null, "not asked") },
            Dispatchers.Unconfined,
        )
        container.walletRepository.followed("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed")
        runBlocking { container.walletRepository.refresh() }
        fixture.activity.services.forms().showPurchaseFor(null, "ondo-finance")
        val form = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(form.window!!)
        idle()
        val (date, price, quantity) = typing(form)
        date.type("01-02-2026")
        price.type("1.5")
        quantity.type("10")
        compose.waitForIdleIfShown()
        assertTrue(UiNodes.all(form.window!!.decorView).single { it.description.contains("Добавить") }.click())
        idle()
        @Suppress("UNCHECKED_CAST") // Mockito has no captor of a list's elements
        val assets = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Portfolio.Asset>>
        verify(cloud).importPortfolio(any(), assets.capture(), any(), any())
        verify(cloud, never()).upsert(any(), any())
        val saved = assets.value.single()
        assertEquals(listOf("ondo-finance", "ONDO", "ONDO"), listOf(saved.id, saved.symbol, saved.name))
    }

    @Test fun purchaseFormWritesThePurchase() {
        fixture.activity.services.forms().showPurchaseFor(null, "bitcoin")
        val form = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(form.window!!) // a Compose field finishes its layout as the window is drawn
        idle()
        val (date, price, quantity) = typing(form)
        date.type("01-02-2026")
        price.type("50000")
        quantity.type("0.1")
        compose.waitForIdleIfShown() // what the form filled in, drawn (a Compose field shows it a frame later)
        val invested = typing(form)[3]
        assertEquals("5000.0", invested.text) // price × quantity until typed over
        invested.type("5010")
        assertTrue(UiNodes.all(form.window!!.decorView).single { it.description.contains("Добавить") }.click())
        idle()
        val captor = ArgumentCaptor.forClass(Portfolio.Purchase::class.java)
        verify(cloud).upsert(captor.capture(), any())
        assertSame(Portfolio.Purchase(captor.value.id, "bitcoin", 0.1, 50000.0, "2026-02-01", 5010.0), captor.value)
    }

    @Test fun saleFormWritesTheSale() {
        fixture.activity.services.forms().showSale(null, "bitcoin")
        val form = opened()
        val (date, sold, price) = typing(form)
        assertEquals("68400.0", price.text) // today's quote as the default price
        date.type("15-03-2026")
        sold.type("0.1")
        price.type("70000")
        compose.waitForIdleIfShown() // what the form filled in, drawn (a Compose field shows it a frame later)
        val received = typing(form)[3]
        assertEquals("7000.00", received.text)
        received.type("6990")
        typing(form)[4].type("Binance")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation.sale(saved.id, "bitcoin", 0.1, 70000.0, 6990.0, "2026-03-15", "Binance"),
            saved)
    }

    @Test fun saleOfMoreThanIsHeldWritesNothing() {
        fixture.activity.services.forms().showSale(null, "bitcoin")
        val form = opened()
        val (_, sold, price) = typing(form)
        sold.type("100")
        price.type("70000")
        typing(form)[3].type("7000000")
        save(form)
        verify(cloud, never()).upsertBalanceOperation(any(), any())
        assertTrue(form.isShowing)
    }

    @Test fun incomeFormWritesTheIncomeAtItsValue() {
        fixture.activity.services.forms().showIncome(null, "ethereum")
        val form = opened()
        val (date, amount, price) = typing(form)
        date.type("10-04-2026")
        amount.type("0.5")
        price.type("3000")
        typing(form)[3].type("стейкинг")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation.income(saved.id, "ethereum", 0.5, 3000.0, 1500.0, "2026-04-10",
            "стейкинг"), saved)
    }

    @Test fun feeFormWritesANegativeFee() {
        fixture.activity.services.forms().showBalanceOperation(null, "bitcoin", true)
        val form = opened()
        val (date, amount, note) = typing(form)
        date.type("15-03-2026")
        amount.type("0.001")
        note.type("сеть")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation(saved.id, "bitcoin", "fee", -0.001, "2026-03-15", "сеть"), saved)
    }

    @Test fun zeroFeeWritesNothing() {
        fixture.activity.services.forms().showBalanceOperation(null, "bitcoin", true)
        val form = opened()
        WindowFrames.drawAfterLayout(form.window!!) // a Compose field finishes its layout as the window is drawn
        typing(form)[1].type("0")
        save(form)
        assertTrue(texts(form).contains("Комиссия должна быть больше нуля."))
        verifyNoInteractions(cloud)
    }

    @Test fun actualBalanceWritesTheDifferenceAfterConfirmation() {
        fixture.activity.services.forms().showBalanceOperation(null, "bitcoin", false)
        val form = opened()
        val (date, amount, note) = typing(form)
        assertEquals("0.4496", amount.text) // the current balance as the default
        amount.type("0.5")
        note.type("сверка")
        save(form)
        verify(cloud, never()).upsertBalanceOperation(any(), any())
        val confirmation = question()
        assertEquals("Применить корректировку?", UiDialogs.title(confirmation))
        save(confirmation)
        val saved = savedOperation()
        val delta = Portfolio.quantityDifference(0.5, 0.4496)
        assertSame(Portfolio.BalanceOperation(saved.id, "bitcoin", "adjustment", delta,
            Portfolio.parseDisplayDate(date.text), "сверка"), saved)
    }

    @Test fun swapWritesASaleAndAPurchaseUnderOneId() {
        val closes = DayPriceSearch({ _, day -> DayPrice(68_400.0, day) }, Dispatchers.Unconfined)
        AppContainer.of(fixture.activity).replaceDayPrices(closes)
        fixture.activity.services.forms().showSwap("bitcoin")
        val form = opened()
        typing(form)[0].type("20-05-2026")
        assertTrue(UiNodes.all(form.window!!.decorView).single { it.description.startsWith("Выбрать монету") }.click())
        val chooser = question() // «Выберите монету», a page drawn by Compose (CoinPicker)
        WindowFrames.drawAfterLayout(chooser.window!!)
        compose.waitForIdleIfShown()
        assertTrue(UiCoinChoice.pick(chooser.window!!.decorView, "ethereum"))
        idle()
        typing(form)[1].type("0.1")
        compose.waitForIdleIfShown() // what the form filled in, drawn (a Compose field shows it a frame later)
        val received = typing(form)[3] // after the date, the coins given and the received coin's price
        val value = typing(form)[4]
        assertEquals("6840.00", value.text) // given × the price of the day until typed over
        value.type("6800")
        received.type("2")
        save(form)
        @Suppress("UNCHECKED_CAST")
        val buys = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Portfolio.Purchase>>

        @Suppress("UNCHECKED_CAST")
        val ops = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Portfolio.BalanceOperation>>
        verify(cloud).importPortfolio(buys.capture(), any(), ops.capture(), any())
        val sale = ops.value.single()
        val purchase = buys.value.single()
        assertTrue(sale.id.startsWith("swap_"))
        assertEquals(sale.id, purchase.id)
        assertSame(Portfolio.BalanceOperation.sale(sale.id, "bitcoin", 0.1, 68000.0, 6800.0, "2026-05-20", "на ETH"),
            sale)
        assertSame(Portfolio.Purchase(sale.id, "ethereum", 2.0, 3400.0, "2026-05-20", 6800.0), purchase)
    }
}
