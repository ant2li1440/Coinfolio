package com.coinfolio.portfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Coins sent between places of one portfolio are neither sold nor bought: they stay in it as they were bought. */
class PortfolioLedgerTest : PortfolioLedgerStories() {
    @Test fun coinsSentToOnesOwnWalletAreNotSold() {
        prices[btc to "2023-03-01"] = 23_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.4", to = "ledger", fee = 0.0005)),
            listOf(saw(at("2023-03-01"), "BTC 0.5995 at 23000")))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 0.4"))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-02-01 paid the network 0.0005 bitcoin (Binance)", "stored 0.4 bitcoin"),
            ofBitcoin(told(history, ledger)))
        assertEquals("The network's fee is no sale: what was paid stays",
            listOf("bitcoin 0.9995 cost 20000.00 taken 0.00"), ofBitcoin(together(listOf(binance(history)), ledger)))

        assertEquals("To another's address they are gone", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-03-01 sold 0.4005 bitcoin for 9211.50 (Ушло с Binance) ~"),
            ofBitcoin(told(history, address("trezor", saw(at("2023-03-01"), "bitcoin 0.4")))))
        assertEquals("And without a wallet too", ofBitcoin(told(history)),
            ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 0.4"), left = "bitcoin"))))
    }

    @Test fun theyMayHaveBeenSentLongBeforeTheWalletIsConnected() {
        prices[btc to "2026-12-28"] = 90_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2026-12-28"))))

        fun with(held: String) = ofBitcoin(told(history, address("ledger", saw(at("2026-12-28", 13), held))))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 1.0 bitcoin"), with("bitcoin 1"))
        assertEquals("What came from elsewhere has no known cost, and is left to the wallet",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 1.0 bitcoin"), with("bitcoin 3.5"))
        assertEquals("What is there no more was spent, the app says when it found out",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00",
                "2026-12-28 sold 0.75 bitcoin for 67500.00 (Ушло с Binance) ~", "stored 0.25 bitcoin"),
            with("bitcoin 0.25"))
        assertEquals("The wallet is empty", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2026-12-28 sold 1 bitcoin for 90000.00 (Ушло с Binance) ~"), with("ethereum 5"))
    }

    @Test fun whatTheWalletSpendsLaterIsSoldTheDayItIsMissed() {
        prices[btc to "2023-06-01"] = 27_000.0
        prices[btc to "2023-07-01"] = 30_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-03-01"))))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1.5"), saw(at("2023-05-01"), "bitcoin 1.2"),
            saw(at("2023-06-01"), "bitcoin 0.9"), saw(at("2023-07-01"), "bitcoin 0.2"),
            saw(at("2023-08-01"), "bitcoin 2"))

        assertEquals("What has no known cost goes first", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-06-01 sold 0.1 bitcoin for 2700.00 (Ушло с Binance) ~",
            "2023-07-01 sold 0.7 bitcoin for 21000.00 (Ушло с Binance) ~", "stored 0.2 bitcoin"),
            ofBitcoin(told(history, ledger)))
    }

    @Test fun coinsOnTheirWayAreNotMissed() {
        val sent = at("2023-06-01", 9)
        val history = history(listOf(bought), listOf(out(sent, "BTC 1", to = "ledger")), listOf(saw(sent + 1)))
        val hour = 3_600_000L
        val before = saw(at("2023-05-31"))

        assertEquals("Not there yet", listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 1.0 bitcoin"),
            ofBitcoin(told(history, address("ledger", before, saw(sent + 23 * hour)))))
        prices[btc to "2023-06-02"] = 27_000.0
        assertEquals("Nor a day later", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-06-02 sold 1 bitcoin for 27000.00 (Ушло с Binance) ~"),
            ofBitcoin(told(history, address("ledger", before, saw(sent + 24 * hour)))))
        val late = address("ledger", before, saw(sent + 24 * hour), saw(sent + 48 * hour, "bitcoin 1"))
        assertEquals("Unless they come within the day after", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "stored 1.0 bitcoin"), ofBitcoin(told(history, late)))
    }

    @Test fun coinsMovedBetweenOnesWalletsAreStillThere() {
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-03-01"))))
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-04-01"), "bitcoin 0"))

        val trezor = address("trezor", saw(at("2023-04-01", 13), "bitcoin 1"))
        assertEquals("The other was first read after that: it held then what it holds now",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 1.0 bitcoin"),
            ofBitcoin(told(history, ledger, trezor)))

        val read = address("trezor", saw(at("2023-03-02"), "bitcoin 0"), saw(at("2023-04-02", 11), "bitcoin 1"))
        assertEquals("It was read within the day", ofBitcoin(told(history, ledger, trezor)),
            ofBitcoin(told(history, ledger, read)))
    }

    @Test fun coinsThatComeBackFromTheWalletCameAtWhatWasPaidForThem() {
        prices[btc to "2023-05-01"] = 28_000.0
        val there = out(at("2023-02-01"), "BTC 1", to = "ledger")
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.4"))
        fun back(what: String, from: String?) = history(
            listOf(bought), listOf(there, into(at("2023-05-01"), what, from)),
            listOf(saw(at("2023-03-01")), saw(at("2023-05-01"), "$what at 28000")))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 0.4 bitcoin"),
            ofBitcoin(told(back("BTC 0.6", "ledger"), ledger)))
        assertEquals("The exchange need not say from where: the wallet is short of as many",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 0.4 bitcoin"),
            ofBitcoin(told(back("BTC 0.6", null), ledger)))
        assertEquals("What the wallet is not short of came from elsewhere",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00",
                "2023-05-01 bought 0.1 bitcoin for 2800.00 ~", "stored 0.4 bitcoin"),
            ofBitcoin(told(back("BTC 0.7", null), ledger)))
        assertEquals("And so did coins from an address that is not the owner's",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00", "2023-05-01 bought 0.6 bitcoin for 16800.00 ~",
                "2023-05-01 sold 0.6 bitcoin for 16800.00 (Ушло с Binance) ~", "stored 0.4 bitcoin"),
            ofBitcoin(told(back("BTC 0.6", "someone"), ledger)))
    }

    @Test fun aDepositOfMoreThanCameToTheWalletHadAPartOfUnknownCost() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger"),
            into(at("2023-05-01"), "BTC 3", from = "ledger")), listOf(saw(at("2023-05-01", 13), "BTC 3 at 28000")))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00", "2023-05-01 bought 2 bitcoin for 56000.00 ~"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-05-01", 14))))))
    }

    @Test fun aDepositNobodySaysTheSenderOfIsLookedForInTheReadingBeforeIt() {
        prices[btc to "2023-05-01"] = 28_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger"),
            into(at("2023-05-01"), "BTC 0.6")), listOf(saw(at("2023-05-01", 13), "BTC 0.6 at 28000")))

        fun with(held: String) = ofBitcoin(told(history, address("ledger", saw(at("2023-04-30", 18), held))))

        assertEquals("The wallet was short of them the evening before",
            listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 0.4 bitcoin"), with("bitcoin 0.4"))
        assertEquals("It was not", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-05-01 bought 0.6 bitcoin for 16800.00 ~", "stored 1.0 bitcoin"), with("bitcoin 1"))
    }

    @Test fun coinsSentToAnotherExchangeOfThePortfolioGoWithWhatWasPaid() {
        prices[btc to "2023-02-02"] = 24_000.0
        val sent = out(at("2023-02-01"), "BTC 0.5", tx = "t1", fee = 0.001)
        val from = binance(history(listOf(bought), listOf(sent), listOf(saw(at("2023-02-02"), "BTC 0.499"))))
        fun to(what: String, tx: String?) = okx(history(emptyList(), listOf(into(at("2023-02-01", 13), what, tx = tx)),
            listOf(saw(at("2023-01-01")), saw(at("2023-02-02"), "BTC 0.5 at 24000"))))

        val bitcoin = listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00",
            "binance: 2023-02-01 paid the network 0.001 bitcoin (Binance)")
        assertEquals(bitcoin, ofBitcoin(told(listOf(from, to("BTC 0.5", "t1")))))
        assertEquals(listOf("bitcoin 0.999 cost 20000.00 taken 0.00"),
            ofBitcoin(together(listOf(from, to("BTC 0.5", "t1")))))
        assertEquals("An amount rounded by the exchange is the same", bitcoin,
            ofBitcoin(told(listOf(from, to("BTC 0.4999999", "t1")))).filter { "binance" in it })

        val apart = listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00",
            "binance: 2023-02-02 sold 0.501 bitcoin for 12024.00 (Ушло с Binance) ~",
            "okx: 2023-02-02 bought 0.5 bitcoin for 12000.00 ~")
        for (other in listOf(to("BTC 0.5", "t2"), to("BTC 0.5", null), to("BTC 0.49", "t1"))) {
            assertEquals(apart, ofBitcoin(told(listOf(from, other))))
        }
    }

    @Test fun severalWithdrawalsMayBeOneTransaction() {
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.3", to = "ledger", tx = "t"),
            out(at("2023-02-01", 13), "BTC 0.5", tx = "t")), listOf(saw(at("2023-02-02"), "BTC 0.2"))))
        val to = okx(history(emptyList(), listOf(into(at("2023-02-01", 14), "BTC 0.5", tx = "t")),
            listOf(saw(at("2023-02-02"), "BTC 0.5"))))

        assertEquals(listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00", "stored 0.3 bitcoin"),
            ofBitcoin(told(listOf(from, to), address("ledger", saw(at("2023-02-03"), "bitcoin 0.3")))))
    }

    @Test fun anExchangeMayTellOfADepositBeforeItCountsIt() {
        prices[btc to "2023-02-01"] = 24_000.0
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01", 9), "BTC 0.5", tx = "t")),
            listOf(saw(at("2023-02-01", 10), "BTC 0.5"))))
        fun to(vararg seen: Sighting) = okx(history(listOf(buy("BTC-USDT", at("2023-01-20"), 0.2, 21_000.0)),
            listOf(into(at("2023-02-01", 10), "BTC 0.5", tx = "t")), seen.toList()))
        val bought = listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00",
            "okx: 2023-01-20 bought 0.2 bitcoin for 4200.00")

        assertEquals("For three hours", bought, ofBitcoin(told(listOf(from, to(saw(at("2023-01-20", 13), "BTC 0.2"),
            saw(at("2023-02-01", 12), "ETH 1"), saw(at("2023-02-01", 14), "BTC 0.7"))))))
        assertEquals("And no longer", bought + "okx: 2023-02-01 sold 0.5 bitcoin for 12000.00 (Ушло с OKX) ~",
            ofBitcoin(told(listOf(from, to(saw(at("2023-01-20", 13), "BTC 0.2"), saw(at("2023-02-01", 13), "ETH 1"))))))
        assertEquals("What more is missing was not on its way", bought +
            "okx: 2023-02-01 sold 0.6 bitcoin for 14400.00 (Ушло с OKX) ~",
            ofBitcoin(told(listOf(from, to(saw(at("2023-01-20", 13), "BTC 0.2"),
                saw(at("2023-02-01", 12), "BTC 0.1"))))))
    }

    @Test fun coinsReachAnotherExchangeThroughTheWallet() {
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-02-02")))))
        val to = okx(history(emptyList(), listOf(into(at("2023-04-01"), "BTC 0.3", from = "ledger")),
            listOf(saw(at("2023-04-02"), "BTC 0.3"))))

        assertEquals(listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00", "stored 0.7 bitcoin"),
            ofBitcoin(told(listOf(from, to), address("ledger", saw(at("2023-04-02"), "bitcoin 0.7")))))
    }

    @Test fun whatIsMissingIsOfTheExchangeItHadComeFromFirst() {
        prices[btc to "2023-05-01"] = 28_000.0
        val from = binance(history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-02-02")))))
        val other = okx(history(listOf(buy("BTC-USDT", at("2023-03-01"), 2.0, 22_000.0)),
            listOf(out(at("2023-03-02"), "BTC 2", to = "trezor")), listOf(saw(at("2023-03-03")))))
        val trezor = address("trezor", saw(at("2023-05-01"), "bitcoin 1.6"))

        assertEquals(listOf("binance: 2023-01-10 bought 1 bitcoin for 20000.00",
            "binance: 2023-05-01 sold 1 bitcoin for 28000.00 (Ушло с Binance) ~",
            "okx: 2023-03-01 bought 2 bitcoin for 44000.00",
            "okx: 2023-05-01 sold 0.4 bitcoin for 11200.00 (Ушло с OKX) ~", "stored 1.6 bitcoin"),
            ofBitcoin(told(listOf(from, other), address("ledger", saw(at("2023-05-01"))), trezor)))
    }

    @Test fun anAccountHasManyAddresses() {
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 0.4", to = "first"),
            out(at("2023-02-02"), "BTC 0.6", to = "second")), listOf(saw(at("2023-03-01"))))
        val seen = ExchangeHistory(sightings = listOf(saw(at("2023-03-01"), "bitcoin 1")), seenAt = at("2023-03-01"))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00", "stored 1.0 bitcoin"),
            ofBitcoin(told(history, OwnAddress(setOf("first", "second"), emptySet(), seen))))
    }

    @Test fun aDollarSpentOnTheNetworksFeesIsLetGo() {
        prices[btc to "2023-04-01"] = 25_000.0
        prices[btc to "2023-05-01"] = 25_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger")),
            listOf(saw(at("2023-03-01"))))

        assertEquals("Until it is more", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-05-01 sold 0.00005 bitcoin for 1.25 (Ушло с Binance) ~", "stored 0.99995 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 1"),
                saw(at("2023-04-01"), "bitcoin 0.99996"), saw(at("2023-05-01"), "bitcoin 0.99995")))))
    }

    @Test fun aFeeTheExchangeCouldNotHaveTakenIsNotRecorded() {
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 1", to = "ledger", fee = 0.0005)),
            listOf(saw(at("2023-03-01"))))

        assertEquals("There was nothing over the coin sent", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "stored 1.0 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-03-01"), "bitcoin 1")))))
    }

    @Test fun moreThanTheExchangeWasKnownToHoldIsSentWithoutACost() {
        prices[btc to "2023-02-02"] = 24_000.0
        val history = history(listOf(bought), listOf(out(at("2023-02-01"), "BTC 3", to = "ledger")),
            listOf(saw(at("2023-02-02"), "BTC 0.5 at 24000")))

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00", "2023-02-02 bought 0.5 bitcoin for 12000.00 ~",
            "stored 1.0 bitcoin"),
            ofBitcoin(told(history, address("ledger", saw(at("2023-02-03"), "bitcoin 3")))))
    }

    @Test fun aCoinWhoseTransfersCannotBeFollowedIsCountedAsIfTheyWereNotOnesOwn() {
        val history = history(emptyList(), listOf(out(at("2023-02-01"), "SOL 4", to = "phantom")),
            listOf(saw(at("2023-01-01"), "SOL 5 at 20"), saw(at("2023-03-01"), "SOL 1 at 22")))
        val phantom = address("phantom", saw(at("2023-03-01"), "solana 4"))
        assertEquals(listOf("2023-01-01 bought 5 solana for 100.00 ~", "stored 4.0 solana"), told(history, phantom))

        val unpriced = history(emptyList(), listOf(out(at("2023-02-01"), "SOL 4", to = "phantom")),
            listOf(saw(at("2023-01-01"), "SOL 5"), saw(at("2023-03-01"), "SOL 1 at 22")))
        assertEquals("With no price known on the first day the exchange alone comes to what it holds",
            listOf("2023-03-01 bought 1 solana for 22.00 ~"), told(unpriced, phantom))
        assertEquals("The price is asked for", setOf(sol to "2023-01-01"),
            records(unpriced, phantom).unpriced.filterTo(HashSet()) { it.second == "2023-01-01" })
    }

    @Test fun transfersCountOnceTheyAreReadWhole() {
        prices[btc to "2023-03-01"] = 23_000.0
        val ledger = address("ledger", saw(at("2023-03-01"), "bitcoin 1"))
        val sent = listOf(out(at("2023-02-01"), "BTC 1", to = "ledger"))
        fun read(moving: TradeReading) = ExchangeHistory(listOf(bought), TradeReading(),
            listOf(saw(at("2023-03-01"))), at("2023-03-01"), sent, moving)

        assertEquals(listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "2023-03-01 sold 1 bitcoin for 23000.00 (Ушло с Binance) ~"),
            ofBitcoin(told(read(TradeReading("half", more = true)), ledger)))
        assertEquals("What is read later is more of it", listOf("2023-01-10 bought 1 bitcoin for 20000.00",
            "stored 1.0 bitcoin"), ofBitcoin(told(read(TradeReading("on", more = true, caughtUp = 5)), ledger)))
    }

    @Test fun anEstimateKeepsItsIdWhenMoreIsKnown() {
        for (day in listOf("2023-03-01", "2023-05-01")) prices[btc to day] = 25_000.0
        val sent = out(at("2023-02-01"), "BTC 1", to = "ledger")
        val seen = arrayOf(saw(at("2023-03-01"), "bitcoin 1"), saw(at("2023-05-01"), "bitcoin 0.5"))
        fun spent(trades: List<ExchangeTrade>, vararg seen: Sighting) =
            records(history(trades, listOf(sent), listOf(saw(at("2023-03-01")))), address("ledger", *seen))
                .run { operations.last { it.coin == "bitcoin" }.id.also { assertTrue(it in estimated) } }

        val more = listOf(bought, buy("BTC-USDT", at("2023-01-11"), 0.1, 21_000.0))
        assertEquals(spent(listOf(bought), *seen), spent(more, *seen, saw(at("2023-06-01"), "bitcoin 0.5")))
    }
}
