package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CloudRepository
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A portfolio's name in «Новый портфель» and «Портфель» (BooksScreen.edit), as the app shows these dialogs on a phone
 * in a hand (touch mode): the field under «Название портфеля» does not have the cursor as the dialog opens (Android 9
 * and later give none at first), a tap gives it the cursor after the name wherever the finger lands, and the dialog
 * lets the keyboard open, one that starts the name with a capital. Delete with the cursor at the very start deletes
 * the letter after it. What is typed is the name «Сохранить» writes to the cloud (users/{uid}/portfolios/{id}), for a
 * new portfolio, which then opens, and for the open one, which stays. «Отмена» writes nothing; «В архив», offered for
 * the open portfolio only, asks first. In English the dialog says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BookFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** Each portfolio written, as its id and the fields written. */
    private val written = mutableListOf<Pair<String, Map<String, Any?>>>()

    /** What each cloud write answered: null for done. */
    private val answers = mutableListOf<String?>()
    private val opened = mutableListOf<String?>()

    private val repository = cloud()

    private val screen = BooksScreen(activity, kit, object : BooksScreen.Host {
        override fun books() = BOOKS
        override fun activeBook() = "trade"
        override fun repository() = repository
        override fun requireRevealed() = true
        override fun session() = BooleanSupplier { true }
        override fun open(id: String?) {
            opened += id
        }

        override fun operation(action: Consumer<CloudRepository.Completion>) = action.accept { answers += it }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun toast(message: String) = Unit
        override fun post(action: Runnable) = action.run()
    })

    /** The account's cloud, signed in as u1, where only the writes of portfolios are kept ([written]). */
    private fun cloud(): CloudRepository {
        val auth = mock(FirebaseAuth::class.java)
        val user = mock(FirebaseUser::class.java)
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val database = mock(FirebaseFirestore::class.java)
        val users = mock(CollectionReference::class.java)
        val home = mock(DocumentReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenReturn(home)
        `when`(home.collection(anyString())).thenAnswer { mock(CollectionReference::class.java) }
        val books = mock(CollectionReference::class.java)
        `when`(home.collection("portfolios")).thenReturn(books)
        `when`(books.document(anyString())).thenAnswer { call ->
            val id = call.getArgument<String>(0)
            mock(DocumentReference::class.java).also { book ->
                `when`(book.set(anyMap<String, Any?>(), any(SetOptions::class.java))).thenAnswer {
                    written += id to it.getArgument<Map<String, Any?>>(0)
                    Tasks.forResult<Void>(null)
                }
            }
        }
        return CloudRepository("u1", auth, database)
    }

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Opens the dialog for [id] (null: a new portfolio) on a phone in a hand (touch mode), its window drawn after each
     * layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(id: String?): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        screen.edit(id)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** The dialog's one text field. */
    private fun field(dialog: Dialog): UiFields.Field = UiFields.all(dialog.window!!.decorView).single()

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /**
     * A finger's tap on the dialog's field, just inside its text's start (in the first letter, where a field that
     * kept the finger's place would put the cursor before the name's end).
     */
    private fun tap(dialog: Dialog) {
        val root = dialog.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val bounds = field(dialog).bounds
        val x = bounds.left + activity.resources.displayMetrics.density * TEXT_START_DP + 2 - origin[0]
        val y = bounds.exactCenterY() - origin[1]
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    /** Types [name] in the dialog's field and taps «Сохранить». */
    private fun save(dialog: Dialog, name: String) {
        field(dialog).type(name)
        settle()
        UiDialogs.positive(dialog).press()
        settle()
    }

    /** The labels of the dialog's buttons: «Отмена», «Сохранить», then the third one, or null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    @Test fun aNewPortfolioIsNamedInItsFieldAndThenOpens() {
        val dialog = open(null)
        assertEquals("Новый портфель", UiDialogs.title(dialog))
        assertTrue(texts(dialog).contains("Название портфеля"))
        assertTrue(texts(dialog).any { it.startsWith("Отдельный портфель со своими покупками") })
        assertEquals("", field(dialog).text)
        assertNull("No cursor in the field as the dialog opens", field(dialog).cursor)
        tap(dialog)
        assertEquals("A tap gives the field the cursor", 0, field(dialog).cursor)
        assertEquals("A keyboard for a name, its first letter a capital", NAME_KEYBOARD, keyboard(dialog))
        save(dialog, "  Долгосрок  ")
        assertEquals(listOf<String?>(null), answers)
        val (id, fields) = written.single()
        assertTrue("A new id: $id", id.matches(Regex("[0-9a-f]{32}")))
        assertEquals("The name as typed, trimmed", "Долгосрок", fields["name"])
        assertEquals(listOf<String?>(id), opened)
    }

    @Test fun theOpenPortfolioShowsItsNameAndIsRenamed() {
        val dialog = open("trade")
        assertEquals("Портфель", UiDialogs.title(dialog))
        assertEquals("Трейдинг", field(dialog).text)
        assertNull("No cursor in the field as the dialog opens", field(dialog).cursor)
        tap(dialog)
        assertEquals("A tap puts the cursor after the name", "Трейдинг".length, field(dialog).cursor)
        assertEquals("A keyboard for a name, its first letter a capital", NAME_KEYBOARD, keyboard(dialog))
        save(dialog, "Трейдинг 2026")
        assertEquals(listOf<String?>(null), answers)
        assertEquals(listOf("trade" to "Трейдинг 2026"), written.map { (id, fields) -> id to fields["name"] })
        assertEquals("The open portfolio stays open", emptyList<String?>(), opened)
    }

    /**
     * Delete with the cursor at the very start of the name deletes the letter after it, however the keyboard deletes
     * (a thumb that put the cursor there still deletes, as NumberField has it); with the cursor after a letter it
     * deletes that letter. What is left is the name saved. (The system keyboard's key after a letter is not tried: the
     * field passes it on to the window, and Robolectric does not bring it back, so the text stays.)
     */
    @Test fun deleteAtTheStartDeletesTheLetterAfterIt() {
        val dialog = open("trade")
        val root = dialog.window!!.decorView
        tap(dialog)
        field(dialog).place(0)
        settle()
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("рейдинг", "ейдинг", "йдинг"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start", left, field(dialog).text)
            assertEquals("$how at the start keeps the cursor there", 0, field(dialog).cursor)
        }
        field(dialog).place("йдинг".length)
        settle()
        val afterALetter = ways - UiFields.Deleting.KEY
        for ((how, left) in afterALetter.zip(listOf("йдин", "йди"))) {
            assertTrue("$how after the name: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how after the name", left, field(dialog).text)
            assertEquals("$how after the name", left.length, field(dialog).cursor)
        }
        UiDialogs.positive(dialog).press()
        settle()
        assertEquals(listOf("trade" to "йди"), written.map { (id, fields) -> id to fields["name"] })
    }

    /** A new portfolio's dialog offers «Отмена» and «Сохранить»; the open one's «В архив» too, and nothing more. */
    @Test fun theDialogOffersCancelSaveAndForTheOpenPortfolioArchive() {
        assertEquals(listOf("Отмена", "Сохранить", null), buttons(open(null)))
        dialogs.dismissAll()
        assertEquals(listOf("Отмена", "Сохранить", "В архив"), buttons(open("trade")))
    }

    /**
     * «Отмена» closes the dialog and writes nothing. «В архив» closes it and asks first whether to archive the open
     * portfolio, writing nothing either until that is answered.
     */
    @Test fun cancelWritesNothingAndArchiveAsksFirst() {
        val cancelled = open("trade")
        field(cancelled).type("Другое имя")
        settle()
        assertTrue(UiDialogs.negative(cancelled).press())
        settle()
        assertFalse("«Отмена» closes the dialog", cancelled.isShowing)
        val archived = open("trade")
        assertTrue(UiDialogs.neutral(archived).press())
        settle()
        assertFalse("«В архив» closes the dialog", archived.isShowing)
        val asked = ShadowDialog.getLatestDialog()
        assertTrue("The question is open", asked.isShowing)
        assertEquals("Убрать портфель «Трейдинг» в архив?", UiDialogs.title(asked))
        assertEquals("Nothing is written", emptyList<Pair<String, Map<String, Any?>>>(), written)
        assertEquals("Nothing opens", emptyList<String?>(), opened)
    }

    @Test fun theDialogIsDrawnByCompose() {
        assertEquals(listOf("KitDialog", "KitDialog"), listOf(null, "trade").map { id ->
            open(id).javaClass.simpleName.also { dialogs.dismissAll() }
        })
    }

    /** A dialog without a text field in its view at first keeps the keyboard away from its window (AlertController). */
    @Test fun theKeyboardCanOpenInTheDialog() {
        for (id in listOf(null, "trade")) {
            val flags = open(id).window!!.attributes.flags
            assertEquals("Window flags for $id", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            dialogs.dismissAll()
        }
    }

    @Test fun inEnglishTheDialogSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open(null)
        assertEquals("New portfolio", UiDialogs.title(dialog))
        assertTrue(texts(dialog).contains("Portfolio name"))
        assertEquals("Save", UiDialogs.positive(dialog).text)
        save(dialog, "Long term")
        assertEquals("Long term", written.single().second["name"])
    }

    private companion object {
        val BOOKS = listOf(CloudRepository.Book("trade", "Трейдинг"), CloudRepository.Book("old", "Старый", true))

        /** Plain text whose sentences start with a capital, without corrections. */
        const val NAME_KEYBOARD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
