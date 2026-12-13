package com.coinfolio.portfolio.data.imports

import java.util.Locale

/** What a column of a trades file holds. */
enum class Role {
    /** When the trade was made. */
    TIME,

    /** The market, both its tickers in one cell: BTCUSDT, BTC-USDT. */
    PAIR,

    /** The coin bought or sold, when the file has it in a column of its own. */
    BASE,

    /** What the coin was paid for in, when the file has it in a column of its own. */
    QUOTE,

    /** Bought or sold. */
    SIDE,

    /** How many coins. */
    QUANTITY,

    /** What one coin cost, in the quote. */
    PRICE,

    /** What the coins came to, in the quote, before the fee. */
    TOTAL,

    /** The fee. */
    FEE,

    /** What the fee was paid in. */
    FEE_ASSET,

    /** The exchange's own number of the trade. */
    ID,
}

/**
 * Which column of a trades file holds what: the file names its columns in row [header] of its table, or names none
 * ([NONE]: every row is a trade's), and each role of [roles] is in one column, each column holding one role at most.
 * A role no column holds may be [fixed]: the user said what it is in every row (every trade a purchase, every price
 * in dollars).
 */
data class Columns(val header: Int, val roles: Map<Role, Int>, val fixed: Map<Role, String> = emptyMap()) {
    /** The column of [role]; null when none holds it. */
    fun of(role: Role): Int? = roles[role]

    /**
     * What rows still need to become trades, in the order of [Role]: the time, the market (a pair, or both its
     * tickers), the side, the quantity, and a price or a total (missing, it is asked for as a price). A role is there
     * when a column holds it or it is [fixed]. Empty when nothing is missing.
     */
    fun missing(): List<Role> {
        val needed = mutableListOf<Role>()
        for (role in listOf(Role.TIME, Role.SIDE, Role.QUANTITY)) if (!has(role)) needed += role
        val base = has(Role.BASE)
        val quote = has(Role.QUOTE)
        val market = when {
            has(Role.PAIR) || base && quote -> null
            base -> Role.QUOTE
            quote -> Role.BASE
            else -> Role.PAIR
        }
        if (market != null) needed += market
        if (!has(Role.PRICE) && !has(Role.TOTAL)) needed += Role.PRICE
        return needed.sortedBy { it.ordinal }
    }

    private fun has(role: Role): Boolean = role in roles || role in fixed

    /**
     * These columns with [role] in [column], or in none when [column] is null; a role that was there leaves, [role] is
     * no longer fixed, and the market leaves the way it was given before ([replacedBy]).
     */
    fun with(role: Role, column: Int?): Columns {
        val gone = replacedBy(role)
        val kept = roles.filter { (other, at) -> other !in gone && at != column }
        return Columns(header, if (column == null) kept else kept + (role to column), fixed - gone)
    }

    /** These columns with [role] [value] in every row, in no column; the market as in [with]. */
    fun fixing(role: Role, value: String): Columns {
        val gone = replacedBy(role)
        return Columns(header, roles - gone, fixed - gone + (role to value))
    }

    /** [role] and what it takes the place of: a pair, the coin and its quote; the coin or its quote, a pair. */
    private fun replacedBy(role: Role): Set<Role> = when (role) {
        Role.PAIR -> setOf(Role.PAIR, Role.BASE, Role.QUOTE)
        Role.BASE, Role.QUOTE -> setOf(role, Role.PAIR)
        else -> setOf(role)
    }

    /** The names [table] gives its columns in row [header]; none when it names none. */
    fun names(table: CsvTable): List<String> = table.rows.getOrNull(header).orEmpty()

    /** The columns of [table], left to right: those named in row [header], or, when it names none, its widest row's. */
    fun all(table: CsvTable): List<Int> {
        val count = if (header == NONE) table.rows.maxOfOrNull { it.size } ?: 0 else table.rows[header].size
        return (0 until count).toList()
    }

    /** The columns of [table] that hold no role, left to right, of [all]. */
    fun free(table: CsvTable): List<Int> = all(table).filter { it !in roles.values }

    /** The first value [column] of [table] holds below the names, trimmed; null when it holds none. */
    fun sample(table: CsvTable, column: Int): String? = table.rows.drop(header + 1)
        .firstNotNullOfOrNull { cells -> cells.getOrNull(column)?.trim()?.takeIf { it.isNotEmpty() } }

    companion object {
        /** The [header] of a file that names none of its columns. */
        const val NONE = -1

        /** The columns of a file that names none of them, before the user says what any holds. */
        val UNNAMED = Columns(NONE, emptyMap())

        /** The columns [table] names in its row [row], with the roles the names known here say. */
        fun namedIn(table: CsvTable, row: Int): Columns = Columns(row, rolesOf(table.rows[row]))

        /** How many rows from the top may come before the names of the columns: titles, dates of the export. */
        private const val SEARCHED_ROWS = 20

        /** A row is the names of the columns when at least this many of its cells are names known here. */
        private const val KNOWN_NAMES = 2

        /**
         * The names of the columns in [table] and the role each says: of its first rows, the one with the most names
         * known here (the first of those with as many). Null when no row has two known names.
         *
         * Names are compared in lower case, with only their letters and digits: "Date (UTC)" is "dateutc". When two
         * columns say one role, the name earlier in its list below wins (a subtotal before a total, as the fee is
         * counted apart), then the column further left. A name starting with "date" or "time" is a time when no
         * column is named exactly so.
         */
        fun guess(table: CsvTable): Columns? = table.rows.take(SEARCHED_ROWS)
            .mapIndexed { index, names -> Columns(index, rolesOf(names)) }
            .maxByOrNull { it.roles.size }
            ?.takeIf { it.roles.size >= KNOWN_NAMES }

        private fun rolesOf(names: List<String>): Map<Role, Int> = names
            .mapIndexedNotNull { column, name -> rankOf(name)?.let { (role, rank) -> Triple(role, rank, column) } }
            .groupBy { it.first }
            .mapValues { (_, columns) -> columns.minWith(compareBy({ it.second }, { it.third })).third }

        /** The role [name] says and how well: 0 best. Null when it says none. */
        private fun rankOf(name: String): Pair<Role, Int>? {
            val key = name.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
            val exact = NAMES.entries.firstNotNullOfOrNull { (role, names) ->
                names.indexOf(key).takeIf { it >= 0 }?.let { role to it }
            }
            return exact ?: TIME_STARTS.firstOrNull { key.startsWith(it) }?.let { Role.TIME to Int.MAX_VALUE }
        }

        private val TIME_STARTS = listOf("date", "time", "дата", "время")

        /** Names of columns as files of exchanges and spreadsheets write them, the most telling first. */
        private val NAMES: Map<Role, List<String>> = mapOf(
            Role.TIME to listOf(
                "date", "time", "datetime", "timestamp", "createdat", "created", "tradetime", "filltime",
                "executedat", "дата", "время", "датаивремя", "датавремя",
            ),
            Role.PAIR to listOf(
                "pair", "symbol", "market", "instrument", "instrumentid", "instid", "product", "productid",
                "tradingpair", "пара", "торговаяпара", "инструмент", "рынок",
            ),
            Role.BASE to listOf("base", "baseasset", "basecurrency", "basecoin", "asset", "coin", "монета", "актив"),
            Role.QUOTE to listOf(
                "quote", "quoteasset", "quotecurrency", "quotecoin", "pricecurrency", "spotpricecurrency",
                "валютакотировки", "валютацены",
            ),
            Role.SIDE to listOf(
                "side", "type", "direction", "buysell", "tradetype", "transactiontype", "сторона", "тип",
                "направление", "операция", "покупкапродажа",
            ),
            Role.QUANTITY to listOf(
                "quantity", "qty", "amount", "size", "executed", "filled", "filledqty", "filledquantity", "volume",
                "vol", "количество", "объём", "объем",
            ),
            Role.PRICE to listOf(
                "price", "avgprice", "averageprice", "fillprice", "executionprice", "priceattransaction",
                "spotpriceattransaction", "цена", "ценаисполнения",
            ),
            Role.TOTAL to listOf(
                "subtotal", "total", "value", "cost", "proceeds", "quoteamount", "notional", "turnover", "sum",
                "сумма", "итого", "стоимость", "оборот",
            ),
            Role.FEE to listOf("fee", "fees", "commission", "tradingfee", "feeamount", "комиссия"),
            Role.FEE_ASSET to listOf(
                "feeasset", "feecoin", "feecurrency", "feeccy", "commissionasset", "валютакомиссии",
                "монетакомиссии",
            ),
            Role.ID to listOf("tradeid", "id", "txid", "transactionid", "fillid", "dealid", "номерсделки", "idсделки"),
        )
    }
}
