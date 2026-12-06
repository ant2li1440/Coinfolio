package com.coinfolio.portfolio

import android.app.AlertDialog
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.util.function.BooleanSupplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** «Другие активы»: the home row, the page with the total, and the form that saves an asset. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OtherAssetsScreenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false
    private var assets = listOf<Portfolio.OtherAsset>()
    private val saved = mutableListOf<Portfolio.OtherAsset>()
    private var opened = 0
    private var shownForm: AlertDialog? = null
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val screen = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = true
        override fun otherAssets() = assets
        override fun snapshot(): PortfolioAnalytics.Snapshot? = null
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) {}
        override fun openOtherAssets() { opened++ }
        override fun render() {}
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) { saved += asset }
        override fun delete(id: String) {}
        override fun dialog() = AlertDialog.Builder(activity)
        override fun showForm(dialog: AlertDialog) { shownForm = dialog; dialog.show() }
    })

    @Before fun russian() {
        I18n.use(false)
        Formats.currency = "USD"
    }

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun fields(v: View, out: MutableList<EditText> = mutableListOf()): List<EditText> {
        if (v is EditText) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) fields(v.getChildAt(i), out)
        return out
    }

    @Test fun withoutAssetsTheHomeRowOffersToAddOne() {
        val home = LinearLayout(activity)
        screen.renderEntry(home)
        val shown = texts(home)
        assertTrue(shown.contains("Другие активы"))
        assertTrue(shown.contains("Добавить"))
        home.getChildAt(0).performClick()
        assertEquals(1, opened)
    }

    @Test fun theHomeRowAndThePageShowTheTotalUnlessHidden() {
        assets = listOf(Portfolio.OtherAsset("cash", "Наличные", 1500.0, "USD"),
            Portfolio.OtherAsset("box", "Сейф", 500.0, "USD"))
        assertEquals(2000.0, screen.totalUsd()!!, 0.0)
        val home = LinearLayout(activity)
        screen.renderEntry(home)
        assertTrue(texts(home).contains(Formats.money(2000.0)))
        assertTrue(texts(home).contains("2 актива"))
        val page = LinearLayout(activity)
        screen.render(page)
        assertTrue(texts(page).contains("Наличные"))
        assertTrue(texts(page).contains(Formats.moneyIn(1500.0, "USD")))
        hidden = true
        val secret = LinearLayout(activity)
        screen.render(secret)
        assertFalse(texts(secret).contains(Formats.moneyIn(1500.0, "USD")))
        assertTrue(texts(secret).contains(OtherAssetsScreen.PRIVATE_VALUE))
    }

    @Test fun theFormSavesTheTypedAssetAndRejectsAWordForTheValue() {
        screen.showEditor(null)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog = shownForm!!
        val (name, value) = fields(dialog.window!!.decorView)
        name.setText("Вклад")
        value.setText("abc")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(saved.isEmpty())
        assertTrue(texts(dialog.window!!.decorView).contains("Укажите стоимость числом."))
        value.setText("1 234,5")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(1, saved.size)
        assertEquals("Вклад", saved[0].name)
        assertEquals(1234.5, saved[0].value, 0.0)
        assertEquals("USD", saved[0].currency)
    }

    @Test fun typedNumbersReadSpacesAndBothDecimalMarks() {
        fun read(raw: String) = ViewKit.number(EditText(activity).apply { setText(raw) })
        assertEquals(1234.5, read("1 234,5"), 0.0)
        assertEquals(1234.5, read("1,234.5"), 0.0)
        assertEquals(1234.5, read("1 234.5"), 0.0)
        assertEquals(0.25, read(" 0,25 "), 0.0)
    }
}
