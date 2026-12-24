package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeGateway
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.Exchanges
import com.google.firebase.FirebaseApp
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * What the portfolio's exchanges hold, on the home page of the real MainActivity with the fixture's portfolio (coins
 * worth 57 146,64) and its Binance (0.31 BTC, 45 SOL, 1 250.4 USDT, 1.2 BNB and 300 of a token without a price:
 * 30 029,40).
 *
 * Counted in the open portfolio, the exchange adds to its value and to «Активы», each coin once: a coin the
 * portfolio records too is one row with the sum, and a note of how much of it the exchange holds and that it may be
 * counted twice; an asset the exchange holds alone is a row with how much is held where the result would be, as what
 * was paid for it is not known. What is invested, the result and the return are those of the records, with or
 * without the exchange. Counted in another portfolio, the exchange adds nothing here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeHeldAssetsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        AppLanguage.use(false)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The home page, drawn anew, with the amounts [hidden] or shown. */
    private fun home(hidden: Boolean = false): View {
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The page drawn now. */
    private fun page() = fixture.get("pageView") as View

    private fun texts(root: View) = UiNodes.texts(root).map { it.value }

    /** The coins listed, as a screen reader says each row. */
    private fun rows(root: View) = UiNodes.all(root).map { it.description }.filter { it.startsWith(ROW) }

    /** The row said as starting with [start], tapped; the page drawn after it. */
    private fun tapRow(start: String): View {
        val row = UiNodes.all(page()).firstOrNull { it.description.startsWith(start) }
        assertNotNull("A row «$start…» among ${rows(page())}", row)
        assertTrue(row!!.click())
        idle()
        return page()
    }

    /** Counts the fixture's Binance in the portfolio [book]: null is the main one, which is open. */
    private fun countIn(book: String?) = Exchanges.setBook(app, Exchanges.BINANCE, book)

    private fun store() = app.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    /** Keeps what [exchange] held at [at]: each asset with how much of it and its price, or null for none. */
    private fun keep(exchange: String, at: Long, vararg held: Triple<String, Double, Double?>) {
        val balances = JSONArray()
        for ((asset, quantity, price) in held) {
            val balance = JSONObject().put("asset", asset).put("quantity", quantity)
            balances.put(balance.put("price", price ?: JSONObject.NULL))
        }
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "fixture").commit()
        store().edit().putString("snapshot/$exchange", JSONObject().put("at", at).put("balances", balances).toString())
            .commit()
    }

    private fun money(value: Double) = Formats.money(value)

    private fun quantity(value: Double) = Formats.quantity(value)

    @Test fun anExchangeCountedInAnotherPortfolioAddsNothing() {
        val root = home()
        assertTrue(texts(root).toString(), texts(root).contains(money(COINS)))
        assertEquals(OWN, rows(root).size)
        assertFalse("No word of the exchanges", texts(root).any { it.startsWith("В стоимости — ") })
        assertFalse(rows(root).any { it.contains("Binance") })
    }

    /** The owner's first complaint: the exchange's balance was not in the value of the portfolio. */
    @Test fun theValueCountsWhatTheExchangeHoldsAndTheResultDoesNot() {
        val without = texts(home()).takeWhile { it != TABS }
        countIn(null)
        val with = texts(home()).takeWhile { it != TABS }

        assertTrue(without.toString(), without.contains(money(COINS)))
        assertTrue(with.toString(), with.contains(money(COINS + BINANCE)))
        val note = with.single { it.startsWith("В стоимости — ") }
        assertEquals(
            "В стоимости — ${money(BINANCE)} на биржах. Цена покупки этих монет неизвестна, поэтому в " +
                "«Инвестировано», в результат и на график они не входят. Без цены, в стоимость не вошли: NEWT.",
            note,
        )
        assertEquals(
            "What is invested, the result and the return are the records' own, whatever the exchange holds",
            without - money(COINS),
            with - money(COINS + BINANCE) - note,
        )
    }

    /**
     * The owner's second: «Активы» is everything there is, each coin once. Bitcoin and solana are bought and held by
     * the exchange; USDT, BNB and NEWT are the exchange's alone.
     */
    @Test fun theCoinsAreOneListWithWhatTheExchangeHolds() {
        countIn(null)
        val said = rows(home())

        assertEquals(said.toString(), OWN + 3, said.size)
        // 0.4496 bought and 0.31 held: 30 752,64 and 21 204.
        assertTrue(said[0], said[0].startsWith("Позиция 1. Bitcoin, BTC. Стоимость ${money(51_956.64)}. Результат "))
        assertTrue(
            said[0],
            said[0].endsWith("Открыть актив. В т. ч. ${quantity(0.31)} BTC на Binance — возможен двойной счёт"),
        )
        assertTrue("Not held by the exchange: ${said[1]}", said[1].endsWith("Открыть актив"))
        assertTrue(said[1], said[1].startsWith("Позиция 2. Ethereum, ETH. Стоимость ${money(14_130.0)}. "))
        // 45 bought and 45 held, at 152.
        assertTrue(said[2], said[2].startsWith("Позиция 3. Solana, SOL. Стоимость ${money(13_680.0)}. Результат "))
        assertTrue(said[2], said[2].endsWith("В т. ч. ${quantity(45.0)} SOL на Binance — возможен двойной счёт"))
        assertEquals(
            listOf(
                "Позиция 6. ${quantity(1_250.4)} USDT на Binance. Стоимость ${money(1_250.4)}. " +
                    "Цена покупки неизвестна. Открыть актив",
                "Позиция 7. ${quantity(1.2)} BNB на Binance. Стоимость ${money(735.0)}. " +
                    "Цена покупки неизвестна. Открыть актив",
                "Позиция 8. ${quantity(300.0)} NEWT на Binance. Стоимость недоступна. " +
                    "Нет цены — в стоимость не входит. Открыть биржу",
            ),
            said.drop(OWN),
        )
    }

    /** What a row shows: for an asset of the exchange alone, the exchange, how much is held and the note. */
    @Test fun aRowOfTheExchangeAloneShowsHowMuchIsHeldInPlaceOfAResult() {
        countIn(null)
        val shown = texts(home())

        val bnb = shown.indexOf("BNB")
        assertTrue("BNB is listed: $shown", bnb >= 0)
        val row = shown.drop(bnb).take(ROW_TEXTS)
        assertTrue("Where it is held, under its ticker: $row", row.contains("Binance"))
        assertTrue("What the exchange prices it at: $row", row.contains(Formats.unitPrice(612.5)))
        assertTrue(row.toString(), row.contains(money(735.0)))
        assertTrue("How much is held: $row", row.contains("${quantity(1.2)} BNB"))
        assertTrue(row.toString(), row.contains("Цена покупки неизвестна"))
        assertTrue(shown.contains("В т. ч. ${quantity(0.31)} BTC на Binance — возможен двойной счёт"))
        assertTrue(shown.contains("Нет цены — в стоимость не входит"))
    }

    /** NEWT is no coin the app knows, so it has no page of its own: its row opens the exchange that holds it. */
    @Test fun anAssetOfTheExchangeAloneThatIsNoKnownCoinOpensThatExchangeAndBackReturnsToTheCoins() {
        countIn(null)
        home()
        tapRow("Позиция 8. ")
        assertNull(fixture.get("selectedCoinId"))
        assertEquals("exchange/binance", fixture.get("selectedSection"))

        val back = UiNodes.find(page(), "Назад")!!
        assertTrue(back.click())
        idle()
        assertEquals("portfolio", fixture.get("selectedSection"))
        assertTrue("Back over the coins", UiNodes.find(page(), TABS)!!.selected)
        assertEquals(OWN + 3, rows(page()).size)
    }

    /**
     * BNB is held by the exchange and never bought: its row opens its own page, which shows what the exchange holds
     * of it as the position, at the exchange's price, says that what was paid is not known in place of a result, and
     * lists the exchange. Back returns to the coins.
     */
    @Test fun aCoinOfTheExchangeAloneOpensItsPage() {
        countIn(null)
        home()
        val shown = texts(tapRow("Позиция 7. "))

        assertEquals("binancecoin", fixture.get("selectedCoinId"))
        assertTrue("What the exchange holds is the position: $shown", shown.contains(money(735.0)))
        assertFalse("No position of nothing: $shown", shown.contains(money(0.0)))
        assertTrue(shown.toString(), shown.contains("Цена покупки неизвестна"))
        assertTrue("The exchange's price: $shown", shown.any { it.endsWith(Formats.unitPrice(612.5)) })
        assertTrue(shown.toString(), shown.contains("Источник: Binance"))
        val held = shown.drop(shown.indexOf("На биржах")).take(HELD_TEXTS)
        assertEquals(listOf("На биржах", "Binance", "${quantity(1.2)} BNB", money(735.0)), held.dropLast(1))
        assertEquals(
            "В портфеле нет записей об этой монете: стоимость позиции — то, что лежит на биржах, по их цене. " +
                "Цена покупки неизвестна, поэтому результата нет.",
            held.last(),
        )

        assertTrue(UiNodes.find(page(), "К портфелю")!!.click())
        idle()
        assertNull(fixture.get("selectedCoinId"))
        assertTrue("Back over the coins", UiNodes.find(page(), TABS)!!.selected)
    }

    /** The page of [coin], drawn anew, with the amounts [hidden] or shown: what it shows, top to bottom. */
    private fun coinPage(coin: String, hidden: Boolean = false): List<String> {
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", coin)
        fixture.invoke("render")
        idle()
        return texts(page())
    }

    /**
     * What is under «История» on the page of [coin], once its chart is calculated: off the main thread, and the page
     * is drawn again a moment after it answers, so the main thread's clock moves on while this waits.
     */
    private fun history(coin: String): List<String> {
        var shown = coinPage(coin)
        var waited = 0
        while (shown.contains(PREPARING) && waited++ < WAIT_STEPS) {
            Thread.sleep(WAIT_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            idle()
            shown = texts(page())
        }
        return shown.drop(shown.indexOf("История"))
    }

    /**
     * The page of a coin the exchange holds alone has the chart of its price: no chart types to choose from, the
     * exchange's price where the chart ends, and how the price has changed where a coin bought says its value and
     * result. A coin with purchases keeps its three charts.
     */
    @Test fun thePageOfACoinOfTheExchangeAloneHasTheChartOfItsPrice() {
        countIn(null)
        val alone = history("binancecoin")
        assertEquals("No chart types: $alone", emptyList<String>(), alone.filter { it in CHARTS })
        assertTrue("The exchange's price: $alone", alone.contains(Formats.unitPrice(612.5)))
        assertTrue("$alone", alone.any { it.startsWith("Изменение цены за период ") })
        assertTrue("$alone", alone.any { it.startsWith("Цена монеты за период. Покупок этой монеты в портфеле нет") })
        assertFalse("$alone", alone.contains("За выбранный период пока нет котировок"))
        assertEquals(
            listOf("График цены монеты. Коснитесь графика или используйте стрелки, чтобы выбрать дату."),
            UiNodes.all(page()).map { it.description }.filter { it.startsWith("График") },
        )

        val bought = history("bitcoin")
        assertEquals(CHARTS, bought.filter { it in CHARTS })
        assertFalse("$bought", bought.any { it.startsWith("Изменение цены за период ") })
    }

    /**
     * An exchange counted in another portfolio gives the chart no price: the coin has its chart types hidden all the
     * same (the portfolio has no records of it), and without a price of any day the panel says there are no quotes.
     */
    @Test fun withoutAPriceTheChartOfACoinWithoutRecordsSaysThereAreNoQuotes() {
        val nothing = history("binancecoin")
        assertEquals(emptyList<String>(), nothing.filter { it in CHARTS })
        assertTrue("$nothing", nothing.contains("За выбранный период пока нет котировок"))
        assertFalse("$nothing", nothing.any { it.startsWith("Изменение цены за период ") })
    }

    /** With the amounts hidden the page of a coin of the exchange alone shows no sum and no quantity. */
    @Test fun thePageOfACoinOfTheExchangeAloneHidesItsAmounts() {
        countIn(null)
        val shown = coinPage("binancecoin", hidden = true)

        assertTrue(shown.toString(), shown.contains("Цена покупки неизвестна"))
        assertFalse("No sum: $shown", shown.any { it.contains(money(735.0)) })
        assertFalse("No quantity: $shown", shown.any { it.contains(quantity(1.2)) })
        assertTrue("The position is hidden as any amount is: $shown", shown.contains("••••"))
    }

    /** A coin the exchange holds and does not price has a page too: with a dash for its value, and why. */
    @Test fun thePageOfACoinTheExchangeDoesNotPriceSaysItIsNotInTheValue() {
        keep(Exchanges.BINANCE, System.currentTimeMillis(), Triple("BNB", 1.2, null))
        countIn(null)
        home()
        val shown = texts(tapRow("Позиция ${OWN + 1}. "))

        assertEquals("binancecoin", fixture.get("selectedCoinId"))
        assertTrue(shown.toString(), shown.contains("Нет цены — в стоимость не входит"))
        assertFalse(shown.toString(), shown.contains("Цена покупки неизвестна"))
        assertTrue("A dash for the position: $shown", shown.contains("—"))
        assertFalse("No source of a price there is none of: $shown", shown.any { it.startsWith("Источник: ") })
    }

    /**
     * A coin the app knows by its exchange ticker alone (ARB is «arbitrum» in the checked list, and in no list of
     * names) is named by that ticker on its page, not by its id.
     */
    @Test fun aCoinKnownByItsTickerAloneIsNamedByIt() {
        keep(Exchanges.BINANCE, System.currentTimeMillis(), Triple("ARB", 10.0, 1.0))
        countIn(null)
        home()
        val shown = texts(tapRow("Позиция ${OWN + 1}. "))

        assertEquals("arbitrum", fixture.get("selectedCoinId"))
        assertEquals("Its ticker over its name: $shown", listOf("ARB", "ARB"), shown.take(2))
        assertFalse(shown.toString(), shown.any { it.contains("arbitrum", ignoreCase = true) })
        assertTrue(shown.toString(), shown.contains(money(10.0)))
    }

    /** The page of the exchange, drawn anew. */
    private fun exchange(): View {
        fixture.set("selectedSection", "exchange/binance")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        idle()
        return page()
    }

    /** The balance of [ticker] on the page of the exchange, as a screen reader finds it; null when it has no tap. */
    private fun balance(ticker: String) =
        UiNodes.all(page(), true).firstOrNull { it.description.startsWith("$ticker: ") }

    /**
     * On the page of the exchange a balance of a coin the app knows opens that coin's page, bought (BTC) or held
     * alone (BNB), and Back returns to the exchange, where it was opened. A balance of no known coin (NEWT) is not
     * for tapping.
     */
    @Test fun aBalanceOnTheExchangesPageOpensItsCoinAndBackReturnsToTheExchange() {
        countIn(null)
        exchange()
        assertNull("NEWT is no coin the app knows", balance("NEWT"))
        val bnb = balance("BNB")
        assertNotNull(UiNodes.all(page(), true).map { it.description }.toString(), bnb)
        assertTrue(bnb!!.description, bnb.description.endsWith(". Открыть актив"))

        assertTrue(bnb.click())
        idle()

        assertEquals("binancecoin", fixture.get("selectedCoinId"))
        assertTrue(texts(page()).toString(), texts(page()).contains("Цена покупки неизвестна"))
        assertNull("The back button says where it goes", UiNodes.find(page(), "К портфелю"))
        assertTrue(UiNodes.find(page(), "Назад")!!.click())
        idle()
        assertNull(fixture.get("selectedCoinId"))
        assertEquals("exchange/binance", fixture.get("selectedSection"))

        assertTrue(balance("BTC")!!.click())
        idle()
        assertEquals("bitcoin", fixture.get("selectedCoinId"))
    }

    /** Counted in another portfolio, the exchange's balances still open their coins, whose pages say nothing of it. */
    @Test fun aBalanceOfAnExchangeCountedElsewhereOpensTheCoinWithoutTheExchange() {
        exchange()
        assertTrue(balance("BNB")!!.click())
        idle()

        assertEquals("binancecoin", fixture.get("selectedCoinId"))
        val shown = texts(page())
        assertFalse(shown.toString(), shown.contains("На биржах"))
        assertFalse(shown.toString(), shown.contains("Цена покупки неизвестна"))
    }

    @Test fun aCoinBoughtAndHeldOpensTheCoin() {
        countIn(null)
        home()
        tapRow("Позиция 1. ")
        assertEquals("bitcoin", fixture.get("selectedCoinId"))
    }

    /** Dogecoin was sold in full and lives in «Проданные монеты»: held by an exchange, it is among the coins again. */
    @Test fun aCoinSoldInFullIsListedAgainWhileAnExchangeHoldsIt() {
        assertFalse(rows(home()).any { it.contains("DOGE") })

        keep(Exchanges.BINANCE, System.currentTimeMillis(), Triple("DOGE", 100.0, 0.1))
        countIn(null)
        val said = rows(home())
        assertEquals(
            "Позиция ${OWN + 1}. ${quantity(100.0)} DOGE на Binance. Стоимость ${money(10.0)}. " +
                "Цена покупки неизвестна. Открыть актив",
            said.last(),
        )
        tapRow("Позиция ${OWN + 1}. ")
        assertEquals("Its records are the coin's page", "dogecoin", fixture.get("selectedCoinId"))
    }

    /**
     * The owner's example: 5 ETH on OKX and 10 ETH on Binance are 15 ETH in one row, here with the 4.5 bought. An
     * asset two exchanges hold alone is one row too, and, being no coin the app knows, a tap asks which exchange to
     * open.
     */
    @Test fun twoExchangesHoldingOneAssetAreOneRow() {
        val now = System.currentTimeMillis()
        keep(Exchanges.BINANCE, now, Triple("ETH", 10.0, 3_100.0), Triple("NEWT", 10.0, 1.0))
        keep(Exchanges.OKX, now, Triple("ETH", 5.0, 3_000.0), Triple("NEWT", 20.0, 1.1))
        countIn(null)
        Exchanges.setBook(app, Exchanges.OKX, null)
        val root = home()
        val said = rows(root)

        // 4.5 bought at 3 140, 10 held at 3 100 and 5 held at 3 000.
        assertTrue(said[0], said[0].startsWith("Позиция 1. Ethereum, ETH. Стоимость ${money(60_130.0)}. "))
        assertTrue(said[0], said[0].endsWith("В т. ч. ${quantity(15.0)} ETH на Binance, OKX — возможен двойной счёт"))
        assertEquals(
            "Позиция ${OWN + 1}. ${quantity(30.0)} NEWT на Binance, OKX. Стоимость ${money(32.0)}. " +
                "Цена покупки неизвестна. Открыть биржу",
            said.last(),
        )
        assertTrue(texts(root).toString(), texts(root).contains("Binance · OKX"))
        assertTrue("Priced between the two: 32 for 30", texts(root).contains(Formats.unitPrice(32.0 / 30)))
        assertTrue(texts(root).contains(money(COINS + 46_000.0 + 32.0)))

        tapRow("Позиция ${OWN + 1}. ")
        val which = ShadowDialog.getLatestDialog()
        assertEquals("NEWT на биржах", UiDialogs.title(which))
        assertEquals(
            listOf("Binance · ${quantity(10.0)} NEWT", "OKX · ${quantity(20.0)} NEWT"),
            UiDialogs.items(which),
        )
        assertTrue(UiDialogs.choose(which, 1))
        idle()
        assertEquals("exchange/okx", fixture.get("selectedSection"))
    }

    @Test fun withTheAmountsHiddenNoSumAndNoQuantityIsShownOrSaid() {
        countIn(null)
        val root = home(hidden = true)
        val said = rows(root)

        assertEquals(
            "Позиция 6. •••• USDT на Binance. Стоимость ••••. Цена покупки неизвестна. Открыть актив",
            said[OWN],
        )
        assertTrue(said[0], said[0].endsWith("В т. ч. •••• BTC на Binance — возможен двойной счёт"))
        val shown = texts(root)
        assertTrue(shown.toString(), shown.any { it.startsWith("В стоимости — •••• на биржах. ") })
        assertFalse("No sum: $shown", (shown + said).any { it.contains("$") })
        for (held in listOf(quantity(1_250.4), quantity(0.31), quantity(300.0))) {
            assertFalse("No quantity ($held): $shown", (shown + said).any { it.contains(held) })
        }
    }

    /**
     * An exchange connected before exchanges were counted in portfolios has no portfolio: the one open when the home
     * page is first drawn takes it, and no other counts it after that.
     */
    @Test fun anExchangeConnectedBeforeIsCountedInThePortfolioOpenWhenTheHomePageIsFirstDrawn() {
        store().edit().remove("book/binance").commit()
        assertFalse(Exchanges.hasBook(app, Exchanges.BINANCE))

        assertTrue(texts(home()).contains(money(COINS + BINANCE)))
        assertTrue(Exchanges.countedIn(app, Exchanges.BINANCE, null))

        fixture.set("activeBook", "b2")
        val other = home()
        assertTrue("Another portfolio does not count it too", texts(other).contains(money(COINS)))
        assertEquals(OWN, rows(other).size)
        assertTrue(Exchanges.countedIn(app, Exchanges.BINANCE, null))

        fixture.set("activeBook", null)
        assertTrue(texts(home()).contains(money(COINS + BINANCE)))
    }

    /** An exchange that answers when the test lets it, and keeps what it read as the real one does. */
    private inner class Gateway : ExchangeGateway {
        val asked = mutableListOf<String>()

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) = Unit

        override fun refresh(context: Context, exchange: String) {
            asked += exchange
            keep(exchange, System.currentTimeMillis(), Triple("BTC", 2.0, HUNDRED))
        }
    }

    /**
     * The coins show what the portfolio's exchange holds: balances read long ago are read anew as the coins are
     * shown, the page is drawn again with the answer, and fresh ones are not asked for again. An exchange counted in
     * another portfolio is not asked while the coins are shown (HomeTabsTest).
     */
    @Test fun oldBalancesOfThePortfoliosExchangeAreReadAnewWhileTheCoinsAreShown() {
        val gateway = Gateway()
        val exchange = StandardTestDispatcher()
        AppContainer.of(fixture.activity).replaceExchanges(ExchangeRepository(fixture.activity, gateway, exchange))

        /** The exchange answers what it was asked so far, and the page asked to be drawn is drawn. */
        fun answer() {
            exchange.scheduler.runCurrent()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RenderQueue.MERGE_MS * 2))
            idle()
        }
        keep(Exchanges.BINANCE, LONG_AGO, Triple("BTC", 1.0, HUNDRED))
        countIn(null)

        val old = texts(home())
        assertTrue("What was read long ago, until the answer: $old", old.contains(money(COINS + HUNDRED)))
        answer()
        assertEquals(listOf("binance"), gateway.asked)
        val fresh = texts(page())
        assertTrue("Drawn again with the answer: $fresh", fresh.contains(money(COINS + 2 * HUNDRED)))
        answer()
        home()
        answer()
        assertEquals("Fresh balances are not read again", listOf("binance"), gateway.asked)
    }

    /** Six coins have records (one sold in full); with seven more assets on the exchange the page is a list of rows. */
    @Test fun whatTheExchangeHoldsCountsTowardsALongList() {
        fun tokens(count: Int) = (1..count).map { Triple("TOKEN$it", it.toDouble(), 1.0) }.toTypedArray()
        countIn(null)
        keep(Exchanges.BINANCE, System.currentTimeMillis(), *tokens(RECORDED_UP_TO_TWELVE))
        home()
        assertNull("Twelve assets are one page", fixture.get("rowsList"))
        assertEquals(OWN + RECORDED_UP_TO_TWELVE, rows(page()).size)

        keep(Exchanges.BINANCE, System.currentTimeMillis(), *tokens(RECORDED_UP_TO_TWELVE + 1))
        home()
        assertNotNull("Thirteen are a list of rows", fixture.get("rowsList"))
    }

    @Test fun theSearchFindsAnAssetOfTheExchange() {
        countIn(null)
        home()
        assertTrue(UiNodes.find(page(), "Поиск в портфеле")!!.click())
        idle()
        UiFields.all(page()).single().type("bnb")
        idle()
        assertEquals(
            listOf(
                "Позиция 1. ${quantity(1.2)} BNB на Binance. Стоимость ${money(735.0)}. " +
                    "Цена покупки неизвестна. Открыть актив",
            ),
            rows(page()),
        )
    }

    @Test fun theExchangesPartIsSaidInEnglish() {
        AppLanguage.use(true)
        countIn(null)
        val root = home()
        val said = UiNodes.all(root).map { it.description }.filter { it.startsWith("Position ") }

        assertEquals(
            "The value includes ${money(BINANCE)} on exchanges. The purchase price of these coins is unknown, so " +
                "they are not in “Invested”, in the result or on the chart. No price, not in the value: NEWT.",
            texts(root).single { it.startsWith("The value includes ") },
        )
        assertTrue(
            said[0],
            said[0].endsWith("Open asset. Incl. ${quantity(0.31)} BTC on Binance — may be counted twice"),
        )
        assertEquals(
            "Position 7. ${quantity(1.2)} BNB on Binance. Value ${money(735.0)}. Purchase price unknown. Open asset",
            said[OWN + 1],
        )
        assertEquals(
            "Position 8. ${quantity(300.0)} NEWT on Binance. Value unavailable. No price — not in the value. " +
                "Open exchange",
            said[OWN + 2],
        )
    }

    private companion object {
        const val DRAIN_MS = 500L

        /** The chart types a coin with purchases chooses from, and what the panel says while a chart is counted. */
        val CHARTS = listOf("Цена", "Стоимость", "Прибыль")
        const val PREPARING = "Подготавливаем историю…"
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        /** How each row of the coins is said to begin, and the tab over them. */
        /** «На биржах» on a coin's page: the heading, the exchange's three texts and the note. */
        const val HELD_TEXTS = 5
        const val ROW = "Позиция "
        const val TABS = "Активы"

        /** The fixture's coins held now, and what they are worth at its prices. */
        const val OWN = 5
        const val COINS = 57_146.64

        /** What the fixture's Binance holds and prices. */
        const val BINANCE = 30_029.4

        /** How many texts a row has at most: its ticker, name, price, value, what is under the value, and its note. */
        const val ROW_TEXTS = 6

        /** With the six coins that have records, as many assets of the exchange make twelve lines. */
        const val RECORDED_UP_TO_TWELVE = 6

        const val HUNDRED = 100.0

        /** 2026-02-02: balances read then are old whenever the test runs. */
        const val LONG_AGO = 1_770_000_000_000L
    }
}
