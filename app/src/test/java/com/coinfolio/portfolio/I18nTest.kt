package com.coinfolio.portfolio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
        for (file in dir.listFiles()!!.filter { it.name.endsWith(".java") || it.name.endsWith(".kt") }) {
            if (file.name.startsWith("I18n")) continue
            for (line in file.readLines()) {
                val code = line.trim()
                if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*") || "Log." in code || "ru-only" in code) continue
                for (m in literal.findAll(line)) {
                    val raw = m.groupValues[1]
                    if (!raw.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }) continue
                    if (file.name.endsWith(".kt") && Regex("\\$[{a-zA-Z]").containsMatchIn(raw)) continue  // Kotlin template: chosen with t()
                    // The Russian half of I18n.t("…", "…") / t("…", "…") needs no dictionary entry.
                    val before = line.substring(0, m.range.first)
                    if (Regex("(?:I18n\\.)?t\\($").containsMatchIn(before) && line.substring(m.range.last + 1).trimStart().startsWith(",")) continue
                    val text = raw.replace("\\n", "\n").replace("\\\"", "\"").replace("\\u2212", "\u2212").replace("\\\\", "\\")
                    if (I18nDictionary.EN[text] == null) missing += "${file.name}: $raw"
                }
            }
        }
        assertTrue("Missing English for:\n" + missing.joinToString("\n"), missing.isEmpty())
    }
}
