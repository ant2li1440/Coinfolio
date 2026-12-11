package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.kit.FormColumnView
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * The notes and labels in the settings dialogs, pixel for pixel as the dialog shows them: in «Внешний вид» what
 * animation and rounding do, «Валюта отображения», what the currency means, and in its part on artworks the title,
 * «Категории» and «Интенсивность»; in «Уведомления» what the daily summary says. In the light and dark themes and in
 * English. Each is recorded in dialog-notes/, so it can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogNotesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val settings = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = SettingsViewModel(SettingsRepository(activity))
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

    /** A note: the [text] it shows in the dialog [open] opens. */
    private class Scene(val name: String, val text: String, val open: (SettingsDialogs) -> Unit)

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

    /**
     * The innermost view that shows [text]: a text view, or the Compose view that draws it. A dialog drawn by Compose
     * (KitDialog) holds its form inside its own Compose view, which shows the form's texts too.
     */
    private fun holding(view: View, text: String): View? {
        val inner = (view as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { holding(group.getChildAt(it), text) }
        }
        return inner ?: view.takeIf { it is TextView || it is ComposeView }
            ?.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** Opens the dialog of [scene] in [theme]. */
    private fun open(scene: Scene, theme: String) {
        dialogs.dismissAll()
        ShadowDialog.reset()
        theme(theme)
        scene.open(settings)
        settle()
    }

    /** The form drawn as one Compose view under [view] that shows [text], or null. */
    private fun form(view: View, text: String): FormColumnView? = when (view) {
        is FormColumnView -> view.takeIf { UiNodes.texts(it, whole = true).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { form(view.getChildAt(it), text) }
        else -> null
    }

    /**
     * The note saying [text] in a form drawn as one Compose view, under [root], brought into sight and drawn: its
     * text's place with 5dp above and below (KitSpaced), where a note of a column of Views was a view of its own.
     */
    private fun note(root: View, text: String): Bitmap {
        val ends = Math.round(NOTE_ENDS_DP * activity.resources.displayMetrics.density)
        // The form scrolls itself, as its ScrollView scrolled to the note's TextView: all of it in sight.
        UiScroll.bringIntoSight(root, text, ends)
        settle()
        val drawn = drawn(root)
        val line = UiNodes.texts(root, whole = true).first { it.value == text }.bounds
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val shown = Rect(line).apply {
            offset(-origin[0], -origin[1])
            inset(0, -ends)
        }
        assertTrue("«$text» is in view", shown.top >= 0 && shown.bottom <= drawn.height)
        return Bitmap.createBitmap(drawn, shown.left, shown.top, shown.width(), shown.height())
    }

    /** The note of [scene] in the dialog on screen, as the dialog shows it. */
    private fun capture(scene: Scene): Bitmap {
        val dialog: Dialog = ShadowDialog.getLatestDialog()
        val root = dialog.window!!.decorView
        val text = I18n.tr(scene.text).orEmpty()
        if (form(root, text) != null) return note(root, text)
        val shown = holding(root, text) ?: error("${scene.name}: «$text» is not in the dialog")
        shown.requestRectangleOnScreen(Rect(0, 0, shown.width, shown.height), true)
        settle()
        val drawn = drawn(root)
        val at = IntArray(2).also { shown.getLocationInWindow(it) }
        assertTrue("${scene.name}: the note is in view", at[1] >= 0 && at[1] + shown.height <= drawn.height)
        return Bitmap.createBitmap(drawn, at[0], at[1], shown.width, shown.height)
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

    /** Holds the note [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("DialogNotesLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyNoteIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        Formats.currency = "USD"
        for ((theme, english) in RUNS) {
            I18n.use(english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                open(scene, theme)
                compare(name, capture(scene), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to dialog-notes/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    /**
     * «Внешний вид» stays open while the theme changes under it («Авто» follows the system): its notes take the
     * new colours (only the colours: the rest stays as drawn) and are recorded as `dark-ru-restyled-*.png`.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItsNotesInTheNewColours() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        Formats.currency = "USD"
        val notes = SCENES.filter { it.open === APPEARANCE }
        open(notes.first(), "light")
        theme("dark")
        dialogs.restyle()
        settle()
        val wrong = notes.mapNotNull { compare("dark-ru-restyled-${it.name.replace(' ', '-')}", capture(it), out) }
        assertEquals("Notes not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each note, look and language, as `light-ru-motion.png`. */
        const val FOLDER = "dialog-notes"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** A note has this much above and below its text (KitSpaced). */
        const val NOTE_ENDS_DP = 5

        val APPEARANCE: (SettingsDialogs) -> Unit = { it.showAppearance() }

        val SCENES = listOf(
            Scene("motion", "Плавные переходы и эффекты", APPEARANCE),
            Scene("rounding", "\$12 836 вместо \$12 835,50 и −60% вместо −59,98%", APPEARANCE),
            Scene("currency label", "Валюта отображения", APPEARANCE),
            Scene("currency note", "Суммы вводятся в USD и пересчитываются по текущему курсу.", APPEARANCE),
            Scene("art title", "Художественные изображения", APPEARANCE),
            Scene("art categories", "Категории", APPEARANCE),
            Scene("art intensity", "Интенсивность", APPEARANCE),
            Scene(
                "daily summary",
                "Раз в день: как изменился портфель за сутки и какие монеты повлияли сильнее всего. " +
                    "Если суммы скрыты, в уведомлении будут только проценты.",
            ) { it.showNotifications() },
        )
    }
}
