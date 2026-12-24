package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.google.firebase.FirebaseApp
import java.time.Duration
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

/**
 * «На биржах» on a coin's page, in the real MainActivity with the fixture's portfolio (0.4496 BTC worth 30 752,64;
 * 4.5 ETH; dogecoin bought and sold out) and its Binance (0.31 BTC worth 21 204 among others).
 *
 * The page's own figures are the records': the exchanges' coins have no purchase price. So what the exchanges
 * counted in the open portfolio hold of the coin is listed apart, under the figures: each exchange with how much it
 * holds and what that is worth at its price, and a note of what the portfolio counts of the coin in all (as its row
 * on the home page says) and that coins recorded too may be counted twice. An exchange counted in another portfolio
 * is not there, nor is the part for a coin no exchange holds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinHeldTest {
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

    /** The page of [coin], drawn anew, with the amounts [hidden] or shown; what it shows, top to bottom. */
    private fun coin(coin: String, hidden: Boolean = false): List<String> {
        fixture.set("balancesHidden", hidden)
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", coin)
        fixture.invoke("render")
        idle()
        return UiNodes.texts(page()).map { it.value }
    }

    /** The page drawn now. */
    private fun page() = fixture.get("pageView") as View

    /** The rows of the exchanges, as a screen reader says each. */
    private fun rows() = UiNodes.all(page()).map { it.description }.filter { it.endsWith(OPEN) }

    /** The note under the rows: the text after the last of them. */
    private fun note(shown: List<String>) = shown.single { it.contains(WHY) }

    /** Counts [exchange] in the portfolio [book]: null is the main one, which is open. */
    private fun countIn(book: String?, exchange: String = Exchanges.BINANCE) = Exchanges.setBook(app, exchange, book)

    /** Keeps what [exchange] holds, read now: each asset with how much of it and its price, or null for none. */
    private fun keep(exchange: String, vararg held: Triple<String, Double, Double?>) {
        val balances = JSONArray()
        for ((asset, quantity, price) in held) {
            val balance = JSONObject().put("asset", asset).put("quantity", quantity)
            balances.put(balance.put("price", price ?: JSONObject.NULL))
        }
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "fixture").commit()
        val read = JSONObject().put("at", System.currentTimeMillis()).put("balances", balances)
        app.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE).edit()
            .putString("snapshot/$exchange", read.toString()).commit()
    }

    private fun money(value: Double) = Formats.money(value)

    private fun quantity(value: Double) = Formats.quantity(value)

    /** Bitcoin is bought (0.4496) and held by Binance (0.31): the page's figures stay the records'. */
    @Test fun whatTheExchangeHoldsIsListedUnderTheFiguresOfTheRecords() {
        val without = coin(BITCOIN)
        countIn(null)
        val with = coin(BITCOIN)

        assertFalse("Counted in another portfolio, the exchange is not on the page", without.contains(HEADING))
        assertTrue(with.toString(), with.contains(HEADING))
        val part = with.drop(with.indexOf(HEADING)).take(PART_TEXTS)
        assertEquals(listOf(HEADING, "Binance", "${quantity(0.31)} BTC", money(BTC_HELD)), part.dropLast(1))
        assertEquals(
            "С записанным в портфеле — ${quantity(0.7596)} BTC на ${money(BTC_OWN + BTC_HELD)}, как в списке " +
                "«Активы». Цена покупки монет на биржах неизвестна, поэтому стоимость позиции, результат и график " +
                "на этой странице — только по записям. Если на бирже лежат те же монеты, что записаны покупками, " +
                "в стоимости портфеля они посчитаны дважды.",
            part.last(),
        )
        assertEquals("Binance: ${quantity(0.31)} BTC, ${money(BTC_HELD)}. $OPEN", rows().single())
        assertTrue("The position is the records' own", with.contains(money(BTC_OWN)))
        // The chart under them is calculated between the two pages; the figures over it are the same.
        assertEquals(
            "The figures of the records are as they were, and the part is between them and the chart",
            without.takeWhile { it != CHART },
            with.takeWhile { it != CHART } - part.toSet(),
        )
        assertTrue(with.indexOf(HEADING) < with.indexOf(CHART))
    }

    @Test fun aCoinNoExchangeHoldsHasNoSuchPart() {
        countIn(null)
        val shown = coin(ETHEREUM)
        assertFalse(shown.toString(), shown.contains(HEADING))
        assertTrue(rows().isEmpty())
    }

    @Test fun aTapOnAnExchangeOpensItsPage() {
        countIn(null)
        coin(BITCOIN)
        val row = UiNodes.all(page()).first { it.description.startsWith("Binance: ") }

        assertTrue(row.click())
        idle()

        assertEquals("exchange/binance", fixture.get("selectedSection"))
        assertNull("The coin's page is left", fixture.get("selectedCoinId"))
        assertNotNull(UiNodes.find(page(), "Обновить"))
    }

    /** «Операции» is the coin's ledger: what the exchanges hold is no record. */
    @Test fun theLedgerOfTheCoinDoesNotListTheExchanges() {
        countIn(null)
        coin(BITCOIN)
        fixture.activity.models.assetModel().tab = AssetTab.OPERATIONS
        val ledger = coin(BITCOIN)
        assertFalse(ledger.toString(), ledger.contains(HEADING))
    }

    @Test fun withTheAmountsHiddenNoQuantityOrSumIsShown() {
        countIn(null)
        val shown = coin(BITCOIN, hidden = true)

        val part = shown.drop(shown.indexOf(HEADING)).take(PART_TEXTS)
        assertEquals(listOf(HEADING, "Binance", "$HIDDEN BTC", HIDDEN), part.dropLast(1))
        assertTrue("No sum of the coin in all: ${part.last()}", part.last().startsWith(WHY))
        assertTrue(part.last(), part.last().endsWith("посчитаны дважды."))
        assertEquals("Binance: $HIDDEN BTC, $HIDDEN. $OPEN", rows().single())
    }

    /** Dogecoin is sold out, and the exchange holds some: none of it is recorded now, so nothing is counted twice. */
    @Test fun aCoinSoldOutAndHeldIsNotSaidToBeCountedTwice() {
        keep(Exchanges.BINANCE, Triple("DOGE", 1_000.0, 0.1))
        countIn(null)

        val shown = coin(DOGECOIN)

        val part = shown.drop(shown.indexOf(HEADING)).take(PART_TEXTS)
        assertEquals(listOf(HEADING, "Binance", "${quantity(1_000.0)} DOGE", money(HUNDRED)), part.dropLast(1))
        assertEquals(
            "Цена покупки монет на биржах неизвестна, поэтому стоимость позиции, результат и график на этой " +
                "странице — только по записям.",
            part.last(),
        )
    }

    /** The owner's example: ether on two exchanges, and some of it bought. */
    @Test fun twoExchangesAreTwoRowsAndOneSum() {
        keep(Exchanges.BINANCE, Triple("ETH", 10.0, 3_000.0))
        keep(Exchanges.OKX, Triple("ETH", 5.0, 3_100.0))
        countIn(null)
        countIn(null, Exchanges.OKX)

        val shown = coin(ETHEREUM)

        assertEquals(
            listOf(
                "Binance: ${quantity(10.0)} ETH, ${money(30_000.0)}. $OPEN",
                "OKX: ${quantity(5.0)} ETH, ${money(15_500.0)}. $OPEN",
            ),
            rows(),
        )
        // 4.5 bought at a quote of 3 140, with 10 at 3 000 and 5 at 3 100.
        val all = "С записанным в портфеле — ${quantity(19.5)} ETH на ${money(59_630.0)}, как в списке «Активы». "
        assertTrue(note(shown), note(shown).startsWith(all))
    }

    /** One of the two is counted in another portfolio: it is not on the page, nor in the sum. */
    @Test fun anExchangeOfAnotherPortfolioIsLeftOut() {
        keep(Exchanges.BINANCE, Triple("ETH", 10.0, 3_000.0))
        keep(Exchanges.OKX, Triple("ETH", 5.0, 3_100.0))
        countIn(null)
        countIn("b1", Exchanges.OKX)

        val shown = coin(ETHEREUM)

        assertEquals(listOf("Binance: ${quantity(10.0)} ETH, ${money(30_000.0)}. $OPEN"), rows())
        assertTrue(note(shown), note(shown).startsWith("С записанным в портфеле — ${quantity(14.5)} ETH на "))
    }

    /** The exchange has no price for it: it is worth nothing in the sum, and the row says there is no price. */
    @Test fun aBalanceWithoutAPriceSaysSo() {
        keep(Exchanges.BINANCE, Triple("BTC", 0.31, null))
        countIn(null)

        val shown = coin(BITCOIN)

        assertEquals("Binance: ${quantity(0.31)} BTC, нет цены. $OPEN", rows().single())
        val all = "С записанным в портфеле — ${quantity(0.7596)} BTC на ${money(BTC_OWN)}, как в списке «Активы». "
        assertTrue(note(shown), note(shown).startsWith(all))
    }

    @Test fun thePartIsSaidInEnglish() {
        AppLanguage.use(true)
        countIn(null)

        val shown = coin(BITCOIN)

        assertTrue(shown.toString(), shown.contains("On exchanges"))
        assertEquals(
            "With what the portfolio records: ${quantity(0.7596)} BTC worth ${money(BTC_OWN + BTC_HELD)}, as in " +
                "the “Assets” list. The purchase price of the coins on exchanges is unknown, so the position " +
                "value, the result and the chart on this page come from the records alone. If the exchange holds " +
                "the same coins that are recorded as purchases, they are counted twice in the portfolio value.",
            shown.single { it.startsWith("With what the portfolio records") },
        )
        val said = UiNodes.all(page()).map { it.description }.single { it.startsWith("Binance: ") }
        assertEquals("Binance: ${quantity(0.31)} BTC, ${money(BTC_HELD)}. Open the exchange", said)
    }

    private companion object {
        const val DRAIN_MS = 500L

        const val BITCOIN = "bitcoin"
        const val ETHEREUM = "ethereum"
        const val DOGECOIN = "dogecoin"

        /** The part's heading, how a row of it ends when said, and how the note of why begins. */
        const val HEADING = "На биржах"
        const val OPEN = "Открыть биржу"
        const val WHY = "Цена покупки монет на биржах неизвестна"

        /** The title of the coin's chart, under the figures. */
        const val CHART = "История"

        /** The heading, an exchange's name, how much it holds, what that is worth, and the note. */
        const val PART_TEXTS = 5

        /** What the fixture's 0.4496 BTC are worth at 68 400, and the 0.31 BTC its Binance holds. */
        const val BTC_OWN = 30_752.64
        const val BTC_HELD = 21_204.0

        const val HUNDRED = 100.0
        const val HIDDEN = "••••"
    }
}
