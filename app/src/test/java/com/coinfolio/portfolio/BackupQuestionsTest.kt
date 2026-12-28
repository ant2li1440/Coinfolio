package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The questions «Резервная копия» asks before it does anything with the portfolio's data: «Копировать JSON в
 * выбранную папку?» (from «Выбрать папку для копий»), «Экспортировать реальные данные?» (from «Экспорт JSON») and
 * «Импортировать портфель?» (once a chosen copy is read). Each says what will happen and offers to go back; only the
 * answer that goes on asks for a folder or a file, or imports, and only for the account that asked. In English they
 * say so too. They are drawn by Compose (KitDialog), and read here as a person sees them (UiDialogs), so these
 * tests held for the platform's dialogs before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BackupQuestionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val user = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn("a") }

    /** The open account, as the app keeps it; [AccountSession.next] is what opening another one does. */
    private val session = AccountSession(activity) { user }.apply {
        activeUid = "a"
        repository = mock(CloudRepository::class.java)
    }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** The app's dialogs, in the theme's colours. */
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val backups = LocalBackups(activity, "a")
    private var actions: Array<Runnable> = emptyArray()

    /** What was asked of the system, in turn: «folder» (the folder picker) or «file 11» (a file of that kind). */
    private val asked = mutableListOf<Pair<String, Intent>>()

    /** The ids of the records each import wrote. */
    private val imported = mutableListOf<List<String>>()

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
        ) {
            imported += purchases.map { it.id } + operations.map { it.id }
        }
        override fun backups() = backups
        override fun requestFile(kind: Int, intent: Intent) {
            asked += "file $kind" to intent
        }
        override fun requestFolder(intent: Intent) {
            asked += "folder" to intent
        }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun formLook() = kit.formLook()
        override fun showForm(dialog: KitDialog) = dialogs.showForm(dialog)
        override fun showActions(title: String, message: String?, labels: Array<String>, actions: Array<Runnable>) {
            this@BackupQuestionsTest.actions = actions
        }
        override fun toast(message: String) = error("Nothing goes wrong here: $message")
        override fun privateMessage(message: String) = message
    }

    /** Where copies are read: the reading waits there until the test lets it answer. */
    private val disk = StandardTestDispatcher()
    private val copies = BackupActions(activity, host, disk)

    /** A copy of two purchases and a fee, as «Экспорт JSON» writes one. */
    private val copy by lazy {
        folder.newFile("copy.json").apply {
            writeText(BackupJson(listOf(BUY, SECOND_BUY), emptyList(), listOf(FEE)).encode(SAVED_AT).toString(2))
        }
    }

    @Before fun russian() {
        AppLanguage.use(false)
        AppContainer.of(activity).replaceFiles(BackupFiles(activity.contentResolver, disk))
    }

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Lets what was asked show, Compose's part of it included. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** The question shown last. */
    private fun question(): Dialog {
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /**
     * What [dialog] says: its title, its message (a form's first note) and its buttons from the one that goes back.
     */
    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog) ?: UiNodes.texts(dialog.window!!.decorView)[1].value,
        UiDialogs.negative(dialog).text,
        UiDialogs.positive(dialog).text,
    )

    private fun press(button: UiDialogs.Button) {
        button.press()
        settle()
    }

    /** What [list] offers: its title, its rows, its button that goes back and whether it offers another. */
    private fun offered(list: Dialog) = listOf(
        UiDialogs.title(list),
        UiDialogs.items(list),
        UiDialogs.negative(list).text,
        UiDialogs.positive(list).shown,
    )

    /** «Экспорт» on the purchases page, once it shows. */
    private fun exportList(): Dialog {
        copies.chooseExport()
        return question()
    }

    /** «Резервная копия» → «Выбрать папку для копий». */
    private fun chooseFolder() {
        copies.showSettings()
        actions[6].run()
    }

    /** The copy is chosen with «Импорт JSON» and read. */
    private fun readCopy() {
        copies.readImport(Uri.fromFile(copy), null)
        disk.scheduler.runCurrent()
    }

    @Test fun choosingAFolderAsksFirstAndOpensTheFolderPickerOnlyOnYes() {
        chooseFolder()
        val question = question()

        assertEquals(
            listOf("Копировать JSON в выбранную папку?", FOLDER_TEXT, "Отмена", "Выбрать папку"),
            said(question),
        )
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertEquals("«Отмена» asks for no folder", emptyList<String>(), asked.map { it.first })

        chooseFolder()
        press(UiDialogs.positive(question()))
        val (what, intent) = asked.single()
        assertEquals("folder", what)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, intent.action)
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        assertEquals("The folder is read, written and kept", access, intent.flags and access)
    }

    @Test fun theTradesRowAsksForATradesFileAtOnce() {
        copies.showSettings()
        actions[5].run()
        val (what, intent) = asked.single()
        assertEquals("file ${BackupActions.TRADES}", what)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
    }

    @Test fun exportingJsonWarnsOfRealAmountsAndAsksWhereToSaveOnlyOnYes() {
        copies.exportJson()
        val question = question()

        assertEquals(listOf("Экспортировать реальные данные?", EXPORT_TEXT, "Отмена", "Экспортировать"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertEquals("«Отмена» asks for no file", emptyList<String>(), asked.map { it.first })

        copies.exportJson()
        press(UiDialogs.positive(question()))
        val (what, intent) = asked.single()
        assertEquals("file ${BackupActions.EXPORT}", what)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/json", intent.type)
        val name = intent.getStringExtra(Intent.EXTRA_TITLE)!!
        assertTrue(name, name.matches(Regex("coinfolio-v3-\\d{4}-\\d{2}-\\d{2}\\.json")))
    }

    @Test fun importingSaysWhatTheCopyHoldsAndImportsOnlyOnYes() {
        readCopy()
        val question = question()

        assertEquals(listOf("Импортировать портфель?", IMPORT_TEXT, "Отмена", "Импортировать"), said(question))
        press(UiDialogs.negative(question))
        assertFalse(question.isShowing)
        assertEquals("«Отмена» imports nothing", emptyList<List<String>>(), imported)

        readCopy()
        press(UiDialogs.positive(question()))
        assertEquals(listOf(listOf("buy1", "buy2", "fee1")), imported)
    }

    @Test fun anAnswerGivenAfterTheAccountChangedDoesNothing() {
        chooseFolder()
        val folderQuestion = question()
        copies.exportJson()
        val export = question()
        readCopy()
        val import = question()

        session.next()
        for (answered in listOf(folderQuestion, export, import)) press(UiDialogs.positive(answered))
        assertEquals("Nothing is asked of the system", emptyList<String>(), asked.map { it.first })
        assertEquals("Nothing is imported", emptyList<List<String>>(), imported)
    }

    @Test fun theQuestionsAreDrawnByCompose() {
        chooseFolder()
        val folderQuestion = question()
        copies.exportJson()
        val export = question()
        readCopy()

        val kinds = listOf(folderQuestion, export, question()).map { it.javaClass.simpleName }
        assertEquals(listOf("KitDialog", "KitDialog", "KitDialog"), kinds)
    }

    @Test fun theExportListOffersExcelJsonOrTheGainsReportAndClosesOnAChoiceOrOnCancel() {
        val list = exportList()

        assertEquals("drawn by Compose", "KitDialog", list.javaClass.simpleName)
        val rows = listOf(EXCEL_ROW, SEALED_ROW, JSON_ROW, GAINS_ROW)
        assertEquals(listOf("Экспорт", rows, "Отмена", false), offered(list))
        press(UiDialogs.negative(list))
        assertFalse("«Отмена» closes the list", list.isShowing)
        assertEquals("«Отмена» asks for no file", emptyList<String>(), asked.map { it.first })

        val again = exportList()
        assertTrue(UiDialogs.choose(again, 2))
        val warning = question()
        assertFalse("A choice closes the list", again.isShowing)
        assertEquals("JSON warns first", "Экспортировать реальные данные?", UiDialogs.title(warning))
    }

    @Test fun theExportListIsOfferedInEnglish() {
        AppLanguage.use(true)

        val rows = listOf(
            "Excel (.xlsx) — spreadsheets to view",
            "Password-protected copy — the same JSON, encrypted",
            "JSON — a backup to import",
            "Gains report for taxes — FIFO, LIFO or average",
        )
        assertEquals(listOf("Export", rows, "Cancel", false), offered(exportList()))
    }

    @Test fun theQuestionsAreAskedInEnglish() {
        AppLanguage.use(true)

        chooseFolder()
        val folderQuestion = said(question())
        dialogs.dismissAll()
        copies.exportJson()
        val export = said(question())
        dialogs.dismissAll()
        readCopy()
        val import = said(question())

        assertEquals(
            listOf("Copy JSON to the chosen folder?", shownText(FOLDER_TEXT), "Cancel", "Choose folder"),
            folderQuestion,
        )
        assertEquals(listOf("Export real data?", shownText(EXPORT_TEXT), "Cancel", "Export"), export)
        val holds = "Purchases: 2. Fees and adjustments: 1.\nMatching records will be updated, the rest added. " +
            "Current operations and local history are not deleted."
        assertEquals(listOf("Import the portfolio?", holds, "Cancel", "Import"), import)
    }

    private companion object {
        const val FOLDER_TEXT = "Файлы содержат суммы и покупки. Разрешите запись в отдельную папку. " +
            "Если Google Drive не предлагает папку, его можно выбрать через «Экспорт JSON»."
        const val EXPORT_TEXT = "JSON содержит реальные суммы, количества и комментарии, даже если они скрыты. " +
            "Локальная история в копию не входит."
        const val IMPORT_TEXT = "Покупок: 2. Комиссий и корректировок: 1.\n" +
            "Совпадающие записи обновятся, остальные добавятся. Текущие операции и локальная история не удаляются."
        const val SAVED_AT = "2026-06-02T00:00:00Z"
        const val EXCEL_ROW = "Excel (.xlsx) — таблицы для просмотра"
        const val SEALED_ROW = "Копия под паролем — тот же JSON, но зашифрован"
        const val JSON_ROW = "JSON — резервная копия для импорта"
        const val GAINS_ROW = "Отчёт о прибыли для налогов — FIFO, LIFO или средняя"

        val BUY = Portfolio.Purchase("buy1", "bitcoin", 0.1, 50_000.0, "2026-03-15", 5_000.0)
        val SECOND_BUY = Portfolio.Purchase("buy2", "bitcoin", 0.2, 60_000.0, "2026-04-15", 12_000.0)
        val FEE = Portfolio.BalanceOperation("fee1", "bitcoin", Portfolio.FEE, -0.001, "2026-04-16", "")
    }
}
