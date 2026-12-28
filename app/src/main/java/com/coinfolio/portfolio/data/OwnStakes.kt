package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.wallets.WalletBook
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * What the user says of coins staked, each null when not said: the [place] (a wallet or a service), the yearly [rate]
 * as a fraction, the day they come back ([until], ISO) and how many coins they have brought ([reward]).
 */
data class OwnTerms(
    val place: String = "",
    val rate: Double? = null,
    val until: String? = null,
    val reward: Double? = null,
)

/**
 * [amount] of [coin] (a CoinGecko id, [symbol] its ticker) of the portfolio [book] (null is the main one) that the user
 * says is staked where the app does not see it. The coins are in the portfolio already, by a purchase or a wallet: this
 * is a mark on them and adds nothing to its value.
 */
data class OwnStake(
    val id: String,
    val book: String?,
    val coin: String,
    val symbol: String,
    val amount: Double,
    val terms: OwnTerms,
) {
    /** This as a position of the page «Стейкинг», its coin priced at [price] in USD. */
    fun place(price: Double?): StakePlace {
        val until = terms.until?.let {
            LocalDate.parse(it).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        val position = EarnPosition(
            symbol, amount, EarnKind.STAKING, EarnTerms(rate = terms.rate.asRate(), until = until),
            listOfNotNull(terms.reward?.let { EarnReward(symbol, it) }), inBalance = true,
        )
        val prices = price?.let { mapOf(symbol to it) }.orEmpty()
        return StakePlace(PLACE, listOf(EarnReading(PLACE, 0, listOf(position), adds = false)), prices)
    }

    companion object {
        /** Where the marks are: no exchange. */
        const val PLACE = "own"
    }
}

/** The marks of all portfolios. Kept only on this phone, as one text in [store], which encrypts it. */
class OwnStakeBook(private val store: WalletBook.Store) {
    private var loaded: List<OwnStake>? = null

    private val all: List<OwnStake> get() = loaded ?: OwnStakeText.decode(store.read()).also { loaded = it }

    /** Those of the portfolio [book], in the order they were made. */
    @Synchronized fun of(book: String?): List<OwnStake> = all.filter { it.book == book }

    /** Whether one more can be made. */
    @Synchronized fun room(): Boolean = all.size < MAX

    /** Keeps [stake]: in place of the one with its id, or, with an empty id, as a new one. */
    @Synchronized fun save(stake: OwnStake) {
        val known = all.any { it.id == stake.id }
        save(if (known) all.map { if (it.id == stake.id) stake else it } else all + stake.copy(id = free()))
    }

    @Synchronized fun remove(id: String) = keep { it.id != id }

    /** Drops those of the portfolio [book], which is deleted. */
    @Synchronized fun forget(book: String) = keep { it.book != book }

    /** Drops all: another account signs in on this phone. */
    @Synchronized fun forgetAll() = keep { false }

    private fun keep(which: (OwnStake) -> Boolean) {
        val kept = all.filter(which)
        if (kept.size != all.size) save(kept)
    }

    private fun free(): String = ((all.maxOfOrNull { it.id.toLongOrNull() ?: 0L } ?: 0L) + 1).toString()

    private fun save(changed: List<OwnStake>) {
        store.write(OwnStakeText.encode(changed))
        loaded = changed
    }

    companion object {
        /** The most marks made at once. */
        const val MAX = 100

        /** The longest name of a place. */
        const val MAX_PLACE = 60

        /** The highest yearly rate, as a fraction: 1000 %. */
        const val MAX_RATE = 10.0
    }
}

/**
 * The text an [OwnStakeBook] is kept as, version 1:
 * `{"version":1,"stakes":[{"id","book","coin","symbol","amount","place","rate","until","reward"}…]}`, where what is not
 * said is left out.
 */
internal object OwnStakeText {
    private const val VERSION = 1

    fun encode(stakes: List<OwnStake>): String = JSONObject().put("version", VERSION)
        .put("stakes", JSONArray(stakes.map(::stake))).toString()

    /** The marks written as [text]; none for no text or one that cannot be read: the user can make them again. */
    fun decode(text: String?): List<OwnStake> = try {
        val json = JSONObject(text.orEmpty())
        if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
        val stakes = json.getJSONArray("stakes")
        (0 until stakes.length()).map { stake(stakes.getJSONObject(it)) }
    } catch (ignored: JSONException) {
        emptyList()
    }

    private fun stake(s: OwnStake): JSONObject = JSONObject().put("id", s.id).putOpt("book", s.book)
        .put("coin", s.coin).put("symbol", s.symbol).put("amount", s.amount).put("place", s.terms.place)
        .putOpt("rate", s.terms.rate).putOpt("until", s.terms.until).putOpt("reward", s.terms.reward)

    private fun stake(json: JSONObject): OwnStake {
        fun number(key: String) = if (json.has(key)) json.getDouble(key) else null
        fun words(key: String) = if (json.has(key)) json.getString(key) else null
        val terms = OwnTerms(json.getString("place"), number("rate"), words("until"), number("reward"))
        return OwnStake(
            json.getString("id"), words("book"), json.getString("coin"), json.getString("symbol"),
            json.getDouble("amount"), terms,
        )
    }
}
