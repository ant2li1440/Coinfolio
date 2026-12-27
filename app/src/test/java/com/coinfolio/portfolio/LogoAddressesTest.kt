package com.coinfolio.portfolio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.data.SymbolCoin
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Where the addresses of logos come from: asked for all the signs that wait at once (one request for the coins, one
 * for the tickers), kept for the next start, and not asked again where CoinGecko refused or had none. No network: a
 * stand-in answers and counts what it was asked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LogoAddressesTest {
    private val saved = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("logos", 0)
    private var time = 0L

    /** CoinGecko's stand-in: answers from [logos] and [listed], or fails while [down]; keeps what it was asked. */
    private inner class Web : LogoWeb {
        val logos = mutableMapOf<String, String>()
        val listed = mutableListOf<SymbolCoin>()
        val alone = mutableMapOf<String, String>()
        val asked = mutableListOf<String>()
        var down = false

        override fun coins(ids: Collection<String>): Map<String, String> {
            asked += "coins " + ids.sorted().joinToString(",")
            if (down) throw IOException("429")
            return logos.filterKeys { it in ids }
        }

        override fun tickers(tickers: Collection<String>): List<SymbolCoin> {
            asked += "tickers " + tickers.sorted().joinToString(",")
            if (down) throw IOException("429")
            return listed.filter { it.symbol.uppercase() in tickers }
        }

        override fun coin(id: String): String? {
            asked += "coin $id"
            if (down) throw IOException("429")
            return alone[id]
        }
    }

    private val web = Web()

    private fun addresses() = LogoAddresses(web, saved, 0) { time }

    private fun url(name: String) = "https://coin-images.coingecko.com/coins/images/1/large/$name.png"

    private fun coin(ticker: String, id: String, price: Double?, rank: Int?) =
        SymbolCoin(ticker.lowercase(), id, price, rank, url(id))

    /** Every sign that waits is asked about in the first one's request: coins together, tickers together. */
    @Test fun allThatWaitAreAskedAboutAtOnce() {
        web.logos += mapOf("solana" to url("solana"), "cardano" to url("cardano"), "tron" to url("tron"))
        web.listed += listOf(coin("NEWT", "newton-protocol", 0.03, 1300), coin("ETHW", "ethereum-pow-iou", 0.13, 870))
        val addresses = addresses()
        listOf("solana", "cardano", "tron", "exchange:NEWT", "exchange:ETHW").forEach(addresses::want)

        assertEquals(url("cardano"), addresses.of("cardano"))
        assertEquals(listOf("coins cardano,solana,tron", "tickers ETHW,NEWT"), web.asked)

        assertEquals(url("solana"), addresses.of("solana"))
        assertEquals(url("tron"), addresses.of("tron"))
        assertEquals(url("newton-protocol"), addresses.of("exchange:NEWT"))
        assertEquals(url("ethereum-pow-iou"), addresses.of("exchange:ETHW"))
        assertEquals("nothing more was asked", 2, web.asked.size)
    }

    /** What no sign waits for any more, and what is kept already, is not asked about. */
    @Test fun whatNoSignWaitsForOrIsKeptIsNotAskedAbout() {
        web.logos += mapOf("solana" to url("solana"), "tron" to url("tron"), "cardano" to url("other"))
        saved.edit().putString("cardano", url("cardano")).putString("exchange:NEWT", url("newt")).commit()
        val addresses = addresses()
        listOf("solana", "tron", "cardano", "exchange:NEWT").forEach(addresses::want)
        addresses.done("tron")
        assertEquals(url("solana"), addresses.of("solana"))
        assertEquals(listOf("coins solana"), web.asked)
        assertEquals(url("cardano"), addresses.of("cardano"))
        assertEquals(url("newt"), addresses.of("exchange:NEWT"))
        assertEquals(1, web.asked.size)
    }

    /** An answer about a coin that was not asked about is not kept. */
    @Test fun onlyWhatWasAskedAboutIsKept() {
        val generous = object : LogoWeb by web {
            override fun coins(ids: Collection<String>) = mapOf("solana" to url("solana"), "tron" to url("tron"))
        }
        val addresses = LogoAddresses(generous, saved, 0) { time }
        assertEquals(url("solana"), addresses.of("solana"))
        assertNull(addresses.known("tron"))
    }

    /** Coins that share a ticker are told apart by the price the exchange gives; unpriced, no guess is made. */
    @Test fun aTickerGetsTheLogoOfTheCoinAtItsExchangesPrice() {
        web.listed += listOf(coin("SOLO", "solomon", 0.42, 1529), coin("SOLO", "solo-coin", 0.0052, 2894))
        val unpriced = addresses()
        assertNull(unpriced.of("exchange:SOLO"))

        saved.edit().clear().commit()
        val priced = addresses()
        priced.priced("exchange:SOLO", 0.005)
        assertEquals(url("solo-coin"), priced.of("exchange:SOLO"))

        saved.edit().clear().commit()
        val unpricedAgain = addresses()
        unpricedAgain.priced("exchange:SOLO", 0.005)
        unpricedAgain.priced("exchange:SOLO", null)
        assertNull("a price taken back is no price", unpricedAgain.of("exchange:SOLO"))
    }

    /** What was found is kept: after a restart nothing is asked. */
    @Test fun whatWasFoundIsKeptForTheNextStart() {
        web.logos["solana"] = url("solana")
        web.listed += coin("NEWT", "newton-protocol", 0.03, 1300)
        val first = addresses()
        assertEquals(url("solana"), first.of("solana"))
        assertEquals(url("newton-protocol"), first.of("exchange:NEWT"))
        web.asked.clear()

        val restarted = addresses()
        assertEquals(url("solana"), restarted.known("solana"))
        assertEquals(url("solana"), restarted.of("solana"))
        assertEquals(url("newton-protocol"), restarted.of("exchange:NEWT"))
        assertEquals(emptyList<String>(), web.asked)
    }

    /** After CoinGecko refused, it is left alone for a minute: no request for each sign that waits. */
    @Test fun afterARefusalNothingIsAskedForAMinute() {
        web.down = true
        val addresses = addresses()
        listOf("solana", "cardano", "exchange:NEWT").forEach(addresses::want)
        assertNull(addresses.of("solana"))
        assertEquals(listOf("coins cardano,solana"), web.asked)
        assertNull(addresses.of("cardano"))
        assertNull(addresses.of("exchange:NEWT"))
        assertEquals("one refused request, and no more", 1, web.asked.size)

        web.down = false
        web.logos["solana"] = url("solana")
        time = LogoAddresses.QUIET_MILLIS - 1
        assertNull(addresses.of("solana"))
        assertEquals(1, web.asked.size)

        time = LogoAddresses.QUIET_MILLIS
        assertEquals(url("solana"), addresses.of("solana"))
        assertEquals("coins cardano,solana", web.asked[1])
    }

    /** A coin the answer for all left out is asked about once more by its exact id; a ticker is not. */
    @Test fun aCoinLeftOutIsAskedAboutByItself() {
        web.alone["rare-coin"] = url("rare-coin")
        val addresses = addresses()
        addresses.want("exchange:NEWT")
        assertEquals(url("rare-coin"), addresses.of("rare-coin"))
        assertEquals(listOf("coins rare-coin", "tickers NEWT", "coin rare-coin"), web.asked)

        assertNull(addresses.of("exchange:NEWT"))
        assertNull(addresses.of("exchange:NEWT"))
        assertEquals("a ticker without a logo is not asked about again", 3, web.asked.size)
        assertEquals(url("rare-coin"), addresses().known("rare-coin"))
    }

    /** A refusal of the question about one coin also leaves CoinGecko alone for a minute. */
    @Test fun afterARefusalAboutOneCoinNothingIsAskedForAMinute() {
        val refusing = object : LogoWeb by web {
            override fun coin(id: String): String? {
                web.asked += "coin $id"
                throw IOException("429")
            }
        }
        val addresses = LogoAddresses(refusing, saved, 0) { time }
        assertNull(addresses.of("rare-coin"))
        assertEquals(listOf("coins rare-coin", "coin rare-coin"), web.asked)
        assertNull(addresses.of("rare-coin"))
        assertNull(addresses.of("other-coin"))
        assertEquals("nothing is asked in that minute", 2, web.asked.size)

        time = LogoAddresses.QUIET_MILLIS
        assertNull(addresses.of("rare-coin"))
        assertEquals(listOf("coins rare-coin", "coin rare-coin", "coin rare-coin"), web.asked)
    }

    /** An address that is not CoinGecko's own picture host is not kept or given, wherever it came from. */
    @Test fun onlyCoinGeckosPicturesAreGiven() {
        saved.edit().putString("solana", "https://evil.example/solana.png").putInt("tron", 7).commit()
        web.alone["cardano"] = "https://evil.example/cardano.png"
        val addresses = addresses()
        assertNull(addresses.known("solana"))
        assertNull(addresses.known("tron"))
        assertNull(addresses.of("cardano"))
        assertNull(addresses().known("cardano"))
    }

    @Test fun aKeyIsACoinOrATickerThatCanBeAskedAbout() {
        assertTrue(LogoAddresses.loadable("bitcoin"))
        assertTrue(LogoAddresses.loadable("exchange:NEWT"))
        assertFalse(LogoAddresses.loadable("exchange:newt"))
        assertFalse(LogoAddresses.loadable("exchange:NE,WT"))
        assertFalse(LogoAddresses.loadable("exchange:"))
        assertFalse(LogoAddresses.loadable(null))
        assertEquals("NEWT", LogoAddresses.tickerOf("exchange:NEWT"))
        assertNull(LogoAddresses.tickerOf("bitcoin"))
        assertEquals("bitcoin.img", LogoAddresses.fileOf("bitcoin"))
        assertEquals("~NEWT.img", LogoAddresses.fileOf("exchange:NEWT"))
    }
}
