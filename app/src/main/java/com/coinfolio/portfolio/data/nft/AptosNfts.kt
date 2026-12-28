package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NodeAnswer
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.objects
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import org.json.JSONObject

/**
 * Reads the collectibles of an Aptos address from Aptos Labs' public index, the last changed first. Their pictures are
 * the copies the index keeps of its own.
 */
internal class AptosNfts(private val transport: WalletTransport) : NetworkNfts {
    override fun read(address: String): NftFinds = finds { found ->
        (0 until NftReader.MOST step PAGE).all { offset ->
            val told = INDEX.read("the collectibles") { page(address, offset).map { item(it, address) } }
            found += told
            told.size == PAGE
        }
    }

    private fun page(address: String, offset: Int): List<JSONObject> {
        val variables = JSONObject().put("o", address).put("n", PAGE).put("k", offset)
        val asked = JSONObject().put("query", QUERY).put("variables", variables)
        return JSONObject(transport.post(ENDPOINT, asked.toString())).getJSONObject("data")
            .getJSONArray("current_token_ownerships_v2").objects()
    }

    private fun item(told: JSONObject, address: String): Nft {
        check(told.getString("owner_address") == address) { "another address" }
        val data = told.optJSONObject("current_token_data")
        val collection = data?.optJSONObject("current_collection")
        return Nft(
            Network.APTOS,
            told.getString("token_data_id"),
            NftCollection(
                collection?.textAt("collection_id").orEmpty(),
                NftTexts.name(collection?.textAt("collection_name")),
            ),
            NftTexts.name(data?.textAt("token_name")),
            NftTexts.text(data?.textAt("description")),
            NftTexts.picture(data?.optJSONObject("cdn_asset_uris")?.textAt("cdn_image_uri")),
            told.textAt("last_transaction_timestamp")?.let(::moment),
            told.opt("is_soulbound_v2") as? Boolean,
        )
    }

    /** The index writes its times in UTC without saying so. */
    private fun moment(time: String): NftMoment? = try {
        NftMoment(NftEvent.CHANGED, LocalDateTime.parse(time).toInstant(ZoneOffset.UTC).toEpochMilli())
    } catch (ignored: DateTimeParseException) {
        null
    }

    private companion object {
        const val ENDPOINT = "https://api.mainnet.aptoslabs.com/v1/graphql"
        const val PAGE = 50
        const val QUERY = "query(\$o:String!,\$n:Int!,\$k:Int!){current_token_ownerships_v2(limit:\$n,offset:\$k," +
            "order_by:[{last_transaction_version:desc},{token_data_id:asc}],where:{owner_address:{_eq:\$o}," +
            "amount:{_gt:\"0\"},_or:[{is_fungible_v2:{_eq:false}},{is_fungible_v2:{_is_null:true}}]}){" +
            "owner_address is_soulbound_v2 token_data_id last_transaction_timestamp current_token_data{token_name " +
            "description cdn_asset_uris{cdn_image_uri}current_collection{collection_id collection_name}}}}"
        val INDEX = NodeAnswer("Aptos Labs' index")
    }
}
