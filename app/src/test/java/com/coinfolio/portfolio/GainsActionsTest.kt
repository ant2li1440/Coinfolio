package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.google.firebase.auth.FirebaseUser
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
 * «Экспорт» → «Отчёт о прибыли для налогов»: the years that had a sale or an income, newest first, then the cost
 * method, then the year's totals in the display currency at each deal's day rate and in USD, with what the report is
 * not; «Сохранить» asks for Excel or CSV, then for where, and the file gets the report counted again. Nothing is asked
 * while amounts are hidden, and a choice made after another account opened does nothing. The amounts are worked out by
 * hand (as in GainsReportTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class GainsActionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val user = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn("a") }
    private val session = AccountSession(activity) { user }.apply {
        activeUid = "a"
        repository = mock(CloudRepository::class.java)
    }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val today = LocalDate.of(2026, 12, 15)

    private var purchases = listOf(
        Portfolio.Purchase("b1", "bitcoin", 1.0, 20_000.0, "2023-05-01", 20_000.0),
        Portfolio.Purchase("b2", "bitcoin", 1.0, 40_000.0, "2024-01-10", 40_000.0),
    )
    private var operations = listOf(
        Portfolio.BalanceOperation.income("i0", "solana", 1.0, 100.0, 100.0, "2023-07-01", ""),
        Portfolio.BalanceOperation.income("i1", "solana", 5.0, 120.0, 600.0, "2024-02-01", ""),
        Portfolio.BalanceOperation.sale("s1", "bitcoin", 1.0, 50_000.0, 50_000.0, "2024-03-01", ""),
        Portfolio.BalanceOperation.sale("s2", "bitcoin", 0.5, 60_000.0, 30_000.0, "2025-02-01", ""),
    )

    /** Euros for a dollar on each day; today 0.92. */
    private var days = mapOf(
        "2023-05-01" to 0.9, "2023-07-01" to 0.9, "2024-01-10" to 0.9, "2024-02-01" to 0.93, "2024-03-01" to 0.95,
    )
    private var code = "EUR"
    private var revealed = true
    private var book: String? = null
    private val toasts = mutableListOf<String>()

    /** Each picker asked for: its kind, type and file name, and the year and method it is for. */
    private val asked = mutableListOf<List<Any?>>()

    private val host = object : BackupActions.Host {
        override fun requireRevealed() = revealed
        override fun requireLedgerReady() = true
        override fun exportReady() = true
        override fun session() = session.session()
        override fun sessionScope() = session.scope()
        override fun amountsHidden() = !revealed
        override fun bookName(): String? = book
        override fun purchases() = purchases
        override fun operations() = operations
        override fun customAssets() = emptyList<Portfolio.Asset>()
        override fun otherAssets() = emptyList<Portfolio.OtherAsset>()
        override fun snapshot(): PortfolioAnalytics.Snapshot = error("not used here")
        override fun asset(coin: String) = Portfolio.Asset(coin, TICKERS.getValue(coin), coin, "")
        override fun quote(coin: String): Double? = null
        override fun checkBalances(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
        ) = Unit
        override fun importPortfolio(
            purchases: List<Portfolio.Purchase>,
            assets: List<Portfolio.Asset>,
            operations: List<Portfolio.BalanceOperation>,
        ) = error("not used here")
        override fun backups(): LocalBackups? = null
        override fun requestFile(kind: Int, intent: Intent) = error("not used here")
        override fun requestFile(kind: Int, intent: Intent, detail: String?) {
            asked += listOf(kind, intent.action, intent.type, intent.getStringExtra(Intent.EXTRA_TITLE), detail)
        }
        override fun requestFolder(intent: Intent) = error("not used here")
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun formLook() = kit.formLook()
        override fun showForm(dialog: KitDialog) = dialogs.showForm(dialog)
        override fun showActions(title: String, message: String?, labels: Array<String>, actions: Array<Runnable>) =
            error("not used here")
        override fun toast(message: String) {
            toasts += message
        }
        override fun privateMessage(message: String) = message
        override fun display() = DisplayLedger.Display(code, if (code == "USD") 1.0 else 0.92, today) {
            days[it.toString()]
        }
    }

    private val copies = BackupActions(activity, host)

    /** Where the files are written: nothing is until the test runs it. */
    private val disk = StandardTestDispatcher()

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

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun shown(): Dialog? {
        settle()
        return ShadowDialog.getLatestDialog()
    }

    private fun list(dialog: Dialog?) = dialog?.let { listOf(UiDialogs.title(it), UiDialogs.items(it)) }

    /** Chooses row [year] of the years, then row [method] of the methods; the totals that show. */
    private fun totals(year: Int = 1, method: Int = 0): Dialog? {
        copies.gains.choose()
        UiDialogs.choose(shown()!!, year)
        UiDialogs.choose(shown()!!, method)
        return shown()
    }

    /** Writes the report [choice] as [kind] to a new [file] and runs the write; the file's lines. */
    private fun written(kind: Int, choice: String?, file: File = File(folder.root, "gains")): List<String> {
        copies.gains.files.write(Uri.fromFile(file), kind, choice)
        disk.scheduler.runCurrent()
        settle()
        return if (file.isFile) file.readLines() else emptyList()
    }

    private fun lines(code: String, amounts: List<Double>) = listOf(
        "Выручка ($code): ", "Стоимость монет ($code): ", "Прибыль ($code): ", "Доход ($code): ",
    ).zip(amounts) { title, amount -> title + Formats.moneyIn(amount, code) }.joinToString("\n")

    @Test fun withoutSalesOrIncomeThereIsNothingToCount() {
        operations = emptyList()

        copies.gains.choose()

        assertNull(shown())
        assertEquals(listOf("Продаж и дохода пока нет — отчёту нечего считать."), toasts)
    }

    @Test fun theExportListLeadsToTheYearsNewestFirstThenToTheMethods() {
        copies.chooseExport()
        UiDialogs.choose(shown()!!, 3)
        val years = shown()

        // 2023 had only an income: it is a year of the report too.
        assertEquals(listOf("Отчёт о прибыли за год", listOf("2025", "2024", "2023")), list(years))
        assertEquals("Отмена", UiDialogs.negative(years!!).text)
        UiDialogs.choose(years, 1)
        assertEquals(
            listOf(
                "Какие монеты считать проданными",
                listOf(
                    "FIFO — первыми продаются ранние покупки",
                    "LIFO — первыми продаются поздние покупки",
                    "Средняя стоимость — как в приложении",
                ),
            ),
            list(shown()),
        )
    }

    @Test fun theTotalsAreInTheDisplayCurrencyAtEachDaysRateAndInDollars() {
        val totals = totals()!!

        assertEquals("Прибыль за 2024", UiDialogs.title(totals))
        assertEquals(
            "FIFO — первыми продаются ранние покупки\n\n" +
                "EUR — по курсу дня каждой сделки\n" + lines("EUR", listOf(47_500.0, 18_000.0, 29_500.0, 558.0)) +
                "\n\n" + lines("USD", listOf(50_000.0, 20_000.0, 30_000.0, 600.0)) +
                "\n\nТолько расчёт, не налоговая и не юридическая консультация.",
            UiDialogs.message(totals),
        )
        assertEquals("Закрыть", UiDialogs.negative(totals).text)
    }

    @Test fun theMethodChosenIsTheOneCounted() {
        // LIFO sells the 2024 bitcoin: 40,000 USD, 36,000 EUR at 0.9.
        val message = UiDialogs.message(totals(method = 1)!!).orEmpty()

        assertEquals(
            listOf(
                "LIFO — первыми продаются поздние покупки",
                lines("EUR", listOf(47_500.0, 36_000.0, 11_500.0, 558.0)),
            ),
            message.split("\n\n").take(2).map { it.removePrefix("EUR — по курсу дня каждой сделки\n") },
        )
    }

    @Test fun inDollarsOrACoinTheTotalsAreInDollarsOnly() {
        for (shownIn in listOf("USD", "BTC", "ETH")) {
            code = shownIn
            val expected = "Средняя стоимость — как в приложении\n\n" +
                lines("USD", listOf(30_000.0, 15_000.0, 15_000.0, 0.0)) +
                "\n\nТолько расчёт, не налоговая и не юридическая консультация."

            // 2025 by the average: the bitcoin left after 2024 cost 30,000 (60,000 for two), half sold for 30,000.
            assertEquals(shownIn, expected, UiDialogs.message(totals(year = 0, method = 2)!!))
            dialogs.dismissAll()
        }
    }

    @Test fun aDealWithoutItsDaysRateIsCounted() {
        days = days - "2024-03-01"

        val message = UiDialogs.message(totals()!!).orEmpty()

        assertEquals(
            listOf(
                "1 запись по сегодняшнему курсу: курс её дня неизвестен.",
                "Только расчёт, не налоговая и не юридическая консультация.",
            ),
            message.split("\n\n").last().lines(),
        )
    }

    @Test fun hiddenAmountsOrAnotherAccountShowNothing() {
        revealed = false
        copies.gains.choose()
        assertNull(shown())

        revealed = true
        copies.gains.choose()
        val years = shown()!!
        session.next()
        UiDialogs.choose(years, 1)
        assertSame("the years list stays the last one shown", years, shown())
    }

    @Test fun theReportIsOfferedInEnglish() {
        AppLanguage.use(true)

        copies.chooseExport()
        assertEquals("Gains report for taxes — FIFO, LIFO or average", UiDialogs.items(shown()!!)[3])
        dialogs.dismissAll()
        val totals = totals()!!
        assertEquals("Gains for 2024", UiDialogs.title(totals))
        assertEquals(
            listOf("FIFO — the earliest purchases are sold first", "EUR at the rate of each deal's day"),
            UiDialogs.message(totals).orEmpty().lines().filter { it.isNotEmpty() }.take(2),
        )
    }

    @Test fun saveAsksForExcelOrCsvThenWhereForTheYearAndMethodShown() {
        val totals = totals()!!
        assertEquals("Сохранить", UiDialogs.positive(totals).text)
        UiDialogs.positive(totals).press()
        val formats = shown()!!

        assertEquals(
            listOf(
                "Сохранить отчёт за 2024",
                listOf("Excel — сделки и итоги на двух листах", "CSV — сделки для налоговой программы"),
            ),
            list(formats),
        )
        assertEquals("Отмена", UiDialogs.negative(formats).text)
        UiDialogs.choose(formats, 1)
        settle()
        book = "Мой портфель №2"
        UiDialogs.positive(totals(year = 0, method = 2)).press()
        UiDialogs.choose(shown(), 0)
        settle()

        assertEquals(
            listOf(
                listOf(BackupActions.GAINS_CSV, Intent.ACTION_CREATE_DOCUMENT, "text/csv",
                    "Coinfolio-gains-2024-fifo.csv", "2024:FIFO"),
                listOf(BackupActions.GAINS_XLSX, Intent.ACTION_CREATE_DOCUMENT,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "Coinfolio-Мой_портфель_2-gains-2025-average.xlsx", "2025:AVERAGE"),
            ),
            asked,
        )
    }

    @Test fun theFileGetsTheReportCountedForTheYearAndMethodAsked() {
        val lines = written(BackupActions.GAINS_CSV, "2024:LIFO")

        assertEquals(
            listOf(
                "Дата,Вид,Монета,Количество,Выручка (EUR),Стоимость монет (EUR),Прибыль (EUR),Доход (EUR)," +
                    "Выручка (USD),Стоимость монет (USD),Прибыль (USD),Доход (USD)",
                "2024-02-01,Доход,SOL,5,,,,558.00,,,,600.00",
                "2024-03-01,Продажа,BTC,1,47500.00,36000.00,11500.00,,50000.00,40000.00,10000.00,",
            ),
            lines,
        )
        assertEquals(listOf("Отчёт о прибыли сохранён"), toasts)
    }

    @Test fun aChoiceThatCannotBeReadWritesNothing() {
        for (choice in listOf(null, "2024", "x:FIFO", "2024:FIFO2")) {
            assertEquals(choice, emptyList<String>(), written(BackupActions.GAINS_CSV, choice))
        }

        assertEquals(List(4) { "Не удалось записать отчёт. Выберите другой файл." }, toasts)
    }

    @Test fun aFileThatCannotBeWrittenSaysSo() {
        // A folder cannot be written as a file.
        written(BackupActions.GAINS_CSV, "2024:FIFO", folder.newFolder("taken"))

        assertEquals(listOf("Не удалось записать отчёт. Выберите другой файл."), toasts)
    }

    @Test fun aReportWrittenAfterAnotherAccountOpenedSaysNothing() {
        val file = File(folder.root, "gains")
        copies.gains.files.write(Uri.fromFile(file), BackupActions.GAINS_CSV, "2024:FIFO")
        session.next()
        disk.scheduler.runCurrent()
        settle()

        assertFalse("the file was written", file.readText().isEmpty())
        assertEquals(emptyList<String>(), toasts)
    }

    @Test fun saveDoesNothingForAnotherAccount() {
        val shown = totals()!!
        session.next()
        UiDialogs.positive(shown).press()

        assertSame("the totals stay the last dialog", shown, shown())
        assertEquals(emptyList<List<Any?>>(), asked)
    }

    private companion object {
        val TICKERS = mapOf("bitcoin" to "BTC", "solana" to "SOL")
    }
}
