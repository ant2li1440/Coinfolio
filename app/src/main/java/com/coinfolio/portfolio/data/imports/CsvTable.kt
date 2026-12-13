package com.coinfolio.portfolio.data.imports

/**
 * A table read from CSV text as exchanges and spreadsheets write it (RFC 4180): fields split by [separator]; a field
 * in double quotes may hold the separator, line breaks and doubled quotes. Fields are kept as written, an unquoted one
 * without the spaces around it; lines with nothing in them are skipped. Nothing here knows what the columns mean.
 */
class CsvTable(val separator: Char, val rows: List<List<String>>) {
    /** Why a text could not be read as a table. */
    enum class Problem { TOO_LARGE, TOO_MANY_ROWS, OPEN_QUOTE }

    /** The text could not be read as a table: [problem], at [line] (from 1; 0 when it is about the whole text). */
    class Malformed(val problem: Problem, val line: Int) : Exception("$problem at line $line")

    companion object {
        /** About 10 MB of text; a larger file is refused before it is read. */
        const val MAX_CHARS = 10_000_000

        /** Rows kept at most; a file with more is refused rather than cut short. */
        const val MAX_ROWS = 100_000

        /** The lines that choose the separator: enough to pass a few lines written before the header. */
        private const val SAMPLE_ROWS = 20

        private val SEPARATORS = listOf(',', ';', '\t')

        /** [text] as a table, with its separator found by [separatorOf]; a byte order mark before it is dropped. */
        @JvmStatic
        @Throws(Malformed::class)
        fun parse(text: String): CsvTable {
            if (text.length > MAX_CHARS) throw Malformed(Problem.TOO_LARGE, 0)
            val body = text.removePrefix("\uFEFF")
            val separator = separatorOf(body)
            return CsvTable(separator, Reader(body, separator, Rows(MAX_ROWS, sample = false)).read())
        }

        /**
         * The separator of [text]: of comma, semicolon and tab, the one that splits the most of its first lines into
         * the same number of fields (more than one), and of two alike the one that makes more fields; comma when none
         * does. So a semicolon file whose numbers are written with a decimal comma is still read by its semicolons.
         */
        @JvmStatic
        fun separatorOf(text: String): Char = SEPARATORS
            .mapNotNull { separator -> widthOf(text, separator)?.let { separator to it } }
            .maxWithOrNull(compareBy({ it.second.first }, { it.second.second }))
            ?.first ?: ','

        /**
         * How the first lines of [text] split by [separator]: how many of them have the same number of fields (more
         * than one), and that number; of two alike, the larger. Null when no line splits or the lines cannot be read.
         */
        private fun widthOf(text: String, separator: Char): Pair<Int, Int>? {
            val sample = try {
                Reader(text, separator, Rows(SAMPLE_ROWS, sample = true)).read()
            } catch (ignored: Malformed) {
                emptyList()
            }
            return sample.groupingBy { it.size }.eachCount()
                .filterKeys { it > 1 }
                .map { (fields, lines) -> lines to fields }
                .maxWithOrNull(compareBy({ it.first }, { it.second }))
        }
    }

    /** Reads [text] into [rows], one character at a time, splitting fields by [separator]. */
    private class Reader(private val text: String, private val separator: Char, private val rows: Rows) {
        private val field = StringBuilder()
        private var row = ArrayList<String>()
        private var quoted = false
        private var wasQuoted = false
        private var line = 1
        private var quoteLine = 0
        private var at = 0

        fun read(): List<List<String>> {
            var done = false
            while (at < text.length && !done) {
                val c = text[at]
                if (quoted) inQuotes(c) else done = outside(c)
                at++
            }
            if (quoted) throw Malformed(Problem.OPEN_QUOTE, quoteLine)
            // A last line without a line break; nothing after the last break makes an empty row, not kept.
            if (!done) endRow()
            return rows.kept
        }

        private fun inQuotes(c: Char) {
            when {
                c == '"' && next() == '"' -> {
                    field.append('"')
                    at++
                }
                c == '"' -> quoted = false
                else -> {
                    if (c == '\n' || c == '\r' && next() != '\n') line++
                    field.append(c)
                }
            }
        }

        /** Takes [c], read outside quotes; true when [rows] has all it needs. */
        private fun outside(c: Char): Boolean {
            var done = false
            when {
                c == '"' && !wasQuoted && field.isBlank() -> {
                    quoted = true
                    wasQuoted = true
                    quoteLine = line
                    field.setLength(0)
                }
                c == separator -> endField()
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && next() == '\n') at++
                    done = endRow()
                    line++
                }
                // After a closing quote only the spaces before the separator are dropped.
                wasQuoted && c.isWhitespace() -> Unit
                else -> field.append(c)
            }
            return done
        }

        private fun next(): Char? = text.getOrNull(at + 1)

        private fun endField() {
            row.add(if (wasQuoted) field.toString() else field.toString().trim())
            field.setLength(0)
            wasQuoted = false
        }

        private fun endRow(): Boolean {
            endField()
            val done = rows.add(row, line)
            row = ArrayList()
            return done
        }
    }

    /** The rows read, at most [limit]: a [sample] stops there, a whole table with more is refused. */
    private class Rows(private val limit: Int, private val sample: Boolean) {
        val kept = ArrayList<List<String>>()

        /** Keeps [row], which ends at [line], unless nothing is in it; true when a sample has all it needs. */
        fun add(row: List<String>, line: Int): Boolean {
            if (row.any { it.isNotEmpty() }) {
                if (kept.size == limit) throw Malformed(Problem.TOO_MANY_ROWS, line)
                kept.add(row)
            }
            return sample && kept.size == limit
        }
    }
}
