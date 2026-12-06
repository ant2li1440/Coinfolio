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
    class Sheet(
        val name: String,
        val header: List<String>,
        val rows: List<List<Any?>>,
        val widths: List<Int> = emptyList(),
    )

    private const val HEADER = 1
    private const val DATE = 2
    private const val MONEY = 3

    private const val XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
"""
    private const val OPENXML = "http://schemas.openxmlformats.org"
    private const val SHEET_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    private const val RELATIONSHIP = "$OPENXML/officeDocument/2006/relationships"
    private const val MAIN = "$OPENXML/spreadsheetml/2006/main"

    private const val CONTENT_TYPES = XML +
        """<Types xmlns="$OPENXML/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        """<Override PartName="/xl/workbook.xml" ContentType="$SHEET_TYPE.sheet.main+xml"/>""" +
        """<Override PartName="/xl/styles.xml" ContentType="$SHEET_TYPE.styles+xml"/>"""

    private const val ROOT_RELS = XML +
        """<Relationships xmlns="$OPENXML/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="$RELATIONSHIP/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    /** Regular font, bold header font; formats: plain, bold, date dd.mm.yyyy, number #,##0.00. */
    private const val STYLES = XML +
        """<styleSheet xmlns="$MAIN">""" +
        """<numFmts count="1"><numFmt numFmtId="164" formatCode="dd.mm.yyyy"/></numFmts>""" +
        """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font>""" +
        """<font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
        """<fills count="2"><fill><patternFill patternType="none"/></fill>""" +
        """<fill><patternFill patternType="gray125"/></fill></fills>""" +
        """<borders count="1"><border/></borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
        """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>""" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""

    /** The first row stays in place while scrolling. */
    private const val SHEET_START = XML +
        """<worksheet xmlns="$MAIN"><sheetViews><sheetView workbookViewId="0">""" +
        """<pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>"""

    @JvmStatic fun write(out: OutputStream, sheets: List<Sheet>) {
        ZipOutputStream(out).use { zip ->
            fun put(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES + sheets.indices.joinToString("") {
                """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="$SHEET_TYPE.worksheet+xml"/>"""
            } + "</Types>")
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", XML + """<workbook xmlns="$MAIN" xmlns:r="$RELATIONSHIP"><sheets>""" +
                sheets.mapIndexed { i, s ->
                    """<sheet name="${esc(sheetName(s.name))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>"""
                }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", XML + """<Relationships xmlns="$OPENXML/package/2006/relationships">""" +
                sheets.indices.joinToString("") {
                    """<Relationship Id="rId${it + 1}" Type="$RELATIONSHIP/worksheet" """ +
                        """Target="worksheets/sheet${it + 1}.xml"/>"""
                } +
                """<Relationship Id="rId${sheets.size + 1}" Type="$RELATIONSHIP/styles" Target="styles.xml"/>""" +
                "</Relationships>")
            put("xl/styles.xml", STYLES)
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheet(s)) }
        }
    }

    private fun sheet(s: Sheet): String {
        val b = StringBuilder(SHEET_START)
        if (s.widths.isNotEmpty()) {
            b.append("<cols>")
            s.widths.forEachIndexed { i, w ->
                b.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""")
            }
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
                header || v is String -> b.append("<c r=\"$ref\" t=\"inlineStr\"")
                    .append(if (header) " s=\"$HEADER\"" else "")
                    .append("><is><t xml:space=\"preserve\">").append(esc(v.toString())).append("</t></is></c>")
                v is LocalDate -> b.append("<c r=\"$ref\" s=\"$DATE\"><v>${v.toEpochDay() + 25569}</v></c>")
                v is Money -> if (v.amount.isFinite()) b.append("<c r=\"$ref\" s=\"$MONEY\"><v>${v.amount}</v></c>")
                v is Number -> if (v.toDouble().isFinite()) {
                    val plain = v.toDouble().toBigDecimal().stripTrailingZeros().toPlainString()
                    b.append("<c r=\"$ref\"><v>$plain</v></c>")
                }
            }
        }
        b.append("</row>")
    }

    /** An amount shown with two decimals and grouping. */
    class Money(val amount: Double)

    /** Spreadsheet column letters: 0 -> A, 25 -> Z, 26 -> AA. */
    private fun column(i: Int): String {
        var n = i + 1
        val s = StringBuilder()
        while (n > 0) {
            val m = (n - 1) % 26
            s.insert(0, ('A' + m))
            n = (n - 1) / 26
        }
        return s.toString()
    }
    private fun sheetName(name: String) = name.replace(Regex("[\\\\/?*\\[\\]:]"), " ").take(31)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it >= ' ' }
}
