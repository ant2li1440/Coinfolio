package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.ui.kit.KitEyeSamples
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
import org.robolectric.shadows.ShadowDialog

/**
 * The switches, choices, check boxes and slider of the settings dialogs, pixel for pixel as the dialog shows them: in
 * «Внешний вид» the light and dark themes (the one in use chosen), the example of a page with the eye closed as each
 * choice leaves it, the interface animation on and rounding off, the display currency's button («USD — доллар США»,
 * which opens the list of currencies), the artworks on, their change at launch chosen and a fixed artwork not, a
 * category checked and one unchecked, and the artworks' strength; in
 * «Уведомления» the daily summary off. In the light and dark themes, in English, with larger type and with the
 * largest type on Android 14. Each is recorded in dialog-controls/ from the platform's controls, so they can be drawn
 * another way (by Compose) and shown to look the same; the currency's button and the eye's example were
 * recorded as Compose draws them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogControlsLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val settings = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = SettingsViewModel(AppContainer.of(activity).settings)
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun show(dialog: Dialog) = dialogs.show(dialog)
        override fun render() = Unit
        override fun recreate() = Unit
        override fun requestNotifications() = Unit
        override fun setAppearance(mode: String) = Unit
        override fun setDisplayCurrency(code: String) = Unit
        override fun formatChanged() = Unit
        override fun versionName() = "9.9.9"
    })

    /**
     * A control: the one that says [label] (the slider: the one a screen reader calls so), in the dialog [open]
     * opens with the settings as they are at first, changed as [set] changes them. A control is drawn as it is when
     * the dialog opens, not as it turns over: an animation the platform draws on its own (a check box's tick) does not
     * run here. A button ([button]) says what [button] gives in the language in use, a text no resource of the app
     * gives («USD — доллар США»), and so does a picture with words for a screen reader.
     */
    private class Scene(
        val name: String,
        val label: String,
        val open: (SettingsDialogs) -> Unit,
        val slider: Boolean = false,
        val set: (ComponentActivity) -> Unit = {},
        val button: ((ComponentActivity) -> String)? = null,
    )

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /**
     * Opens the dialog of [scene] in [theme] on a phone in a hand (touch mode), with the settings as they are at first:
     * amounts not rounded, the animation on, the artworks on, changed at launch, of every category, at intensity 45.
     */
    private fun open(scene: Scene, theme: String): View {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        Formats.rounded = false
        motion.setEnabled(true)
        LivingArt.setEnabled(activity, true)
        LivingArt.setMode(activity, LivingArt.MODE_LAUNCH)
        LivingArt.setCategories(activity, LivingArt.CATEGORIES.keys)
        LivingArt.setIntensity(activity, INTENSITY)
        AppContainer.of(activity).settings.setEyeKeepsPercents(false)
        scene.set(activity)
        theme(theme)
        scene.open(settings)
        settle()
        return ShadowDialog.getLatestDialog().window!!.decorView
    }

    /** What the control of [scene] says in the language in use. */
    private fun said(scene: Scene): String = scene.button?.invoke(activity) ?: shownText(scene.label)

    /** Where the control of [scene] is on screen under [root]. */
    private fun place(root: View, scene: Scene): Rect {
        val label = said(scene)
        return when {
            scene.button != null ->
                UiNodes.find(root, label)?.bounds ?: UiNodes.tagged(root, KitEyeSamples.TAG).single()
            scene.slider -> UiToggles.sliders(root).single { it.description == label }.bounds
            else -> UiToggles.find(root, label).bounds
        }
    }

    /**
     * The control of [scene] in the dialog under [root], brought into view and drawn as the dialog shows it: the form
     * scrolls itself (drawn by Compose) as its ScrollView scrolled to a child's rectangle.
     */
    private fun capture(root: View, scene: Scene): Bitmap {
        UiScroll.bringIntoSight(root, said(scene))
        settle()
        val shown = place(root, scene)
        val drawn = drawn(root)
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        shown.offset(-origin[0], -origin[1])
        assertTrue("${scene.name}: the control is in view", shown.top >= 0 && shown.bottom <= drawn.height)
        return Bitmap.createBitmap(drawn, shown.left, shown.top, shown.width(), shown.height())
    }

    /** The dialog's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.findFocus()?.clearFocus()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Holds the control [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("DialogControlsLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        Formats.currency = "USD"
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme), scene), out)?.let { wrong += it }
            }
        }
        // A control not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to dialog-controls/.
        assertEquals("Controls not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyControlIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * «Внешний вид» stays open while the theme changes under it («Авто» follows the system): its controls are drawn
     * restyled in the new theme, and are recorded as `dark-ru-restyled-*.png`.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItsControlsRestyled() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        Formats.currency = "USD"
        val wrong = mutableListOf<String>()
        for (scene in SCENES.filter { it.open === APPEARANCE }) {
            val root = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-restyled-${scene.name}", capture(root, scene), out)?.let { wrong += it }
        }
        assertEquals("Controls not drawn restyled as recorded", emptyList<String>(), wrong)
    }

    /**
     * «Анимация интерфейса» turned off and on again: once its thumb has slid back and changed back, the switch is drawn
     * as it was when the dialog opened (light-ru-motion.png).
     */
    @Test fun aSwitchTurnedOffAndOnAgainIsDrawnAsItOpened() {
        Formats.currency = "USD"
        val scene = SCENES.single { it.name == "motion" }
        val root = open(scene, "light")
        repeat(2) {
            assertTrue(UiToggles.find(root, scene.label).click())
            settle()
        }
        assertTrue(UiToggles.find(root, scene.label).on)
        assertEquals(null, compare("light-ru-motion", capture(root, scene), null))
    }

    private companion object {
        /** Where the pictures are recorded: one for each control, look and language, as `light-ru-motion.png`. */
        const val FOLDER = "dialog-controls"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        /** The artworks' intensity at first (the slider shows it less 10). */
        const val INTENSITY = 45

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val APPEARANCE: (SettingsDialogs) -> Unit = { it.showAppearance() }
        val NOTIFICATIONS: (SettingsDialogs) -> Unit = { it.showNotifications() }

        /** The artworks of every category but black granite: its check box unchecked. */
        val NO_GRANITE: (ComponentActivity) -> Unit = {
            LivingArt.setCategories(it, LivingArt.CATEGORIES.keys - "granite_black")
        }

        /** The eye told to leave the percents. */
        val LEAVES_PERCENTS: (ComponentActivity) -> Unit = {
            AppContainer.of(it).settings.setEyeKeepsPercents(true)
        }

        val SCENES = listOf(
            Scene("theme-light", "Светлая", APPEARANCE),
            Scene("theme-dark", "Тёмная", APPEARANCE),
            Scene("eye-amounts", "Пример", APPEARANCE, set = LEAVES_PERCENTS, button = {
                Texts.get(it, R.string.eye_sample_amounts)
            }),
            Scene("eye-all", "Пример", APPEARANCE, button = { Texts.get(it, R.string.eye_sample_all) }),
            Scene("motion", "Анимация интерфейса", APPEARANCE),
            Scene("rounding", "Округлять суммы", APPEARANCE),
            Scene("currency", "USD — доллар США", APPEARANCE, button = { DisplayCurrencies.row(it, "USD") }),
            Scene("art", "Показывать изображения", APPEARANCE),
            Scene("art-launch", "Смена при запуске", APPEARANCE),
            Scene("art-fixed", "Постоянное изображение", APPEARANCE),
            Scene("category-on", "Белый мрамор", APPEARANCE),
            Scene("category-off", "Чёрный гранит", APPEARANCE, set = NO_GRANITE),
            Scene("intensity", "Интенсивность изображений", APPEARANCE, slider = true),
            Scene("daily", "Ежедневная сводка", NOTIFICATIONS),
        )
    }
}
