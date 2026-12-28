package com.coinfolio.portfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Less usual ways of coins between the places of one portfolio: in what order, through what and how much they went. */
class PortfolioLedgerCornersTest : PortfolioLedgerStories() {
    private val first = "2023-01-10 bought 1 bitcoin for 20000.00"

    /** Everything bought is sent to the ledger, and the exchange is seen empty a month later, then as [seen]. */
    private fun sent(vararg more: ExchangeTransfer, seen: List<Sighting> = emptyList()) = history(
        listOf(bought),
        listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")) + more,
        listOf(saw(at("2023-03-01"))) + seen,
    )

    /** Coins spent that no price is known for, neither the day's nor any before: the exchange never told one. */
    @Test fun withoutAPriceForWhatWasSpentTheTransfersAreNotFollowed() {
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", tx = "t")),
            listOf(saw(at("2023-02-02")))))
        val through = okx(history(emptyList(),
            listOf(into(at("2023-02-01", 13), "BTC 1", tx = "t"), out(at("2023-02-03"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-01-01")), saw(at("2023-02-02"), "BTC 1"), saw(at("2023-02-04"), "BTC 0"))))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-06-01"), "bitcoin 0.4"))

        assertEquals("Each exchange is counted by itself",
            listOf("binance: $first", "binance: 2023-02-02 sold 1 bitcoin for 20000.00 (Ушло с Binance) ~"),
            ofBitcoin(told(listOf(from, through), ledger)))
        assertTrue("The price is asked for", "2023-06-01" in unpriced(listOf(from, through), ledger))

        prices[btc to "2023-06-01"] = 27_000.0
        assertEquals("Until it is found", listOf("binance: $first",
            "okx: 2023-06-01 sold 0.6 bitcoin for 16200.00 (Ушло с OKX) ~", "stored 0.4 bitcoin"),
            ofBitcoin(told(listOf(from, through), ledger)))
    }

    @Test fun coinsMayPassThroughAnExchangeBetweenItsReadings() {
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", tx = "t")),
            listOf(saw(at("2023-02-02")))))
        val through = okx(history(emptyList(),
            listOf(into(at("2023-02-01", 13), "BTC 1", tx = "t"), out(at("2023-02-03"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-01-01")), saw(at("2023-03-01")))))

        assertEquals(listOf("binance: $first", "stored 1.0 bitcoin"),
            ofBitcoin(told(listOf(from, through), address("ledger", saw(at("2023-03-01"), "bitcoin 1")))))
    }

    @Test fun theWalletMayBeReadBeforeTheExchangeTellsOfTheDeposit() {
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.4"))
        for (from in listOf("ledger", null)) {
            val history = sent(into(at("2023-05-01", 17), "BTC 0.6", from),
                seen = listOf(saw(at("2023-05-01", 18), "BTC 0.6 at 28000")))
            assertEquals("From $from", listOf(first, "stored 0.4 bitcoin"), ofBitcoin(told(history, ledger)))
        }
    }

    @Test fun aDepositMonthsAfterCoinsWereMissedIsNotOfThem() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = sent(into(at("2023-07-02"), "BTC 0.4", "ledger"),
            seen = listOf(saw(at("2023-07-02", 13), "BTC 0.4 at 30000")))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.4"),
            saw(at("2023-07-03"), "bitcoin 0"))

        assertEquals(listOf(first, "2023-05-01 sold 0.6 bitcoin for 16800.00 (Ушло с Binance) ~"),
            ofBitcoin(told(history, ledger)))
    }

    @Test fun aDepositIsNotLookedForTwice() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = sent(into(at("2023-05-01"), "BTC 0.6", "ledger"),
            seen = listOf(saw(at("2023-05-01", 13), "BTC 0.6 at 28000")))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.1"))

        assertEquals("What else is missing at the moment of the deposit was spent",
            listOf(first, "2023-05-01 sold 0.3 bitcoin for 8400.00 (Ушло с Binance) ~", "stored 0.1 bitcoin"),
            ofBitcoin(told(history, ledger)))
    }

    /** What the wallets were short of when they were read next, whatever came to them since. */
    @Test fun aDepositNobodySaysTheSenderOf() {
        val seen = listOf(saw(at("2023-05-01", 14), "BTC 0.6 at 28000"))
        val richer = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01", 13), "bitcoin 0.4"),
            saw(at("2023-07-01"), "bitcoin 5.4"))
        assertEquals("Coins of another's came much later", listOf(first, "stored 0.4 bitcoin"),
            ofBitcoin(told(sent(into(at("2023-05-01"), "BTC 0.6"), seen = seen), richer)))

        val both = history(listOf(bought, buy("BTC-USDT", at("2023-04-01"), 0.5, 25_000.0)),
            listOf(out(at("2023-02-01"), "BTC 1", to = "ledger"), into(at("2023-05-01", 10), "BTC 0.6"),
                out(at("2023-05-01", 11), "BTC 0.5", to = "ledger")),
            listOf(saw(at("2023-03-01")), saw(at("2023-04-02"), "BTC 0.5")) + seen)
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01", 13), "bitcoin 0.9"))
        assertEquals("One's own came the same day",
            listOf(first, "2023-04-01 bought 0.5 bitcoin for 12500.00", "stored 0.9 bitcoin"),
            ofBitcoin(told(both, ledger)))
    }

    @Test fun anotherWalletCountsWithWhatItHeldWhenFirstRead() {
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-04-01"), "bitcoin 0"))
        assertEquals("Two months later", listOf(first, "stored 1.0 bitcoin"),
            ofBitcoin(told(sent(), ledger, address("trezor", saw(at("2023-06-01"), "bitcoin 1")))))
    }

    @Test fun aWalletTheCoinIsLeftOutOfDoesNotCoverForAnother() {
        prices[btc to "2023-05-01"] = 28_000.0
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.5"))
        val trezor = address("trezor", saw(at("2023-03-01"), "bitcoin 1"), left = "bitcoin")

        assertEquals(listOf(first, "2023-05-01 sold 0.5 bitcoin for 14000.00 (Ушло с Binance) ~",
            "stored 0.5 bitcoin"), ofBitcoin(told(sent(), ledger, trezor)))
    }

    @Test fun whatIsMissingMayHaveComeInParts() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.5", to = "ledger"),
            out(at("2023-02-02"), "BTC 0.5", to = "ledger")), listOf(saw(at("2023-03-01"))))

        assertEquals(listOf(first, "2023-05-01 sold 0.8 bitcoin for 22400.00 (Ушло с Binance) ~",
            "stored 0.2 bitcoin"), ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 1"),
                saw(at("2023-05-01"), "bitcoin 0.2")))))
    }

    @Test fun coinsMayBeSentTheMomentTheyAreBought() {
        val history = history(listOf(bought), listOf(out(at("2023-01-10"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-03-01"))))
        assertEquals(listOf(first, "stored 1.0 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 1")))))
    }

    /** From Binance on 1 February in transactions "a", "b"… to OKX, which holds [held] a day later. */
    private fun between(
        sent: List<ExchangeTransfer>,
        came: List<ExchangeTransfer>,
        left: String,
        held: String,
    ): List<PortfolioLedger.Source> = listOf(
        binance(history(listOf(bought), sent, listOf(saw(at("2023-02-02"), "BTC $left")))),
        okx(history(emptyList(), came, listOf(saw(at("2023-01-01")), saw(at("2023-02-02"), "BTC $held at 24000")))),
    )

    @Test fun oneExchangeMayTellOfTheTransferLaterThanTheOther() {
        assertEquals("The deposit is told first", listOf("binance: $first"), ofBitcoin(told(between(
            listOf(out(at("2023-02-01", 14), "BTC 1", tx = "a")), listOf(into(at("2023-02-01", 13), "BTC 1", tx = "a")),
            left = "0", held = "1"))))
    }

    @Test fun noMoreComesThanTheOtherExchangeSays() {
        assertEquals("It rounded what came", listOf("binance: $first"), ofBitcoin(told(between(
            listOf(out(at("2023-02-01"), "BTC 1", tx = "a")),
            listOf(into(at("2023-02-01", 13), "BTC 0.9999995", tx = "a")), left = "0", held = "0.9999995"))))
        assertEquals("Of what the first did not know the cost of, neither does the second",
            listOf("binance: $first", "okx: 2023-02-02 bought 2 bitcoin for 48000.00 ~"), ofBitcoin(told(between(
                listOf(out(at("2023-02-01"), "BTC 3", tx = "a")), listOf(into(at("2023-02-01", 13), "BTC 3", tx = "a")),
                left = "0", held = "3"))))
    }

    @Test fun eachWithdrawalIsOneDeposit() {
        assertEquals("Two of the same amount in one transaction", listOf("binance: $first"), ofBitcoin(told(between(
            listOf(out(at("2023-02-01", 9), "BTC 0.3", tx = "a"), out(at("2023-02-01", 10), "BTC 0.3", tx = "a")),
            listOf(into(at("2023-02-01", 11), "BTC 0.3", tx = "a"), into(at("2023-02-01", 12), "BTC 0.3", tx = "a")),
            left = "0.4", held = "0.6"))))
        prices[btc to "2023-02-02"] = 24_000.0
        assertEquals("Two transfers without a transaction are not one", listOf("binance: $first",
            "binance: 2023-02-02 sold 0.5 bitcoin for 12000.00 (Ушло с Binance) ~",
            "okx: 2023-02-02 bought 0.5 bitcoin for 12000.00 ~"), ofBitcoin(told(between(
                listOf(out(at("2023-02-01"), "BTC 0.5")), listOf(into(at("2023-02-01", 13), "BTC 0.5")),
                left = "0.5", held = "0.5"))))
    }

    /** One may follow the address an exchange gave for deposits as well: the coins are on the exchange. */
    @Test fun theAddressOfTheOtherExchangeIsNoWallet() {
        val sources = between(listOf(out(at("2023-02-01"), "BTC 1", to = "okx", tx = "a")),
            listOf(into(at("2023-02-01", 13), "BTC 1", tx = "a")), left = "0", held = "1")
        assertEquals(listOf("binance: $first"),
            ofBitcoin(told(sources, address("okx", saw(at("2023-02-02"), "bitcoin 0")))))
    }

    /** Bitcoin at OKX, 0.2 of it bought there, with what came from Binance and [seen] there. */
    private fun arriving(
        sent: List<ExchangeTransfer>,
        left: List<Sighting>,
        came: List<ExchangeTransfer>,
        vararg seen: Sighting,
    ): List<PortfolioLedger.Source> = listOf(
        binance(history(listOf(bought), sent, left)),
        okx(history(listOf(buy("BTC-USDT", at("2023-01-20"), 0.2, 21_000.0)), came,
            listOf(saw(at("2023-01-20", 13), "BTC 0.2")) + seen)),
    )

    @Test fun depositsNotCountedYetAreThoseOfTheLastThreeHours() {
        val known = listOf("binance: $first", "okx: 2023-01-20 bought 0.2 bitcoin for 4200.00")
        val two = arriving(
            listOf(out(at("2023-02-01", 9), "BTC 0.3", tx = "a"), out(at("2023-02-01", 10), "BTC 0.2", tx = "b")),
            listOf(saw(at("2023-02-01", 11), "BTC 0.5")),
            listOf(into(at("2023-02-01", 10), "BTC 0.3", tx = "a"), into(at("2023-02-01", 11), "BTC 0.2", tx = "b")),
            saw(at("2023-02-01", 12), "ETH 1"), saw(at("2023-02-01", 14), "BTC 0.7"),
        )
        assertEquals("Both of them", known, ofBitcoin(told(two)))

        prices[btc to "2023-05-01"] = 28_000.0
        val old = arriving(
            listOf(out(at("2023-02-01", 9), "BTC 0.5", tx = "a"), out(at("2023-05-01", 9), "BTC 0.1", tx = "b")),
            listOf(saw(at("2023-02-01", 11), "BTC 0.5"), saw(at("2023-05-01", 11), "BTC 0.4")),
            listOf(into(at("2023-02-01", 10), "BTC 0.5", tx = "a"), into(at("2023-05-01", 10), "BTC 0.1", tx = "b")),
            saw(at("2023-02-01", 14), "BTC 0.7"), saw(at("2023-05-01", 12), "BTC 0.2"),
        )
        assertEquals("Not one of months ago",
            known + "okx: 2023-05-01 sold 0.6 bitcoin for 16800.00 (Ушло с OKX) ~", ofBitcoin(told(old)))
    }

    @Test fun aDepositFromElsewhereDoesNotPutTheOthersOff() {
        prices[btc to "2023-02-01"] = 24_000.0
        val sources = arriving(
            listOf(out(at("2023-02-01", 9), "BTC 0.5", tx = "a")), listOf(saw(at("2023-02-01", 10), "BTC 0.5")),
            listOf(into(at("2023-02-01", 10), "BTC 0.5", tx = "a"), into(at("2023-02-01", 12), "BTC 0.1")),
            saw(at("2023-02-01", 13), "ETH 1"),
        )
        assertEquals(listOf("binance: $first", "okx: 2023-01-20 bought 0.2 bitcoin for 4200.00",
            "okx: 2023-02-01 sold 0.5 bitcoin for 12000.00 (Ушло с OKX) ~"),
            ofBitcoin(told(sources, address("ledger", saw(at("2023-02-01", 9), "bitcoin 0")))))
    }

    @Test fun aDollarOfFeesIsToldByTheLastPriceKnown() {
        prices[btc to "2023-05-01"] = 25_000.0
        assertEquals("No price of 1 April is known", listOf(first,
            "2023-05-01 sold 0.00006 bitcoin for 1.50 (Ушло с Binance) ~", "stored 0.99994 bitcoin"),
            ofBitcoin(told(sent(), address("ledger", saw(at("2023-03-01"), "bitcoin 1"),
                saw(at("2023-04-01"), "bitcoin 0.99996"), saw(at("2023-05-01"), "bitcoin 0.99994")))))
    }

    @Test fun aNetworksFeeTellsNoPriceOfTheCoin() {
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.4", to = "ledger", fee = 0.0005)),
            listOf(saw(at("2023-02-02"), "BTC 0.4995")))
        assertEquals("The last price known is that of the purchase", listOf(first,
            "2023-02-01 paid the network 0.0005 bitcoin (Binance)",
            "2023-02-02 sold 0.1 bitcoin for 2000.00 (Ушло с Binance) ~", "stored 0.4 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-02-02"), "bitcoin 0.4")))))
    }

    /** The story's telling itself checks that every record has an id of its own. */
    @Test fun coinsMayBeMissedOnTheExchangeAndInTheWalletAtOnce() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.5", to = "ledger")),
            listOf(saw(at("2023-03-01"), "BTC 0.5"), saw(at("2023-05-01"), "BTC 0.4 at 28000")))
        assertEquals(listOf(first, "2023-05-01 sold 0.1 bitcoin for 2800.00 (Ушло с Binance) ~",
            "2023-05-01 sold 0.3 bitcoin for 8400.00 (Ушло с Binance) ~", "stored 0.2 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 0.5"),
                saw(at("2023-05-01"), "bitcoin 0.2")))))
    }
}
