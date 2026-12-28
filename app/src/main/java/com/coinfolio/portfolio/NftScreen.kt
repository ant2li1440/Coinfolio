package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.data.nft.FoundNft
import com.coinfolio.portfolio.data.nft.NftPlace
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.spaced
import com.coinfolio.portfolio.ui.nfts.NftSwitch
import com.coinfolio.portfolio.ui.nfts.NftTile
import com.coinfolio.portfolio.ui.nfts.NftTilesRow
import com.coinfolio.portfolio.ui.nfts.NftsTop
import com.coinfolio.portfolio.ui.nfts.nftsFooterPart
import com.coinfolio.portfolio.ui.nfts.nftsTopPart
import com.coinfolio.portfolio.ui.others.OtherAssetsEntry
import com.coinfolio.portfolio.ui.others.OtherEntryFrame
import com.coinfolio.portfolio.ui.others.OtherEntryLook
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/** What the pages of the collectibles need of the app: how they look, where they lead and the list of their rows. */
internal interface NftHost : AskingHost {
    fun look(): WalletsLook

    /** Opens [section] («nft», «exchanges», …) over the page on display. */
    fun open(section: String)

    /** Shows [rows] under the parts of the page, and [footer] under them. */
    fun showRows(rows: List<DrawnRow>, footer: PagePart)
}

/** Which item's page is open, by its key: kept when the screen is created again. */
internal class NftMemory {
    var item: String? = null
}

/**
 * «NFT»: the collectibles of the followed addresses, those that look like bait or that the user put away on a page of
 * their own, the page of one, and the row on the home page that opens them all. They are asked for when their page is
 * shown ([NftShelf]). They have no price here and are in no sum, and nothing their makers wrote is ever opened.
 */
internal class NftScreen(
    activity: Activity,
    private val kit: ViewKit,
    private val host: NftHost,
    private val memory: NftMemory,
) {
    private val say = NftWords(activity)
    private val shelf = NftShelf(activity, host)
    private val page = NftItemPage(kit, host, shelf, say)

    /** The home page's row; null when no followed address is on a network whose collectibles are read. */
    fun entry(): PagePart? {
        if (shelf.addresses.none(shelf.book::reads)) return null
        val shown = shelf.items(NftPlace.GALLERY)
        val detail = if (shown.isEmpty()) say.text(R.string.nfts_entry) else say.count(shown)
        val look = OtherEntryLook(detail, "", kit.ink, kit.ink, kit.muted, R.string.nfts)
        val frame = OtherEntryFrame(
            kit.lightSurface(kit.palette.card, kit.line, 1, CORNER), say.text(R.string.nfts_said, detail),
        ) { host.open("nfts") }
        return spaced(OtherAssetsEntry.part(look, frame, kit.motion()), ENTRY_TOP, 0)
    }

    /** «NFT» under its heading; what was not asked for lately is asked for first. */
    fun addGallery(parts: MutableList<PagePart>) {
        val addresses = shelf.addresses
        if (!shelf.busy && shelf.book.stale(addresses)) shelf.read(again = false)
        val shown = shelf.items(NftPlace.GALLERY)
        val apart = shelf.items(NftPlace.APART).size
        val readable = addresses.any(shelf.book::reads)
        val actions = listOfNotNull(
            if (apart == 0) null else action(say.text(R.string.nfts_apart, apart)) { host.open("nfts_apart") },
            if (readable) action(say.text(R.string.nfts_again), !shelf.busy) { shelf.read(again = true) }
            else action(say.text(R.string.connect_wallet)) { host.open("exchanges") },
        )
        val failed = addresses.filter { shelf.book.state.value.found[it.id]?.failed == true }
        val error = if (failed.isEmpty()) null else say.text(R.string.nfts_unread, say.networks(failed))
        val switch = if (shown.isEmpty()) null else pictures()
        val note = when {
            !readable -> say.text(R.string.nfts_no_addresses)
            shelf.busy -> say.text(R.string.nfts_reading)
            shown.isEmpty() -> say.text(R.string.nfts_none)
            else -> say.count(shown)
        }
        parts += nftsTopPart(NftsTop(note, error, switch, actions), host.look())
        list(parts, shown, footer(addresses, shown.isNotEmpty()))
    }

    /** «Отложенные NFT» under its heading. */
    fun addApart(parts: MutableList<PagePart>) {
        val apart = shelf.items(NftPlace.APART)
        val note = say.text(if (apart.isEmpty()) R.string.nfts_apart_none else R.string.nfts_apart_note)
        parts += nftsTopPart(NftsTop(note, null, null, emptyList()), host.look())
        list(parts, apart, if (apart.isEmpty()) emptyList() else listOf(say.text(R.string.nft_beware)))
    }

    /** The page of the item opened last under its heading; says so when the item is there no more. */
    fun item(): PagePart = shelf.all().firstOrNull { it.item.key == memory.item }?.let(page::part)
        ?: nftsFooterPart(listOf(say.text(R.string.nft_gone)), host.look())

    /** The switch of the pictures: who loads them is said by it until it is on, then under the list. */
    private fun pictures(): NftSwitch {
        val on = shelf.pictured
        val note = if (on) null else say.text(R.string.nfts_pictures_note)
        return NftSwitch(say.text(R.string.nfts_pictures), on, note) {
            shelf.pictured = it
            host.redraw()
        }
    }

    /** What is said under the list, [any] item being in it or none. */
    private fun footer(addresses: List<FollowedAddress>, any: Boolean): List<String> {
        val closed = addresses.filter { it.kind in CLOSED }
        val more = addresses.any { shelf.book.state.value.found[it.id]?.more == true }
        return listOfNotNull(
            if (closed.isEmpty()) null else say.text(R.string.nfts_closed, say.networks(closed)),
            if (more) say.text(R.string.nfts_more) else null,
            if (any) say.text(R.string.nfts_footer) else null,
            if (any && shelf.pictured) say.text(R.string.nfts_pictures_note) else null,
        )
    }

    /** [items] two in a row, with [footer] under them. */
    private fun list(parts: MutableList<PagePart>, items: List<FoundNft>, footer: List<String>) {
        val look = host.look()
        val under = nftsFooterPart(footer, look)
        if (items.isNotEmpty()) {
            host.showRows(items.map(::tile).chunked(2).map { NftTilesRow(it.first(), it.getOrNull(1), look) }, under)
        } else if (footer.isNotEmpty()) {
            parts += under
        }
    }

    private fun tile(found: FoundNft): NftTile {
        val item = found.item
        val picture = if (shelf.shows(found)) shelf.picture(item) else null
        return NftTile(item.key, say.name(item), say.group(item), say.spoken(item), picture) {
            memory.item = item.key
            host.open("nft")
        }
    }

    private fun action(label: String, usable: Boolean = true, run: Runnable) =
        PageAction(ButtonLabel(label, null), kit.pageButtonLook(0), usable, run)

    private companion object {
        const val CORNER = 14
        const val ENTRY_TOP = 10

        /** The networks people keep collectibles on that no free public service tells of. */
        val CLOSED = setOf(AddressKind.EVM, AddressKind.TRON, AddressKind.TON, AddressKind.STARKNET)
    }
}
