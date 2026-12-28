package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.nft.FoundNft
import com.coinfolio.portfolio.data.nft.Nft
import com.coinfolio.portfolio.data.nft.NftEvent
import com.coinfolio.portfolio.data.nft.NftSuspicion
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.ui.nfts.NftFact
import java.time.ZoneId

/** How the pages of the collectibles say things. */
internal class NftWords(private val context: Context) {
    fun name(item: Nft): String = item.name.ifEmpty { text(R.string.nft_unnamed) }

    /** What the item belongs to; its network when that has no name. */
    fun group(item: Nft): String = item.collection.name.ifEmpty { item.network.title }

    /** The name, the collection and the network, for a screen reader. */
    fun spoken(item: Nft): String =
        listOf(name(item), item.collection.name, item.network.title).filter { it.isNotEmpty() }.joinToString(". ")

    /** How many of [items] there are and of how many collections. */
    fun count(items: List<FoundNft>): String {
        val collections = items.map { it.item }.filter { it.collection.id.isNotEmpty() }.distinctBy { it.group }.size
        val all = Texts.plural(context, R.plurals.nfts_count, items.size, items.size)
        if (collections == 0) return all
        return all + DOT + Texts.plural(context, R.plurals.nfts_collections, collections, collections)
    }

    /** The networks of [addresses], those of an Ethereum-like address by one name. */
    fun networks(addresses: List<FollowedAddress>): String = addresses.map { it.kind }.distinct().joinToString(", ") {
        if (it == AddressKind.EVM) text(R.string.nfts_evm) else Network.of(it).first().title
    }

    /** What the network tells of [item]. */
    fun facts(item: Nft): List<NftFact> {
        fun fact(label: Int, value: String?) = value?.takeIf { it.isNotEmpty() }?.let { NftFact(text(label), it) }
        val moment = item.moment
        val event = if (moment?.event == NftEvent.MADE) R.string.nft_made else R.string.nft_changed
        return listOfNotNull(
            fact(R.string.nft_network, item.network.title),
            fact(R.string.nft_collection, item.collection.name),
            fact(R.string.nft_collection_id, item.collection.id),
            fact(R.string.nft_id, item.id),
            fact(event, moment?.let { Texts.date(context, R.string.date_day, it.at, ZoneId.systemDefault()) }),
            fact(R.string.nft_moving, if (item.bound == true) text(R.string.nft_bound) else null),
        )
    }

    /** What makes an item look like bait, in full sentences. */
    fun reason(why: NftSuspicion): String = text(
        when (why) {
            NftSuspicion.LINK_IN_NAME -> R.string.nft_why_link
            NftSuspicion.PROMISE -> R.string.nft_why_promise
            NftSuspicion.LOOKALIKE -> R.string.nft_why_lookalike
            NftSuspicion.BOUND_WITH_LINK -> R.string.nft_why_bound
        },
    )

    fun text(id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        const val DOT = " · "
    }
}
