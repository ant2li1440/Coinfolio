package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CloudRepository
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog

/**
 * What «Новый портфель» and «Портфель» show between their title and their buttons, pixel for pixel as the dialog
 * shows it: «Название портфеля», the field (empty for a new portfolio, with the name of the open one) and, for a new
 * one, what a portfolio is. In the light and dark themes, in English, after the theme changes under the open dialog,
 * and with the system's type made larger. The field does not have the cursor (a blinking cursor would make the
 * pictures differ by when they are taken). Each is recorded in book-form/, so the field can be drawn another way (by
 * Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class BookFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** A signed-in account's cloud; nothing is saved here. */
    private val cloud = mock(CloudRepository::class.java)

    private val screen = BooksScreen(activity, kit, object : BooksScreen.Host {
        override fun books() = listOf(CloudRepository.Book("trade", "Трейдинг"))
        override fun activeBook() = "trade"
        override fun repository(): CloudRepository = cloud
        override fun requireRevealed() = true
        override fun session() = BooleanSupplier { true }
        override fun open(id: String?) = Unit
        override fun operation(action: Consumer<CloudRepository.Completion>) = Unit
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun toast(message: String) = Unit
        override fun post(action: Runnable) = action.run()
    })

    /** A dialog: the portfolio it is for (null: a new one). */
    private class Scene(val name: String, val book: String?)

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

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /**
     * Opens the dialog of [scene] in [theme], on a phone in a hand (touch mode), its window drawn after each layout as
     * on a device ([WindowFrames]), and returns it.
     */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        screen.edit(scene.book)
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    /** What [dialog] shows between its title and its buttons, the field without the cursor. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertNull("The field does not have the cursor", UiFields.all(root).single().cursor)
        val content = dialog.findViewById<View>(android.R.id.custom)
        val drawn = drawn(root)
        val at = IntArray(2).also { content.getLocationInWindow(it) }
        return Bitmap.createBitmap(drawn, at[0], at[1], content.width, content.height)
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

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("BookFormLookTest-$name", recorded, drawn)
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
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to book-form/.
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
     * The dialog stays open while the theme changes under it («Авто» follows the system): it then looks just as the
     * dialog opened in the dark theme (`dark-ru-*.png`), field and all.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesDrawsItsFieldInTheNewColours() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        I18n.use(false)
        val wrong = SCENES.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), out)
        }
        assertEquals("Fields not drawn in the new colours", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each dialog, look and language, as `light-ru-new.png`. */
        const val FOLDER = "book-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(Scene("new", null), Scene("rename", "trade"))
    }
}
