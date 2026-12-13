package com.coinfolio.portfolio.data.imports

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * The columns the user said trades files hold, kept for the next file whose row of names reads the same: an exchange
 * names the columns of its exports the same way each time. Names are compared trimmed and in lower case. Only what the
 * app would not guess by itself ([Columns.guess]) is kept, so a file the app reads right needs nothing kept; a file
 * naming no columns ([Columns.NONE]) is not kept. At most [KEPT] files are kept, the one last imported first.
 *
 * Kept as text in [store], a line for each file: its names, the column of each role and what every row holds, each
 * part escaped as in a URL. A line that cannot be read is passed over.
 */
class ColumnMemory(private val store: Store) {
    /** Where the text is kept between imports. */
    interface Store {
        fun read(): String?

        fun write(text: String)
    }

    /** What is kept for a file: the column of each role, and what every row holds for the roles in none. */
    private data class Kept(val roles: Map<Role, Int>, val fixed: Map<Role, String>)

    /**
     * The columns kept for a file named as [table] is: of its first rows, the first whose names are kept, with the
     * columns kept for them; null when none is.
     */
    fun recall(table: CsvTable): Columns? {
        val known = kept()
        if (known.isEmpty()) return null
        return table.rows.take(Columns.SEARCHED_ROWS).withIndex().firstNotNullOfOrNull { (row, names) ->
            known[keyOf(names)]?.let { Columns(row, it.roles, it.fixed) }
        }
    }

    /**
     * Keeps [columns], with which [table] was imported, for the next file named the same, the last imported; forgets
     * what was kept for those names when [columns] are the app's own guess.
     */
    fun keep(table: CsvTable, columns: Columns) {
        if (columns.header == Columns.NONE) return
        val key = keyOf(columns.names(table))
        val others = kept() - key
        val guessed = Columns.guess(table) == columns
        val all = if (guessed) others else mapOf(key to Kept(columns.roles, columns.fixed)) + others
        store.write(all.entries.take(KEPT).joinToString("\n") { (names, what) -> lineOf(names, what) })
    }

    /** What [store] keeps, in its order; lines that cannot be read are passed over. */
    private fun kept(): Map<String, Kept> {
        val known = LinkedHashMap<String, Kept>()
        store.read().orEmpty().lines().mapNotNull(::entryOf).forEach { (names, what) -> known.putIfAbsent(names, what) }
        return known
    }

    private companion object {
        /** How many files' columns are kept at most. */
        const val KEPT = 20

        const val PARTS = 3
        const val PART = "\t"
        const val PAIR = ","
        const val ROLE = "="

        /** Between the names of a row in its key: a character no file's cell is kept with. */
        const val NAME = "\u0000"

        fun keyOf(names: List<String>): String = names.joinToString(NAME) { it.trim().lowercase(Locale.ROOT) }

        fun lineOf(names: String, what: Kept): String = listOf(
            encoded(names),
            what.roles.entries.joinToString(PAIR) { (role, column) -> "${role.name}$ROLE$column" },
            what.fixed.entries.joinToString(PAIR) { (role, value) -> "${role.name}$ROLE${encoded(value)}" },
        ).joinToString(PART)

        /** The names and what is kept for them on [line]; null when it cannot be read. */
        fun entryOf(line: String): Pair<String, Kept>? {
            val parts = line.split(PART).takeIf { it.size == PARTS } ?: return null
            val names = decoded(parts[0])
            val roles = pairsOf(parts[1]) { it.toIntOrNull()?.takeIf { column -> column >= 0 } }
            val fixed = pairsOf(parts[2]) { decoded(it) }
            return if (names != null && roles != null && fixed != null) names to Kept(roles, fixed) else null
        }

        /** The roles and values of [text] ("TIME=0,PAIR=1"), each value read by [value]; null when one cannot be. */
        fun <T : Any> pairsOf(text: String, value: (String) -> T?): Map<Role, T>? {
            val parts = text.split(PAIR).filter { it.isNotEmpty() }
            val pairs = parts.mapNotNull { pair ->
                val role = ROLES[pair.substringBefore(ROLE)]
                val read = if (ROLE in pair) value(pair.substringAfter(ROLE)) else null
                if (role != null && read != null) role to read else null
            }
            return pairs.toMap().takeIf { pairs.size == parts.size }
        }

        val ROLES: Map<String, Role> = Role.values().associateBy { it.name }

        fun encoded(text: String): String = URLEncoder.encode(text, Charsets.UTF_8.name())

        /** What [encoded] wrote: letters, digits, the marks it keeps and %-escapes. */
        val ENCODED = Regex("([A-Za-z0-9.*_+-]|%[0-9A-Fa-f]{2})*")

        /** [text] as it was before [encoded]; null when [encoded] would not have written it. */
        fun decoded(text: String): String? =
            if (ENCODED.matches(text)) URLDecoder.decode(text, Charsets.UTF_8.name()) else null
    }
}
