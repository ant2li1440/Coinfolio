package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.BackupJson
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * «Локальные версии» in «Резервная копия»: the device's copies of the open portfolio and the copy chosen among
 * them, read from disk, and what becomes of what was read when it comes after the account changed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BackupVersionsTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val user = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn("a") }

    /** The open account, as the app keeps it; [AccountSession.next] is what opening another one does. */
    private val session = AccountSession(activity) { user }.apply {
        activeUid = "a"
        repository = mock(CloudRepository::class.java)
    }
    private val backups = LocalBackups(activity, "a")
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private var actions: Array<Runnable> = emptyArray()
    private val toasts = mutableListOf<String>()

    private val host = object : BackupActions.Host {
        override fun requireRevealed() = true
        override fun requireLedgerReady() = true
        override fun exportReady() = true
        override fun session() = session.session()
        override fun sessionScope() = session.scope()
        override fun amountsHidden() = false
        override fun bookName(): String? = null
        override fun purchases() = emptyList<Portfolio.Purchase>()
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun customAssets() = emptyList<Portfolio.Asset>()
        override fun otherAssets() = emptyList<Portfolio.OtherAsset>()
        override fun snapshot(): PortfolioAnalytics.Snapshot = error("not used here")
        override fun asset(coin: String): Portfolio.Asset = error("not used here")
        override fun quote(coin: String): Double? = null
        override fun checkBalances(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
        ) = Unit
        override fun importPortfolio(
            purchases: List<Portfolio.Purchase>,
            assets: List<Portfolio.Asset>,
            operations: List<Portfolio.BalanceOperation>,
        ) = Unit
        override fun backups() = backups
        override fun requestFile(kind: Int, intent: Intent) = Unit
        override fun requestFolder(intent: Intent) = Unit
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun formLook() = kit.formLook()
        override fun showForm(dialog: KitDialog) = dialogs.showForm(dialog)
        override fun showActions(title: String, message: String?, labels: Array<String>, actions: Array<Runnable>) {
            this@BackupVersionsTest.actions = actions
        }
        override fun toast(message: String) {
            toasts += message
        }
        override fun privateMessage(message: String) = message
    }

    /** Where the copies are read from disk: the reading waits there until the test lets it answer. */
    private val disk = StandardTestDispatcher()
    private val copies = BackupActions(activity, host, disk)

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceFiles(BackupFiles(activity.contentResolver, disk))
    }

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** «Резервная копия» → «Локальные версии». */
    private fun openVersions() {
        copies.showSettings()
        actions[0].run()
    }

    /** The disk answers what was asked so far, and the screen hears it. */
    private fun answer() {
        disk.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** One copy of an empty portfolio on the device, as the daily backup leaves it. */
    private fun oneCopy() {
        backups.stageIfChanged(BackupJson(mutableListOf(), mutableListOf(), mutableListOf()))
        backups.archive()
        assertEquals(1, backups.versions().size)
    }

    /** The dialog shown last: the list of copies, once it is shown. */
    private fun shownList(): Dialog? = ShadowDialog.getLatestDialog()

    /** The list of copies is open, and the first copy in it is chosen. */
    private fun chooseTheCopy() {
        openVersions()
        answer()
        assertTrue(UiDialogs.choose(shownList(), 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The question asked before a copy is imported, if one is on screen. */
    private fun importQuestion(): Dialog? = ShadowDialog.getLatestDialog()
        ?.takeIf { it.isShowing && UiDialogs.title(it) == "Импортировать портфель?" }

    /** The device's copy no longer matches its name: it was damaged. */
    private fun damage() = backups.versions().single().writeText("{}")

    @Test fun theSameAccountIsToldThereAreNoCopiesYet() {
        openVersions()
        answer()
        assertEquals(listOf("Локальных копий пока нет."), toasts)
        assertNull(shownList())
    }

    @Test fun theSameAccountGetsTheListOfItsCopies() {
        oneCopy()
        openVersions()
        answer()
        val list = shownList()
        assertTrue("The list is shown", list != null && list.isShowing)
        assertEquals("drawn by Compose", "KitDialog", list!!.javaClass.simpleName)
        assertEquals("Восстановить локальную копию", UiDialogs.title(list))
        assertEquals(1, UiDialogs.items(list).size)
        assertEquals("Отмена", UiDialogs.negative(list).text)
        assertEquals(emptyList<String>(), toasts)
    }

    @Test fun theListOfCopiesIsOfferedInEnglish() {
        AppLanguage.use(true)
        oneCopy()
        openVersions()
        answer()
        val list = shownList()

        assertEquals("Restore a local backup", UiDialogs.title(list))
        assertEquals(1, UiDialogs.items(list).size)
        assertEquals("Cancel", UiDialogs.negative(list).text)
    }

    @Test fun cancelClosesTheListOfCopiesAndReadsNothing() {
        oneCopy()
        openVersions()
        answer()
        val list = shownList()!!

        assertTrue(UiDialogs.negative(list).press())
        answer()
        assertFalse(list.isShowing)
        assertNull("Nothing is offered for import", importQuestion())
    }

    @Test fun aListThatComesAfterTheAccountChangedIsDroppedAndCanBeAskedForAgain() {
        oneCopy()
        openVersions()
        session.next()
        answer()
        assertNull("Nothing is shown for the old account", shownList())
        assertEquals(emptyList<String>(), toasts)

        openVersions()
        answer()
        val list = shownList()
        assertTrue("The list is shown for the account open now", list != null && list.isShowing)
        assertEquals(1, UiDialogs.items(list).size)
    }

    @Test fun aChosenCopyIsReadAndOfferedForImportToTheSameAccount() {
        oneCopy()
        chooseTheCopy()
        assertNull("Not before the copy is read", importQuestion())
        answer()
        assertTrue("The import question is shown", importQuestion() != null)
        assertEquals(emptyList<String>(), toasts)
    }

    @Test fun aCopyReadAfterTheAccountChangedIsNotOffered() {
        oneCopy()
        chooseTheCopy()
        session.next()
        answer()
        assertNull("No import question for the old account", importQuestion())
        assertEquals(emptyList<String>(), toasts)
    }

    @Test fun aDamagedCopyIsReportedToTheSameAccount() {
        oneCopy()
        damage()
        chooseTheCopy()
        answer()
        assertEquals(listOf("Импорт не выполнен: Файл повреждён."), toasts)
        assertNull(importQuestion())
    }

    @Test fun aDamagedCopyFoundAfterTheAccountChangedIsNotReported() {
        oneCopy()
        damage()
        chooseTheCopy()
        session.next()
        answer()
        assertEquals("Nothing is said for the old account", emptyList<String>(), toasts)
    }

    @Test fun noCopiesThatComeAfterTheAccountChangedAreNotReported() {
        openVersions()
        session.next()
        answer()
        assertEquals("Nothing is said for the old account", emptyList<String>(), toasts)
    }
}
