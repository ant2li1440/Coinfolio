package com.coinfolio.portfolio.data.wallets

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads the answers of [node], a network's public service, so that an answer that does not make sense is told as an
 * [IOException] naming it, never taken for an amount.
 */
internal class NodeAnswer(private val node: String) {
    /**
     * What [block] makes of an answer about [what]. An answer of another shape, or one that fails a `check` of
     * [block], is an [IOException]; so is one nested so deep that Android's reader of JSON, which calls itself for
     * every level, runs out of stack: nodes pass on what strangers wrote. A failure to ask is passed on as it is.
     */
    fun <T> read(what: String, block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw IOException("$node answered $what in an unexpected shape", e)
    } catch (e: IllegalStateException) {
        throw IOException("$node answered $what with ${e.message}", e)
    } catch (ignored: StackOverflowError) {
        throw IOException("$node answered $what nested too deep")
    }
}

private const val SHOWN = 80
private val WHOLE = Regex("\\d{1,60}")

/** The objects of this list, in order; an element that is not one is a [JSONException]. */
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** The whole number of at least 0 written here, as a number and not as a text; anything else fails as a `check`. */
internal fun JSONObject.whole(key: String): BigInteger {
    val value = get(key)
    check(value is Number) { "$key as ${value.toString().take(SHOWN)}" }
    return wholeOf(value.toString(), key)
}

/** [text] as a whole number of at least 0; anything else fails as a `check` naming [key]. */
internal fun wholeOf(text: String, key: String): BigInteger {
    check(WHOLE.matches(text)) { "$key as ${text.take(SHOWN)}" }
    return BigInteger(text)
}

/**
 * What an address holds on [network]: [coins] of the network's own coin and each token of [catalogue] among [held],
 * in the catalogue's order; the other tokens of [held] are only counted. Amounts are in smallest units, tokens' by
 * contract.
 */
internal fun known(
    network: Network,
    coins: BigInteger,
    held: Map<String, BigDecimal>,
    catalogue: TokenCatalogue,
): NetworkReading.Read {
    val units = held.mapNotNull { (contract, units) -> catalogue.find(network, contract)?.let { it to units } }.toMap()
    val tokens = catalogue.of(network).mapNotNull { token ->
        units[token]?.let { Holding(token.coin, it.movePointLeft(token.coin.decimals), token.contract) }
    }
    val coin = Holding(network.coin, BigDecimal(coins, network.coin.decimals))
    return NetworkReading.Read(network, listOf(coin) + tokens, unlisted = held.size - tokens.size)
}

/** The most pages of an address's tokens that are read. */
private const val PAGES = 10

/**
 * The tokens an address holds, by contract, in smallest units: [page] tells those from the one numbered so, at most
 * [size] at a time, and is asked until it tells fewer. What an address holds none of is left out. More than [PAGES]
 * pages fail as a `check`: a part of them must not be taken for all.
 */
internal fun paged(size: Int, page: (Int) -> List<Pair<String, BigDecimal>>): Map<String, BigDecimal> {
    val held = LinkedHashMap<String, BigDecimal>()
    repeat(PAGES) { number ->
        val told = page(number * size)
        told.forEach { (contract, units) -> held.merge(contract, units, BigDecimal::add) }
        if (told.size < size) return held.filterValues { it.signum() > 0 }
    }
    error("more than ${PAGES * size} tokens")
}
