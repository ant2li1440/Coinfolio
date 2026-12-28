package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.AnswerTooLarge
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the collectibles of a Solana address from Solana's public node, the last changed first, a few at a time: an
 * item may hold a whole picture in its texts, and an answer of a hundred such was 330 MB. A few that are too large
 * together are asked for one by one, and one that is too large alone is left out.
 */
internal class SolanaNfts(private val transport: WalletTransport) : NetworkNfts {
    override fun read(address: String): NftFinds = finds { found -> readAll(address, found) }

    /** Adds what [address] holds to [found]; whether there may be more. */
    private fun readAll(address: String, found: MutableList<Nft>): Boolean {
        var large = 0
        for (page in 1..NftReader.MOST / PAGE) {
            val told = ask(address, page, PAGE)
            if (told != null) found += told.mapNotNull(::item) else large = oneByOne(address, page, found, large + 1)
            if (told != null && told.size < PAGE) return large > 0
            if (large > LARGE) break
        }
        return true
    }

    /** Adds to [found] the items of the [page] one by one; how many answers were too large, [before] included. */
    private fun oneByOne(address: String, page: Int, found: MutableList<Nft>, before: Int): Int {
        var large = before
        for (number in (page - 1) * PAGE + 1..page * PAGE) {
            val told = ask(address, number, 1)
            if (told == null) large++ else found += told.mapNotNull(::item)
            if (large > LARGE || told?.isEmpty() == true) break
        }
        return large
    }

    /** The items of the [page] of [size]; null when they are too large. */
    private fun ask(address: String, page: Int, size: Int): List<JSONObject>? {
        val params = JSONObject().put("ownerAddress", address).put("page", page).put("limit", size)
            .put("sortBy", JSONObject().put("sortBy", "recent_action").put("sortDirection", "desc"))
            .put(
                "displayOptions",
                JSONObject().put("showCollectionMetadata", true).put("showFungible", false)
                    .put("showUnverifiedCollections", true),
            )
        val asked = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "getAssetsByOwner")
            .put("params", params)
        val answer = try {
            transport.post(ENDPOINT, asked.toString())
        } catch (ignored: AnswerTooLarge) {
            return null
        }
        return NODE.read("the collectibles") {
            JSONObject(answer).getJSONObject("result").getJSONArray("items").objects()
        }
    }

    private fun item(told: JSONObject): Nft? = NODE.read("a collectible") {
        val id = told.getString("id")
        val content = told.optJSONObject("content")
        val texts = content?.optJSONObject("metadata")
        Nft(
            Network.SOLANA,
            id,
            told.optJSONArray("grouping")?.let(::collection) ?: NftCollection(),
            NftTexts.name(texts?.textAt("name")),
            NftTexts.text(texts?.textAt("description")),
            NftTexts.picture(content?.optJSONObject("links")?.textAt("image")),
        ).takeUnless { told.optBoolean("burnt") }
    }

    /** The collection the item was taken into by its keeper; what an item only claims to belong to is none. */
    private fun collection(groups: JSONArray): NftCollection? = groups.objects()
        .firstOrNull { it.textAt("group_key") == "collection" && it.optBoolean("verified", true) }
        ?.let { group ->
            val name = group.optJSONObject("collection_metadata")?.textAt("name")
            group.textAt("group_value")?.let { NftCollection(it, NftTexts.name(name)) }
        }

    private companion object {
        const val ENDPOINT = "https://api.mainnet-beta.solana.com"

        /** How many items are asked for at once. */
        const val PAGE = 10

        /** After more answers than this that were too large, no more are asked for. */
        const val LARGE = 4
        val NODE = NodeAnswer("Solana's node")
    }
}
