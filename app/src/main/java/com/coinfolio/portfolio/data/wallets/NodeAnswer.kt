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
     * [block], is an [IOException]; a failure to ask is passed on as it is.
     */
    fun <T> read(what: String, block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw IOException("$node answered $what in an unexpected shape", e)
    } catch (e: IllegalStateException) {
        throw IOException("$node answered $what with ${e.message}", e)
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
 * What an address holds on [network]: [coins] of the network's own coin (its smallest units), then each token of
 * [catalogue] among [held] (whole tokens by contract), in the catalogue's order; the other tokens are only counted.
 */
internal fun known(
    network: Network,
    coins: BigInteger,
    held: Map<String, BigDecimal>,
    catalogue: TokenCatalogue,
): NetworkReading.Read {
    val tokens = catalogue.of(network).mapNotNull { token ->
        held[token.contract]?.let { Holding(token.coin, it, token.contract) }
    }
    val coin = Holding(network.coin, BigDecimal(coins, network.coin.decimals))
    return NetworkReading.Read(network, listOf(coin) + tokens, unlisted = held.size - tokens.size)
}
