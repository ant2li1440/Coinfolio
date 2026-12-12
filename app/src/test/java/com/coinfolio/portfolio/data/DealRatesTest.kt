package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.Deal
import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The rate of a purchase's currency on its date, read from CoinGecko's record of bitcoin that day, and the days
 * CoinGecko's free history covers. A refusal gives its reason in Russian, the app's own language.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DealRatesTest {
    @Before fun russian() = AppLanguage.use(false)

    private fun refused(action: () -> Any): String {
        try {
            action()
        } catch (e: IOException) {
            return e.message!!
        }
        fail("accepted")
        return ""
    }

    @Test fun theRateIsBitcoinsPriceInUsdOverItsPriceInTheCurrency() {
        assertEquals(USD / EUR, DealRates.parse(BITCOIN, "EUR"), 0.0)
        assertEquals(USD / ILS, DealRates.parse(BITCOIN, "ILS"), 0.0)
        assertEquals(USD / JPY, DealRates.parse(BITCOIN, "JPY"), 0.0)
        // What a euro, a shekel and a yen were worth that day, to make sure the division is the right way up.
        assertEquals(1.1222, DealRates.parse(BITCOIN, "EUR"), 0.0001)
        assertEquals(0.3166, DealRates.parse(BITCOIN, "ILS"), 0.0001)
        assertEquals(0.00633, DealRates.parse(BITCOIN, "JPY"), 0.00001)
    }

    @Test fun noRecordOrNoPriceInTheCurrencyMeansNoRate() {
        val none = "У CoinGecko нет курса EUR на эту дату. Укажите курс сами."
        // CoinGecko answers so for a day before it has bitcoin's prices.
        assertEquals(none, refused { DealRates.parse("""{"id":"bitcoin","symbol":"btc","name":"Bitcoin"}""", "EUR") })
        assertEquals(none, refused { DealRates.parse(BITCOIN.replace("\"eur\"", "\"xxx\""), "EUR") })
        assertEquals(none, refused { DealRates.parse(BITCOIN.replace("\"usd\"", "\"xxx\""), "EUR") })
    }

    @Test fun aBrokenAnswerGivesNoRate() {
        val broken = "CoinGecko вернул некорректные данные. Повторите запрос позже."
        assertEquals(broken, refused { DealRates.parse("{broken", "EUR") })
        assertEquals(broken, refused { DealRates.parse(BITCOIN.replace("$EUR", "0"), "EUR") })
        assertEquals(broken, refused { DealRates.parse(BITCOIN.replace("$EUR", "-1"), "EUR") })
        assertEquals(broken, refused { DealRates.parse(BITCOIN.replace("$EUR", "\"many\""), "EUR") })
    }

    @Test fun aDayInTheFreeHistoryIsAskedAsItIs() {
        assertEquals(TODAY, DealRates.coinGeckoDay(TODAY, TODAY))
        assertEquals(LocalDate.parse("2026-11-10"), DealRates.coinGeckoDay(LocalDate.parse("2026-11-10"), TODAY))
        val first = TODAY.minusDays(364)
        assertEquals(first, DealRates.coinGeckoDay(first, TODAY))
    }

    @Test fun aDayAfterTodayInUtcGetsTodaysRate() {
        assertEquals(TODAY, DealRates.coinGeckoDay(TODAY.plusDays(1), TODAY))
    }

    @Test fun aDayBeyondTheFreeHistoryIsNotAsked() {
        val tooOld = "CoinGecko бесплатно даёт курс только за последний год. Укажите курс на дату покупки сами."
        assertEquals(tooOld, refused { DealRates.coinGeckoDay(TODAY.minusDays(365), TODAY) })
        assertEquals(tooOld, refused { DealRates.coinGeckoDay(LocalDate.parse("2024-01-10"), TODAY) })
    }

    @Test fun theCurrenciesToChooseAreDistinctValidCodesOtherThanUsd() {
        val codes = Deal.CURRENCIES
        assertEquals(44, codes.size)
        assertEquals(codes.sorted(), codes)
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(codes.all { Deal.validCurrency(it) })
        assertFalse("USD" in codes)
        assertTrue(listOf("EUR", "ILS", "RUB", "GBP", "JPY").all { it in codes })
    }

    @Test fun everyCurrencyToChooseIsOneCoinGeckoQuotesBitcoinIn() {
        val quoted = QUOTED.split(" ").map { it.uppercase() }.toSet()
        assertEquals(emptyList<String>(), Deal.CURRENCIES.filter { it !in quoted })
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.parse("2026-12-12")

        // From CoinGecko's record of bitcoin on 10 November 2026 (coins/bitcoin/history?date=10-11-2026).
        const val USD = 75266.76731147344
        const val EUR = 67069.23788327893
        const val ILS = 237767.71793694457
        const val JPY = 11891208.40062141

        val BITCOIN = """{"id":"bitcoin","symbol":"btc","name":"Bitcoin","market_data":{"current_price":""" +
            """{"usd":$USD,"eur":$EUR,"ils":$ILS,"jpy":$JPY,"btc":0.9999000457489151}}}"""

        /** Every currency CoinGecko quoted bitcoin in that day (current_price), crypto and metals included. */
        const val QUOTED = "aed ars aud bch bdt bhd bits bmd bnb brl btc cad chf clp cny czk dkk dot eos eth eur " +
            "gbp gel hkd huf idr ils inr jpy krw kwd link lkr ltc mmk mxn myr ngn nok nzd php pkr pln rub sar sats " +
            "sek sgd sol thb try twd uah usd vnd xag xau xdr xlm xrp yfi zar"
    }
}
