package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.*
import com.coinfolio.portfolio.domain.*

import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A minimal Office Open XML workbook (.xlsx) without a library: inline strings, numbers,
 * real dates, a bold header row and frozen first row. Opens in Excel, Google Sheets, Numbers.
 */
object XlsxExport {
    /** A cell: String, Number, LocalDate or null. */
    class Sheet(val name: String, val header: List<String>, val rows: List<List<Any?>>, val widths: List<Int> = emptyList())

    private const val HEADER = 1
    private const val DATE = 2
    private const val MONEY = 3

    @JvmStatic fun write(out: OutputStream, sheets: List<Sheet>) {
        ZipOutputStream(out).use { zip ->
            fun put(path: String, text: String) { zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } + "</Types>")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                sheets.mapIndexed { i, s -> """<sheet name="${esc(sheetName(s.name))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
                """<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="dd.mm.yyyy"/></numFmts><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""")
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheet(s)) }
        }
    }

    private fun sheet(s: Sheet): String {
        val b = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        if (s.widths.isNotEmpty()) {
            b.append("<cols>")
            s.widths.forEachIndexed { i, w -> b.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
            b.append("</cols>")
        }
        b.append("<sheetData>")
        row(b, 1, s.header, true)
        s.rows.forEachIndexed { i, r -> row(b, i + 2, r, false) }
        b.append("</sheetData></worksheet>")
        return b.toString()
    }

    private fun row(b: StringBuilder, n: Int, cells: List<Any?>, header: Boolean) {
        b.append("<row r=\"$n\">")
        cells.forEachIndexed { i, v ->
            val ref = column(i) + n
            when {
                v == null -> {}
                header || v is String -> b.append("<c r=\"$ref\" t=\"inlineStr\"").append(if (header) " s=\"$HEADER\"" else "")
                    .append("><is><t xml:space=\"preserve\">").append(esc(v.toString())).append("</t></is></c>")
                v is LocalDate -> b.append("<c r=\"$ref\" s=\"$DATE\"><v>${v.toEpochDay() + 25569}</v></c>")
                v is Money -> if (v.amount.isFinite()) b.append("<c r=\"$ref\" s=\"$MONEY\"><v>${v.amount}</v></c>")
                v is Number -> if (v.toDouble().isFinite()) b.append("<c r=\"$ref\"><v>${v.toDouble().toBigDecimal().stripTrailingZeros().toPlainString()}</v></c>")
            }
        }
        b.append("</row>")
    }

    /** An amount shown with two decimals and grouping. */
    class Money(val amount: Double)

    private fun column(i: Int): String { var n = i + 1; val s = StringBuilder(); while (n > 0) { val m = (n - 1) % 26; s.insert(0, ('A' + m)); n = (n - 1) / 26 }; return s.toString() }
    private fun sheetName(name: String) = name.replace(Regex("[\\\\/?*\\[\\]:]"), " ").take(31)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it >= ' ' }
}
