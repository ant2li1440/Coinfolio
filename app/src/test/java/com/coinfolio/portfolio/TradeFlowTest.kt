package com.coinfolio.portfolio

import android.app.Dialog
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.imports.CoinCloses
import com.coinfolio.portfolio.data.imports.ImportPrices
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * What the tests of a trades file inside the app share: the app open on a seeded ledger whose cloud is a fake, a file
 * written for each test and read as one chosen in the picker, and the dialogs it brings, waited for. The prices are
 * fakes: the euro is two dollars on 2024-03-10, and no coin has a price.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
abstract class TradeFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private lateinit var controller: ActivityController<MainActivity>
    protected val fixture = ScreensVisualTest()
    protected val cloud: CloudRepository = mock(CloudRepository::class.java)
    private val zone: TimeZone = TimeZone.getDefault()

    /** The currencies whose rates were asked for. */
    protected val asked = mutableListOf<String>()

    /** Runs before the euro's rate is answered, off the main thread: a test may hold the reading of its file there. */
    protected var beforeRates: () -> Unit = {}

    /** What the coin search finds for a term; unless a test says otherwise, it fails, as without a connection. */
    protected var finder: (String) -> List<Portfolio.Asset> = { throw IOException("Нет связи с CoinGecko.") }

    /** The terms the coin search was asked for. */
    protected val searched = mutableListOf<String>()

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
            beforeRates()
            mapOf(LocalDate.parse("2024-03-10") to 0.5)
        }
        val noCoins = CoinCloses { _, _, _ -> throw IOException("no coin prices in this test") }
        AppContainer.of(app).replaceImportPrices(ImportPrices(euros, { listOf(noCoins) }))
        val search = CoinSearch({ term -> finder(term.also { searched += it }) }, Dispatchers.Unconfined)
        AppContainer.of(app).replaceCoinSearch(search)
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

    protected fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The file is read and prices found off the main thread; the answer comes back on it. */
    protected fun await(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
    }

    protected fun file(text: String): Uri {
        val file = File(folder.root, "trades-${folder.root.list().orEmpty().size}.csv")
        file.writeText(text)
        return Uri.fromFile(file)
    }

    protected fun read(uri: Uri) = fixture.activity.services.backupActions().trades.read(uri)

    /** The dialog shown after [before], once it shows. */
    protected fun next(before: Dialog?): Dialog {
        await("a dialog") { ShadowDialog.getLatestDialog().let { it != null && it !== before && it.isShowing } }
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    protected fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).let { if (it.shown) it.text else null },
        UiDialogs.positive(dialog).text,
    )

    @Suppress("UNCHECKED_CAST")
    protected fun <T> captor() = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<T>>

    /** The purchases written after «Импортировать». */
    protected fun purchasesOnYes(question: Dialog): List<Portfolio.Purchase> = writtenOnYes(question).first

    /** The purchases and the coins written after «Импортировать». */
    protected fun writtenOnYes(question: Dialog): Pair<List<Portfolio.Purchase>, List<Portfolio.Asset>> {
        assertEquals("Импортировать сделки?", UiDialogs.title(question))
        UiDialogs.positive(question).press()
        idle()
        val buys = captor<Portfolio.Purchase>()
        val assets = captor<Portfolio.Asset>()
        verify(cloud).importPortfolio(buys.capture(), assets.capture(), any(), any())
        return buys.value to assets.value
    }

    /** The purchases written after «Импортировать», as coin, day and quantity. */
    protected fun importedOnYes(question: Dialog): List<Triple<String, String, Double>> =
        purchasesOnYes(question).map { Triple(it.coin, it.date, it.quantity) }

    protected companion object {
        const val HEADER = "Date(UTC),Pair,Side,Price,Executed,Total,Fee,Fee Asset,Trade ID"

        /** A purchase of bitcoin and one of ether, rows under [HEADER]. */
        const val BTC_ROW = "2024-03-10 15:00:00,BTCUSDT,BUY,60000,0.01,600,,,7"
        const val ETH_ROW = "2024-03-10 16:00:00,ETHUSDT,BUY,3000,1,3000,,,8"

        /** A purchase of 100 XYZ, a coin the app does not know, under [HEADER]. */
        const val XYZ_ROW = "2024-03-10 17:00:00,XYZUSDT,BUY,2,100,200,,,9"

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
