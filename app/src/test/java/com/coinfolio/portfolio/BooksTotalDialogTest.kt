package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.QuoteFetch
import com.coinfolio.portfolio.domain.BooksTotal
import com.coinfolio.portfolio.domain.Portfolio
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * «Итого по всем портфелям»: «Считаем…» while the portfolios and the prices come, then a line for each portfolio
 * and their sum, with what the exchanges counted in the portfolios hold in the values and said under the total; why,
 * when they cannot be read; nothing more once the dialog is closed or the account changed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BooksTotalDialogTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val reads = mutableListOf<CloudRepository.BooksRead>()
    private val asked = mutableListOf<Set<String>>()
    private val priced = mutableListOf<Consumer<Map<String, Double>>>()
    private var live = true

    /** What the exchanges counted in each portfolio hold, as the app would say it. */
    private var held = emptyMap<String?, Double>()

    /** What the wallets counted in each portfolio hold. */
    private var inWallets = emptyMap<String?, Double>()
    private val total = BooksTotalDialog(activity, object : BooksTotalDialog.Host {
        override fun read(done: CloudRepository.BooksRead) {
            reads += done
        }
        override fun session() = BooleanSupplier { live }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun prices(ids: Set<String>, done: Consumer<Map<String, Double>>) {
            asked += ids
            priced += done
        }
        override fun exchanges() = held
        override fun wallets() = inWallets
    })

    /** One bitcoin bought at 30 000, half of it sold for 25 000. */
    private val main = BooksTotal.Book(
        null, "Основной",
        listOf(Portfolio.Purchase("a", "bitcoin", 1.0, 30_000.0, "2024-01-10", 30_000.0)),
        listOf(Portfolio.BalanceOperation.sale("s", "bitcoin", 0.5, 50_000.0, 25_000.0, "2024-06-01", "")),
    )

    /** Two ether bought at 1 500. */
    private val trading = BooksTotal.Book(
        "b1", "Трейдинг",
        listOf(Portfolio.Purchase("b", "ethereum", 2.0, 1_500.0, "2024-02-01", 3_000.0)),
        emptyList(),
    )

    @Before fun setUp() = AppLanguage.use(false)

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun latest(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    private fun money(value: Double) = Formats.money(value)

    private fun signed(value: Double) = Formats.signedMoney(value)

    @Test fun itCountsEveryPortfolioThenShowsEachAndTheirSum() {
        total.show()
        val shown = latest()
        assertEquals(
            listOf("Итого по всем портфелям", "Считаем…", "Закрыть"),
            listOf(UiDialogs.title(shown), UiDialogs.message(shown), UiDialogs.negative(shown).text),
        )

        reads.single().read(listOf(main, trading), null)
        assertEquals(listOf(setOf("bitcoin", "ethereum")), asked)
        assertEquals("Still counting while the prices come", "Считаем…", UiDialogs.message(latest()))

        priced.single().accept(mapOf("bitcoin" to 60_000.0, "ethereum" to 2_500.0))
        assertEquals(
            listOf(
                "Основной: ${money(30_000.0)} · ${signed(25_000.0)}",
                "Трейдинг: ${money(5_000.0)} · ${signed(2_000.0)}",
                "",
                "Стоимость: ${money(35_000.0)}",
                "Вложено: ${money(18_000.0)}",
                "Результат: ${signed(27_000.0)} (${Formats.signedPercent(150.0)})",
            ),
            UiDialogs.message(latest())?.split("\n"),
        )
    }

    /** What the wallets hold is in the values with what the exchanges do, and the line says where it lies. */
    @Test fun whatTheWalletsHoldIsInTheValuesToo() {
        val prices = mapOf("bitcoin" to 60_000.0, "ethereum" to 2_500.0)
        inWallets = mapOf("b1" to 700.0, null to 0.0)
        total.show()
        reads.single().read(listOf(main, trading), null)
        priced.single().accept(prices)
        val alone = UiDialogs.message(latest())!!.split("\n")
        assertTrue(alone.toString(), alone.contains("Трейдинг: ${money(5_700.0)} · ${signed(2_000.0)}"))
        assertTrue(alone.toString(), alone.contains("Основной: ${money(30_000.0)} · ${signed(25_000.0)}"))
        assertTrue(alone.toString(), alone.any { it.startsWith("В стоимости — ${money(700.0)} в кошельках. ") })

        held = mapOf(null to 1_200.0, "b1" to 300.0)
        total.show()
        reads.last().read(listOf(main, trading), null)
        priced.last().accept(prices)
        val both = UiDialogs.message(latest())!!.split("\n")
        assertTrue(both.toString(), both.contains("Трейдинг: ${money(6_000.0)} · ${signed(2_000.0)}"))
        val where = "В стоимости — ${money(2_200.0)} на биржах и в кошельках. "
        assertTrue(both.toString(), both.any { it.startsWith(where) })
    }

    /**
     * An exchange counted in the main portfolio holds 1 200 and one counted in «Трейдинг» 300: each is in the value
     * of its portfolio and of all, and the result is the records' own; the line under the total says so.
     */
    @Test fun whatTheExchangesHoldIsInTheValuesAndSaidUnderTheTotal() {
        held = mapOf(null to 1_200.0, "b1" to 300.0)
        total.show()
        reads.single().read(listOf(main, trading), null)
        priced.single().accept(mapOf("bitcoin" to 60_000.0, "ethereum" to 2_500.0))

        assertEquals(
            listOf(
                "Основной: ${money(31_200.0)} · ${signed(25_000.0)}",
                "Трейдинг: ${money(5_300.0)} · ${signed(2_000.0)}",
                "",
                "Стоимость: ${money(36_500.0)}",
                "Вложено: ${money(18_000.0)}",
                "Результат: ${signed(27_000.0)} (${Formats.signedPercent(150.0)})",
                "",
                "В стоимости — ${money(1_500.0)} на биржах. Цена покупки этих монет неизвестна, поэтому во " +
                    "«Вложено» и в результат они не входят.",
            ),
            UiDialogs.message(latest())?.split("\n"),
        )
    }

    /** The exchange of a portfolio whose coin has no price is still in what the exchanges hold, and said. */
    @Test fun withAMissingPriceTheExchangesAreStillSaid() {
        held = mapOf(null to 1_200.0, "b1" to 300.0)
        total.show()
        reads.single().read(listOf(main, trading), null)
        priced.single().accept(mapOf("bitcoin" to 60_000.0))

        val said = UiDialogs.message(latest())!!.split("\n")
        assertEquals(
            listOf("Основной: ${money(31_200.0)} · ${signed(25_000.0)}", "Трейдинг: — · —", "", "Стоимость: —"),
            said.take(FIRST_LINES),
        )
        assertTrue(said.toString(), said.any { it.startsWith("В стоимости — ${money(1_500.0)} на биржах.") })
        assertEquals("Нет цены: ethereum. Без неё стоимость и результат не считаются.", said.last())
    }

    /**
     * In the app each connected exchange is counted once, in its portfolio; one connected before exchanges were
     * counted in portfolios is given the open one first, as on the home page.
     */
    @Test fun inTheAppEachExchangeIsCountedOnceInItsPortfolio() {
        connect(Exchanges.BINANCE, 1_200.0)
        connect(Exchanges.OKX, 300.0)
        connect(Exchanges.KRAKEN, 50.0)
        Exchanges.setBook(activity, Exchanges.BINANCE, null)
        Exchanges.setBook(activity, Exchanges.OKX, "b1")

        assertEquals(mapOf(null to 1_200.0, "b1" to 350.0), BooksTotalDialog.exchanges(activity, "b1"))
        assertEquals("b1", Exchanges.book(activity, Exchanges.KRAKEN))
        assertEquals("Asked again from another portfolio, nothing moves",
            mapOf(null to 1_200.0, "b1" to 350.0), BooksTotalDialog.exchanges(activity, null))
    }

    /** [exchange] connected on this phone, holding [dollars] USDT when last read, in no portfolio yet. */
    private fun connect(exchange: String, dollars: Double) {
        activity.getSharedPreferences("coinfolio_exchange_keys_v1", 0).edit().putString(exchange, "sealed").commit()
        val balances = JSONArray().put(JSONObject().put("asset", "USDT").put("quantity", dollars).put("price", 1.0))
        activity.getSharedPreferences("coinfolio_exchanges_v1", 0).edit()
            .putString("snapshot/$exchange", JSONObject().put("at", 1L).put("balances", balances).toString())
            .commit()
    }

    @Test fun aMissingPriceLeavesTheValueAndTheResultUncountedAndSaysWhich() {
        total.show()
        reads.single().read(listOf(main, trading), null)
        priced.single().accept(mapOf("bitcoin" to 60_000.0))

        assertEquals(
            listOf(
                "Основной: ${money(30_000.0)} · ${signed(25_000.0)}",
                "Трейдинг: — · —",
                "",
                "Стоимость: —",
                "Вложено: ${money(18_000.0)}",
                "Результат: —",
                "",
                "Нет цены: ethereum. Без неё стоимость и результат не считаются.",
            ),
            UiDialogs.message(latest())?.split("\n"),
        )
    }

    @Test fun aFailedReadSaysWhyAndAsksNoPrices() {
        total.show()
        reads.single().read(null, "Не удалось прочитать портфели. Проверьте подключение.")

        assertEquals("Не удалось прочитать портфели. Проверьте подключение.", UiDialogs.message(latest()))
        assertTrue(asked.isEmpty())
    }

    @Test fun aClosedDialogAsksNoPrices() {
        total.show()
        val shown = latest()
        assertTrue(UiDialogs.negative(shown).press())
        shadowOf(Looper.getMainLooper()).idle()

        reads.single().read(listOf(main), null)
        assertTrue(asked.isEmpty())
    }

    @Test fun anotherAccountStopsItBeforeOrAfterThePrices() {
        total.show()
        live = false
        reads.single().read(listOf(main, trading), null)
        assertTrue(asked.isEmpty())
        assertEquals("Считаем…", UiDialogs.message(latest()))

        live = true
        dialogs.dismissAll()
        total.show()
        reads.last().read(listOf(main, trading), null)
        live = false
        priced.single().accept(mapOf("bitcoin" to 60_000.0, "ethereum" to 2_500.0))
        assertEquals("Считаем…", UiDialogs.message(latest()))
    }

    /** Fresh prices win over the ones the app knows; a coin with no fresh price keeps the known one. */
    @Test fun freshPricesGoOverKnownOnes() {
        val known = mapOf("bitcoin" to 50_000.0, "ethereum" to 2_000.0)
        val fresh = CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 60_000.0, "solana" to 100.0), emptyMap())

        assertEquals(
            mapOf("bitcoin" to 60_000.0, "ethereum" to 2_000.0, "solana" to 100.0),
            BooksTotalDialog.prices(known, QuoteFetch(fresh, null, null)),
        )
        assertEquals(known, BooksTotalDialog.prices(known, QuoteFetch(null, "нет сети", null)))
    }

    @Test fun itIsSaidInEnglish() {
        AppLanguage.use(true)
        total.show()
        val shown = latest()
        assertEquals(listOf("Total of all portfolios", "Counting…", "Close"),
            listOf(UiDialogs.title(shown), UiDialogs.message(shown), UiDialogs.negative(shown).text))

        reads.single().read(listOf(BooksTotal.Book(null, "Main", main.purchases, main.operations), trading), null)
        priced.single().accept(mapOf("bitcoin" to 60_000.0))
        assertEquals(
            listOf(
                "Main: ${money(30_000.0)} · ${signed(25_000.0)}",
                "Трейдинг: — · —",
                "",
                "Value: —",
                "Invested: ${money(18_000.0)}",
                "Result: —",
                "",
                "No price for: ethereum. Without it the value and the result are not counted.",
            ),
            UiDialogs.message(latest())?.split("\n"),
        )
    }

    @Test fun theExchangesAreSaidInEnglish() {
        AppLanguage.use(true)
        held = mapOf(null to 1_200.0)
        total.show()
        reads.single().read(listOf(BooksTotal.Book(null, "Main", main.purchases, main.operations)), null)
        priced.single().accept(mapOf("bitcoin" to 60_000.0))

        assertEquals(
            listOf(
                "Main: ${money(31_200.0)} · ${signed(25_000.0)}",
                "",
                "Value: ${money(31_200.0)}",
                "Invested: ${money(15_000.0)}",
                "Result: ${signed(25_000.0)} (${Formats.signedPercent(25_000.0 / 15_000.0 * 100)})",
                "",
                "The value includes ${money(1_200.0)} on exchanges. The purchase price of these coins is unknown, " +
                    "so they are not in “Invested” or in the result.",
            ),
            UiDialogs.message(latest())?.split("\n"),
        )
    }

    private companion object {
        /** The lines of the two portfolios, the empty one and the value. */
        const val FIRST_LINES = 4
    }
}
