package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.QuotesRepository
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.LongSupplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog

/**
 * The dialogs whose buttons are on their panel, not in the dialog's row of buttons, pixel for pixel as the app shows
 * them, all of the panel: «Данные и источники» (QuoteControls) with the automatic refresh on («Каждые 5 мин» usable),
 * the same with it off (the interval unusable, its title muted), each with «Обновить котировки» under the status
 * line; and «Уведомления» (SettingsDialogs) with «Время: 09:00». In the light and dark themes, in English, after the
 * theme changes under the open dialog, and with the system's type made larger. Each is recorded in dialog-buttons/,
 * so the buttons can be drawn another way (by Compose) and shown to look the same.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogButtonsLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** Quotes are never fetched: the dialogs are only shown. */
    private val dispatcher = StandardTestDispatcher()
    private val sources = object : QuoteSources {
        override fun markets(ids: Set<String>) = CoinGeckoClient.MarketSnapshot(emptyMap(), emptyMap())
        override fun exchangePrices(ids: Set<String>): Map<String, Double> = emptyMap()
        override fun fiatRates(): Map<String, Double> = emptyMap()
    }
    private var model: QuotesViewModel? = null

    private val quotes = QuoteControls(activity, kit, object : QuoteControls.Host {
        override fun model() = model!!
        override fun active() = true
        override fun ledgerReady() = true
        override fun amountsHidden() = false
        override fun purchases() = emptyList<Portfolio.Purchase>()
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun session() = BooleanSupplier { true }
        override fun saveFiat(rates: Map<String, Double>) = Unit
        override fun quotesChanged() = Unit
        override fun missingQuotes() = emptyList<String>()
        override fun symbols(ids: List<String>) = ""
        override fun saveFresh(prices: Map<String, Double>, requested: Set<String>, at: Long) = Unit
        override fun shown(changed: Boolean) = Unit
        override fun render() = Unit
        override fun retryHistory() = Unit
        override fun openHistory() = Unit
        override fun saveAuto(on: Boolean) = Unit
        override fun saveMinutes(minutes: Int) = Unit
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: AlertDialog) = dialogs.show(dialog)
    })

    private val settings = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = SettingsViewModel(SettingsRepository(activity))
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: AlertDialog) = dialogs.show(dialog)
        override fun render() = Unit
        override fun recreate() = Unit
        override fun requestNotifications() = Unit
        override fun setAppearance(mode: String) = Unit
        override fun setDisplayCurrency(code: String) = Unit
        override fun formatChanged() = Unit
        override fun versionName() = "9.9.9"
    })

    /** A dialog: «Данные и источники» with the automatic refresh [auto] on or off, or «Уведомления». */
    private class Scene(val name: String, val auto: Boolean? = null)

    /**
     * Something drawn by Compose on screen from the start: «Данные и источники» on Views has nothing drawn by Compose,
     * and waitForIdle then waits two seconds each time for something drawn by Compose to appear.
     */
    @Before fun russian() {
        activity.setContentView(ComposeView(activity).apply { setContent {} })
        Dispatchers.setMain(dispatcher)
        I18n.use(false)
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        model?.detach()
        I18n.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
        Dispatchers.resetMain()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** Opens the dialog of [scene] in [theme], its window drawn after each layout as on a device ([WindowFrames]). */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        theme(theme)
        val auto = scene.auto
        if (auto == null) {
            settings.showNotifications()
        } else {
            model?.detach()
            model = QuotesViewModel(QuotesRepository(activity, sources, dispatcher), auto, minutes = MINUTES,
                elapsed = LongSupplier { 0L }, wall = LongSupplier { 0L })
            quotes.showSettings()
        }
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** What the dialog shows on its panel: its texts, switch and buttons, between its title and its row of buttons. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        val panel = dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0)
        val drawn = drawn(root)
        val at = IntArray(2).also { panel.getLocationInWindow(it) }
        return Bitmap.createBitmap(drawn, at[0], at[1], panel.width, panel.height)
    }

    /** The dialog's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. What is drawn is written to [out]. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("DialogButtonsLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme)), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to dialog-buttons/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    /**
     * The dialog stays open while the theme changes under it («Авто» follows the system): it then looks just as the
     * dialog opened in the dark theme (`dark-ru-*.png`), its buttons too. The test records no pictures: those it is
     * held against are of the dialog opened in the dark theme.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItInTheNewColours() {
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), null)
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each dialog, look and language, as `light-ru-sources.png`. */
        const val FOLDER = "dialog-buttons"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** How often prices are refreshed: «Каждые 5 мин». */
        const val MINUTES = 5

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("sources", auto = true),
            Scene("sources-by-hand", auto = false),
            Scene("notifications"),
        )
    }
}
