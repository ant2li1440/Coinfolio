package com.coinfolio.portfolio

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * What the frame of each kind of dialog shows, pixel for pixel as the app shows it: its window with the title, the
 * message, the list of choices (to pick one, or one of them checked) or the place of a form, and the buttons under
 * them. Each kind as the app has it: «Удалить покупку?» (a question with two answers), «Уведомления выключены» (a
 * message with one), «Экспорт» (choices), «Порядок покупок» (one choice checked), «Выберите монету» (a form with
 * three buttons) and «Изменить актив» (a form on the whole screen); the fields of forms are left out, as other tests
 * draw them. In the light and dark themes, in English, and with the system's type made larger. Each is recorded in
 * dialog-frames/, so the frames can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogFrameLookTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /**
     * A dialog the app shows, by its name in the pictures, as the app builds it; [whole] when it is a form shown on the
     * whole screen (AccountDialogs.showForm).
     */
    private class Scene(
        val name: String,
        val whole: Boolean = false,
        val build: (AlertDialog.Builder) -> AlertDialog.Builder,
    )

    private val scenes = listOf(
        Scene("question") {
            it.setTitle("Удалить покупку?")
                .setMessage("Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ -> }
        },
        Scene("message") {
            it.setTitle("Уведомления выключены")
                .setMessage(
                    "Android не разрешил приложению показывать уведомления. " +
                        "Включить их можно в настройках телефона: Приложения → Coinfolio → Уведомления.",
                )
                .setPositiveButton("Понятно", null)
        },
        Scene("choices") {
            it.setTitle("Экспорт").setItems(EXPORTS) { _, _ -> }.setNegativeButton("Отмена", null)
        },
        Scene("checked") {
            it.setTitle("Порядок покупок")
                .setSingleChoiceItems(arrayOf("Сначала новые", "Сначала старые"), 0) { _, _ -> }
                .setNegativeButton("Закрыть", null)
        },
        Scene("form") {
            // In place of the form's fields, room as high as a field: only the frame round it is drawn here.
            val place = FrameLayout(activity).apply { minimumHeight = kit.dp(FIELD_DP) }
            it.setTitle("Выберите монету").setView(place)
                .setPositiveButton("Продолжить") { _, _ -> }
                .setNeutralButton("Добавить монету") { _, _ -> }
                .setNegativeButton("Отмена", null)
        },
        Scene("whole-form", whole = true) {
            it.setTitle("Изменить актив").setView(FrameLayout(activity).apply { minimumHeight = kit.dp(FIELD_DP) })
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null)
                .setNeutralButton("Удалить") { _, _ -> }
        },
    )

    @Before fun russian() = I18n.use(false)

    /**
     * Closes what the test opened. Nothing here is drawn by Compose, so the test does not wait for it: Compose's test
     * rule waits two seconds for it each time when nothing of it is on screen.
     */
    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        shadowOf(Looper.getMainLooper()).idle()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** Opens the dialog of [scene] in [theme] on a phone in a hand (touch mode), its window drawn after each layout. */
    private fun open(scene: Scene, theme: String): AlertDialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        val built = scene.build(dialogs.builder())
        val dialog = if (scene.whole) built.create().also(dialogs::showForm) else built.show()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The dialog's window, drawn as it is on screen: all of the frame. */
    private fun capture(dialog: AlertDialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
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
        val kept = DrawnPictures.keepIfDifferent("DialogFrameLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            I18n.use(english)
            for (scene in scenes) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, capture(open(scene, theme)), out)?.let { wrong += it }
            }
        }
        // A dialog not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to dialog-frames/.
        assertEquals("Dialogs not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyKindOfDialogIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    /**
     * A dialog stays open while the theme changes under it («Авто» follows the system): it then shows just what it
     * shows when opened in the new theme, as `dark-ru-*.png`.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesIsDrawnAsOneOpenedInTheNewTheme() {
        I18n.use(false)
        val wrong = scenes.mapNotNull { scene ->
            val dialog = open(scene, "light")
            theme("dark")
            dialogs.restyle()
            settle()
            compare("dark-ru-${scene.name}", capture(dialog), null)
        }
        assertEquals("Dialogs not drawn as in the new theme after it changed", emptyList<String>(), wrong)
    }

    /**
     * The rows of a list of choices are made after the dialog is styled, as the list is laid out, and again as it
     * scrolls: each is in the colour of the theme's text all the same. In the dark theme they were left black.
     */
    @Test fun rowsOfAListAreInTheColourOfTheThemeAsTheyAreMade() {
        val many = Scene("many") {
            it.setTitle("Восстановить").setItems(Array(ROWS) { row -> "Копия ${row + 1}" }) { _, _ -> }
        }
        val dialog = open(many, "dark")
        val list = dialog.listView
        assertEquals("Rows of the list when it opens", listOf(kit.ink), rowColours(list))
        list.setSelection(ROWS - 1)
        settle()
        assertEquals("The last row on screen", ROWS - 1, list.lastVisiblePosition)
        assertEquals("Rows made as the list scrolled", listOf(kit.ink), rowColours(list))
    }

    /** The colours of the rows of [list] on screen, each once. */
    private fun rowColours(list: ListView): List<Int> {
        assertTrue("Rows on screen", list.childCount > 0)
        return (0 until list.childCount).map { (list.getChildAt(it) as TextView).currentTextColor }.distinct()
    }

    private companion object {
        /** Where the pictures are recorded: one for each dialog, look and language, as `light-ru-question.png`. */
        const val FOLDER = "dialog-frames"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The choices of «Экспорт», as the purchases page offers them. */
        val EXPORTS = arrayOf("Excel (.xlsx) — таблицы для просмотра", "JSON — резервная копия для импорта")

        const val FIELD_DP = 56
        const val ROWS = 40
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        /** The looks and languages: the light and dark themes in Russian, the light one in English. */
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
