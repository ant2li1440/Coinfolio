package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The text a [WalletBook] is kept as, version 3:
 * `{"version":3,"addresses":[{"id","name","address","kind","wallet"}…],"readings":{id:{"at","networks":[…]}}}`, where
 * a network is `{"network","holdings":[…],"unlisted"}` (`unlisted` when tokens the app does not know were found) or
 * `{"network","failure","last":{"at","holdings":[…]}}` (`last` when the node had answered before), and a holding is
 * `{"ticker","priceId","decimals","amount","contract"}`: `contract` for a token only, the amount written as a decimal
 * text, so that it comes back exactly. Beside `holdings` stands `"used":[…]`, an account's addresses, when it has any.
 *
 * Version 2 had no `last` and no `contract`: a token of it is one of [Tokens], the only ones then read, and gets its
 * contract by its ticker. Version 1 was version 2 without an address's `wallet` ([Wallet.id]): each address is one of
 * [Wallet.OTHER]. Both are still read, every address and reading as it was, and become version 3 the next time the
 * book is written.
 */
internal object WalletBookText {
    private const val VERSION = 3

    /** The first version, before addresses had wallets. */
    private const val FIRST = 1

    /** The followed addresses and, by address id, what each showed when last read. */
    data class Book(val addresses: List<FollowedAddress>, val readings: Map<String, AddressReading>)

    fun encode(book: Book): String = JSONObject()
        .put("version", VERSION)
        .put("addresses", JSONArray(book.addresses.map { address(it) }))
        .put("readings", JSONObject(book.readings.mapValues { (_, reading) -> reading(reading) }))
        .toString()

    /**
     * The book written as [text]; an empty book for no text or for a text that cannot be read (only public
     * addresses are lost, which the user can follow again). An address of a kind or a network this version does not
     * know is left out, with what it showed; an address of a wallet it does not know stays, as one of [Wallet.OTHER].
     */
    fun decode(text: String?): Book = try {
        val json = JSONObject(text.orEmpty())
        if (json.getInt("version") !in FIRST..VERSION) throw JSONException("Version ${json.get("version")}")
        val addresses = json.getJSONArray("addresses").objects().mapNotNull { address(it) }
        val stored = json.getJSONObject("readings")
        val readings = addresses.mapNotNull { a -> stored.optJSONObject(a.id)?.let { a.id to reading(it) } }.toMap()
        Book(addresses, readings)
    } catch (ignored: JSONException) {
        Book(emptyList(), emptyMap())
    } catch (ignored: IllegalArgumentException) {
        Book(emptyList(), emptyMap())
    }

    private fun address(a: FollowedAddress) = JSONObject().put("id", a.id).put("name", a.name)
        .put("address", a.address).put("kind", a.kind.name).put("wallet", a.wallet.id)

    private fun address(json: JSONObject): FollowedAddress? {
        val kind = AddressKind.entries.firstOrNull { it.name == json.getString("kind") } ?: return null
        val wallet = Wallet.of(json.optString("wallet"))
        return FollowedAddress(json.getString("id"), json.getString("name"), json.getString("address"), kind, wallet)
    }

    private fun reading(r: AddressReading) = JSONObject().put("at", r.at).put(
        "networks",
        JSONArray(
            r.networks.map { n ->
                val json = JSONObject().put("network", n.network.name)
                when (n) {
                    is NetworkReading.Read ->
                        json.put("holdings", HoldingsText.encode(n.holdings))
                            .put("unlisted", n.unlisted.takeIf { it > 0 }).put("used", HoldingsText.used(n.used))
                    is NetworkReading.Failed ->
                        json.put("failure", n.message).put("last", n.last?.let { HoldingsText.encode(it) })
                }
            },
        ),
    )

    private fun reading(json: JSONObject) = AddressReading(
        json.getLong("at"),
        json.getJSONArray("networks").objects().mapNotNull { n ->
            val network = Network.entries.firstOrNull { it.name == n.getString("network") } ?: return@mapNotNull null
            val holdings = n.optJSONArray("holdings")
            if (holdings == null) {
                val last = n.optJSONObject("last")?.let { HoldingsText.last(it, network) }
                NetworkReading.Failed(network, n.getString("failure"), last)
            } else {
                val known = HoldingsText.decode(holdings, network)
                NetworkReading.Read(network, known, n.optInt("unlisted"), HoldingsText.used(n))
            }
        },
    )
}

/** The coins of a network in the text of a [WalletBookText]. */
private object HoldingsText {
    fun encode(last: LastRead): JSONObject =
        JSONObject().put("at", last.at).put("holdings", encode(last.holdings)).put("used", used(last.used))

    fun last(json: JSONObject, network: Network) =
        LastRead(json.getLong("at"), decode(json.getJSONArray("holdings"), network), used(json))

    /** An account's addresses, written only when there are any. */
    fun used(addresses: List<String>): JSONArray? = addresses.takeIf { it.isNotEmpty() }?.let { JSONArray(it) }

    fun used(json: JSONObject): List<String> {
        val array = json.optJSONArray("used") ?: return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }

    fun encode(holdings: List<Holding>) = JSONArray(
        holdings.map { h ->
            JSONObject().put("ticker", h.coin.ticker).put("priceId", h.coin.priceId).put("decimals", h.coin.decimals)
                .put("amount", h.amount.toPlainString()).put("contract", h.contract)
        },
    )

    /** The holdings of [network] in [array]; a token written without its contract gets it by its ticker. */
    fun decode(array: JSONArray, network: Network) = array.objects().map { json ->
        val ticker = json.getString("ticker")
        Holding(
            Coin(ticker, json.getString("priceId"), json.getInt("decimals")),
            BigDecimal(json.getString("amount")),
            if (json.has("contract")) json.getString("contract") else Tokens.contract(network, ticker),
        )
    }
}
