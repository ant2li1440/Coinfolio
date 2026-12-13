package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.imports.CoinCloses
import com.coinfolio.portfolio.data.imports.ImportPrices
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 * A trades file from the picker to the cloud, inside the app: the picker is asked for a CSV file, the file chosen is
 * read with the app's prices and said in a question, «Импортировать» writes what it adds and «Отмена» nothing; a file
 * that is not a table of trades, or would sell more than is held, is refused, and a file read again adds nothing. The
 * prices are fakes: the euro is two dollars on 2024-03-10, and no coin has a price.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class TradeFileFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val cloud: CloudRepository = mock(CloudRepository::class.java)
    private val zone: TimeZone = TimeZone.getDefault()

    /** The currencies whose rates were asked for. */
    private val asked = mutableListOf<String>()

    @Before fun start() {
        // The file's times are UTC; the days the trades get are the user's, here the same.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        val euros = FxHistory.Source { code, _, _ ->
            asked += code
            mapOf(LocalDate.parse("2024-03-10") to 0.5)
        }
        val noCoins = CoinCloses { _, _, _ -> throw IOException("no coin prices in this test") }
        AppContainer.of(app).replaceImportPrices(ImportPrices(euros, { listOf(noCoins) }))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("repository", cloud)
        idle()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
        TimeZone.setDefault(zone)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The file is read and prices found off the main thread; the answer comes back on it. */
    private fun await(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
    }

    private fun file(text: String): Uri {
        val file = File(folder.root, "trades-${folder.root.list().orEmpty().size}.csv")
        file.writeText(text)
        return Uri.fromFile(file)
    }

    private fun read(uri: Uri) = fixture.activity.services.backupActions().trades.read(uri)

    /** The dialog shown after [before], once it shows. */
    private fun next(before: Dialog?): Dialog {
        await("a dialog") { ShadowDialog.getLatestDialog().let { it != null && it !== before && it.isShowing } }
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).let { if (it.shown) it.text else null },
        UiDialogs.positive(dialog).text,
    )

    @Suppress("UNCHECKED_CAST")
    private fun <T> captor() = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<T>>

    /** The picker's answer comes back through the activity, as after a real choice. */
    @Test fun aFileChosenInThePickerIsRead() {
        fixture.activity.services.backupActions().trades.choose()
        val started = shadowOf(fixture.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        assertTrue(started.intent.categories.contains(Intent.CATEGORY_OPENABLE))
        assertTrue(started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty().contains("text/csv"))
        assertEquals(FileRequests.TRADES, fixture.activity.services.files().fileRequestKind)

        shadowOf(fixture.activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(file(TRADES)))
        assertEquals("Импортировать сделки?", UiDialogs.title(next(null)))
    }

    @Test fun theChosenFileIsSaidAndImportedOnYes() {
        val files = fixture.activity.services.files()
        files.asked(FileRequests.TRADES)
        files.answered(FileRequests.TRADES, Activity.RESULT_OK, Intent().setData(file(TRADES)))
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
        val question = next(null)

        assertEquals(listOf("Импортировать сделки?", ADDS, "Отмена", "Импортировать"), said(question))
        UiDialogs.positive(question).press()
        idle()
        val buys = captor<Portfolio.Purchase>()
        val assets = captor<Portfolio.Asset>()
        val ops = captor<Portfolio.BalanceOperation>()
        verify(cloud).importPortfolio(buys.capture(), assets.capture(), ops.capture(), any())
        assertEquals(
            listOf(Triple("bitcoin", "2024-03-10", 600.6), Triple("bitcoin", "2024-03-10", 2000.0)),
            buys.value.map { Triple(it.coin, it.date, it.invested) },
        )
        assertEquals(
            listOf(listOf<Any>("ethereum", -1.0, 2997.0, "Из файла сделок")),
            ops.value.map { listOf(it.coin, it.quantity, it.proceeds, it.note) },
        )
        assertEquals(emptyList<Portfolio.Asset>(), assets.value)
        assertEquals("The euro's rate comes from the app's prices", listOf("EUR"), asked)
    }

    /**
     * A coin of the user's own under the ticker of a coin they also hold: the trade could be either's, and the user
     * is told so rather than the trade being given to one of them.
     */
    @Test fun aTickerOfTwoCoinsTheUserHoldsIsLeftOut() {
        @Suppress("UNCHECKED_CAST")
        val own = fixture.get("customAssets") as MutableMap<String, Portfolio.Asset>
        own["my-btc"] = Portfolio.Asset("my-btc", "BTC", "My BTC", "B")
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7\n"))
        assertEquals(
            listOf("Добавлять нечего", "Пропущено:\n• Под BTC у вас несколько монет — строка 2", null, "Закрыть"),
            said(next(null)),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun cancellingWritesNothing() {
        read(file(TRADES))
        val question = next(null)
        UiDialogs.negative(question).press()
        idle()
        assertFalse(question.isShowing)
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun aFileReadAgainAfterItsImportAddsNothing() {
        read(file(TRADES))
        val first = next(null)
        UiDialogs.positive(first).press()
        idle()
        val buys = captor<Portfolio.Purchase>()
        val ops = captor<Portfolio.BalanceOperation>()
        verify(cloud).importPortfolio(buys.capture(), any(), ops.capture(), any())
        @Suppress("UNCHECKED_CAST")
        (fixture.get("purchases") as MutableList<Portfolio.Purchase>).addAll(buys.value)
        @Suppress("UNCHECKED_CAST")
        (fixture.get("balanceOperations") as MutableList<Portfolio.BalanceOperation>).addAll(ops.value)

        read(file(TRADES))
        val again = next(first)
        assertEquals(listOf("Добавлять нечего", "Уже есть в портфеле — строк: 3.", null, "Закрыть"), said(again))
        UiDialogs.positive(again).press()
        idle()
        assertFalse(again.isShowing)
        verify(cloud).importPortfolio(any(), any(), any(), any())
    }

    @Test fun aFileReadForAnAccountNoLongerOpenIsDropped() {
        read(file(TRADES))
        fixture.activity.account.next()
        val until = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals("Читаю файл и ищу цены дней сделок…", ShadowToast.getTextOfLatestToast())
    }

    @Test fun aFileOverTenMegabytesIsRefusedUnread() {
        val uri = file("")
        File(checkNotNull(uri.path)).writeText("a".repeat(10_000_001))
        read(uri)
        await("the refusal") { ShadowToast.getTextOfLatestToast().startsWith("Импорт не выполнен") }
        assertEquals("Импорт не выполнен: Файл больше 10 МБ", ShadowToast.getTextOfLatestToast())
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test fun aFileThatIsNotATableOfTradesSaysWhy() {
        read(file("hello,world\n1,2\n"))
        val told = next(null)
        assertEquals(
            listOf("Файл сделок не прочитан", "В файле нет строки с названиями колонок сделок", null, "Закрыть"),
            said(told),
        )
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun aFileThatWouldSellMoreThanIsHeldIsRefused() {
        read(file("$HEADER\n2024-03-10 15:00:00,BTCUSDT,SELL,60000,100,6000000,,,9\n"))
        await("the refusal") { ShadowToast.getTextOfLatestToast().startsWith("Импорт не выполнен") }
        assertTrue(ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast()
            .startsWith("Импорт не выполнен: Недостаточно BTC."))
        assertNull(ShadowDialog.getLatestDialog())
        verify(cloud, never()).importPortfolio(any(), any(), any(), any())
    }

    @Test fun withAmountsHiddenNothingIsRead() {
        fixture.set("balancesHidden", true)
        read(file(TRADES))
        idle()
        assertEquals("Сначала покажите суммы.", ShadowToast.getTextOfLatestToast())
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(emptyList<String>(), asked)
    }

    private companion object {
        const val HEADER = "Date(UTC),Pair,Side,Price,Executed,Total,Fee,Fee Asset,Trade ID"

        /** Two purchases of bitcoin (in USDT and in euros) and a sale of ether for USDT. */
        val TRADES = """
            $HEADER
            2024-03-10 14:05:09,BTCUSDT,BUY,60000,0.01,600,0.6,USDT,1
            2024-03-10 15:00:00,ETHUSDT,SELL,3000,1,3000,3,USDT,2
            2024-03-10 16:00:00,BTCEUR,BUY,50000,0.02,1000,,,3
        """.trimIndent()

        const val ADDS = "Покупок: 2. Продаж: 1.\n\n" +
            "Записи из файла добавятся в портфель; то, что в нём уже есть, не изменится."
    }
}
