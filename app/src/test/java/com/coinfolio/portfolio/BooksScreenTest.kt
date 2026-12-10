package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CloudRepository
import com.google.firebase.FirebaseApp
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** «Портфели»: names, the list with the archive, switching, and no edits while amounts are hidden. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BooksScreenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val books = listOf(CloudRepository.Book("trade", "Трейдинг"),
        CloudRepository.Book("old", "Старый", true))
    private var active: String? = null
    private var revealed = true
    private var repository: CloudRepository? = null
    private val opened = mutableListOf<String?>()
    private val screen = BooksScreen(activity, kit, object : BooksScreen.Host {
        override fun books() = books
        override fun activeBook() = active
        override fun repository() = repository
        override fun requireRevealed() = revealed
        override fun session() = BooleanSupplier { true }
        override fun open(id: String?) { opened += id }
        override fun operation(action: Consumer<CloudRepository.Completion>) {}
        override fun dialog() = AlertDialog.Builder(activity)
        override fun question() = KitDialog.Builder(activity) { false }
        override fun toast(message: String) {}
        override fun post(action: Runnable) = action.run()
    })

    @Before fun setUp() {
        I18n.use(false)
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        repository = CloudRepository("books-test") // constructor only: no listeners, no writes
    }

    private fun latest(): AlertDialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    private fun items(dialog: AlertDialog): List<String> {
        val adapter = dialog.listView.adapter
        return (0 until adapter.count).map { adapter.getItem(it).toString() }
    }

    @Test fun namesFallBackToMainAndPortfolio() {
        assertEquals("Основной", BooksScreen.name(books, null))
        assertEquals("Трейдинг", BooksScreen.name(books, "trade"))
        assertEquals("Портфель", BooksScreen.name(books, "gone"))
    }

    @Test fun theListHidesArchivedBooksBehindTheArchiveAndSwitchesOnTap() {
        screen.showList()
        val list = latest()
        assertEquals(listOf("Основной", "Трейдинг", "Архив · 1"), items(list))
        // The main portfolio is open: nothing to rename.
        assertFalse(UiDialogs.neutral(list).shown)
        list.listView.performItemClick(null, 1, 1)
        assertEquals(listOf<String?>("trade"), opened)
    }

    @Test fun theArchiveListsArchivedBooks() {
        active = "trade"
        screen.showList()
        val list = latest()
        assertTrue(UiDialogs.neutral(list).shown)
        list.listView.performItemClick(null, 2, 2)
        val archive = latest()
        assertEquals(listOf("Старый"), items(archive))
        assertTrue(opened.isEmpty())
    }

    @Test fun nothingOpensWithoutAnAccountOrWhileAmountsAreHidden() {
        repository = null
        screen.showList()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        repository = CloudRepository("books-test")
        revealed = false
        screen.edit(null)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
    }
}
