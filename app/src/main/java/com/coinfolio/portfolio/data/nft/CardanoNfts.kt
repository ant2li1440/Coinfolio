package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.CardanoAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import com.coinfolio.portfolio.data.wallets.whole
import com.coinfolio.portfolio.data.wallets.wholeOf
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the collectibles of a Cardano account, or of a single address without one, from Koios's public API: the
 * tokens there is only one of. What they are called and look like was written into the transaction that made them, or
 * is kept in a token of its maker's (CIP-25 and CIP-68).
 */
internal class CardanoNfts(private val transport: WalletTransport) : NetworkNfts {
    override fun read(address: String): NftFinds = finds { found ->
        val single = KOIOS.read("the tokens") { single(address) }
        single.take(NftReader.MOST).chunked(AT_ONCE).forEach { some ->
            found += KOIOS.read("the collectibles") {
                val names = JSONArray(some.map { (policy, name) -> JSONArray(listOf(policy, name)) })
                ask("asset_info?select=$INFO", JSONObject().put("_asset_list", names)).mapNotNull(::item)
            }
        }
        single.size > NftReader.MOST
    }

    /** The policy and name of each token [address] holds one indivisible piece of. */
    private fun single(address: String): List<Pair<String, String>> {
        val (path, list, key) = if (CardanoAddress.isAccount(address)) ACCOUNT else ADDRESS
        val query = "select=$key,policy_id,asset_name&quantity=eq.1&decimals=eq.0&order=policy_id,asset_name"
        val question = JSONObject().put(list, JSONArray().put(address))
        return ask("$path?$query&limit=$TOKENS", question).map {
            check(it.getString(key) == address) { "another address" }
            it.getString("policy_id") to it.textAt("asset_name").orEmpty()
        }
    }

    private fun ask(question: String, json: JSONObject): List<JSONObject> =
        JSONArray(transport.post("$ENDPOINT/$question", json.toString())).objects()

    /** The token as a collectible; null when there are others like it. */
    private fun item(told: JSONObject): Nft? {
        if (wholeOf(told.getString("total_supply"), "total_supply") != BigInteger.ONE) return null
        val policy = told.getString("policy_id")
        val name = told.textAt("asset_name").orEmpty()
        val written = CardanoTexts.of(told, policy, name)
        val collection = written?.let { it.text("collection") ?: it.text("Collection") }
        return Nft(
            Network.CARDANO,
            policy + name,
            NftCollection(policy, NftTexts.name(collection)),
            NftTexts.name(written?.text("name") ?: told.textAt("asset_name_ascii")),
            NftTexts.text(written?.text("description")),
            NftTexts.picture(written?.text("image", joint = "")),
            NftMoment(NftEvent.MADE, told.whole("creation_time").toLong() * MILLIS),
        )
    }

    private companion object {
        const val ENDPOINT = "https://api.koios.rest/api/v1"
        const val INFO = "policy_id,asset_name,asset_name_ascii,total_supply,creation_time,minting_tx_metadata," +
            "cip68_metadata"
        const val MILLIS = 1_000L

        /** The most tokens Koios tells at once, and about how many it takes a question at once. */
        const val TOKENS = 1_000
        const val AT_ONCE = 7

        /** What Koios is asked for an account and for an address: the path, the list's name and the owner's. */
        val ACCOUNT = Triple("account_assets", "_stake_addresses", "stake_address")
        val ADDRESS = Triple("address_assets", "_addresses", "address")
        val KOIOS = NodeAnswer("Koios")
    }
}

/** What the maker of a Cardano token wrote of it, by name. */
internal class CardanoTexts private constructor(private val at: (String) -> Any?) {
    /** The text under [key]; one written in pieces, as long ones have to be, is put together with [joint]. */
    fun text(key: String, joint: String = " "): String? = when (val written = at(key)) {
        is String -> written
        is JSONArray -> (0 until written.length()).mapNotNull { written.opt(it) as? String }.joinToString(joint)
        else -> null
    }?.takeIf { it.isNotBlank() }

    companion object {
        /** The label under which transactions tell of the tokens they make. */
        private const val LABEL = "721"

        /** The label of a token whose texts are kept in another one's data. */
        private const val KEPT = "222"
        private const val HEX = 16

        /** The texts of the token [name] of [policy] in what Koios [told]: the kept ones, which may be newer, first. */
        fun of(told: JSONObject, policy: String, name: String): CardanoTexts? = kept(told) ?: made(told, policy, name)

        /** One transaction may have made many tokens: only what is written under this one's own name is its own. */
        private fun made(told: JSONObject, policy: String, name: String): CardanoTexts? {
            val tokens = told.optJSONObject("minting_tx_metadata")?.optJSONObject(LABEL)?.optJSONObject(policy)
            val own = tokens?.optJSONObject(name) ?: tokens?.optJSONObject(utf8(name).orEmpty())
            return own?.let { CardanoTexts(it::opt) }
        }

        private fun kept(told: JSONObject): CardanoTexts? {
            val fields = told.optJSONObject("cip68_metadata")?.optJSONObject(KEPT)?.optJSONArray("fields")
            val map = fields?.optJSONObject(0)?.optJSONArray("map") ?: return null
            val texts = map.objects().associate { entry ->
                entry.optJSONObject("k")?.textAt("bytes")?.let(::utf8) to entry.optJSONObject("v")?.let(::value)
            }
            return CardanoTexts(texts::get)
        }

        /** A text, or a list of its pieces. */
        private fun value(told: JSONObject): Any? {
            val pieces = told.optJSONArray("list") ?: return told.textAt("bytes")?.let(::utf8)
            return JSONArray(pieces.objects().mapNotNull { it.textAt("bytes")?.let(::utf8) })
        }

        /** The text whose bytes [hex] tells; null when it does not tell any. */
        private fun utf8(hex: String): String? {
            if (hex.length % 2 != 0 || hex.any { Character.digit(it, HEX) < 0 }) return null
            return hex.chunked(2) { it.toString().toInt(HEX).toByte() }.toByteArray().toString(Charsets.UTF_8)
        }
    }
}
