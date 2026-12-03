package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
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
import org.robolectric.shadows.ShadowAlertDialog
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
        I18n.use(false)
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

    private fun <T : View> all(v: View, type: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (type.isInstance(v)) out += type.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), type, out)
        return out
    }

    private fun alert(): AlertDialog { idle(); return ShadowAlertDialog.getLatestAlertDialog() }
    private fun fields(dialog: Dialog) = all(dialog.window!!.decorView, EditText::class.java)
    private fun texts(dialog: Dialog) = all(dialog.window!!.decorView, TextView::class.java).map { it.text.toString() }

    private fun save(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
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

    @Test fun purchaseFormWritesThePurchase() {
        fixture.invoke("showPurchaseFor", arrayOf(Portfolio.Purchase::class.java, String::class.java),
            null, "bitcoin")
        idle()
        val form = ShadowDialog.getLatestDialog()
        val (date, price, quantity, invested) = fields(form)
        date.setText("01-02-2026")
        price.setText("50000")
        quantity.setText("0,1")
        assertEquals("5000.0", invested.text.toString())   // price × quantity until typed over
        invested.setText("5010")
        all(form.window!!.decorView, Button::class.java).single { it.text.toString().contains("Добавить") }
            .performClick()
        idle()
        val captor = ArgumentCaptor.forClass(Portfolio.Purchase::class.java)
        verify(cloud).upsert(captor.capture(), any())
        assertSame(Portfolio.Purchase(captor.value.id, "bitcoin", 0.1, 50000.0, "2026-02-01", 5010.0), captor.value)
    }

    @Test fun saleFormWritesTheSale() {
        fixture.invoke("showSale", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java), null, "bitcoin")
        val form = alert()
        val (date, sold, price, received, note) = fields(form)
        assertEquals("68400.0", price.text.toString())   // today's quote as the default price
        date.setText("15-03-2026")
        sold.setText("0.1")
        price.setText("70000")
        assertEquals("7000.00", received.text.toString())
        received.setText("6990")
        note.setText("Binance")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation.sale(saved.id, "bitcoin", 0.1, 70000.0, 6990.0, "2026-03-15", "Binance"),
            saved)
    }

    @Test fun saleOfMoreThanIsHeldWritesNothing() {
        fixture.invoke("showSale", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java), null, "bitcoin")
        val form = alert()
        val (_, sold, price, received) = fields(form)
        sold.setText("100")
        price.setText("70000")
        received.setText("7000000")
        save(form)
        verify(cloud, never()).upsertBalanceOperation(any(), any())
        assertTrue(form.isShowing)
    }

    @Test fun incomeFormWritesTheIncomeAtItsValue() {
        fixture.invoke("showIncome", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java),
            null, "ethereum")
        val form = alert()
        val (date, amount, price, note) = fields(form)
        date.setText("10-04-2026")
        amount.setText("0.5")
        price.setText("3000")
        note.setText("стейкинг")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation.income(saved.id, "ethereum", 0.5, 3000.0, 1500.0, "2026-04-10",
            "стейкинг"), saved)
    }

    @Test fun feeFormWritesANegativeFee() {
        fixture.invoke("showBalanceOperation", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java,
            Boolean::class.javaPrimitiveType!!), null, "bitcoin", true)
        val form = alert()
        val (date, amount, note) = fields(form)
        date.setText("15-03-2026")
        amount.setText("0.001")
        note.setText("сеть")
        save(form)
        val saved = savedOperation()
        assertSame(Portfolio.BalanceOperation(saved.id, "bitcoin", "fee", -0.001, "2026-03-15", "сеть"), saved)
    }

    @Test fun zeroFeeWritesNothing() {
        fixture.invoke("showBalanceOperation", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java,
            Boolean::class.javaPrimitiveType!!), null, "bitcoin", true)
        val form = alert()
        fields(form)[1].setText("0")
        save(form)
        assertTrue(texts(form).contains("Комиссия должна быть больше нуля."))
        verifyNoInteractions(cloud)
    }

    @Test fun actualBalanceWritesTheDifferenceAfterConfirmation() {
        fixture.invoke("showBalanceOperation", arrayOf(Portfolio.BalanceOperation::class.java, String::class.java,
            Boolean::class.javaPrimitiveType!!), null, "bitcoin", false)
        val form = alert()
        val (date, amount, note) = fields(form)
        assertEquals("0.4496", amount.text.toString())   // the current balance as the default
        amount.setText("0.5")
        note.setText("сверка")
        save(form)
        verify(cloud, never()).upsertBalanceOperation(any(), any())
        val confirmation = alert()
        save(confirmation)
        val saved = savedOperation()
        val delta = Portfolio.quantityDifference(0.5, 0.4496)
        assertSame(Portfolio.BalanceOperation(saved.id, "bitcoin", "adjustment", delta,
            Portfolio.parseDisplayDate(date.text.toString()), "сверка"), saved)
    }

    @Test fun swapWritesASaleAndAPurchaseUnderOneId() {
        fixture.invoke("showSwap", arrayOf<Class<*>>(String::class.java), "bitcoin")
        val form = alert()
        val (date, given, received, value) = fields(form)
        date.setText("20-05-2026")
        all(form.window!!.decorView, Button::class.java).single { it.text.toString().startsWith("Выбрать монету") }
            .performClick()
        val chooser = alert()
        val spinner = all(chooser.window!!.decorView, Spinner::class.java).single()
        val eth = (0 until spinner.adapter.count)
            .first { (spinner.adapter.getItem(it) as Portfolio.Asset).id == "ethereum" }
        spinner.setSelection(eth)
        save(chooser)
        given.setText("0.1")
        assertEquals("6840.00", value.text.toString())   // given × today's quote until typed over
        value.setText("6800")
        received.setText("2")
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
