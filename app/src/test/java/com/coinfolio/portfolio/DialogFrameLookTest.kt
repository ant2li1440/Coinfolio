package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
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
 * What the frame of each kind of dialog shows, pixel for pixel as the app shows it: its window with the title, the
 * message, the list of choices (to pick one, or one of them checked) or the place of a form, and the buttons under
 * them. Each kind as the app has it: «Удалить покупку?» (a question with two answers), «Уведомления выключены» (a
 * message with one), «Экспорт» (choices), «Порядок покупок» (one choice checked), «Аккаунт и синхронизация» (choices
 * under a title that says more on its second line), «Выберите монету» (a form with three buttons), «Изменить актив» (a
 * form on the whole screen) and «Указать фактический остаток» (one whose title fits across the screen but not across a
 * dialog as wide as its content); the fields of forms are left out, as other tests draw them. In the light and dark
 * themes, in English, and with the system's type made larger. Each is recorded in dialog-frames/, so the frames
 * can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class DialogFrameLookTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** A dialog the app shows, by its name in the pictures, opened as the app opens it. */
    private class Scene(val name: String, val open: () -> Dialog)

    /** A dialog built by the platform's AlertDialog, as [build] sets it up, and shown. */
    private fun platform(name: String, build: (AlertDialog.Builder) -> AlertDialog.Builder) =
        Scene(name) { build(dialogs.builder(activity)).show() }

    /** A form shown on the whole screen (AccountDialogs.showForm). */
    private fun wholeForm(name: String, build: (AlertDialog.Builder) -> AlertDialog.Builder) =
        Scene(name) { build(dialogs.builder(activity)).create().also(dialogs::showForm) }

    /** A question or message drawn by Compose (KitDialog), as [build] sets it up, and shown. */
    private fun drawn(name: String, build: (KitDialog.Builder) -> KitDialog.Builder) =
        Scene(name) { build(dialogs.question()).show() }

    /** A form drawn by Compose (KitDialog), shown on the whole screen (AccountDialogs.showForm). */
    private fun drawnWholeForm(name: String, build: (KitDialog.Builder) -> KitDialog.Builder) =
        Scene(name) { build(dialogs.question()).create().also(dialogs::showForm) }

    /** A form of nothing but room as high as a field, for a dialog drawn by Compose. */
    private fun room() = DialogForms.room(activity, kit.formLook(), kit.dp(FIELD_DP))

    /**
     * [text] in the language the app shows: the app gives a dialog its texts so (from its resources), and the dialog
     * says them as given. Each scene gives its texts so as it opens, in the language of the run; a title of two lines
     * is two texts of the app.
     */
    private fun said(text: String): String = text.lines().joinToString("\n") { shownText(it) }

    private val scenes = listOf(
        platform("question") {
            it.setTitle(said(QUESTION)).setMessage(said(QUESTION_TEXT))
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Удалить")) { _, _ -> }
        },
        platform("message") {
            it.setTitle(said(MESSAGE)).setMessage(said(MESSAGE_TEXT)).setPositiveButton(said("Понятно"), null)
        },
        platform("choices") {
            it.setTitle(said("Экспорт")).setItems(EXPORTS.map { said(it) }.toTypedArray()) { _, _ -> }
                .setNegativeButton(said("Отмена"), null)
        },
        platform("checked") {
            it.setTitle(said("Порядок покупок"))
                .setSingleChoiceItems(arrayOf(said("Сначала новые"), said("Сначала старые")), 0) { _, _ -> }
                .setNegativeButton(said("Закрыть"), null)
        },
        platform("titled-list") {
            // A list whose title says more on a second line, as «Аккаунт и синхронизация» (SettingsPage.showActions).
            it.setTitle(said(TITLED_LIST)).setItems(arrayOf(said("Выйти из аккаунта"))) { _, _ -> }
                .setNegativeButton(said("Закрыть"), null)
        },
        platform("form") {
            // In place of the form's fields, room as high as a field: only the frame round it is drawn here.
            val place = FrameLayout(activity).apply { minimumHeight = kit.dp(FIELD_DP) }
            it.setTitle(said("Выберите монету")).setView(place)
                .setPositiveButton(said("Продолжить")) { _, _ -> }
                .setNeutralButton(said("Добавить монету")) { _, _ -> }
                .setNegativeButton(said("Отмена"), null)
        },
        wholeForm("whole-form") {
            it.setTitle(said("Изменить актив"))
                .setView(FrameLayout(activity).apply { minimumHeight = kit.dp(FIELD_DP) })
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Сохранить"), null)
                .setNeutralButton(said("Удалить")) { _, _ -> }
        },
        wholeForm("whole-form-long-title") {
            // On the whole screen the title has all of it: one line, in full size, as the platform drew it.
            it.setTitle(said(LONG_FORM_TITLE)).setView(FrameLayout(activity).apply { minimumHeight = kit.dp(FIELD_DP) })
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Проверить разницу"), null)
        },
    )

    /**
     * The question, the message, the lists and the forms drawn by Compose: each is to look just as the platform drew
     * it.
     */
    private val drawnScenes = listOf(
        drawn("question") {
            it.setTitle(said(QUESTION)).setMessage(said(QUESTION_TEXT))
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Удалить")) { _, _ -> }
        },
        drawn("message") {
            it.setTitle(said(MESSAGE)).setMessage(said(MESSAGE_TEXT)).setPositiveButton(said("Понятно"), null)
        },
        drawn("choices") {
            it.setTitle(said("Экспорт")).setItems(EXPORTS.map { said(it) }.toTypedArray()) { _, _ -> }
                .setNegativeButton(said("Отмена"), null)
        },
        drawn("checked") {
            it.setTitle(said("Порядок покупок"))
                .setSingleChoiceItems(arrayOf(said("Сначала новые"), said("Сначала старые")), 0) { _, _ -> }
                .setNegativeButton(said("Закрыть"), null)
        },
        drawn("titled-list") {
            it.setTitle(said(TITLED_LIST)).setItems(arrayOf(said("Выйти из аккаунта"))) { _, _ -> }
                .setNegativeButton(said("Закрыть"), null)
        },
        drawn("form") {
            // In place of the form's fields, room as high as a field, as the platform's dialog has.
            it.setTitle(said("Выберите монету")).setForm(room())
                .setPositiveButton(said("Продолжить")) { _, _ -> }
                .setNeutralButton(said("Добавить монету")) { _, _ -> }
                .setNegativeButton(said("Отмена"), null)
        },
        drawnWholeForm("whole-form") {
            it.setTitle(said("Изменить актив")).setForm(room())
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Сохранить"), null)
                .setNeutralButton(said("Удалить")) { _, _ -> }
        },
        drawnWholeForm("whole-form-long-title") {
            it.setTitle(said(LONG_FORM_TITLE)).setForm(room())
                .setNegativeButton(said("Отмена"), null).setPositiveButton(said("Проверить разницу"), null)
        },
    )

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened. */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /**
     * Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change
     * when it draws the dialog; for a platform dialog it does not wait for it (waitForIdleIfShown).
     */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** The app in [theme], as Appearance hands the palette to the kit. */
    private fun theme(theme: String) {
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
    }

    /** Opens the dialog of [scene] in [theme] on a phone in a hand (touch mode), its window drawn after each layout. */
    private fun open(scene: Scene, theme: String): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        theme(theme)
        val dialog = scene.open()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The dialog's window, drawn as it is on screen: all of the frame. */
    private fun capture(dialog: Dialog): Bitmap {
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

    private fun assertDrawnAsRecorded(
        runs: List<Pair<String, Boolean>>,
        type: String = "",
        shown: List<Scene> = scenes,
    ) {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            AppLanguage.use(english)
            for (scene in shown) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                // A picture is written once, by the platform's dialog: one drawn by Compose is only held to it.
                val written = out.takeIf { scene in scenes }
                val drawnHow = if (scene in scenes) "" else "by Compose: "
                compare(name, capture(open(scene, theme)), written)?.let { wrong += drawnHow + it }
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

    /** A question, a message and lists drawn by Compose look just as the platform drew them: the same pictures. */
    @Test fun questionsDrawnByComposeAreDrawnAsThePlatformDrewThem() =
        assertDrawnAsRecorded(RUNS, shown = drawnScenes)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun questionsDrawnByComposeWithLargerTypeAreDrawnAsThePlatformDrewThem() =
        assertDrawnAsRecorded(RUNS.take(1), "type-130-", drawnScenes)

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun questionsDrawnByComposeWithTheLargestTypeOnAndroid14AreDrawnAsThePlatformDrewThem() =
        assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-", drawnScenes)

    /**
     * A dialog stays open while the theme changes under it («Авто» follows the system): it then shows just what it
     * shows when opened in the new theme, as `dark-ru-*.png`.
     */
    @Test fun aDialogOnScreenWhenTheThemeChangesIsDrawnAsOneOpenedInTheNewTheme() {
        AppLanguage.use(false)
        val wrong = (scenes + drawnScenes).mapNotNull { scene ->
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
        val many = platform("many") {
            it.setTitle("Восстановить").setItems(Array(ROWS) { row -> "Копия ${row + 1}" }) { _, _ -> }
        }
        val list = (open(many, "dark") as AlertDialog).listView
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

        /** The question and the message, as the purchases page and the summary's switch ask and tell them. */
        const val QUESTION = "Удалить покупку?"
        const val QUESTION_TEXT = "Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии."
        const val MESSAGE = "Уведомления выключены"
        const val MESSAGE_TEXT = "Android не разрешил приложению показывать уведомления. " +
            "Включить их можно в настройках телефона: Приложения → Coinfolio → Уведомления."

        /** The title of «Аккаунт и синхронизация» with the account under it, as the settings page shows it. */
        const val TITLED_LIST = "Аккаунт и синхронизация\nЛичный аккаунт"

        /**
         * The title of the actual balance's form (OperationForms): wider than a dialog as wide as its content is first
         * laid out (the platform's preferred dialog width), narrower than the screen.
         */
        const val LONG_FORM_TITLE = "Указать фактический остаток"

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
