package com.coinfolio.portfolio.data

import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import org.json.JSONArray
import org.json.JSONException

/**
 * One coin CoinGecko lists under a ticker: its [symbol] as CoinGecko writes it, its [id], what one costs in USD
 * ([price], null when unknown), its place by market value ([rank], null when it has none) and the address of its
 * logo ([image], null when there is none the app may load).
 */
class SymbolCoin(val symbol: String, val id: String, val price: Double?, val rank: Int?, val image: String?)

/**
 * Whose logo an exchange's ticker gets when the app does not know which coin it is. Tokens share tickers, so the
 * ticker alone does not say: the price the exchange gives says which of the coins under it this is. The logo is the
 * only thing taken from the coin found — never its price, and it is not counted as that coin.
 */
object TickerLogos {
    /** How far a coin's price may be from the exchange's for the coin to be the one held: a quarter, either way. */
    private const val PRICE_BAND = 1.25

    /** What a ticker may be to be asked about: Latin letters and digits, at most this many. */
    private val TICKER = Regex("[A-Z0-9]{1,20}")

    /** Whether CoinGecko can be asked about [ticker] (in upper case). */
    @JvmStatic fun askable(ticker: String): Boolean = TICKER.matches(ticker)

    /**
     * The coins of CoinGecko's answer to a question by tickers ([raw], the list `/coins/markets` gives). A row
     * without a symbol or an id is left out; an answer that is no list is an error.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun parse(raw: String): List<SymbolCoin> {
        val rows = try {
            JSONArray(raw)
        } catch (invalid: JSONException) {
            throw IOException("Not a list of coins", invalid)
        }
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val symbol = (row.opt("symbol") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val id = (row.opt("id") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val price = (row.opt("current_price") as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0 }
            val rank = (row.opt("market_cap_rank") as? Number)?.toInt()?.takeIf { it > 0 }
            val image = (row.opt("image") as? String)?.takeIf { CoinGeckoClient.validLogoUrl(it) }
            SymbolCoin(symbol, id, price, rank, image)
        }
    }

    /**
     * The address of the logo for a ticker an exchange prices at [price] USD (null when it prices it not at all),
     * out of [coins], the coins CoinGecko lists under that ticker:
     * - with a price, the coin whose price is within a quarter of it — of several (a coin and its wrapped copies),
     *   the one highest by market value, then the nearest in price; none when no coin costs so;
     * - without a price, the coin when it is the only one under the ticker; none when several share it.
     *
     * Null also when the coin found has no logo.
     */
    @JvmStatic
    fun choose(price: Double?, coins: List<SymbolCoin>): String? {
        if (price == null || !price.isFinite() || price <= 0) return coins.singleOrNull()?.image
        fun distance(coin: SymbolCoin): Double = coin.price?.let { abs(ln(it / price)) } ?: Double.MAX_VALUE
        return coins
            .filter { distance(it) <= ln(PRICE_BAND) }
            .minWithOrNull(compareBy<SymbolCoin> { it.rank ?: Int.MAX_VALUE }.thenBy { distance(it) })
            ?.image
    }

    /** [coins] by ticker in upper case, as the exchanges write theirs. */
    @JvmStatic
    fun byTicker(coins: List<SymbolCoin>): Map<String, List<SymbolCoin>> =
        coins.groupBy { it.symbol.trim().uppercase(Locale.ROOT) }
}
