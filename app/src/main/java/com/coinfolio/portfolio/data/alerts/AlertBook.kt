package com.coinfolio.portfolio.data.alerts

/**
 * The alerts set on this phone. Kept only on this phone, as one text in [store] (never in the cloud), and checked on
 * it; see [AlertRules] for when an alert fires.
 */
class AlertBook(private val store: Store) {
    /** Where the book's text is kept. */
    interface Store {
        fun read(): String?

        fun write(text: String)
    }

    /** What an alert to be set says (see [PriceAlert]); the currency of an alert in percent is not used. */
    data class Draft(
        val kind: AlertKind,
        val coin: String?,
        val threshold: Double,
        val currency: String,
        val symbol: String = "",
    )

    /** What came of asking to set an alert. */
    sealed interface Add {
        /** Set, as [alert]. */
        data class Added(val alert: PriceAlert) : Add

        /**
         * Not set: a coin alert without a coin id, a ticker longer than [MAX_SYMBOL] characters, a price in something
         * that is not a currency code, or a threshold
         * that is not a positive number: a price above [MAX_PRICE], a move above [MAX_MOVE] percent, a drawdown of
         * 100 percent or more.
         */
        data object Invalid : Add

        /** Not set: [MAX_ALERTS] alerts are set already. */
        data object TooMany : Add
    }

    private var loaded: List<PriceAlert>? = null

    private val book: List<PriceAlert>
        get() = loaded ?: AlertBookText.decode(store.read()).also { loaded = it }

    /** The alerts, in the order they were set. */
    @Synchronized fun alerts(): List<PriceAlert> = book

    /**
     * Sets the alert [draft] at [now]. A drawdown alert is measured from the portfolio's [value] then (in USD) with
     * the coins it [held] then, if they are known, or else from its value at the first check.
     */
    @Synchronized fun add(draft: Draft, now: Long, value: Double?, held: Map<String, Double>? = null): Add = when {
        !valid(draft) -> Add.Invalid
        book.size >= MAX_ALERTS -> Add.TooMany
        else -> {
            val id = ((book.maxOfOrNull { it.id.toLongOrNull() ?: 0L } ?: 0L) + 1).toString()
            val drawdown = draft.kind == AlertKind.DRAWDOWN
            val peak = if (drawdown) value?.takeIf { it.isFinite() && it > 0 } else null
            val alert = PriceAlert(
                id = id,
                kind = draft.kind,
                coin = if (drawdown) null else draft.coin,
                threshold = draft.threshold,
                currency = if (draft.kind.priced) draft.currency else USD,
                createdAt = now,
                peak = peak,
                symbol = if (drawdown) "" else draft.symbol.trim(),
                held = held?.takeIf { peak != null },
            )
            save(book + alert)
            Add.Added(alert)
        }
    }

    /** Removes the alert [id]. */
    @Synchronized fun remove(id: String) {
        if (book.any { it.id == id }) save(book.filterNot { it.id == id })
    }

    /**
     * Checks every alert against [market] at [now] and keeps what changed (the peaks, when each fired); the checks, in
     * the order of the alerts.
     */
    @Synchronized fun check(market: AlertMarket, now: Long): List<AlertCheck> {
        val checks = book.map { AlertRules.check(it, market, now) }
        val after = checks.map { it.alert }
        if (after != book) save(after)
        return checks
    }

    /** Removes every alert: another account signs in on this phone. */
    @Synchronized fun forgetAll() {
        if (book.isNotEmpty()) save(emptyList())
    }

    private fun save(changed: List<PriceAlert>) {
        store.write(AlertBookText.encode(changed))
        loaded = changed
    }

    companion object {
        /** The most alerts set at once. */
        const val MAX_ALERTS = 50

        /** The highest price an alert can wait for, as for a purchase. */
        const val MAX_PRICE = 1_000_000_000_000_000.0

        /** The largest move over 24 hours an alert can wait for, in percent. */
        const val MAX_MOVE = 1000.0

        /** The longest ticker of a coin, as for a coin's own record. */
        const val MAX_SYMBOL = 24

        /** The currency of alerts in percent and of a drawdown's peak. */
        const val USD = "USD"

        private const val ALL = 100.0
        private val COIN = Regex("^[a-z0-9][a-z0-9._-]{0,127}$")
        private val CURRENCY = Regex("^[A-Z]{3}$")

        private fun valid(draft: Draft): Boolean {
            val t = draft.threshold
            val limit = when (draft.kind) {
                AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW -> t <= MAX_PRICE && CURRENCY.matches(draft.currency)
                AlertKind.DAY_MOVE -> t <= MAX_MOVE
                AlertKind.DRAWDOWN -> t < ALL
            }
            val coin = !draft.kind.aboutCoin || draft.coin?.let { COIN.matches(it) } == true
            return limit && coin && t > 0 && draft.symbol.trim().length <= MAX_SYMBOL
        }
    }
}
