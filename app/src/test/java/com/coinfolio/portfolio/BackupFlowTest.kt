package com.coinfolio.portfolio

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.BackupJson
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * Golden tests of the copies made from inside the app: the JSON export holds the ledger on screen,
 * importing it brings back the same records, an import that would oversell a coin is refused, and
 * the Excel workbook has its four sheets, in the app's language, its purchases also in the currency each was paid
 * in. They pin the flow before it leaves MainActivity.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BackupFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val cloud: CloudRepository = mock(CloudRepository::class.java)

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("repository", cloud)
        idle()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** File work runs on the IO dispatcher; its answer comes back on the main thread. */
    private fun await(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun ledger() = fixture.get("purchases") as List<Portfolio.Purchase> to
        fixture.get("balanceOperations") as List<Portfolio.BalanceOperation>

    @Test fun exportHoldsTheLedgerAndImportBringsTheSameRecordsBack() {
        val (buys, ops) = ledger()
        val file = File(folder.root, "copy.json")
        fixture.activity.services.backupActions().writeExport(Uri.fromFile(file), null)
        await("the export") { ShadowToast.getTextOfLatestToast() != null }
        assertEquals("JSON-копия с покупками и комиссиями сохранена", ShadowToast.getTextOfLatestToast())
        val copy = BackupJson.decode(file.readText())
        assertEquals(buys.map { it.id }, copy.purchases.map { it.id })
        assertEquals(ops.map { it.id }, copy.operations.map { it.id })
        assertEquals(buys.sumOf { it.invested }, copy.purchases.sumOf { it.invested }, 0.0)
        val btc = Portfolio.holdings(copy.purchases, copy.operations).single { it.coin == "bitcoin" }
        assertEquals(0.4496, btc.quantity, 1e-12)

        fixture.activity.services.backupActions().readImport(Uri.fromFile(file), null)
        await("the import question") { ShadowDialog.getLatestDialog() != null }
        val question = ShadowDialog.getLatestDialog()
        compose.waitForIdleIfShown()
        assertTrue(UiDialogs.message(question)!!.startsWith("Покупок: 7. Комиссий и корректировок: 3."))
        UiDialogs.positive(question).press()
        idle()
        @Suppress("UNCHECKED_CAST")
        val imported = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Portfolio.Purchase>>

        @Suppress("UNCHECKED_CAST")
        val importedOps = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Portfolio.BalanceOperation>>
        verify(cloud).importPortfolio(imported.capture(), any(), importedOps.capture(), any())
        assertEquals(buys.map { it.id }, imported.value.map { it.id })
        assertEquals(ops.map { it.id }, importedOps.value.map { it.id })
        assertEquals(buys.sumOf { it.invested }, imported.value.sumOf { it.invested }, 0.0)
    }

    @Test fun theCopiesWorkInTheOpenAccountsSession() {
        val actions = fixture.activity.services.backupActions()
        val host = BackupActions::class.java.getDeclaredField("host").apply { isAccessible = true }
            .get(actions) as BackupActions.Host
        assertSame("The open account's work", fixture.activity.account.scope(), host.sessionScope())
    }

    @Test fun anImportThatWouldSellMoreThanIsHeldIsRefused() {
        val file = File(folder.root, "oversold.json")
        val sale = Portfolio.BalanceOperation.sale("x1", "bitcoin", 100.0, 70000.0, 7_000_000.0, "2026-06-01", "")
        file.writeText(BackupJson(emptyList(), emptyList(), listOf(sale)).encode("2026-06-02T00:00:00Z").toString(2))
        fixture.activity.services.backupActions().readImport(Uri.fromFile(file), null)
        await("the refusal") { ShadowToast.getTextOfLatestToast() != null }
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Импорт не выполнен: Недостаточно BTC."))
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun theExcelWorkbookHasItsFourSheets() {
        val file = File(folder.root, "book.xlsx")
        fixture.activity.services.backupActions().writeExcel(Uri.fromFile(file))
        await("the workbook") { ShadowToast.getTextOfLatestToast() != null }
        assertEquals("Таблица Excel сохранена", ShadowToast.getTextOfLatestToast())
        ZipFile(file).use { zip ->
            val workbook = zip.getInputStream(zip.getEntry("xl/workbook.xml")).bufferedReader().readText()
            for (sheet in listOf("Позиции", "Покупки", "Операции", "Другие активы"))
                assertTrue(sheet, workbook.contains("name=\"$sheet\""))
            val purchases = zip.getInputStream(zip.getEntry("xl/worksheets/sheet2.xml")).bufferedReader().readText()
            assertEquals(1 + 7, Regex("<row ").findAll(purchases).count()) // the header and seven purchases
        }
    }

    /**
     * The purchases sheet has each purchase also in the currency it was paid in, after the columns it had: the
     * code, the price and the amount in it, and USD for one unit of it. A purchase in USD has USD, the same price
     * and amount, and 1. The rate is a plain number, the amounts have two decimals.
     */
    @Test fun theExcelPurchasesSheetHasTheCurrencyEachPurchaseWasPaidIn() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        buys.add(Portfolio.Purchase("v8", "bitcoin", 0.1, "2026-03-15", Deal("EUR", 48_000.0, 4_810.0, 1.25)))
        val file = File(folder.root, "deal.xlsx")
        fixture.activity.services.backupActions().writeExcel(Uri.fromFile(file))
        await("the workbook") { ShadowToast.getTextOfLatestToast() != null }
        val sheet = ZipFile(file).use { zip ->
            zip.getInputStream(zip.getEntry("xl/worksheets/sheet2.xml")).bufferedReader().readText()
        }
        val rows = cells(sheet)
        assertEquals(1 + 8, rows.size)
        assertEquals(listOf("Вид", "Валюта сделки", "Цена в валюте сделки", "Вложено в валюте сделки",
            "Курс: 1 единица в USD"), rows[0].drop(6))
        // By date: 2025-10-01 (v1), 10-07, 11-03, 12-15, 2026-01-11, 02-18, 03-15 (v8), 04-01.
        val euros = rows[7]
        assertEquals("${LocalDate.parse("2026-03-15").toEpochDay() + 25569}", euros[0])
        assertEquals(listOf("BTC", "0.1", "60000.0", "6012.5", "покупка", "EUR", "48000.0", "4810.0", "1.25"),
            euros.drop(2))
        assertEquals(listOf("0.42", "58000.0", "24400.0", "покупка", "USD", "58000.0", "24400.0", "1"),
            rows[1].drop(3))
        // The rate is a plain number, not an amount with two decimals: 0.00667891 would show as 0.01.
        assertTrue(sheet.contains("<c r=\"K8\"><v>1.25</v></c>"))
        assertTrue(sheet.contains("<c r=\"K2\"><v>1</v></c>"))
    }

    /** The cells of each row of [sheet], as the file has them: a text, or a number as written. */
    private fun cells(sheet: String): List<List<String>> = Regex("<row [^>]*>(.*?)</row>").findAll(sheet).map { row ->
        Regex("<c [^>]*>(?:<is><t[^>]*>(.*?)</t></is>|<v>(.*?)</v>)</c>").findAll(row.groupValues[1])
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
    }.toList()

    /** In an app in English the workbook's sheets, its columns and the words in its cells are in English. */
    @Test fun theExcelWorkbookIsWrittenInTheAppsLanguage() {
        AppLanguage.use(true)
        try {
            val file = File(folder.root, "book-en.xlsx")
            fixture.activity.services.backupActions().writeExcel(Uri.fromFile(file))
            await("the workbook") { ShadowToast.getTextOfLatestToast() != null }
            assertEquals("Excel workbook saved", ShadowToast.getTextOfLatestToast())
            ZipFile(file).use { zip ->
                fun read(entry: String) = zip.getInputStream(zip.getEntry(entry)).bufferedReader().readText()
                val workbook = read("xl/workbook.xml")
                for (sheet in listOf("Positions", "Purchases", "Operations", "Other assets"))
                    assertTrue(sheet, workbook.contains("name=\"$sheet\""))
                val positions = read("xl/worksheets/sheet1.xml")
                for (column in listOf("Coin", "Ticker", "Invested, USD", "Return, %", "Realised, USD", "Status"))
                    assertTrue(column, positions.contains(">$column</t>"))
                val purchases = read("xl/worksheets/sheet2.xml")
                for (said in listOf("Date", "Price, USD", "Kind", "purchase", "Deal currency", "Price in deal currency",
                    "Invested in deal currency", "Rate: 1 unit in USD"))
                    assertTrue(said, purchases.contains(">$said</t>"))
            }
        } finally {
            AppLanguage.use(false)
        }
    }
}
