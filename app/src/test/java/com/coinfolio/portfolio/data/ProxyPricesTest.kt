package com.coinfolio.portfolio.data

import java.io.IOException
import java.net.URLDecoder
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Prices through Coinfolio's price proxy: what is asked, with which token, how the answer is read, and when CoinGecko
 * is asked itself instead. The proxy's HTTP and App Check are fakes; no network here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProxyPricesTest {
    private val address = "https://prices.example.com"
    private val updated = "2026-12-12T10:00:00.000Z"

    /** The 24-hour moves are kept for the whole app; later tests must not see these. */
    @After fun forgetMarketMoves() {
        CoinGeckoClient.CHANGE_24H.remove("bitcoin")
        CoinGeckoClient.CHANGE_24H.remove("ethereum")
        CoinGeckoClient.CHANGE_24H.keys.removeIf { it.startsWith("coin-") }
    }

    /** The proxy: records each request and answers rows from [answer] for the coins asked. */
    private class Proxy(val answer: (List<String>) -> String) : ProxyHttp {
        val asked = mutableListOf<Pair<String, String>>()
        override fun get(url: String, token: String): String {
            asked += url to token
            return answer(URLDecoder.decode(url.substringAfter("?ids="), "UTF-8").split(","))
        }
    }

    /** App Check giving [token]; counts how often it was asked. */
    private class Tokens(val token: String?) : AppCheckTokens {
        var asked = 0
        override fun token(): String? {
            asked++
            return token
        }
    }

    /** A provider that records what it was asked and prices every coin at [price]. */
    private class Recording(val price: Double) : PriceProvider {
        val asked = mutableListOf<Set<String>>()
        override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
            asked += ids
            return CoinGeckoClient.MarketSnapshot(ids.associateWith { price }, emptyMap())
        }
    }

    private fun row(id: String, price: Double, rank: Int) = JSONObject().put("id", id).put("current_price", price)
        .put("market_cap_rank", rank).put("last_updated", updated)

    /** Rows for the coins of [ids] that [known] prices, as the proxy passes on CoinGecko's answer. */
    private fun rows(known: Map<String, Double>): (List<String>) -> String = { ids ->
        JSONArray(ids.filter { it in known }.map { row(it, known.getValue(it), ids.indexOf(it) + 1) }).toString()
    }

    private fun refused(ask: () -> Unit): IOException {
        try {
            ask()
        } catch (e: IOException) {
            return e
        }
        fail("the answer was taken")
        throw AssertionError()
    }

    @Test fun theProxyIsAskedWithTheAppsTokenAndItsAnswerIsReadAsCoinGeckos() {
        val proxy = Proxy(rows(mapOf("bitcoin" to 68400.5, "ethereum" to 3140.0)))
        val answer = ProxyPrices(address, Tokens("app-token"), proxy).quotes(setOf("bitcoin", "ethereum", "no-such"))
        assertEquals(listOf("$address/v1/markets?ids=bitcoin%2Cethereum%2Cno-such" to "app-token"), proxy.asked)
        assertEquals(mapOf("bitcoin" to 68400.5, "ethereum" to 3140.0), answer.prices)
        assertEquals(mapOf("bitcoin" to 1, "ethereum" to 2), answer.ranks)
        assertEquals(mapOf("bitcoin" to PriceSource.COINGECKO, "ethereum" to PriceSource.COINGECKO), answer.sources)
        val at = Instant.parse(updated).toEpochMilli()
        assertEquals(mapOf("bitcoin" to at, "ethereum" to at), answer.quotedAt)
    }

    @Test fun withoutATokenTheProxyIsNotAsked() {
        val proxy = Proxy(rows(mapOf("bitcoin" to 1.0)))
        refused { ProxyPrices(address, Tokens(null), proxy).quotes(setOf("bitcoin")) }
        assertTrue(proxy.asked.isEmpty())
    }

    @Test fun noCoinsNoRequestAndNoToken() {
        val tokens = Tokens("app-token")
        val proxy = Proxy(rows(emptyMap()))
        val answer = ProxyPrices(address, tokens, proxy).quotes(emptySet())
        assertTrue(answer.prices.isEmpty())
        assertEquals(0, tokens.asked)
        assertTrue(proxy.asked.isEmpty())
    }

    @Test fun moreCoinsThanOneRequestTakesAreAskedInRequestsOf250WithOneToken() {
        val ids = (0..250).map { "coin-$it" }
        val tokens = Tokens("app-token")
        val proxy = Proxy(rows(ids.associateWith { 2.0 }))
        val answer = ProxyPrices(address, tokens, proxy).quotes(ids.toSet())
        assertEquals(2, proxy.asked.size)
        val asked = proxy.asked.map { URLDecoder.decode(it.first.substringAfter("?ids="), "UTF-8").split(",") }
        assertEquals(listOf(ids.take(250), ids.drop(250)), asked)
        assertEquals(ids.toSet(), answer.prices.keys)
        assertEquals(1, tokens.asked)
    }

    @Test fun theMoveOfEachCoinIsKeptFromEveryRequest() {
        val ids = (0..250).map { "coin-$it" }
        fun move(id: String) = id.removePrefix("coin-").toDouble() / 4 - 20
        val proxy = Proxy { asked ->
            JSONArray(asked.map { row(it, 2.0, 1).put("price_change_percentage_24h", move(it)) }).toString()
        }
        val answer = ProxyPrices(address, Tokens("app-token"), proxy).quotes(ids.toSet())
        assertEquals(2, proxy.asked.size)
        assertEquals(ids.associateWith { move(it) }, answer.changes)
    }

    @Test fun anAnswerThatIsNotCoinGeckosIsAnError() {
        val answers = listOf("""{"error":"app-check"}""", """[{"id":"dogecoin","current_price":1}]""", "<html>")
        for (body in answers) {
            refused { ProxyPrices(address, Tokens("app-token"), Proxy { body }).quotes(setOf("bitcoin")) }
        }
    }

    @Test fun aRowOfACoinNotAskedInThatRequestIsAnError() {
        val ids = (0..250).map { "coin-$it" }
        val all = JSONArray(ids.map { row(it, 2.0, 1) }).toString()
        refused { ProxyPrices(address, Tokens("app-token"), Proxy { all }).quotes(ids.toSet()) }
    }

    @Test fun anErrorOfTheProxyIsPassedOn() {
        val down = ProxyHttp { _, _ -> throw IOException("price proxy: HTTP 401") }
        val error = refused { ProxyPrices(address, Tokens("t"), down).quotes(setOf("a")) }
        assertEquals("price proxy: HTTP 401", error.message)
    }

    @Test fun whenTheProxyFailsCoinGeckoIsAskedForTheSameCoins() {
        val ids = setOf("bitcoin", "ethereum")
        for (failure in listOf(IOException("price proxy: HTTP 503"), IllegalStateException("no Firebase"))) {
            val direct = Recording(5.0)
            val answer = ProxyPrices.orElse({ throw failure }, direct).quotes(ids)
            assertEquals(listOf(ids), direct.asked)
            assertEquals(mapOf("bitcoin" to 5.0, "ethereum" to 5.0), answer.prices)
        }
    }

    @Test fun whenTheProxyAnswersCoinGeckoIsNotAskedEvenForACoinItLeftOut() {
        val direct = Recording(5.0)
        val proxy = ProxyPrices(address, Tokens("app-token"), Proxy(rows(mapOf("bitcoin" to 1.0))))
        val answer = ProxyPrices.orElse(proxy, direct).quotes(setOf("bitcoin", "no-such"))
        assertEquals(mapOf("bitcoin" to 1.0), answer.prices)
        assertTrue(direct.asked.isEmpty())
    }

    @Test fun whenBothFailTheErrorIsCoinGeckos() {
        val direct = PriceProvider { throw IOException("CoinGecko: 429") }
        val proxy = PriceProvider { throw IOException("price proxy: HTTP 503") }
        val error = refused { ProxyPrices.orElse(proxy, direct).quotes(setOf("a")) }
        assertEquals("CoinGecko: 429", error.message)
    }

    @Test fun theProxyAddressIsAnHttpsAddressOfAHost() {
        assertEquals(address, ProxyPrices.address(address))
        assertEquals(address, ProxyPrices.address(" $address/ "))
        assertEquals("https://p.example.workers.dev", ProxyPrices.address("https://p.example.workers.dev/"))
        assertEquals("https://example.com:8443/prices", ProxyPrices.address("https://example.com:8443/prices"))
        val wrong = listOf(
            null, "", " ", "/", "http://prices.example.com", "prices.example.com", "https://", "https:///v1",
            "https://user@prices.example.com", "$address?key=1", "$address#top", "https://prices example.com",
            "ftp://prices.example.com",
        )
        for (raw in wrong) assertNull(raw, ProxyPrices.address(raw))
    }

    @Test fun withoutAProxyTheMainSourceIsCoinGeckoItself() {
        val coinGecko = Recording(5.0)
        assertSame(coinGecko, LiveQuoteSources.main(null, Tokens("app-token"), coinGecko = coinGecko))
    }

    @Test fun withAProxyItIsAskedFirstAndCoinGeckoWhenItFails() {
        val coinGecko = Recording(5.0)
        val proxy = Proxy(rows(mapOf("bitcoin" to 1.0)))
        val main = LiveQuoteSources.main(address, Tokens("app-token"), proxy, coinGecko)
        assertEquals(mapOf("bitcoin" to 1.0), main.quotes(setOf("bitcoin")).prices)
        assertEquals(1, proxy.asked.size)
        assertTrue(coinGecko.asked.isEmpty())
        val withoutToken = LiveQuoteSources.main(address, Tokens(null), proxy, coinGecko)
        assertEquals(mapOf("bitcoin" to 5.0), withoutToken.quotes(setOf("bitcoin")).prices)
        assertEquals(1, proxy.asked.size)
        assertEquals(listOf(setOf("bitcoin")), coinGecko.asked)
    }
}
