package com.coinfolio.portfolio.data.nft

import java.net.URLEncoder
import java.util.Base64

/** Where the app takes the picture of an item from. */
internal sealed interface PictureSource {
    /** Written in the item itself: a PNG or a JPEG. */
    class Written(val bytes: ByteArray) : PictureSource

    /** Asked for at [url], one of [PictureSources]' own hosts. */
    data class Web(val url: String) : PictureSource
}

/**
 * Tells where to take a picture from, by what an item's maker wrote. Whoever made the item could learn the address and
 * the time of whoever looks at it if the phone asked the maker's own server, so it never does: [PROXY] asks in its
 * place and answers with a small picture of a plain kind, whatever the maker's was. Aptos Labs keeps copies of its own.
 */
internal object PictureSources {
    /** Images.weserv.nl, an open service that shrinks pictures and may be used in products. */
    const val PROXY = "wsrv.nl"
    const val APTOS = "nft-metadata.mainnet.aptoslabs.com"

    /** The longest side of the pictures asked for, in pixels. */
    const val SIDE = 512

    /** An open gateway to the files of IPFS, which the proxy asks: the others answer it no more. */
    private const val GATEWAY = "https://ipfs.blockfrost.dev/ipfs/"
    private const val FILE = "(Qm[1-9A-HJ-NP-Za-km-z]{44}|baf[a-z2-7]{50,100})"

    /** A file of IPFS by its name alone, by «ipfs://», or at any other gateway to it. */
    private val IPFS = listOf(
        Regex("(?:ipfs://)?(?:ipfs/)?$FILE(/[^?#]*)?(?:[?#].*)?"),
        Regex("https?://[^/?#@]+/ipfs/$FILE(/[^?#]*)?(?:[?#].*)?"),
        Regex("https?://$FILE\\.ipfs\\.[^/?#@]+(/[^?#]*)?(?:[?#].*)?"),
    )
    private val ARWEAVE = Regex("ar://([A-Za-z0-9_-]{43}(?:/.*)?)")

    /**
     * A picture written in the item, which nobody made anew on its way here. Phones without the update of 2023 have a
     * WebP reader that a crafted picture can break (CVE-2023-4863), so only the older kinds are taken.
     */
    private val WRITTEN = Regex("(?i)data:image/(?:png|jpe?g);base64")
    private val WEB = Regex("(?i)https?://([a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z][a-z0-9-]*)(?:[/?#].*)?")

    /** Endings of names that are of nobody's on the open web. */
    private val INNER = setOf("local", "localhost", "internal", "intranet", "lan", "home", "corp", "onion", "arpa")

    /** Where to take [picture] from; null when it is no address of a picture the app would ask for. */
    fun of(picture: String): PictureSource? = when {
        WRITTEN.matches(picture.substringBefore(',')) -> bytes(picture.substringAfter(','))
        else -> address(picture)?.let { PictureSource.Web(it) }
    }

    /** Whether [picture] says where to take it from: whether [of] tells it, without reading a picture written there. */
    fun known(picture: String): Boolean = WRITTEN.matches(picture.substringBefore(',')) || address(picture) != null

    private fun bytes(written: String): PictureSource? = try {
        Base64.getMimeDecoder().decode(written).takeIf(PictureDecoder::pngOrJpeg)?.let { PictureSource.Written(it) }
    } catch (ignored: IllegalArgumentException) {
        null
    }

    private fun address(picture: String): String? {
        if (picture.startsWith("https://$APTOS/cdn/")) return picture
        val file = IPFS.firstNotNullOfOrNull { it.matchEntire(picture) }
        val transaction = ARWEAVE.matchEntire(picture)
        val open = when {
            file != null -> GATEWAY + file.groupValues[1] + file.groupValues[2]
            transaction != null -> "https://arweave.net/" + transaction.groupValues[1]
            else -> picture.takeIf(::onOpenWeb)
        }
        return open?.let(::shrunk)
    }

    private fun onOpenWeb(address: String): Boolean {
        val host = WEB.matchEntire(address)?.let { it.groupValues[1] } ?: return false
        return host.substringAfterLast('.').lowercase() !in INNER
    }

    /** What to ask the proxy: the picture at [address] as a WebP no larger than [SIDE], its first image alone. */
    private fun shrunk(address: String): String {
        val asked = URLEncoder.encode(address.replace(" ", "%20"), Charsets.UTF_8.name())
        return "https://$PROXY/?url=$asked&w=$SIDE&h=$SIDE&fit=inside&output=webp&n=1"
    }
}
