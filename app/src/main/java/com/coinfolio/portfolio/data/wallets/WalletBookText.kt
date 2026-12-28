package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The text a [WalletBook] is kept as, version 4:
 * `{"version":4,"wallets":[{"id","kind","name"}…],"addresses":[{"id","name","address","kind","owner"}…],
 * "readings":{id:{"at","networks":[…]}}}`, where the `owner` of an address is its wallet's id. A network is
 * `{"network","holdings":[…],"unlisted"}` (`unlisted` when tokens the app does not know were found) or
 * `{"network","failure","last":{"at","holdings":[…]}}` (`last` when the node had answered before), and a holding is
 * `{"ticker","priceId","decimals","amount","contract"}`: `contract` for a token only, the amount written as a decimal
 * text, so that it comes back exactly. Beside `holdings` stand `"used":[…]`, an account's addresses, and `stakes`
 * ([StakesText]), what was staked, each when there is any.
 *
 * Version 3 had no `wallets`: each address had the kind of its `wallet` ([Wallet.id]), and the addresses of one kind
 * become those of one wallet. Version 2 had no `last` and no `contract`: a token of it is one of [Tokens], the only
 * ones then read, and gets its contract by its ticker. Version 1 was version 2 without an address's `wallet`: each is
 * one of [Wallet.OTHER]. All are still read, every address and reading as it was, and become version 4 the next time
 * the book is written.
 */
internal object WalletBookText {
    private const val VERSION = 4

    /** The first version, before addresses had wallets. */
    private const val FIRST = 1

    /** The connected wallets, the followed addresses and, by address id, what each showed when last read. */
    data class Book(
        val wallets: List<ConnectedWallet> = emptyList(),
        val addresses: List<FollowedAddress> = emptyList(),
        val readings: Map<String, AddressReading> = emptyMap(),
    ) {
        /**
         * The wallets with the one that [choice] is, connected if it is new, and its id. A connected wallet that is
         * none any more is taken as a new one of no kind.
         */
        fun chosen(choice: WalletChoice): Pair<List<ConnectedWallet>, String> {
            val known = (choice as? WalletChoice.Connected)?.id
            if (known != null && wallets.any { it.id == known }) return wallets to known
            val kind = (choice as? WalletChoice.New)?.wallet ?: Wallet.OTHER
            val added = ConnectedWallet(after(wallets.map { it.id }), kind)
            return wallets + added to added.id
        }

        /** The id of the next address followed. */
        fun nextAddress(): String = after(addresses.map { it.id })

        /** This book with [addresses], what they showed, and those of [wallets] that one of them is of. */
        fun keeping(wallets: List<ConnectedWallet>, addresses: List<FollowedAddress>): Book {
            val owners = addresses.map { it.owner }.toSet()
            val ids = addresses.map { it.id }.toSet()
            return Book(wallets.filter { it.id in owners }, addresses, readings.filterKeys { it in ids })
        }

        /**
         * The followed address that [other] is, or the account whose key it is, written otherwise, or whose address it
         * is; null when it is followed in no way.
         */
        fun covering(other: AddressCheck.Valid): FollowedAddress? = addresses.firstOrNull { address ->
            address.kind == other.kind && (
                address.address == other.text || AccountKey.same(address.address, other.text) ||
                    readings[address.id]?.uses(other.text) == true
                )
        }

        /** The number after the largest of [ids]. */
        private fun after(ids: List<String>): String {
            val last = ids.maxOfOrNull { it.toLongOrNull() ?: 0L } ?: 0L
            return (last + 1).toString()
        }
    }

    fun encode(book: Book): String = JSONObject()
        .put("version", VERSION)
        .put("wallets", JSONArray(book.wallets.map { wallet(it) }))
        .put("addresses", JSONArray(book.addresses.map { address(it) }))
        .put("readings", JSONObject(book.readings.mapValues { (_, reading) -> reading(reading) }))
        .toString()

    /**
     * The book written as [text]; an empty book for no text or for a text that cannot be read (only public
     * addresses are lost, which the user can follow again). An address of a kind or a network this version does not
     * know is left out, with what it showed; a wallet of a kind it does not know stays, as [Wallet.OTHER].
     */
    fun decode(text: String?): Book = try {
        val json = JSONObject(text.orEmpty())
        if (json.getInt("version") !in FIRST..VERSION) throw JSONException("Version ${json.get("version")}")
        val kept = json.getJSONArray("addresses").objects()
        val wallets = json.optJSONArray("wallets")?.objects()?.map { wallet(it) } ?: byKind(kept)
        val addresses = kept.mapNotNull { address(it, wallets) }
        val stored = json.getJSONObject("readings")
        val readings = addresses.mapNotNull { a -> stored.optJSONObject(a.id)?.let { a.id to reading(it) } }.toMap()
        Book(readings = readings).keeping(wallets, addresses)
    } catch (ignored: JSONException) {
        Book()
    } catch (ignored: IllegalArgumentException) {
        Book()
    } catch (ignored: NoSuchElementException) {
        Book()
    }

    /** The wallet; its portfolio («» for the main one) and the coins left out are written only when there are any. */
    private fun wallet(w: ConnectedWallet) = JSONObject().put("id", w.id).put("kind", w.wallet.id).put("name", w.name)
        .put("book", w.place?.let { it.book.orEmpty() })
        .put("left", w.left.takeIf { it.isNotEmpty() }?.let { JSONArray(it) })

    private fun wallet(json: JSONObject): ConnectedWallet {
        val left = json.optJSONArray("left")
        return ConnectedWallet(
            json.getString("id"),
            Wallet.of(json.getString("kind")),
            json.getString("name"),
            if (json.has("book")) WalletPlace(json.getString("book").ifEmpty { null }) else null,
            if (left == null) emptySet() else (0 until left.length()).mapTo(linkedSetOf()) { left.getString(it) },
        )
    }

    /** The wallets of a book kept before it had any: one for each kind its [addresses] are marked with. */
    private fun byKind(addresses: List<JSONObject>): List<ConnectedWallet> =
        addresses.map { Wallet.of(it.optString("wallet")) }.distinct()
            .mapIndexed { index, kind -> ConnectedWallet((index + 1).toString(), kind) }

    private fun address(a: FollowedAddress) = JSONObject().put("id", a.id).put("name", a.name)
        .put("address", a.address).put("kind", a.kind.name).put("owner", a.owner)

    /** An address of [wallets]: of its `owner`, or, kept before addresses had one, of the one of its kind. */
    private fun address(json: JSONObject, wallets: List<ConnectedWallet>): FollowedAddress? {
        val kind = AddressKind.entries.firstOrNull { it.name == json.getString("kind") } ?: return null
        val owner = if (json.has("owner")) {
            wallets.first { it.id == json.getString("owner") }
        } else {
            wallets.first { it.wallet == Wallet.of(json.optString("wallet")) }
        }
        return FollowedAddress(json.getString("id"), json.getString("name"), json.getString("address"), kind, owner.id)
    }

    private fun reading(r: AddressReading) = JSONObject().put("at", r.at).put(
        "networks",
        JSONArray(
            r.networks.map { n ->
                val json = JSONObject().put("network", n.network.name)
                when (n) {
                    is NetworkReading.Read ->
                        json.put("holdings", HoldingsText.encode(n.holdings))
                            .put("unlisted", n.unlisted.takeIf { it > 0 }).put("used", HoldingsText.used(n.used))
                            .put("stakes", StakesText.encode(n.stakes))
                    is NetworkReading.Failed ->
                        json.put("failure", n.message).put("last", n.last?.let { HoldingsText.encode(it) })
                }
            },
        ),
    )

    private fun reading(json: JSONObject) = AddressReading(
        json.getLong("at"),
        json.getJSONArray("networks").objects().mapNotNull { n ->
            val network = Network.entries.firstOrNull { it.name == n.getString("network") } ?: return@mapNotNull null
            val holdings = n.optJSONArray("holdings")
            if (holdings == null) {
                val last = n.optJSONObject("last")?.let { HoldingsText.last(it, network) }
                NetworkReading.Failed(network, n.getString("failure"), last)
            } else {
                val known = HoldingsText.decode(holdings, network)
                NetworkReading.Read(network, known, n.optInt("unlisted"), HoldingsText.used(n), StakesText.decode(n))
            }
        },
    )
}

/** The coins of a network in the text of a [WalletBookText]. */
private object HoldingsText {
    fun encode(last: LastRead): JSONObject =
        JSONObject().put("at", last.at).put("holdings", encode(last.holdings)).put("used", used(last.used))
            .put("stakes", StakesText.encode(last.stakes))

    fun last(json: JSONObject, network: Network) =
        decode(json.getJSONArray("holdings"), network)
            .let { LastRead(json.getLong("at"), it, used(json), StakesText.decode(json)) }

    /** An account's addresses, written only when there are any. */
    fun used(addresses: List<String>): JSONArray? = addresses.takeIf { it.isNotEmpty() }?.let { JSONArray(it) }

    fun used(json: JSONObject): List<String> {
        val array = json.optJSONArray("used") ?: return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }

    fun encode(holdings: List<Holding>) = JSONArray(
        holdings.map { h ->
            JSONObject().put("ticker", h.coin.ticker).put("priceId", h.coin.priceId).put("decimals", h.coin.decimals)
                .put("amount", h.amount.toPlainString()).put("contract", h.contract)
        },
    )

    /** The holdings of [network] in [array]; a token written without its contract gets it by its ticker. */
    fun decode(array: JSONArray, network: Network) = array.objects().map { json ->
        val ticker = json.getString("ticker")
        Holding(
            Coin(ticker, json.getString("priceId"), json.getInt("decimals")),
            BigDecimal(json.getString("amount")),
            if (json.has("contract")) json.getString("contract") else Tokens.contract(network, ticker),
        )
    }
}

/**
 * What was staked on a network in the text of a [WalletBookText]: `{"over","failure","at","parts":[{"amount","kind",
 * "place","until","reward"}…]}`, where what is not known is left out.
 */
private object StakesText {
    fun encode(stakes: StakeReading?): JSONObject? = stakes?.let {
        JSONObject().put("over", it.over).put("failure", it.failure).put("at", it.at)
            .put("parts", JSONArray(it.parts.map(::part)))
    }

    /** The stakes written in [network]; null for none. A kind this version does not know is taken as at work. */
    fun decode(network: JSONObject): StakeReading? = network.optJSONObject("stakes")?.let { json ->
        StakeReading(
            json.getJSONArray("parts").objects().map(::part),
            json.getBoolean("over"),
            if (json.has("failure")) json.getString("failure") else null,
            json.getLong("at"),
        )
    }

    private fun part(part: StakedPart) = JSONObject().put("amount", part.amount.toPlainString())
        .put("kind", part.kind.name).put("place", part.place).put("until", part.until)
        .put("reward", part.reward?.toPlainString())

    private fun part(json: JSONObject) = StakedPart(
        BigDecimal(json.getString("amount")),
        EarnKind.entries.firstOrNull { it.name == json.getString("kind") } ?: EarnKind.STAKING,
        if (json.has("place")) json.getString("place") else null,
        if (json.has("until")) json.getLong("until") else null,
        if (json.has("reward")) BigDecimal(json.getString("reward")) else null,
    )
}
