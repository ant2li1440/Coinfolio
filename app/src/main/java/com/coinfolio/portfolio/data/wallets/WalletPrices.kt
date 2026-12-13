package com.coinfolio.portfolio.data.wallets

import org.json.JSONException
import org.json.JSONObject

/**
 * The US-dollar prices of the coins on the followed addresses, by price id, as fetched at [at] (milliseconds since
 * 1970). Kept on this phone as text, version 1: `{"version":1,"at":…,"usd":{"bitcoin":…}}`.
 */
data class WalletPrices(val at: Long, val usd: Map<String, Double>) {
    /** What the holdings [reading] shows are worth at these prices. */
    fun worth(reading: AddressReading): Worth {
        var usd = 0.0
        val unpriced = LinkedHashSet<String>()
        for (network in reading.networks.filterIsInstance<NetworkReading.Read>()) {
            for (holding in network.holdings.filter { it.amount.signum() > 0 }) {
                val price = this.usd[holding.coin.priceId]
                if (price == null) unpriced += holding.coin.ticker else usd += holding.amount.toDouble() * price
            }
        }
        val failed = reading.networks.filterIsInstance<NetworkReading.Failed>().map { it.network }
        return Worth(usd, unpriced.toList(), failed)
    }

    /**
     * What an address's holdings are worth: [usd] for the coins with a price; the coins held without one, by
     * [unpriced] ticker, and the [failed] networks, which could not be read, are not in it.
     */
    data class Worth(val usd: Double, val unpriced: List<String>, val failed: List<Network>)

    internal companion object Text {
        private const val VERSION = 1

        fun encode(prices: WalletPrices): String =
            JSONObject().put("version", VERSION).put("at", prices.at).put("usd", JSONObject(prices.usd)).toString()

        /**
         * The prices written as [text]; null for no text or a text that cannot be read (prices are fetched again at
         * the next refresh). A price that is not a positive number is left out.
         */
        fun decode(text: String?): WalletPrices? = try {
            val json = JSONObject(text.orEmpty())
            if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
            val usd = json.getJSONObject("usd")
            val prices = usd.keys().asSequence().mapNotNull { id ->
                usd.optDouble(id).takeIf { it.isFinite() && it > 0 }?.let { id to it }
            }.toMap()
            WalletPrices(json.getLong("at"), prices)
        } catch (ignored: JSONException) {
            null
        }
    }
}
