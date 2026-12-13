package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trades read from an exchange's file made into the app's records, figures to the cent (amounts in USD) and to the
 * last digit (coins). No Android here: the records are checked by the ledger's own rules and sums.
 */
class TradeRecordsTest {
    private val btc = Leg.Coin("bitcoin", "BTC")
    private val eth = Leg.Coin("ethereum", "ETH")
    private val bnb = Leg.Coin("binancecoin", "BNB")
    private val pepe = Leg.Coin("pepe", "PEPE")
    private val eur = Leg.Money("EUR")

    /** Prices by coin or currency and day; what is not here is not known. */
    private val prices = mapOf(
        bnb to "2024-03-10" to 410.0,
        bnb to "2024-03-11" to 400.0,
        bnb to "2024-03-13" to 0.0,
        eth to "2024-04-10" to 3200.0,
        btc to "2024-04-10" to 64000.0,
        pepe to "2024-04-11" to 0.0,
        eth to "2024-04-11" to 3000.0,
        eur to "2024-03-13" to Double.NaN,
        eur to "2024-03-11" to 1.08,
        eur to "2024-05-02" to 1.1,
    )
    private val records = TradeRecords("binance", "Binance") { leg, date -> prices[leg to date] }

    private fun trade(key: String, date: String, paid: Amount, received: Amount, fee: Amount? = null) =
        Trade(key, date, paid, received, fee)

    private fun one(trade: Trade): Outcome = records.of(listOf(trade)).single()

    private fun purchaseOf(trade: Trade): Purchase {
        val outcome = one(trade) as Outcome.Records
        assertNull(outcome.sale)
        return outcome.purchase!!.also { Portfolio.validate(it) }
    }

    private fun saleOf(trade: Trade): BalanceOperation {
        val outcome = one(trade) as Outcome.Records
        assertNull(outcome.purchase)
        return outcome.sale!!.also { Portfolio.validate(it) }
    }

    @Test fun aCoinBoughtForAStablecoinIsAPurchaseInDollars() {
        val purchase = purchaseOf(
            trade("t1", "2024-03-11", Amount(Leg.Usd, 500.0), Amount(btc, 0.01), Amount(Leg.Usd, 0.5)),
        )
        assertTrue(purchase.id.startsWith("imp_"))
        assertEquals("bitcoin", purchase.coin)
        assertEquals("2024-03-11", purchase.date)
        assertEquals(0.01, purchase.quantity, 0.0)
        assertEquals(50000.0, purchase.price, CENT)
        assertEquals(500.5, purchase.invested, CENT)
        assertNull(purchase.deal)
    }

    /** A fee in the coin bought: the coins received are fewer by it, the price is the trade's. */
    @Test fun aFeeInTheCoinBoughtLeavesFewerCoins() {
        val purchase = purchaseOf(
            trade("t1", "2024-03-11", Amount(Leg.Usd, 500.0), Amount(btc, 0.01), Amount(btc, 0.00001)),
        )
        assertEquals(0.00999, purchase.quantity, 0.0)
        assertEquals(50000.0, purchase.price, CENT)
        assertEquals(500.0, purchase.invested, CENT)
    }

    @Test fun aFeeInAThirdCoinCostsItsDollarsOnTheDayOfTheTrade() {
        val purchase = purchaseOf(
            trade("t1", "2024-03-11", Amount(Leg.Usd, 500.0), Amount(btc, 0.01), Amount(bnb, 0.001)),
        )
        assertEquals(0.01, purchase.quantity, 0.0)
        assertEquals(500.4, purchase.invested, CENT)
    }

    @Test fun aCoinSoldForAStablecoinIsASaleOfItsDollars() {
        val sale = saleOf(trade("t1", "2024-03-11", Amount(btc, 0.01), Amount(Leg.Usd, 600.0), Amount(Leg.Usd, 0.6)))
        assertTrue(sale.id.startsWith("imp_"))
        assertEquals("bitcoin", sale.coin)
        assertEquals(-0.01, sale.quantity, 0.0)
        assertEquals(60000.0, sale.price, CENT)
        assertEquals(599.4, sale.proceeds, CENT)
        assertEquals("Binance", sale.note)
    }

    @Test fun aSaleWithAFeeInAThirdCoinBringsLessByItsDollars() {
        val sale = saleOf(trade("t1", "2024-03-11", Amount(btc, 0.01), Amount(Leg.Usd, 600.0), Amount(bnb, 0.001)))
        assertEquals(-0.01, sale.quantity, 0.0)
        assertEquals(599.6, sale.proceeds, CENT)
    }

    @Test fun aSaleWithAFeeInTheCoinSoldGivesTheFeeToo() {
        val sale = saleOf(trade("t1", "2024-03-11", Amount(btc, 0.01), Amount(Leg.Usd, 600.0), Amount(btc, 0.00001)))
        assertEquals(-0.01001, sale.quantity, 0.0)
        assertEquals(60000.0, sale.price, CENT)
        assertEquals(600.0, sale.proceeds, CENT)
    }

    /** As a purchase paid in euros from the app's form: the euros as paid, counted in USD at the day's rate. */
    @Test fun aCoinBoughtForEurosIsAPurchasePaidInEuros() {
        val purchase = purchaseOf(trade("t1", "2024-03-11", Amount(eur, 460.0), Amount(btc, 0.01), Amount(eur, 0.46)))
        val deal = purchase.deal!!
        assertEquals("EUR", deal.currency)
        assertEquals(46000.0, deal.price, CENT)
        assertEquals(460.46, deal.amount, CENT)
        assertEquals(1.08, deal.usdRate, 0.0)
        assertEquals(49680.0, purchase.price, CENT)
        assertEquals(497.30, purchase.invested, CENT)
    }

    @Test fun aFeeInDollarsOnAPurchaseInEurosIsPaidInEuros() {
        val purchase = purchaseOf(
            trade("t1", "2024-03-11", Amount(eur, 460.0), Amount(btc, 0.01), Amount(Leg.Usd, 1.08)),
        )
        assertEquals(461.0, purchase.deal!!.amount, CENT)
        assertEquals(497.88, purchase.invested, CENT)
    }

    @Test fun aCoinSoldForEurosBringsItsDollarsAtTheDaysRate() {
        val sale = saleOf(trade("t1", "2024-05-02", Amount(btc, 0.01), Amount(eur, 550.0), Amount(eur, 0.5)))
        assertEquals(-0.01, sale.quantity, 0.0)
        assertEquals(60500.0, sale.price, CENT)
        assertEquals(604.45, sale.proceeds, CENT)
    }

    /** As the app's swap form makes it: one id, the sale and the purchase both worth the coins given. */
    @Test fun aCoinForAnotherCoinIsASwapAtThePriceOfTheCoinGiven() {
        // Not the rate of the day's prices (0.05 BTC for 1 ETH): what the coins given were worth decides.
        val outcome = one(
            trade("t1", "2024-04-10", Amount(eth, 1.0), Amount(btc, 0.049), Amount(btc, 0.00005)),
        ) as Outcome.Records
        val sale = outcome.sale!!.also { Portfolio.validate(it) }
        val purchase = outcome.purchase!!.also { Portfolio.validate(it) }
        assertTrue(sale.id.startsWith("swap_"))
        assertEquals(sale.id, purchase.id)
        assertEquals("ethereum", sale.coin)
        assertEquals(-1.0, sale.quantity, 0.0)
        assertEquals(3200.0, sale.price, CENT)
        assertEquals(3200.0, sale.proceeds, CENT)
        assertEquals("на BTC", sale.note)
        assertEquals("bitcoin", purchase.coin)
        assertEquals(0.04895, purchase.quantity, 0.0)
        assertEquals(65306.12, purchase.price, CENT)
        assertEquals(3200.0, purchase.invested, CENT)
    }

    @Test fun aFeeInTheCoinGivenInASwapIsGivenToo() {
        val outcome = one(
            trade("t1", "2024-04-10", Amount(eth, 1.0), Amount(btc, 0.049), Amount(eth, 0.001)),
        ) as Outcome.Records
        assertEquals(-1.001, outcome.sale!!.quantity, 0.0)
        assertEquals(3200.0, outcome.sale!!.price, CENT)
        assertEquals(3200.0, outcome.sale!!.proceeds, CENT)
        assertEquals(0.049, outcome.purchase!!.quantity, 0.0)
        assertEquals(3200.0, outcome.purchase!!.invested, CENT)
    }

    @Test fun aSwapOfACoinWithoutAPriceIsWorthTheCoinReceived() {
        val outcome = one(trade("t1", "2024-04-10", Amount(pepe, 1e9), Amount(eth, 0.5))) as Outcome.Records
        assertEquals(1600.0, outcome.sale!!.proceeds, CENT)
        assertEquals(0.0000016, outcome.sale!!.price, 1e-12)
        assertEquals(1600.0, outcome.purchase!!.invested, CENT)
        assertEquals(3200.0, outcome.purchase!!.price, CENT)
        val noughtPrice = one(trade("t2", "2024-04-11", Amount(pepe, 1e9), Amount(eth, 0.5))) as Outcome.Records
        assertEquals(1500.0, noughtPrice.sale!!.proceeds, CENT)
    }

    @Test fun aFeeInAThirdCoinOnASwapIsAddedToWhatTheCoinsReceivedCost() {
        val fee = Amount(Leg.Usd, 3.2)
        val outcome = one(trade("t1", "2024-04-10", Amount(eth, 1.0), Amount(btc, 0.05), fee)) as Outcome.Records
        assertEquals(3200.0, outcome.sale!!.proceeds, CENT)
        assertEquals(3203.2, outcome.purchase!!.invested, CENT)
    }

    @Test fun aPriceNotKnownIsSaidWithItsDay() {
        val fee = trade("t1", "2024-03-12", Amount(Leg.Usd, 500.0), Amount(btc, 0.01), Amount(bnb, 0.001))
        assertEquals(Outcome.NoPrice(bnb, "2024-03-12"), one(fee))
        val euros = trade("t2", "2024-03-12", Amount(eur, 460.0), Amount(btc, 0.01))
        assertEquals(Outcome.NoPrice(eur, "2024-03-12"), one(euros))
        val swap = trade("t3", "2024-03-12", Amount(pepe, 1e9), Amount(eth, 0.5))
        assertEquals(Outcome.NoPrice(eth, "2024-03-12"), one(swap))
    }

    /** A price of 0 or not a number is no price: nothing would be counted at it. */
    @Test fun aPriceOfNothingIsNoPrice() {
        val fee = trade("t1", "2024-03-13", Amount(Leg.Usd, 500.0), Amount(btc, 0.01), Amount(bnb, 0.001))
        assertEquals(Outcome.NoPrice(bnb, "2024-03-13"), one(fee))
        val euros = trade("t2", "2024-03-13", Amount(eur, 460.0), Amount(btc, 0.01))
        assertEquals(Outcome.NoPrice(eur, "2024-03-13"), one(euros))
    }

    @Test fun aTradeWithoutACoinIsNotKept() {
        assertEquals(Outcome.NoCoin, one(trade("t1", "2024-03-11", Amount(eur, 92.0), Amount(Leg.Usd, 100.0))))
        assertEquals(Outcome.NoCoin, one(trade("t2", "2024-03-11", Amount(Leg.Usd, 100.0), Amount(Leg.Usd, 99.9))))
    }

    @Test fun figuresThatCannotBeATradeAreNotKept() {
        val usd = Amount(Leg.Usd, 500.0)
        val coins = Amount(btc, 0.01)
        assertEquals(Outcome.Invalid, one(trade("t1", "2024-03-11", Amount(Leg.Usd, 0.0), coins)))
        assertEquals(Outcome.Invalid, one(trade("t2", "2024-03-11", usd, Amount(btc, Double.NaN))))
        assertEquals(Outcome.Invalid, one(trade("t3", "2024-03-11", Amount(btc, 1.0), Amount(btc, 1.0))))
        assertEquals(Outcome.Invalid, one(trade("t4", "2024-03-11", usd, coins, Amount(bnb, -1.0))))
        assertEquals(Outcome.Invalid, one(trade("t5", "2024-03-11", usd, coins, Amount(btc, 0.01))))
        assertEquals(Outcome.Invalid, one(trade("t6", "2024-03-11", coins, usd, Amount(Leg.Usd, 501.0))))
        val cents = Amount(Leg.Usd, 0.3)
        assertEquals(Outcome.Invalid, one(trade("t7", "2024-03-11", coins, cents, Amount(bnb, 0.001))))
    }

    /** Reading the same file again gives the same ids: what the app already has is not added twice. */
    @Test fun theSameTradesGiveTheSameIds() {
        val trades = listOf(
            trade("t1", "2024-03-11", Amount(Leg.Usd, 500.0), Amount(btc, 0.01)),
            trade("t2", "2024-03-11", Amount(btc, 0.01), Amount(Leg.Usd, 600.0)),
            trade("t3", "2024-04-10", Amount(eth, 1.0), Amount(btc, 0.05)),
        )
        val first = idsOf(records.of(trades))
        assertEquals(first, idsOf(records.of(trades)))
        assertEquals(first.toSet().size, first.size)
        first.forEach { assertTrue(it, it.matches(Regex("(imp|swap)_[0-9a-f]{32}"))) }
        val elsewhere = TradeRecords("okx", "OKX") { leg, date -> prices[leg to date] }
        assertTrue(idsOf(elsewhere.of(trades)).none { it in first })
    }

    /** Two fills alike in every figure are two trades: each keeps its own id, the same on every reading. */
    @Test fun tradesAlikeInOneFileAreToldApartByTheirOrder() {
        val key = "2024-03-11 10:00:00|BTCUSDT|BUY|0.01|500"
        val fill = trade(key, "2024-03-11", Amount(Leg.Usd, 500.0), Amount(btc, 0.01))
        val ids = idsOf(records.of(listOf(fill, fill)))
        assertEquals(2, ids.toSet().size)
        assertEquals(ids, idsOf(records.of(listOf(fill, fill))))
        assertEquals(ids.first(), idsOf(records.of(listOf(fill))).single())
        assertNotEquals(ids.last(), idsOf(records.of(listOf(fill))).single())
    }

    /**
     * A year of one account: two purchases (a fee in dollars, a fee in bitcoin), a sale with a fee in BNB and a swap
     * of bitcoin for ether. The ledger counts the records as it counts those made by hand: average cost.
     */
    @Test fun theLedgerCountsImportedTradesToTheCent() {
        val trades = listOf(
            trade("t1", "2024-01-10", Amount(Leg.Usd, 900.0), Amount(btc, 0.02), Amount(Leg.Usd, 0.9)),
            trade("t2", "2024-02-10", Amount(Leg.Usd, 480.0), Amount(btc, 0.01), Amount(btc, 0.00001)),
            trade("t3", "2024-03-10", Amount(btc, 0.015), Amount(Leg.Usd, 1050.0), Amount(bnb, 0.002)),
            trade("t4", "2024-04-10", Amount(btc, 0.005), Amount(eth, 0.1), Amount(eth, 0.0001)),
        )
        val made = records.of(trades).map { it as Outcome.Records }
        val purchases = made.mapNotNull { it.purchase }
        val sales = made.mapNotNull { it.sale }
        val holdings = Portfolio.holdings(purchases, sales).associateBy { it.coin }
        val bitcoin = holdings.getValue("bitcoin")
        assertEquals(0.00999, bitcoin.quantity, 1e-12)
        assertEquals(1380.90, bitcoin.grossCost, CENT)
        assertEquals(459.99, bitcoin.cost, CENT)
        assertEquals(448.27, bitcoin.realized, CENT)
        assertEquals(0.02, bitcoin.soldQuantity, 1e-12)
        val ether = holdings.getValue("ethereum")
        assertEquals(0.0999, ether.quantity, 1e-12)
        assertEquals(320.00, ether.cost, CENT)
        assertEquals(0.0, ether.realized, CENT)
    }

    private fun idsOf(outcomes: List<Outcome>): List<String> =
        outcomes.map { outcome -> (outcome as Outcome.Records).let { it.purchase?.id ?: it.sale!!.id } }

    private companion object {
        /** Half a cent: an amount is right when it rounds to the expected cent. */
        const val CENT = 0.005
    }
}
