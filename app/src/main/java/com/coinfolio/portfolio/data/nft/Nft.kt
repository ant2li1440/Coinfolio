package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.Network
import org.json.JSONObject

/** What the time of an [NftMoment] is of: the last change of an item, a transfer as a rule, or when it was made. */
enum class NftEvent { CHANGED, MADE }

/** The one time a network tells of an item, in milliseconds, and what [event] it is of. It is no purchase date. */
data class NftMoment(val event: NftEvent, val at: Long)

/**
 * What an item belongs to: its contract, or what the network has in its place, by [id], empty when it belongs to
 * nothing. The [name] is its maker's and proves nothing: anyone may call a collection by a famous name.
 */
data class NftCollection(val id: String = "", val name: String = "")

/**
 * A collectible an address holds on [network], as its maker describes it. [id] is what the network knows it by. The
 * texts are made fit to be shown ([NftTexts]), empty where the network tells none, and nobody vouches for them.
 * [picture] is where its picture is, as the maker wrote it: never to be opened as it is. [bound] when the item cannot
 * be given away; null where the network does not tell.
 */
data class Nft(
    val network: Network,
    val id: String,
    val collection: NftCollection,
    val name: String,
    val text: String = "",
    val picture: String? = null,
    val moment: NftMoment? = null,
    val bound: Boolean? = null,
) {
    /** What tells the item from any other of any network. */
    val key: String get() = "${network.name}:$id"

    /** What tells its collection from any other; an item that belongs to nothing is one of its own. */
    val group: String get() = "${network.name}:${collection.id.ifEmpty { id }}"
}

/** What was found at an address: its [items], and whether there may be [more] than were read. */
data class NftFinds(val items: List<Nft>, val more: Boolean = false)

/** The text at [key]; null when there is none or something else is there: makers write what they like. */
internal fun JSONObject.textAt(key: String): String? = opt(key) as? String

/**
 * Makes the texts of strangers fit to be shown: no longer than a page can hold, and without the characters that are
 * not seen or turn the direction of a line, which can make a text look like another.
 */
internal object NftTexts {
    private const val NAME = 100
    private const val TEXT = 1_000

    /** The longest address of a picture, and the longest picture written as a text: 256 KB in base 64. */
    private const val ADDRESS = 2_000
    private const val DRAWN = 350_000

    /** Characters that are nothing to see, or change only the direction of others. */
    private val UNSEEN =
        Regex("[\\p{Cc}\\u061C\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF\\uFFF9-\\uFFFB]")
    private val SPACES = Regex("\\s+")
    private val LINES = Regex("\\n{3,}")

    /** [text] as a name: one line. */
    fun name(text: String?): String = cut(seen(text.orEmpty()), NAME)

    /** [text] as a description, its lines kept. */
    fun text(text: String?): String {
        val lines = text.orEmpty().take(TEXT * 2).split('\n').joinToString("\n", transform = ::seen)
        return cut(LINES.replace(lines, "\n\n").trim(), TEXT)
    }

    /** Where a picture is, or the picture itself («data:»); null when nothing is said or it is too long to be kept. */
    fun picture(text: String?): String? {
        val where = text?.trim().orEmpty()
        val most = if (where.startsWith("data:", ignoreCase = true)) DRAWN else ADDRESS
        return where.takeIf { it.length in 1..most }
    }

    private fun seen(line: String): String =
        SPACES.replace(UNSEEN.replace(SPACES.replace(line.take(TEXT * 2), " "), ""), " ").trim()

    /** The first [most] characters of [text], none of them half of one. */
    private fun cut(text: String, most: Int): String {
        if (text.length <= most) return text
        val end = if (text[most - 1].isHighSurrogate()) most - 1 else most
        return text.substring(0, end).trimEnd() + "…"
    }
}
