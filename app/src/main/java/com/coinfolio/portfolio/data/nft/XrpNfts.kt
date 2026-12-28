package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import com.coinfolio.portfolio.data.wallets.whole
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the collectibles of an XRP Ledger address from a public node. The ledger tells their numbers alone: names and
 * pictures are in files elsewhere, which the app does not open.
 */
internal class XrpNfts(private val transport: WalletTransport) : NetworkNfts {
    override fun read(address: String): NftFinds = finds { found ->
        var marker: Any? = null
        do {
            val answer = NODE.read("the collectibles") { ask(address, marker) }
            found += NODE.read("a collectible") { answer.optJSONArray("account_nfts")?.objects().orEmpty().map(::item) }
            marker = answer.opt("marker")
        } while (marker != null && found.size < NftReader.MOST)
        marker != null
    }

    /** The answer about [address] from [marker] on; one without any items when the ledger does not know it. */
    private fun ask(address: String, marker: Any?): JSONObject {
        val params = JSONObject().put("account", address).put("ledger_index", "validated").put("limit", PAGE)
        if (marker != null) params.put("marker", marker)
        val asked = JSONObject().put("method", "account_nfts").put("params", JSONArray().put(params))
        val result = JSONObject(transport.post(ENDPOINT, asked.toString())).getJSONObject("result")
        if (result.textAt("error") == "actNotFound") return JSONObject()
        check(result.getString("account") == address) { "another address" }
        check(result.optBoolean("validated")) { "an unconfirmed ledger" }
        return result
    }

    private fun item(told: JSONObject): Nft {
        val flags = told.whole("Flags")
        return Nft(
            Network.XRP,
            told.getString("NFTokenID"),
            NftCollection("${told.getString("Issuer")}:${told.whole("NFTokenTaxon")}"),
            "#${told.whole("nft_serial")}",
            bound = !flags.testBit(TRANSFERABLE),
        )
    }

    private companion object {
        const val ENDPOINT = "https://xrplcluster.com/"
        const val PAGE = 100

        /** The bit of the flags that lets an item be given to others than its maker. */
        const val TRANSFERABLE = 3
        val NODE = NodeAnswer("xrplcluster.com")
    }
}
