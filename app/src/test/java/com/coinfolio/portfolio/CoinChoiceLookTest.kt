package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowDialog

/**
 * What the coin list of «Выберите монету» (CoinPicker.choose) shows, pixel for pixel as the app shows it: closed, with
 * the first coin (Bitcoin) and with another one chosen in it (Ethereum), and open, in its window over the dialog, each
 * coin with its ID.
 *
 * In the light and dark themes, in English, and with the system's type made larger. The activity has the app's theme,
 * as the app gives it ([AuroraTheme.applyThemeResource]): the list takes its arrow and the colour of its open window
 * from it. Each is recorded in coin-choice/ from the platform's Spinner, so the list can be drawn another way (by
 * Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinChoiceLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))

    /** Coin logos are not fetched: each coin shows its sign, the same every time. */
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val account = AccountSession(activity) { null }

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun canSave() = true
        override fun assets(): List<Portfolio.Asset> = Portfolio.ASSETS
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) = Unit
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() = Unit
    })

    /** The list closed with the coin at [chosen] in it, or [open]. */
    private class Scene(val name: String, val chosen: Int = 0, val open: Boolean = false)

    @Before fun russian() {
        I18n.use(false)
        freshAnimationClock()
    }

    /**
     * Robolectric keeps AnimationUtils' clock of the main thread from one test to the next, and the test clock starts
     * anew: a list's scroll bar shown in a frame would then fade out seconds after the test draws it. The clock is
     * started anew too, as each process of the app starts it.
     */
    private fun freshAnimationClock() {
        val state = AnimationUtils::class.java.getDeclaredField("sAnimationState").apply { isAccessible = true }
        (state.get(null) as ThreadLocal<*>).remove()
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance gives it: the activity's theme, and the palette handed to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        AuroraTheme.applyThemeResource(activity)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** Opens «Выберите монету» in [theme] on a phone in a hand (touch mode), its window drawn after each layout. */
    private fun open(theme: String): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        picker.choose {}
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The list of [dialog]: closed with the coin at [at] chosen in it (the first one: as it opened). */
    private fun choose(dialog: Dialog, at: Int) {
        if (at == 0) return
        assertTrue("The list opened", UiDropDowns.find(dialog.window!!.decorView).open())
        settle()
        assertTrue("The coin was chosen", UiDropDowns.open(ComposeWindows.windows())!!.rows[at].click())
        settle()
    }

    /** What [scene] shows in a dialog opened in [theme] (see the other capture). */
    private fun capture(scene: Scene, theme: String): Bitmap = open(theme).let { dialog ->
        choose(dialog, scene.chosen)
        capture(dialog, scene)
    }

    /** What [scene] shows: the dialog's panel with the list closed in it, or the list's own window open over it. */
    private fun capture(dialog: Dialog, scene: Scene): Bitmap {
        if (!scene.open) return drawn(panel(dialog))
        assertTrue("The list opened", UiDropDowns.find(dialog.window!!.decorView).open())
        settle()
        val list = UiDropDowns.open(ComposeWindows.windows())
        assertNotNull("The list is open over the dialog", list)
        return shown(list!!.window)
    }

    /**
     * The open list's [window] as a device shows it once it has been open a while. A device draws each frame, and the
     * scroll bar a list shows as it opens has faded out by then; here nothing has drawn the window yet, and a scroll
     * bar fades as it is drawn. So it is drawn frame by frame until it no longer changes. (Laid out again, the list
     * would show its scroll bar anew: it is not.)
     */
    private fun shown(window: View): Bitmap {
        var last = picture(window)
        repeat(SHOWN_FRAMES) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
            val next = picture(window)
            if (next.sameAs(last)) return next
            last = next
        }
        error("The open list still changes after ${SHOWN_FRAMES * STEP_MS}ms")
    }

    private fun picture(window: View): Bitmap =
        Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888).also { window.draw(Canvas(it)) }

    /** The dialog's panel: the list and the space around it. */
    private fun panel(dialog: Dialog): View = dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0)

    /** What [view] shows, drawn as its window shows it. */
    private fun drawn(view: View): Bitmap {
        val root = view.rootView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        val whole = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        return Bitmap.createBitmap(whole, at[0], at[1], view.width, view.height)
    }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. What is drawn is written to [out]. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("CoinChoiceLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(scene, theme), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-choice/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * «Выберите монету» stays open while the theme changes under it («Авто» follows the system): its list then looks
     * just as in the dialog opened in the dark theme (`dark-ru-*.png`), closed and opened after the change: the arrow,
     * the coin it shows, and the open window with every coin in it. The test records no pictures: those it is held
     * against are of the dialog opened in the dark theme.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItsListInTheNewColours() {
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open("light")
            choose(dialog, scene.chosen)
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog, scene), null)
        }
        assertEquals("Not drawn in the new colours", emptyList<String>(), wrong)
    }

    /**
     * Every coin the app knows does not fit on the screen: the list opens over the closed one and reaches down to the
     * bottom of the screen, its first coin at its top. Opened again with a coin further down chosen (XRP), it is
     * scrolled so that coin is at its top, but not past its last coin, which then ends at its bottom.
     */
    @Test fun aLongListReachesTheBottomOfTheScreenAndOpensAtTheCoinChosen() {
        val dialog = open("light")
        val choice = UiDropDowns.find(dialog.window!!.decorView)
        assertTrue(choice.open())
        settle()
        val first = UiDropDowns.open(ComposeWindows.windows())!!
        val screen = Rect().also { dialog.window!!.decorView.getWindowVisibleDisplayFrame(it) }
        assertEquals(choice.bounds.top, first.bounds.top)
        assertEquals(screen.bottom, first.bounds.bottom)
        assertEquals(first.bounds.top, first.rows.first().bounds.top)
        assertEquals(listOf("Bitcoin · BTC\nID: bitcoin"), first.rows.first().texts.filter { " · " in it })

        assertTrue(first.rows[XRP].click())
        settle()
        assertEquals(listOf("XRP · XRP"), UiDropDowns.find(dialog.window!!.decorView).shown)
        assertTrue(UiDropDowns.find(dialog.window!!.decorView).open())
        settle()
        val again = UiDropDowns.open(ComposeWindows.windows())!!
        val names = again.rows.map { row -> row.texts.single { " · " in it }.substringBefore(" · ") }
        val last = again.rows.last()
        assertEquals("Aptos", names.last())
        assertEquals(again.bounds.bottom, last.bounds.bottom)
        val xrp = again.rows[names.indexOf("XRP")]
        assertTrue("XRP is in sight", xrp.bounds.top >= again.bounds.top)
        assertTrue("Scrolled as far as XRP allows", again.rows.first().bounds.top < again.bounds.top)
        assertEquals(Portfolio.ASSETS.size - 1 - XRP, again.rows.size - 1 - names.indexOf("XRP"))
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-closed.png`. */
        const val FOLDER = "coin-choice"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** How many frames the open list is drawn at most until it no longer changes. */
        const val SHOWN_FRAMES = 30

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** Where XRP is in the list: far enough down that the list opened with it chosen is scrolled. */
        const val XRP = 5

        val SCENES = listOf(
            Scene("closed"),
            Scene("closed-other", chosen = XRP),
            Scene("open", open = true),
            Scene("open-other", chosen = XRP, open = true),
        )
    }
}
