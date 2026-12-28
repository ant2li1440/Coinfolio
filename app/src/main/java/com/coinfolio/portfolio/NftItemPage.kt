package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.nft.FoundNft
import com.coinfolio.portfolio.data.nft.NftPlace
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.nfts.NftDoubts
import com.coinfolio.portfolio.ui.nfts.NftFace
import com.coinfolio.portfolio.ui.nfts.NftView
import com.coinfolio.portfolio.ui.nfts.nftPart

/**
 * The page of one collectible: what its network and its maker tell of it, why it was put apart, and the button that
 * moves its collection. The maker's links are only text here.
 */
internal class NftItemPage(
    private val kit: ViewKit,
    private val host: NftHost,
    private val shelf: NftShelf,
    private val say: NftWords,
) {
    /** The items whose picture the user asked to see though it is not shown by itself. */
    private val revealed = HashSet<String>()

    /** The page of [found] under its heading. */
    fun part(found: FoundNft): PagePart {
        val item = found.item
        val apart = shelf.book.state.value.place(found) == NftPlace.APART
        val move = action(if (apart) R.string.nft_return else R.string.nft_put_away) {
            shelf.book.put(item.group, if (apart) NftPlace.GALLERY else NftPlace.APART)
            host.redraw()
        }
        val footer = listOfNotNull(
            if (item.collection.id.isEmpty()) null else say.text(R.string.nft_moves_all),
            if (item.moment == null) null else say.text(R.string.nft_moment),
            say.text(R.string.nfts_footer),
        )
        val view = NftView(face(found), doubts(found, apart), say.facts(item), item.text, move, footer)
        return nftPart(view, host.look())
    }

    /** Why the item looks like bait, also when the user has let it in; or that the user has put it away. */
    private fun doubts(found: FoundNft, apart: Boolean): NftDoubts? {
        val beware = say.text(R.string.nft_beware)
        return when {
            found.why.isNotEmpty() -> NftDoubts(say.text(R.string.nft_like_bait), found.why.map(say::reason), beware)
            apart -> NftDoubts(say.text(R.string.nft_apart_by_hand), listOf(say.text(R.string.nft_why_hand)), null)
            else -> null
        }
    }

    /** The picture is there when it is shown by itself, or once the user asks for this one. */
    private fun face(found: FoundNft): NftFace {
        val item = found.item
        val picture = shelf.picture(item)
        val shown = item.key in revealed || shelf.shows(found)
        val show = if (shown || picture == null) null else action(R.string.nft_show_picture) {
            revealed += item.key
            host.redraw()
        }
        return NftFace(say.name(item), if (shown) picture else null, show)
    }

    private fun action(label: Int, run: Runnable) =
        PageAction(ButtonLabel(say.text(label), null), kit.pageButtonLook(0), true, run)
}
