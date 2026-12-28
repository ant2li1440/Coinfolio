package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.nft.FoundNft
import com.coinfolio.portfolio.data.nft.Nft
import com.coinfolio.portfolio.data.nft.NftBook
import com.coinfolio.portfolio.data.nft.NftPlace
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.ui.nfts.NftPicture
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The collectibles of the followed addresses as the pages show them ([NftScreen]), and the reading of them. */
internal class NftShelf(private val context: Context, private val host: AskingHost) {
    private val container get() = AppContainer.of(context)
    private var reading: Job? = null

    val book: NftBook get() = container.nfts
    val addresses: List<FollowedAddress> get() = container.walletRepository.state.value.addresses

    /** Whether the networks are being asked. */
    val busy: Boolean get() = reading?.isActive == true

    /** Whether the user wants the pictures shown. */
    var pictured: Boolean
        get() = container.settings.nftPictures()
        set(on) = container.settings.setNftPictures(on)

    /** The items of all the followed addresses, each once though its address be in two wallets. */
    fun all(): List<FoundNft> {
        val found = book.state.value.found
        return addresses.flatMap { found[it.id]?.items.orEmpty() }.distinctBy { it.item.key }
    }

    /** The items shown at [place], those of a collection together and by their numbers, the nameless last. */
    fun items(place: NftPlace): List<FoundNft> {
        val state = book.state.value
        return all().filter { state.place(it) == place }.sortedWith(
            compareBy(
                { it.item.collection.name.isEmpty() }, { order(it.item.collection.name) }, { it.item.group },
                { order(it.item.name) },
            ),
        )
    }

    /** [name] so that «#9» is before «#10». */
    private fun order(name: String): String = NUMBER.replace(name.lowercase()) { it.value.padStart(DIGITS, '0') }

    /** Whether the picture of [found] is shown by itself: when all are, unless it was put apart. */
    fun shows(found: FoundNft): Boolean = pictured && book.state.value.place(found) == NftPlace.GALLERY

    /** The picture of [item]; null when nothing says where to take it from. */
    fun picture(item: Nft): NftPicture? {
        val pictures = container.nftPictures
        return item.picture?.takeIf(pictures::knows)?.let { NftPicture({ pictures.cached(it) }, { pictures.load(it) }) }
    }

    /** Asks for what was not asked for lately, or, [again], for everything; the page is drawn as it is answered. */
    fun read(again: Boolean) {
        val asked = addresses
        val book = book
        reading = host.scope().launch {
            val drawing = launch { book.state.drop(1).collect { host.redraw() } }
            book.read(asked, again)
            drawing.cancel()
            reading = null
            host.redraw()
        }
    }

    private companion object {
        const val DIGITS = 12
        val NUMBER = Regex("\\d+")
    }
}
