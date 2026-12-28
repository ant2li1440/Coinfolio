package com.coinfolio.portfolio.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLEncoder

/**
 * Prices from Coinfolio's own price proxy (proxy/ in the repository): a Cloudflare Worker that asks CoinGecko about a
 * coin at most once a minute, however many phones ask, and answers like CoinGecko's /coins/markets. The prices are
 * CoinGecko's, so they are read as CoinGecko's answer is: each marked as CoinGecko's, with its last_updated time,
 * and a coin it did not price left out. The proxy answers only the app: each request carries a Firebase App Check
 * token from [tokens]; without one the proxy is not asked.
 */
class ProxyPrices(
    private val address: String,
    private val tokens: AppCheckTokens,
    private val http: ProxyHttp = LiveProxyHttp,
) : PriceProvider {
    override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
        if (ids.isEmpty()) return CoinGeckoClient.MarketSnapshot(emptyMap(), emptyMap())
        val token = tokens.token() ?: throw IOException("price proxy: no App Check token")
        val prices = LinkedHashMap<String, Double>()
        val ranks = LinkedHashMap<String, Int>()
        val sources = LinkedHashMap<String, PriceSource>()
        val quotedAt = LinkedHashMap<String, Long>()
        val changes = LinkedHashMap<String, Double>()
        val supplies = LinkedHashMap<String, Double>()
        for (batch in ids.toList().chunked(BATCH)) {
            val url = "$address/v1/markets?ids=" + URLEncoder.encode(batch.joinToString(","), "UTF-8")
            val answer = CoinGeckoClient.parseMarkets(http.get(url, token), batch)
            prices.putAll(answer.prices)
            ranks.putAll(answer.ranks)
            sources.putAll(answer.sources)
            quotedAt.putAll(answer.quotedAt)
            changes.putAll(answer.changes)
            supplies.putAll(answer.supplies)
        }
        return CoinGeckoClient.MarketSnapshot(prices, ranks, sources, quotedAt, changes, supplies)
    }

    companion object {
        /** The most coins in one request: the proxy's limit, one page of CoinGecko's /coins/markets. */
        const val BATCH = 250

        /** The header the App Check token goes in. */
        const val HEADER = "X-Firebase-AppCheck"

        /**
         * The proxy's address in [raw] (the build's PRICE_PROXY_URL) without a trailing slash: https, a host, maybe
         * a port and a path, nothing else. Null for anything else, and the proxy is then not asked.
         */
        @JvmStatic fun address(raw: String?): String? {
            val text = raw?.trim()?.removeSuffix("/")?.takeIf { it.isNotEmpty() } ?: return null
            val uri = try {
                URI(text)
            } catch (ignored: URISyntaxException) {
                null // a space, for one
            }
            val plain = uri != null && uri.scheme == "https" && !uri.host.isNullOrEmpty() &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
            return text.takeIf { plain }
        }

        /**
         * [proxy] first, and CoinGecko itself ([direct]) when the proxy fails in any way: no token, no answer, an
         * error or an answer that is not CoinGecko's. When the proxy answers, [direct] is not asked, even for a coin
         * it left out: the proxy passed on CoinGecko's own answer.
         */
        @JvmStatic fun orElse(proxy: PriceProvider, direct: PriceProvider): PriceProvider = PriceProvider { ids ->
            val answer = try {
                proxy.quotes(ids)
            } catch (ignored: IOException) {
                null
            } catch (ignored: RuntimeException) {
                null
            }
            answer ?: direct.quotes(ids)
        }
    }
}

/** Firebase App Check tokens for the price proxy. */
fun interface AppCheckTokens {
    /** A token for this app, or null when none can be had now. Blocks. */
    fun token(): String?
}

/** The price proxy's HTTP: a GET with the App Check token. */
fun interface ProxyHttp {
    /** The body of the proxy's 200 answer to [url]; any other answer, or none, throws. Blocks. */
    @Throws(IOException::class)
    fun get(url: String, token: String): String
}

/** The price proxy over the network, without following redirects, reading at most 1 MB. */
object LiveProxyHttp : ProxyHttp {
    private const val TIMEOUT_MS = 8_000
    private const val MAX_BYTES = 1024 * 1024
    private const val BUFFER_BYTES = 16 * 1024

    override fun get(url: String, token: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty(ProxyPrices.HEADER, token)
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("price proxy: HTTP $status")
            return connection.inputStream.use { read(it) }
        } finally {
            connection.disconnect()
        }
    }

    /** All of [input] as UTF-8 text; throws past MAX_BYTES. */
    private fun read(input: InputStream): String {
        val body = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var count = input.read(buffer)
        while (count >= 0) {
            if (count > MAX_BYTES - body.size()) throw IOException("price proxy: answer too large")
            body.write(buffer, 0, count)
            count = input.read(buffer)
        }
        return body.toString("UTF-8")
    }
}
