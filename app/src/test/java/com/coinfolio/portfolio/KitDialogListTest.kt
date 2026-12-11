package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.content.DialogInterface
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.kitDialogRowTag
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
 * A list of choices drawn by Compose (KitDialog, made by AccountDialogs.question) acts as the platform's AlertDialog's
 * did: a tap on a row of a list of actions tells its listener which and closes the dialog, one on a row of a list to
 * pick one of checks the row and tells the listener, the dialog staying open; the rows read as the platform's,
 * in the app's language; a long list scrolls, and a row checked far down shows where the platform showed it. Each is
 * held to the platform's own dialog, built alike. How it looks is DialogFrameLookTest's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KitDialogListTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val said = mutableListOf<String>()

    @Before fun russian() {
        I18n.use(false)
        kit.setPalette(AuroraTheme.light())
    }

    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** What a tap on [row] tells, with whether the dialog was still open then. */
    private fun told(dialog: DialogInterface, row: Int) {
        said += "row $row ${(dialog as Dialog).isShowing}"
    }

    /**
     * [russian] in the language the app shows: the app gives a dialog its texts so (from its resources), and the
     * dialog says them as given.
     */
    private fun appText(russian: String): String = I18n.tr(russian) ?: russian

    /** The texts [rows] give in Russian, in the language the app shows. */
    private fun appTexts(rows: Array<CharSequence>) = Array<CharSequence>(rows.size) { appText(rows[it].toString()) }

    /** «Экспорт»: a list of actions with «Отмена», drawn by Compose ([drawn]) or by the platform, shown. */
    private fun exports(drawn: Boolean): Dialog {
        val title = appText("Экспорт")
        val cancel = appText("Отмена")
        val dialog = if (drawn) {
            dialogs.question().setTitle(title).setItems(appTexts(EXPORTS), ::told).setNegativeButton(cancel, null)
                .setOnDismissListener { said += "close" }.show()
        } else {
            dialogs.builder(activity).setTitle(title).setItems(appTexts(EXPORTS), ::told)
                .setNegativeButton(cancel, null).setOnDismissListener { said += "close" }.show()
        }
        settle()
        return dialog
    }

    /** «Порядок покупок»: a list to pick one of, the first row checked, with «Закрыть», drawn so or by the platform. */
    private fun order(drawn: Boolean): Dialog {
        val title = appText("Порядок покупок")
        val close = appText("Закрыть")
        val dialog = if (drawn) {
            dialogs.question().setTitle(title).setSingleChoiceItems(appTexts(ORDERS), 0, ::told)
                .setNegativeButton(close, null).setOnDismissListener { said += "close" }.show()
        } else {
            dialogs.builder(activity).setTitle(title).setSingleChoiceItems(appTexts(ORDERS), 0, ::told)
                .setNegativeButton(close, null).setOnDismissListener { said += "close" }.show()
        }
        settle()
        return dialog
    }

    /** A list of [ROWS] copies to pick one of, the row [checked] checked, drawn so or by the platform. */
    private fun copies(drawn: Boolean, checked: Int): Dialog {
        val rows = Array<CharSequence>(ROWS) { "Копия ${it + 1}" }
        val dialog = if (drawn) {
            dialogs.question().setTitle("Восстановить").setSingleChoiceItems(rows, checked, null).show()
        } else {
            dialogs.builder(activity).setTitle("Восстановить").setSingleChoiceItems(rows, checked, null).show()
        }
        settle()
        return dialog
    }

    @Test fun aTapOnARowOfActionsTellsItsListenerOnTheNextTurnAndThenClosesTheDialog() {
        val dialog = exports(drawn = true)
        assertTrue(dialog is KitDialog)

        assertTrue(UiDialogs.choose(dialog, 1))
        assertEquals("nothing is told before the main thread's next turn", emptyList<String>(), said)
        settle()

        assertEquals(listOf("row 1 true", "close"), said)
        assertFalse(dialog.isShowing)
    }

    @Test fun aTapOnARowOfActionsDoesWhatThePlatformsDid() {
        val told = listOf(true, false).map { drawn ->
            said.clear()
            val dialog = exports(drawn)
            UiDialogs.choose(dialog, 0)
            settle()
            said.toList() to dialog.isShowing
        }

        assertEquals(told[1], told[0])
    }

    @Test fun aTapOnARowToPickOneOfChecksItAndTellsTheListenerLeavingTheDialogOpenAsThePlatformsDid() {
        for (drawn in listOf(true, false)) {
            said.clear()
            val dialog = order(drawn)
            assertEquals("drawn by Compose: $drawn", 0, UiDialogs.chosen(dialog))

            assertTrue(UiDialogs.choose(dialog, 1))
            settle()

            assertEquals("drawn by Compose: $drawn", 1, UiDialogs.chosen(dialog))
            assertEquals("drawn by Compose: $drawn", listOf("row 1 true"), said)
            assertTrue(dialog.isShowing)
            dialog.dismiss()
            settle()
        }
    }

    @Test fun aRowNotInTheListCannotBeTapped() {
        val dialog = exports(drawn = true)

        val missing = runCatching { UiDialogs.choose(dialog, EXPORTS.size) }.exceptionOrNull()

        assertEquals("No row ${EXPORTS.size} in the list of $dialog: it has ${EXPORTS.size}", missing?.message)
        settle()
        assertTrue(dialog.isShowing)
        assertEquals(emptyList<String>(), said)
    }

    @Test fun itsRowsReadAsThePlatformsInRussianAndInEnglish() {
        for (english in listOf(false, true)) {
            I18n.use(english)
            val read = listOf(true, false).map { drawn ->
                listOf(::exports, ::order).map { open ->
                    val dialog = open(drawn)
                    val shown = listOf(UiDialogs.title(dialog), UiDialogs.items(dialog), UiDialogs.chosen(dialog),
                        UiDialogs.negative(dialog).text, UiDialogs.message(dialog))
                    dialogs.dismissAll()
                    settle()
                    shown
                }
            }

            assertEquals("English: $english", read[1], read[0])
            val rows = read[0][0][1]
            assertEquals("English: $english", EXPORTS.map { I18n.tr(it).toString() }, rows)
        }
        assertNotEquals("the rows were said in English", EXPORTS[0], I18n.tr(EXPORTS[0]).toString())
    }

    @Test fun aRowCheckedFarDownIsShownWhereThePlatformShowsIt() {
        // The row 20 of 40 is scrolled to the top; the row 38, near the end, only as far as the list goes.
        for (checked in listOf(CHECKED_MIDWAY, CHECKED_NEAR_END)) {
            val drawn = copies(drawn = true, checked)
            val drawnRows = visibleRows(drawn)
            val drawnTop = UiNodes.tagged(drawn.window!!.decorView, kitDialogRowTag(checked)).single().top
            assertEquals(checked, UiDialogs.chosen(drawn))
            assertEquals(ROWS, UiDialogs.items(drawn).size)
            dialogs.dismissAll()
            settle()
            val platform = copies(drawn = false, checked) as AlertDialog
            val list = platform.listView
            val platformRows = (0 until list.childCount).map { "Копия ${list.firstVisiblePosition + it + 1}" }
            val platformTop = UiNodes.screenBounds(list.getChildAt(checked - list.firstVisiblePosition)).top

            assertEquals("checked: $checked", platformRows, drawnRows)
            assertEquals("checked: $checked", platformTop, drawnTop)
            dialogs.dismissAll()
            settle()
        }
    }

    @Test fun aScreenReaderHearsRowsToPickOneOfAsRadioButtonsAndRowsOfActionsAsTappable() {
        val picks = rowsHeard(order(drawn = true))
        dialogs.dismissAll()
        settle()
        val actions = rowsHeard(exports(drawn = true))

        assertEquals(listOf("RadioButton selected tap", "RadioButton - tap"), picks)
        assertEquals(listOf("- - tap", "- - tap"), actions)
    }

    /** The rows of [dialog]'s list a person sees on screen (some of each, at least), in order. */
    private fun visibleRows(dialog: Dialog): List<String> =
        UiNodes.texts(dialog.window!!.decorView).filter { !it.bounds.isEmpty && it.value.startsWith("Копия") }
            .map { it.value }

    /** How a screen reader hears each row of [dialog]'s list: its role, whether it is selected, whether it taps. */
    private fun rowsHeard(dialog: Dialog): List<String> {
        val heard = mutableListOf<String>()
        UiNodes.walk(dialog.window!!.decorView, { _, node ->
            val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
            if (tag.startsWith(kitDialogRowTag(0).dropLast(1))) {
                val role = node.config.getOrNull(SemanticsProperties.Role)
                val said = if (role == Role.RadioButton) "RadioButton" else role?.toString() ?: "-"
                val selected = if (node.config.getOrNull(SemanticsProperties.Selected) == true) "selected" else "-"
                val tap = if (node.config.getOrNull(SemanticsActions.OnClick) != null) "tap" else "-"
                heard += "$said $selected $tap"
            }
        }) { }
        return heard
    }

    private companion object {
        /** The choices of «Экспорт» and «Порядок покупок», as the purchases page offers them. */
        val EXPORTS =
            arrayOf<CharSequence>("Excel (.xlsx) — таблицы для просмотра", "JSON — резервная копия для импорта")
        val ORDERS = arrayOf<CharSequence>("Сначала новые", "Сначала старые")

        const val ROWS = 40
        const val CHECKED_MIDWAY = 20
        const val CHECKED_NEAR_END = 38
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
