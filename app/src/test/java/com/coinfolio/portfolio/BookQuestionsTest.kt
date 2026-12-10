package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CloudRepository
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The questions «Портфели» asks before a portfolio goes: «Убрать портфель «…» в архив?» (from «В архив» in the open
 * portfolio's «Портфель») and «Удалить «…» навсегда?» (from «Удалить навсегда» in the archive). Each says what will
 * happen and offers to go back; only the answer that goes on archives (and opens the main portfolio) or deletes, and
 * only that portfolio. In English they say so too. They are drawn by Compose (KitDialog), and read here as a person
 * sees them (UiDialogs), so these tests held for the platform's dialogs before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BookQuestionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** The app's dialogs: translated and in the theme's colours. */
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** The account's cloud: what is archived or deleted is asked of it. */
    private val repository = mock(CloudRepository::class.java)
    private var sameAccount = true
    private val opened = mutableListOf<String?>()

    private val screen = BooksScreen(activity, kit, object : BooksScreen.Host {
        override fun books() = BOOKS
        override fun activeBook() = "trade"
        override fun repository() = repository
        override fun requireRevealed() = true
        override fun session() = BooleanSupplier { sameAccount }
        override fun open(id: String?) {
            opened += id
        }

        override fun operation(action: Consumer<CloudRepository.Completion>) = Unit
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun toast(message: String) = Unit
        override fun post(action: Runnable) = action.run()
    })

    /** In Russian, on a phone in a hand (touch mode), where a form's field has no cursor as it opens. */
    @Before fun russian() {
        I18n.use(false)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    }

    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so a dialog's motion ends (as BookFormTest does). */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The dialog shown last. */
    private fun latest(): Dialog {
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its buttons from the one that goes back. */
    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).text,
        UiDialogs.positive(dialog).text,
    )

    private fun press(button: UiDialogs.Button) {
        button.press()
        settle()
    }

    /**
     * «Портфель» of the open portfolio → «В архив»: the question it asks. The form's window is drawn after each layout,
     * as on a device: its name field, drawn by Compose, waits for that (WindowFrames).
     */
    private fun askToArchive(): Dialog {
        screen.edit("trade")
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        press(UiDialogs.neutral(latest()))
        return latest()
    }

    /** «Портфели» → «Архив · 1» → «Старый» → «Удалить навсегда»: the question it asks. */
    private fun askToDeleteForever(): Dialog {
        screen.showList()
        assertTrue(UiDialogs.choose(latest(), 2)) // «Архив · 1»
        assertTrue(UiDialogs.choose(latest(), 0)) // «Старый»
        assertTrue(UiDialogs.choose(latest(), 1)) // «Удалить навсегда»
        return latest()
    }

    @Test fun archivingAsksFirstAndArchivesOnlyOnYes() {
        val question = askToArchive()

        assertEquals(listOf("Убрать портфель «Трейдинг» в архив?", ARCHIVE_TEXT, "Отмена", "В архив"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        verify(repository, never()).archiveBook(anyString(), anyBoolean(), any())
        assertEquals("«Отмена» stays in the portfolio", emptyList<String?>(), opened)

        press(UiDialogs.positive(askToArchive()))
        verify(repository).archiveBook(eq("trade"), eq(true), any())
        assertEquals("The main portfolio opens", listOf<String?>(null), opened)
    }

    @Test fun anArchiveAnsweredAfterTheAccountChangedDoesNothing() {
        val question = askToArchive()
        sameAccount = false
        press(UiDialogs.positive(question))
        verify(repository, never()).archiveBook(anyString(), anyBoolean(), any())
        assertEquals(emptyList<String?>(), opened)
    }

    @Test fun deletingForeverAsksFirstAndDeletesOnlyThatPortfolioOnYes() {
        val question = askToDeleteForever()

        assertEquals(listOf("Удалить «Старый» навсегда?", DELETE_TEXT, "Отмена", "Удалить навсегда"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        verify(repository, never()).deleteBookForever(anyString(), any())

        press(UiDialogs.positive(askToDeleteForever()))
        verify(repository).deleteBookForever(eq("old"), any())
    }

    @Test fun theQuestionsAreDrawnByCompose() {
        val archive = askToArchive()
        dialogs.dismissAll()
        val kinds = listOf(archive, askToDeleteForever()).map { it.javaClass.simpleName }
        assertEquals(listOf("KitDialog", "KitDialog"), kinds)
    }

    @Test fun theQuestionsAreAskedInEnglish() {
        I18n.use(true)

        val archive = said(askToArchive())
        dialogs.dismissAll()
        val delete = said(askToDeleteForever())

        assertEquals(listOf("Archive portfolio “Трейдинг”?", I18n.tr(ARCHIVE_TEXT), "Cancel", "Archive"), archive)
        assertEquals(listOf("Delete “Старый” forever?", I18n.tr(DELETE_TEXT), "Cancel", "Delete forever"), delete)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        val BOOKS = listOf(CloudRepository.Book("trade", "Трейдинг"), CloudRepository.Book("old", "Старый", true))
        const val ARCHIVE_TEXT = "Портфель исчезнет из списка, но все покупки и операции сохранятся. " +
            "Вернуть его можно в «Портфели → Архив». Основной портфель не изменится."
        const val DELETE_TEXT = "Будут удалены все покупки, операции и другие активы этого портфеля — " +
            "с телефона и из облака. Это нельзя отменить."
    }
}
