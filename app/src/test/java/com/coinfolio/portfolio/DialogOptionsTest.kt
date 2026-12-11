package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.KitOptions
import com.coinfolio.portfolio.ui.kit.OptionRow
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The rows of currencies in the «Другой актив» form and in «Внешний вид», shown as the app shows its dialogs
 * (AccountDialogs, which colours a dialog's texts when it shows it and when the theme changes): each is drawn
 * exactly as the same row on a page, in the theme of the moment.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogOptionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private var form: Dialog? = null
    private var appearance: Dialog? = null

    private val assets = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun otherAssets() = emptyList<Portfolio.OtherAsset>()
        override fun snapshot(): PortfolioAnalytics.Snapshot? = null
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) = Unit
        override fun openOtherAssets() = Unit
        override fun render() = Unit
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) = Unit
        override fun delete(id: String) = Unit
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) {
            form = dialog
            dialogs.showForm(dialog)
        }
    })

    private val settings = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = SettingsViewModel(SettingsRepository(activity))
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) {
            appearance = dialog
            dialogs.show(dialog)
        }
        override fun render() = Unit
        override fun recreate() = Unit
        override fun requestNotifications() = Unit
        override fun setAppearance(mode: String) = Unit
        override fun setDisplayCurrency(code: String) = Unit
        override fun formatChanged() = Unit
        override fun versionName() = "9.9.9"
    })

    @Before fun start() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        theme("light")
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** The app in [mode], as Appearance hands the palette to the kit. */
    private fun theme(mode: String) {
        AuroraTheme.setMode(activity, mode)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The options of [root] said as a currency. */
    private fun currencies(root: View) = UiNodes.all(root).filter { it.description.startsWith(PREFIX) }

    /** The row of currencies in [root] as drawn there, and its place in [root]: its options and the ground around. */
    private fun drawnRow(root: View, count: Int): Pair<Rect, Bitmap> {
        settle()
        val options = currencies(root)
        assertEquals("The options of the row: ${options.map { it.description }}", count, options.size)
        val edge = kit.dp(EDGE_DP)
        val box = Rect(
            options.minOf { it.bounds.left } - edge,
            options.minOf { it.bounds.top } - edge,
            options.maxOf { it.bounds.right } + edge,
            options.maxOf { it.bounds.bottom } + edge,
        )
        val at = IntArray(2).also { root.getLocationOnScreen(it) }
        box.offset(-at[0], -at[1])
        val whole = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(whole))
        return box to Bitmap.createBitmap(whole, box.left, box.top, box.width(), box.height())
    }

    /**
     * The same row on a page over the card colour a dialog is drawn on, at the place [box] it has in the dialog. The
     * place matters to the edge of a rounded fill: the same row on a page 20 px further right is smoothed differently
     * at two pixels of the chosen option's corner, by a few steps of colour.
     */
    private fun pageRow(labels: Array<String>, chosen: Int, box: Rect): Bitmap {
        val page = FrameLayout(activity).apply { setBackgroundColor(kit.palette.card) }
        activity.setContentView(page)
        val row = ComposeView(activity).apply {
            setContent { KitOptions(OptionRow(labels.asList(), chosen, PREFIX), kit.optionColors(), kit.motion()) { } }
        }
        val place = FrameLayout.LayoutParams(box.width(), ViewGroup.LayoutParams.WRAP_CONTENT)
        place.leftMargin = box.left
        place.topMargin = box.top
        page.addView(row, place)
        settle()
        val whole = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(Canvas(whole))
        return Bitmap.createBitmap(whole, row.left, row.top, row.width, row.height)
    }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    /** [drawn] is [expected] pixel for pixel; if not, both are kept as [name]. */
    private fun assertDrawnAs(name: String, expected: Bitmap, drawn: Bitmap) {
        DrawnPictures.keepIfDifferent(name, expected, drawn)
        assertEquals("$name: as wide as on a page", expected.width, drawn.width)
        assertEquals("$name: as high as on a page", expected.height, drawn.height)
        val wrong = pixels(expected).zip(pixels(drawn)).count { (a, b) -> a != b }
        assertEquals("$name: pixels drawn differently from the row on a page", 0, wrong)
    }

    private fun formRow(chosen: Int): Pair<Bitmap, Bitmap> {
        val (box, drawn) = drawnRow(form!!.window!!.decorView, FORM.size)
        return pageRow(FORM, chosen, box) to drawn
    }

    @Test fun theFormsCurrenciesAreDrawnAsOnAPage() {
        for (mode in listOf("light", "dark")) {
            theme(mode)
            assets.showEditor(null)
            val (expected, drawn) = formRow(0)
            assertDrawnAs("DialogOptionsTest-form-$mode", expected, drawn)
            dialogs.dismissAll()
        }
    }

    @Test fun aCurrencyChosenInTheFormIsDrawnAsOnAPage() {
        assets.showEditor(null)
        settle()
        assertTrue(UiNodes.find(form!!.window!!.decorView, "${PREFIX}RUB")!!.click())
        val (expected, drawn) = formRow(1)
        assertDrawnAs("DialogOptionsTest-form-chosen", expected, drawn)
    }

    /** As Appearance.applyAppearance: the kit takes the new palette, then the dialogs on screen are restyled. */
    @Test fun aFormOnScreenWhenTheThemeChangesTakesTheNewColours() {
        assets.showEditor(null)
        settle()
        theme("dark")
        dialogs.restyle()
        val (expected, drawn) = formRow(0)
        assertDrawnAs("DialogOptionsTest-form-restyled", expected, drawn)
    }

    /** On a screen tall enough for the whole of «Внешний вид», so that no part of the row is scrolled away. */
    @Config(qualifiers = "h1600dp")
    @Test
    fun appearanceCurrenciesAreDrawnAsOnAPage() {
        for (mode in listOf("light", "dark")) {
            theme(mode)
            settings.showAppearance()
            val (box, drawn) = drawnRow(appearance!!.window!!.decorView, Formats.CURRENCIES.size)
            val expected = pageRow(Formats.CURRENCIES, 0, box)
            assertDrawnAs("DialogOptionsTest-appearance-$mode", expected, drawn)
            dialogs.dismissAll()
        }
    }

    private companion object {
        const val PREFIX = "Валюта: "
        const val EDGE_DP = 3
        val FORM = arrayOf("USD", "RUB", "EUR")
    }
}
