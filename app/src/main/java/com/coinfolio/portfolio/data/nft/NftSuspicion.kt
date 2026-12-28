package com.coinfolio.portfolio.data.nft

import java.text.Normalizer

/** Why an item looks like bait: strangers send such to any address, to lead its owner to a page that robs them. */
enum class NftSuspicion {
    /** Its name, or its collection's, has a web address in it. */
    LINK_IN_NAME,

    /** It promises something, and names a sum, or where to go for it. */
    PROMISE,

    /** A word of its name has letters of another alphabet in place of the Latin ones they look like. */
    LOOKALIKE,

    /** It cannot be given away, and has a web address in its text. */
    BOUND_WITH_LINK,
}

/**
 * Judges items by their texts alone, on the phone: no public service tells bait reliably. Real items may be taken for
 * bait and bait for real items, so what is found is a reason to put an item apart, not to call it a fraud.
 */
internal object NftJudge {
    /**
     * Endings of web addresses. The names people have in the networks' own registers («.sui», «.eth», «.sol») are
     * items of their own and not among them.
     */
    private const val ENDINGS = "com|net|org|io|co|xyz|app|site|online|top|pro|club|info|fi|gift|gifts|claim|claims|" +
        "event|events|live|link|finance|network|cc|vip|fun|lol|bet|shop|store|website|space|tech|dev|gg|ru|biz|" +
        "cloud|digital|exchange|cash|money|promo|bonus|reward|rewards|web|click|gl|ly|pw|icu"
    private val LINK = Regex(
        "https?://|\\bwww\\.|\\bt\\.me\\b|" +
            "(?<![\\p{L}\\d@])[\\p{L}\\d-]{2,}(\\.[\\p{L}\\d-]+)*\\.($ENDINGS)(?![\\p{L}\\d-])",
        RegexOption.IGNORE_CASE,
    )

    /** The names of things that are there to be exchanged for something: enough by themselves. */
    private val CLAIMS = Regex(
        "(?<!\\p{L})(claim|voucher|airdrop|аирдроп|ваучер)\\p{L}{0,2}(?!\\p{L})",
        RegexOption.IGNORE_CASE,
    )

    /** What bait promises, by the beginnings of the words. */
    private val PROMISES = Regex(
        "(?<!\\p{L})(claim|reward|voucher|airdrop|prize|gift|redeem|winner|bonus|ticket|offer|" +
            "приз|подар|наград|аирдроп|ваучер|бонус|забери|получи)\\p{L}{0,4}(?!\\p{L})",
        RegexOption.IGNORE_CASE,
    )
    private val CALLS = Regex("(?<!\\p{L})(visit|go to|перейди|зайди|посети)(?!\\p{Ll}{4})", RegexOption.IGNORE_CASE)

    /** A sum of money by its sign, or of coins by a ticker in capitals. */
    private val SUM = Regex(
        "[$€£₽]\\s?\\d|(?<![\\p{L}\\d.,#])\\d[\\d.,]*[KkMm]?\\+?\\s?(?!NFT)\\$?[A-Z][A-Za-z]?[A-Z]{1,8}(?![\\p{L}\\d])",
    )
    private val WORD = Regex("\\p{L}{2,}")

    /** The letters of Cyrillic and Greek that are not to be told from Latin ones. */
    private const val ALIKE = "асеорхуіјѕһԁԛԝАВСЕНІЈКМОРЅТХУΑΒΕΖΗΙΚΜΝΟΡΤΥΧανορυχ"

    /** Characters that join others and are left in the texts, but may hide a word. */
    private val JOINERS = Regex("[\\u200C\\u200D\\uFE00-\\uFE0F]")

    /** Why [item] looks like bait; empty when nothing says so, which does not vouch for it. */
    fun suspicions(item: Nft): Set<NftSuspicion> {
        val names = plain(item.name + "\n" + item.collection.name)
        val all = names + "\n" + plain(item.text)
        val linked = LINK.containsMatchIn(all)
        return setOfNotNull(
            NftSuspicion.LINK_IN_NAME.takeIf { LINK.containsMatchIn(names) },
            NftSuspicion.PROMISE.takeIf { promises(names, all, linked) },
            NftSuspicion.LOOKALIKE.takeIf { WORD.findAll(names).any { disguised(it.value) } },
            NftSuspicion.BOUND_WITH_LINK.takeIf { item.bound == true && linked },
        )
    }

    /**
     * A name of something to be claimed; one with another promise that leads somewhere, names a sum or is said twice;
     * or a text that has all of it.
     */
    private fun promises(names: String, all: String, linked: Boolean): Boolean {
        if (CLAIMS.containsMatchIn(names)) return true
        val sum = SUM.containsMatchIn(all)
        val inName = PROMISES.findAll(names).map { it.groupValues[1].lowercase() }.toSet()
        return when (inName.size) {
            0 -> linked && sum && PROMISES.containsMatchIn(all)
            1 -> linked || sum || CALLS.containsMatchIn(all)
            else -> true
        }
    }

    private fun disguised(word: String): Boolean {
        val (latin, others) = word.partition { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        return latin.isNotEmpty() && others.isNotEmpty() && others.all { it in ALIKE }
    }

    /** [text] with its letters as they are read: fancy ones as the plain ones they stand for. */
    private fun plain(text: String): String = JOINERS.replace(Normalizer.normalize(text, Normalizer.Form.NFKC), "")
}
