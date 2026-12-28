package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import java.time.Instant
import java.time.format.DateTimeParseException
import org.json.JSONObject

/**
 * Reads the collectibles of a Sui address from Sui's own public GraphQL service: the objects that say how they are to
 * be shown, picture included, both the address's own and those in its kiosks, where collections' items are kept as a
 * rule. The service tells coins first, so the objects are read from the end.
 */
internal class SuiNfts(private val transport: WalletTransport) : NetworkNfts {
    override fun read(address: String): NftFinds {
        val finds = finds { found -> readAll(address, found) }
        val items = finds.items.distinctBy { it.id }
        return NftFinds(items.take(NftReader.MOST), finds.more || items.size > NftReader.MOST)
    }

    /** Adds what [address] holds to [found]; whether there may be more. */
    private fun readAll(address: String, found: MutableList<Nft>): Boolean {
        val kiosks = LinkedHashSet<String>()
        var cursor: String? = null
        var pages = 0
        do {
            val owner = SUI.read("the objects") { objects(address, cursor, caps = pages == 0) }
            if (pages == 0) kiosks += SUI.read("the kiosks") { kiosks(owner) }
            cursor = SUI.read("an object") {
                val page = owner.getJSONObject("page")
                val nodes = page.getJSONArray("nodes").objects()
                found += nodes.mapNotNull(SuiShown::own)
                before(page.getJSONObject("pageInfo"), nodes)
            }
            pages++
        } while (cursor != null && pages < PAGES && found.size < NftReader.MOST)
        var more = cursor != null || kiosks.size > KIOSKS
        for (some in kiosks.take(KIOSKS).chunked(KIOSKS_AT_ONCE)) {
            val kept = SUI.read("the kiosks' items") { kept(some) }
            found += kept.items
            more = more || kept.more
        }
        return more
    }

    /** From where to read what is before [nodes]; null when nothing is, or only coins: objects are told by type. */
    private fun before(info: JSONObject, nodes: List<JSONObject>): String? {
        val first = nodes.firstOrNull()?.optJSONObject("contents")?.optJSONObject("type")?.textAt("repr").orEmpty()
        return info.textAt("startCursor").takeIf { info.optBoolean("hasPreviousPage") && !COIN.containsMatchIn(first) }
    }

    private fun objects(address: String, cursor: String?, caps: Boolean): JSONObject {
        val query = "query(\$a:SuiAddress!,\$c:String){address(address:\$a){address ${if (caps) CAPS else ""}" +
            "page:objects(last:50,before:\$c){pageInfo{hasPreviousPage startCursor}nodes{$SHOWN " +
            "previousTransaction{effects{timestamp}}}}}}"
        val variables = JSONObject().put("a", address).put("c", cursor ?: JSONObject.NULL)
        val owner = ask(query, variables).getJSONObject("address")
        check(owner.getString("address") == address) { "another address" }
        return owner
    }

    /** The kiosks [owner] has the keys of. */
    private fun kiosks(owner: JSONObject): List<String> {
        val own = owner.getJSONObject("caps").getJSONArray("nodes").objects().map(::json)
        val personal = owner.getJSONObject("personal").getJSONArray("nodes").objects()
            .mapNotNull { json(it)?.optJSONObject("cap") }
        return (own + personal).mapNotNull { it?.textAt("for") }.onEach { check(ID.matches(it)) { "a kiosk's id" } }
    }

    private fun json(node: JSONObject): JSONObject? = node.optJSONObject("contents")?.optJSONObject("json")

    /** The items in the kiosks [ids]; what else a kiosk holds is no item. */
    private fun kept(ids: List<String>): NftFinds {
        val asked = ids.withIndex().joinToString(" ") { (i, id) ->
            "k$i:object(address:\"$id\"){dynamicFields(last:50){pageInfo{hasPreviousPage}nodes{name{type{repr}}" +
                "value{...on MoveObject{$SHOWN}}}}}"
        }
        val told = ask("{$asked}", JSONObject())
        val fields = ids.indices.mapNotNull { told.optJSONObject("k$it")?.optJSONObject("dynamicFields") }
        val items = fields.flatMap { it.getJSONArray("nodes").objects() }
            .filter { it.getJSONObject("name").getJSONObject("type").getString("repr").endsWith("::kiosk::Item") }
            .mapNotNull { it.optJSONObject("value")?.let(SuiShown::item) }
        return NftFinds(items, fields.any { it.getJSONObject("pageInfo").optBoolean("hasPreviousPage") })
    }

    private fun ask(query: String, variables: JSONObject): JSONObject {
        val asked = JSONObject().put("query", query).put("variables", variables)
        return JSONObject(transport.post(ENDPOINT, asked.toString())).getJSONObject("data")
    }

    private companion object {
        const val ENDPOINT = "https://graphql.mainnet.sui.io/graphql"

        /** The most pages of an address's objects that are read: an active address has thousands of coins. */
        const val PAGES = 8
        const val KIOSKS = 30
        const val KIOSKS_AT_ONCE = 10
        val COIN = Regex("^0x0*2::coin::Coin<")
        val ID = Regex("0x[0-9a-f]{64}")
        const val SHOWN = "address contents{type{repr}display{output}}"
        const val PERSONAL = "0x0cb4bcc0560340eb1a1b929cabe56b33fc6449820ec8c1980d69bb98b649b802::personal_kiosk::" +
            "PersonalKioskCap"
        const val CAPS = "caps:objects(first:50,filter:{type:\"0x2::kiosk::KioskOwnerCap\"}){nodes{contents{json}}}" +
            "personal:objects(first:50,filter:{type:\"$PERSONAL\"}){nodes{contents{json}}}"
        val SUI = NodeAnswer("Sui's service")
    }
}

/** Makes collectibles of the objects that say how they are to be shown. */
private object SuiShown {
    private val PICTURES = listOf("image_url", "thumbnail_url", "img_url")

    /** The object [node] of an address's own, with the time of its last change. */
    fun own(node: JSONObject): Nft? {
        val time = node.optJSONObject("previousTransaction")?.optJSONObject("effects")?.textAt("timestamp")
        return item(node)?.copy(moment = time?.let(::moment))
    }

    /** The object [node]; null when it does not say what picture shows it. */
    fun item(node: JSONObject): Nft? {
        val contents = node.optJSONObject("contents")
        val display = contents?.optJSONObject("display")?.optJSONObject("output")
        val picture = PICTURES.firstNotNullOfOrNull { NftTexts.picture(display?.textAt(it)) }
        if (display == null || picture == null) return null
        return Nft(
            Network.SUI,
            node.getString("address"),
            NftCollection(
                contents.getJSONObject("type").getString("repr"),
                NftTexts.name(display.textAt("collection_name") ?: display.textAt("collection")),
            ),
            NftTexts.name(display.textAt("name")),
            NftTexts.text(display.textAt("description")),
            picture,
        )
    }

    private fun moment(time: String): NftMoment? = try {
        NftMoment(NftEvent.CHANGED, Instant.parse(time).toEpochMilli())
    } catch (ignored: DateTimeParseException) {
        null
    }
}
