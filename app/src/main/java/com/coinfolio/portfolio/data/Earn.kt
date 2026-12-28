package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What kind of product holds the coins: one they leave at any time, one until a day, or staking in a network. */
enum class EarnKind { FLEXIBLE, LOCKED, STAKING }

/** What a position has brought so far: [amount] of [asset], as the exchange tells it. */
class EarnReward(val asset: String, val amount: Double)

/**
 * What the exchange tells of a position besides its amount, each null when it does not: the [product] by the exchange's
 * own name, the yearly [rate] as a fraction (0.05 is 5 %), when it began ([since]) and when the coins come back
 * ([until]), and whether it then begins again by itself ([renews]).
 */
class EarnTerms(
    val product: String? = null,
    val rate: Double? = null,
    val since: Long? = null,
    val until: Long? = null,
    val renews: Boolean? = null,
)

/**
 * [amount] of [asset] put into an earn product. [inBalance] is true where the exchange counts these coins among the
 * ordinary balances already: they are then only told about, never added.
 */
class EarnPosition(
    val asset: String,
    val amount: Double,
    val kind: EarnKind,
    val terms: EarnTerms = EarnTerms(),
    val rewards: List<EarnReward> = emptyList(),
    val inBalance: Boolean = false,
) {
    /** False of a position given back: exchanges go on listing it, with nothing in it. */
    val holds: Boolean get() = asset.isNotEmpty() && amount > 0 && amount.isFinite()
}

/**
 * What one [source] of an exchange (a product with a request of its own) held at [at]. When the last reading failed,
 * these are the positions of the one before it, and [failure] is the exchange's code of why ("" when it gave none);
 * [at] is 0 when it was never read.
 */
class EarnReading(val source: String, val at: Long, val positions: List<EarnPosition>, val failure: String? = null)

/** A [source] of positions and how it is asked; a failure is an ExchangeException. */
internal class EarnSource(val source: String, val ask: () -> List<EarnPosition>) {
    /** The positions now, or, when they cannot be read, those of [before] with the reason. */
    fun read(now: Long, before: EarnReading?): EarnReading {
        val failure = try {
            return EarnReading(source, now, ask().filter { it.holds })
        } catch (e: ExchangeException) {
            e.code
        } catch (ignored: JSONException) {
            ""
        }
        return EarnReading(source, before?.at ?: 0, before?.positions.orEmpty(), failure)
    }
}

/** What an exchange holds: every coin with those in earn products ([balances]), and the products' part ([earn]). */
internal class ExchangeHoldings(val balances: Map<String, Double>, val earn: List<EarnReading>)

/**
 * What this client holds at [now]. A coin is counted once: the balances are the ordinary ones, and an earn product adds
 * only what is not among them. A product that cannot be read keeps what it held [before]: were it left out, the total
 * would fall as if the coins had been sold.
 */
internal fun Exchanges.Client.holdings(now: Long, before: List<EarnReading>): ExchangeHoldings {
    val balances = LinkedHashMap(balances())
    val earn = earn().map { source -> source.read(now, before.find { it.source == source.source }) }
    for (position in earn.flatMap { it.positions }) {
        if (!position.inBalance) balances.merge(position.asset, position.amount, Double::plus)
    }
    return ExchangeHoldings(balances, earn)
}

/** The earn part of a stored snapshot, as text and back. */
internal object EarnJson {
    fun write(readings: List<EarnReading>): JSONArray = array(readings) { reading ->
        JSONObject().put("source", reading.source).put("at", reading.at).putOpt("failure", reading.failure)
            .put("positions", array(reading.positions, ::write))
    }

    private fun write(position: EarnPosition): JSONObject {
        val terms = position.terms
        return JSONObject().put("asset", position.asset).put("amount", position.amount).put("kind", position.kind.name)
            .put("inBalance", position.inBalance).putOpt("product", terms.product).putOpt("rate", terms.rate)
            .putOpt("since", terms.since).putOpt("until", terms.until).putOpt("renews", terms.renews)
            .put("rewards", array(position.rewards) { JSONObject().put("asset", it.asset).put("amount", it.amount) })
    }

    /** Fails with a JSONException when [stored] is not what [write] made. */
    fun read(stored: JSONArray?): List<EarnReading> = list(stored) { o ->
        val failure = if (o.has("failure")) o.getString("failure") else null
        EarnReading(o.getString("source"), o.getLong("at"), list(o.getJSONArray("positions"), ::position), failure)
    }

    private fun position(o: JSONObject): EarnPosition {
        // A kind of a later version of the app is one that says the least.
        val kind = EarnKind.entries.find { it.name == o.getString("kind") } ?: EarnKind.STAKING
        val terms = EarnTerms(
            product = if (o.has("product")) o.getString("product") else null,
            rate = if (o.has("rate")) o.getDouble("rate") else null,
            since = if (o.has("since")) o.getLong("since") else null,
            until = if (o.has("until")) o.getLong("until") else null,
            renews = if (o.has("renews")) o.getBoolean("renews") else null,
        )
        val rewards = list(o.getJSONArray("rewards")) { EarnReward(it.getString("asset"), it.getDouble("amount")) }
        return EarnPosition(
            o.getString("asset"), o.getDouble("amount"), kind, terms, rewards, o.getBoolean("inBalance"),
        )
    }

    private fun <T> array(of: List<T>, write: (T) -> JSONObject) = JSONArray().apply { of.forEach { put(write(it)) } }

    private fun <T> list(stored: JSONArray?, read: (JSONObject) -> T): List<T> =
        (0 until (stored?.length() ?: 0)).map { read(stored!!.getJSONObject(it)) }
}

/** The rows of the array [name], or none; what is not an object in it is passed by. */
internal fun JSONObject.rows(name: String): List<JSONObject> = optJSONArray(name).rows()

internal fun JSONArray?.rows(): List<JSONObject> =
    (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }

/** A decimal sent as text; null when it is missing or no number. */
internal fun JSONObject.decimal(name: String): Double? = optString(name).toDoubleOrNull()?.takeIf { it.isFinite() }

/** Whether [name] is true; null when the exchange does not say. */
internal fun JSONObject.flag(name: String): Boolean? = if (has(name) && !isNull(name)) optBoolean(name) else null

/** A time sent in milliseconds, as a number or as text; null when there is none (exchanges also send "" or 0). */
internal fun JSONObject.time(name: String): Long? = optString(name).toLongOrNull()?.takeIf { it > 0 }

/** The rewards of [amount] in [asset]; none when nothing was brought. */
internal fun reward(asset: String, amount: Double): List<EarnReward> =
    if (asset.isNotEmpty() && amount > 0 && amount.isFinite()) listOf(EarnReward(asset, amount)) else emptyList()
