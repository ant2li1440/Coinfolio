package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The text a [WalletBook] is kept as, version 2:
 * `{"version":2,"addresses":[{"id","name","address","kind","wallet"}…],"readings":{id:{"at","networks":[…]}}}`, where
 * a network is `{"network","holdings":[{"ticker","priceId","decimals","amount"}…]}` or `{"network","failure"}` and an
 * amount is written as a decimal text, so that it comes back exactly.
 *
 * Version 1 was the same without an address's `wallet` ([Wallet.id]). Its text is still read, every address and
 * reading as it was, each address as one of [Wallet.OTHER]; it becomes version 2 the next time the book is written.
 */
internal object WalletBookText {
    private const val VERSION = 2

    /** The version before addresses had wallets. */
    private const val WITHOUT_WALLETS = 1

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
        if (json.getInt("version") !in WITHOUT_WALLETS..VERSION) throw JSONException("Version ${json.get("version")}")
        val addresses = objects(json.getJSONArray("addresses")).mapNotNull { address(it) }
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
                    is NetworkReading.Read -> json.put("holdings", JSONArray(n.holdings.map { holding(it) }))
                    is NetworkReading.Failed -> json.put("failure", n.message)
                }
            },
        ),
    )

    private fun reading(json: JSONObject) = AddressReading(
        json.getLong("at"),
        objects(json.getJSONArray("networks")).mapNotNull { n ->
            val network = Network.entries.firstOrNull { it.name == n.getString("network") } ?: return@mapNotNull null
            val holdings = n.optJSONArray("holdings")
            if (holdings == null) {
                NetworkReading.Failed(network, n.getString("failure"))
            } else {
                NetworkReading.Read(network, objects(holdings).map { holding(it) })
            }
        },
    )

    private fun holding(h: Holding) = JSONObject().put("ticker", h.coin.ticker).put("priceId", h.coin.priceId)
        .put("decimals", h.coin.decimals).put("amount", h.amount.toPlainString())

    private fun holding(json: JSONObject) = Holding(
        Coin(json.getString("ticker"), json.getString("priceId"), json.getInt("decimals")),
        BigDecimal(json.getString("amount")),
    )

    private fun objects(array: JSONArray) = (0 until array.length()).map { array.getJSONObject(it) }
}
