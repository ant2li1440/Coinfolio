package com.coinfolio.portfolio

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nTest {
    @After fun russian() { I18n.use(false) }

    @Test fun russianIsTheSource() {
        I18n.use(false)
        assertEquals("Аналитика", I18n.tr("Аналитика"))
        assertEquals("$12\u202F835,50", Formats.money(12835.5))
    }

    @Test fun englishTranslatesWholeTextsAndAssembledOnes() {
        I18n.use(true)
        assertEquals("Analytics", I18n.tr("Аналитика"))
        assertEquals("Daily summary at 09:00", I18n.tr("Ежедневная сводка в 09:00"))
        assertEquals("Profit / loss, $", I18n.tr("Прибыль / убыток, $"))
        assertEquals("$12,835.50", Formats.money(12835.5))
        assertEquals("+4.23%", Formats.signedPercent(4.23))
        assertEquals("1,234.5", Formats.quantity(1234.5))
    }

    @Test fun aWholeTextEntryMatchesItsFragments() {
        I18n.use(true)
        val first = "Подключение только для чтения: Coinfolio видит балансы, но не может торговать, переводить или " +
            "выводить средства. "
        val second = "Ключи хранятся зашифрованными только на этом телефоне — не в облаке и не в резервной копии."
        assertEquals(I18n.tr(first) + I18n.tr(second), I18n.tr(first + second))
        assertEquals("Read-only connection: Coinfolio sees balances but cannot trade, transfer or withdraw funds. " +
            "Keys are stored encrypted only on this phone — not in the cloud and not in backups.",
            I18n.tr(first + second))
    }

    @Test fun userDataIsNotTranslatedWordByWord() {
        I18n.use(true)
        assertEquals("Вклад в банке", I18n.tr("Вклад в банке"))
        assertEquals("вывод на Ledger", I18n.tr("вывод на Ledger"))
    }

    @Test fun analysisIsWrittenInEnglish() {
        I18n.use(true)
        val r = Insights.analyze(Insights.Facts(listOf(Insights.Coin("solana", "SOL", 7000.0, 5000.0, 2000.0),
            Insights.Coin("bitcoin", "BTC", 3000.0, 3500.0, -500.0)), 10000.0, 8500.0, 1500.0))
        val text = r.paragraphs.joinToString(" ") { it.title + " " + it.text }
        assertTrue(text, text.none { it in 'а'..'я' || it in 'А'..'Я' })
        assertEquals("aggressive", r.level)
    }

    /** Every Russian text in the code has an English version (or is chosen with I18n.t). */
    @Test fun everyInterfaceTextHasATranslation() {
        val dir = File("src/main/java/com/coinfolio/portfolio")
        val literal = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")
        val missing = sortedSetOf<String>()
        // Subpackages too (data, ui, …): their texts reach the screen the same way.
        val sources = dir.walkTopDown().filter { it.isFile && (it.name.endsWith(".java") || it.name.endsWith(".kt")) }
        for (file in sources.sortedBy { it.path }) {
            if (file.name.startsWith("I18n")) continue
            var previous = ""
            for (line in joinedLines(file.readLines())) {
                val above = previous
                previous = line
                val code = line.trim()
                val comment = code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")
                if (comment || "Log." in code || "ru-only" in code) continue
                val found = literal.findAll(line).toList()
                var i = 0
                while (i < found.size) {
                    // "…" + "…" is one text at run time: a run of literals joined only by + is checked together.
                    var end = i
                    while (end + 1 < found.size &&
                        line.substring(found[end].range.last + 1, found[end + 1].range.first).trim() == "+") end++
                    val run = found.subList(i, end + 1)
                    i = end + 1
                    val pieces = run.map { it.groupValues[1] }
                    if (pieces.none(::hasCyrillic)) continue
                    // The Russian half of I18n.t("…", "…") / t("…", "…") needs no dictionary entry; the call
                    // may open on the line above.
                    val before = line.substring(0, run.first().range.first)
                    val after = line.substring(run.last().range.last + 1)
                    val opens = Regex("(?<![\\w.])(?:I18n\\.)?t\\($")
                    val russianHalf = opens.containsMatchIn(before) ||
                        before.isBlank() && opens.containsMatchIn(above.trimEnd())
                    if (russianHalf && after.trimStart().startsWith(",")) continue
                    // Kotlin template: chosen with t()
                    fun template(raw: String) = file.name.endsWith(".kt") && Regex("\\$[{a-zA-Z]").containsMatchIn(raw)
                    // At run time the whole text is looked up first, then the known fragments inside it.
                    val whole = I18nDictionary.EN[unescape(pieces.joinToString(""))]
                    if (pieces.none(::template) && whole != null) continue
                    // A long text wrapped across lines is translated by the dictionary's sentences, as on screen.
                    if (pieces.none(::template) && !hasCyrillic(english(unescape(pieces.joinToString(""))))) continue
                    for (raw in pieces) {
                        if (!hasCyrillic(raw) || template(raw)) continue
                        if (I18nDictionary.EN[unescape(raw)] == null) missing += "${file.name}: $raw"
                    }
                }
            }
        }
        assertTrue("Missing English for:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    private fun english(text: String): String {
        I18n.use(true)
        return I18n.tr(text).orEmpty().also { I18n.use(false) }
    }

    private fun hasCyrillic(raw: String) = raw.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    private fun unescape(raw: String) =
        raw.replace("\\n", "\n").replace("\\\"", "\"").replace("\\u2212", "\u2212").replace("\\\\", "\\")

    /** A literal continued on the next line ("…" / + "…" in Java, "…" + / "…" in Kotlin) joins that line. */
    private fun joinedLines(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        for (line in lines) {
            val last = out.lastOrNull()?.trimEnd()
            val next = line.trimStart()
            val joins = last != null && !last.trimStart().startsWith("//") &&
                (last.endsWith("\"") && next.startsWith("+ \"") || last.endsWith("\" +") && next.startsWith("\""))
            if (joins) out[out.size - 1] = last + " " + next else out += line
        }
        return out
    }
}
