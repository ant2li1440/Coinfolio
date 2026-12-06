package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.XlsxExport
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile
import org.junit.Assert.assertTrue
import org.junit.Test

class XlsxExportTest {
    @Test fun writesAWorkbookWithSheetsDatesAndNumbers() {
        val file = File(System.getProperty("java.io.tmpdir"), "coinfolio-test.xlsx")
        file.outputStream().use { out ->
            XlsxExport.write(out, listOf(
                XlsxExport.Sheet("Покупки", listOf("Дата", "Монета", "Количество", "Вложено, USD"),
                    listOf(listOf(LocalDate.of(2026, 1, 10), "Bitcoin <BTC> & co", 0.25, XlsxExport.Money(10100.0)),
                        listOf(LocalDate.of(2026, 2, 1), "Ethereum", 1e-8, null))),
                XlsxExport.Sheet("Позиции: [все]", listOf("Монета"), listOf(listOf("SOL")))))
        }
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            assertTrue(names.containsAll(listOf("[Content_Types].xml", "xl/workbook.xml", "xl/styles.xml",
                "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml")))
            val sheet = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).readBytes()
                .toString(Charsets.UTF_8)
            assertTrue(sheet, sheet.contains("<v>46032</v>")) // 2026-01-10 as an Excel date serial
            assertTrue(sheet, sheet.contains("Bitcoin &lt;BTC&gt; &amp; co"))
            assertTrue(sheet, sheet.contains("<v>0.00000001</v>")) // no scientific notation
            assertTrue(sheet, sheet.contains("<v>10100.0</v>"))
            val book = zip.getInputStream(zip.getEntry("xl/workbook.xml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(book, book.contains("name=\"Позиции   все \""))
        }
        System.setProperty("coinfolio.xlsx", file.absolutePath)
    }
}
