package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CloudRepository
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** «Портфели»: names, the list with the archive, switching, and no edits while amounts are hidden. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BooksScreenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var books = listOf(CloudRepository.Book("trade", "Трейдинг"),
        CloudRepository.Book("old", "Старый", true))
    private var active: String? = null
    private var revealed = true
    private var repository: CloudRepository? = null
    private val opened = mutableListOf<String?>()
    private var totals = 0
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val screen = BooksScreen(activity, kit, object : BooksScreen.Host {
        override fun books() = books
        override fun activeBook() = active
        override fun repository() = repository
        override fun requireRevealed() = revealed
        override fun session() = BooleanSupplier { true }
        override fun open(id: String?) { opened += id }
        override fun operation(action: Consumer<CloudRepository.Completion>) {}
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun toast(message: String) {}
        override fun post(action: Runnable) = action.run()
        override fun showTotal() {
            totals++
        }
    })

    @Before fun setUp() {
        AppLanguage.use(false)
        repository = offlineCloud("books-test")
    }

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun latest(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    /** Picks the row [index] of [list] as a finger would, and lets what it does happen. */
    private fun choose(list: Dialog, index: Int) {
        assertTrue(UiDialogs.choose(list, index))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What [list] offers: its title, its rows, the row checked (-1: none) and its buttons (null: not shown). */
    private fun offered(list: Dialog) = listOf(
        UiDialogs.title(list),
        UiDialogs.items(list),
        UiDialogs.chosen(list),
        listOf(UiDialogs.positive(list), UiDialogs.neutral(list), UiDialogs.negative(list))
            .map { it.text.takeIf { _ -> it.shown } },
    )

    @Test fun namesFallBackToMainAndPortfolio() {
        assertEquals("Основной", BooksScreen.name(activity, books, null))
        assertEquals("Трейдинг", BooksScreen.name(activity, books, "trade"))
        assertEquals("Портфель", BooksScreen.name(activity, books, "gone"))
    }

    /** In English: the names the app gives, the list's title, the archive's row and the new portfolio's button. */
    @Test fun theNamesAndTheListAreSaidInEnglish() {
        AppLanguage.use(true)
        assertEquals("Main", BooksScreen.name(activity, books, null))
        assertEquals("Portfolio", BooksScreen.name(activity, books, "gone"))
        screen.showList()
        val list = latest()
        assertEquals("Portfolios", UiDialogs.title(list))
        assertEquals(listOf("Main", "Трейдинг", "Archive · 1", "Total of all portfolios"), UiDialogs.items(list))
        assertEquals("New portfolio", UiDialogs.positive(list).text)
    }

    @Test fun theListHidesArchivedBooksBehindTheArchiveAndSwitchesOnTap() {
        screen.showList()
        val list = latest()
        assertEquals(listOf("Основной", "Трейдинг", "Архив · 1", "Итого по всем портфелям"), UiDialogs.items(list))
        // The main portfolio is open: nothing to rename.
        assertFalse(UiDialogs.neutral(list).shown)
        choose(list, 1)
        assertEquals(listOf<String?>("trade"), opened)
        assertFalse("A choice closes the list", list.isShowing)
    }

    @Test fun theListChecksTheOpenBookAndOffersANewOneOrToEditTheOpenOne() {
        active = "trade"
        screen.showList()
        val list = latest()

        assertEquals(
            listOf("Портфели", listOf("Основной", "Трейдинг", "Архив · 1", "Итого по всем портфелям"), 1,
                listOf("Новый портфель", "Изменить текущий", null)),
            offered(list),
        )
        choose(list, 1)
        assertFalse("Choosing the open book closes the list", list.isShowing)
        assertTrue("and opens nothing", opened.isEmpty())
    }

    @Test fun theListIsOfferedInEnglish() {
        AppLanguage.use(true)
        active = "trade"
        screen.showList()

        assertEquals(
            listOf("Portfolios", listOf("Main", "Трейдинг", "Archive · 1", "Total of all portfolios"), 1,
                listOf("New portfolio", "Edit current", null)),
            offered(latest()),
        )
    }

    @Test fun theArchiveListsArchivedBooks() {
        active = "trade"
        screen.showList()
        val list = latest()
        assertTrue(UiDialogs.neutral(list).shown)
        choose(list, 2)
        val archive = latest()
        assertEquals(listOf("Архив портфелей", listOf("Старый"), -1, listOf(null, null, "Закрыть")), offered(archive))
        assertTrue(opened.isEmpty())
    }

    @Test fun anArchivedBookOffersToRestoreItOrDeleteItForeverAndDeletingAsksFirst() {
        screen.showList()
        val list = latest()
        choose(list, 2)
        val archive = latest()
        choose(archive, 0)
        val actions = latest()

        assertFalse("A choice closes the archive", archive.isShowing)
        assertEquals(
            listOf("Старый", listOf("Восстановить", "Удалить навсегда"), -1, listOf(null, null, "Закрыть")),
            offered(actions),
        )
        assertEquals(
            "all three drawn by Compose",
            listOf("KitDialog", "KitDialog", "KitDialog"),
            listOf(list, archive, actions).map { it.javaClass.simpleName },
        )
        choose(actions, 1)
        val question = latest()
        assertFalse(actions.isShowing)
        assertEquals("Удалить «Старый» навсегда?", UiDialogs.title(question))
        assertTrue(opened.isEmpty())
    }

    @Test fun theArchiveIsOfferedInEnglish() {
        AppLanguage.use(true)
        screen.showList()
        choose(latest(), 2)
        val archive = latest()
        val archiveOffers = offered(archive)
        choose(archive, 0)

        assertEquals(listOf("Portfolio archive", listOf("Старый"), -1, listOf(null, null, "Close")), archiveOffers)
        assertEquals(
            listOf("Старый", listOf("Restore", "Delete forever"), -1, listOf(null, null, "Close")),
            offered(latest()),
        )
    }

    /** The last row counts all portfolios; it opens nothing and, like an edit, waits while amounts are hidden. */
    @Test fun theTotalRowShowsTheTotalUnlessAmountsAreHidden() {
        screen.showList()
        val list = latest()
        choose(list, 3)
        assertEquals(1, totals)
        assertFalse("A choice closes the list", list.isShowing)
        assertTrue(opened.isEmpty())

        revealed = false
        screen.showList()
        choose(latest(), 3)
        assertEquals(1, totals)
    }

    /** With no other portfolio open the total would be the main one again: no row for it. */
    @Test fun noTotalRowWithoutAnotherOpenPortfolio() {
        books = listOf(CloudRepository.Book("old", "Старый", true))
        screen.showList()
        assertEquals(listOf("Основной", "Архив · 1"), UiDialogs.items(latest()))
        dialogs.dismissAll()

        books = emptyList()
        screen.showList()
        assertEquals(listOf("Основной"), UiDialogs.items(latest()))
    }

    @Test fun nothingOpensWithoutAnAccountOrWhileAmountsAreHidden() {
        repository = null
        screen.showList()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowDialog.getLatestDialog())
        repository = offlineCloud("books-test")
        revealed = false
        screen.edit(null)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowDialog.getLatestDialog())
    }
}
