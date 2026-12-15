package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The gains report saved from the app itself: «Экспорт» → the year → the method → «Сохранить» → Excel or CSV → the
 * system picker; the file it answers gets that year's report by that method, the coins by their tickers. The ledger is
 * the screens' fixture: in 2026 0.05 BTC sold for 3,540 USD and all 12,000 DOGE for 1,440 (bought for 1,020).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class GainsFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        idle()
    }

    @After fun stop() {
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun shown(): Dialog {
        idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** File work runs on the IO dispatcher; its answer comes back on the main thread. */
    private fun await(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
    }

    /** Goes from «Экспорт» to the picker for 2026 by [method] (a row of the methods) as [format] (0 Excel, 1 CSV). */
    private fun picker(method: Int, format: Int): Intent {
        fixture.activity.services.backupActions().chooseExport()
        UiDialogs.choose(shown(), 2)
        assertEquals(listOf("2026"), UiDialogs.items(shown()))
        UiDialogs.choose(shown(), 0)
        UiDialogs.choose(shown(), method)
        UiDialogs.positive(shown()).press()
        assertEquals("Сохранить отчёт за 2026", UiDialogs.title(shown()))
        UiDialogs.choose(shown(), format)
        idle()
        return shadowOf(fixture.activity).nextStartedActivityForResult.intent
    }

    private fun answer(picker: Intent, file: File) {
        shadowOf(fixture.activity).receiveResult(picker, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        await("the report") { ShadowToast.getTextOfLatestToast() != null }
        assertEquals("Отчёт о прибыли сохранён", ShadowToast.getTextOfLatestToast())
    }

    @Test fun theCsvHoldsTheYearsDealsByTheMethodChosen() {
        val picker = picker(method = 0, format = 1)
        assertEquals(
            listOf(Intent.ACTION_CREATE_DOCUMENT, "text/csv", "Coinfolio-gains-2026-fifo.csv"),
            listOf(picker.action, picker.type, picker.getStringExtra(Intent.EXTRA_TITLE)),
        )
        val file = File(folder.root, "gains.csv")

        answer(picker, file)

        // FIFO sells the first bitcoin, 0.42 for 24,400: 0.05 of it cost 2,904.76.
        assertEquals(
            listOf(
                "Дата,Вид,Монета,Количество,Выручка (USD),Стоимость монет (USD),Прибыль (USD),Доход (USD)",
                "2026-03-02,Продажа,DOGE,12000,1440.00,1020.00,420.00,",
                "2026-05-20,Продажа,BTC,0.05,3540.00,2904.76,635.24,",
            ),
            file.readLines(),
        )
    }

    @Test fun theWorkbookHoldsTheDealsAndTheTotals() {
        val picker = picker(method = 2, format = 0)
        assertEquals(
            listOf(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "Coinfolio-gains-2026-average.xlsx",
            ),
            listOf(picker.type, picker.getStringExtra(Intent.EXTRA_TITLE)),
        )
        val file = File(folder.root, "gains.xlsx")

        answer(picker, file)

        val workbook = ZipFile(file).use { zip ->
            zip.getInputStream(zip.getEntry("xl/workbook.xml")).bufferedReader().readText()
        }
        assertEquals(
            listOf("Сделки 2026", "Итоги"),
            Regex("<sheet name=\"([^\"]+)\"").findAll(workbook).map { it.groupValues[1] }.toList(),
        )
    }
}
