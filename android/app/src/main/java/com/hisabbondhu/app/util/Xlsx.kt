package com.hisabbondhu.app.util

import com.hisabbondhu.app.core.Dates
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One value of a sheet. Money and dates are real numbers in Excel, so they can be added up and sorted. */
sealed interface Cell {
    data class Text(val value: String) : Cell
    data class Money(val paisa: Long) : Cell
    data class Qty(val milli: Long) : Cell
    data class Date(val ms: Long) : Cell
}

fun cell(value: String?): Cell? = value?.takeIf { it.isNotEmpty() }?.let { Cell.Text(it) }

class Sheet(val name: String, val headers: List<String>, val rows: List<List<Cell?>>)

/** A small .xlsx writer (Office Open XML): plain sheets with a bold, frozen first row and a filter. */
object Xlsx {
    fun write(out: OutputStream, sheets: List<Sheet>) {
        ZipOutputStream(out).use { zip ->
            fun part(path: String, write: (StringBuilder) -> Unit) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(StringBuilder(HEAD).also(write).toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            part("[Content_Types].xml") { b ->
                b.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
                b.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
                b.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                b.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"$SHEET_ML.sheet.main+xml\"/>")
                b.append("<Override PartName=\"/xl/styles.xml\" ContentType=\"$SHEET_ML.styles+xml\"/>")
                sheets.indices.forEach { b.append("<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$SHEET_ML.worksheet+xml\"/>") }
                b.append("</Types>")
            }
            part("_rels/.rels") { it.append("<Relationships xmlns=\"$PKG_REL\"><Relationship Id=\"rId1\" Type=\"$DOC_REL/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>") }
            part("xl/workbook.xml") { b ->
                b.append("<workbook xmlns=\"$MAIN\" xmlns:r=\"$DOC_REL\"><sheets>")
                val names = mutableSetOf<String>()
                sheets.forEachIndexed { i, s ->
                    var name = sheetName(s.name).ifEmpty { "Sheet${i + 1}" }
                    if (!names.add(name.lowercase())) name = name.take(28) + "-" + (i + 1)
                    b.append("<sheet name=\"${escape(name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>")
                }
                b.append("</sheets></workbook>")
            }
            part("xl/_rels/workbook.xml.rels") { b ->
                b.append("<Relationships xmlns=\"$PKG_REL\">")
                sheets.indices.forEach { b.append("<Relationship Id=\"rId${it + 1}\" Type=\"$DOC_REL/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>") }
                b.append("<Relationship Id=\"rId${sheets.size + 1}\" Type=\"$DOC_REL/styles\" Target=\"styles.xml\"/></Relationships>")
            }
            part("xl/styles.xml") { it.append(STYLES) }
            sheets.forEachIndexed { i, sheet -> part("xl/worksheets/sheet${i + 1}.xml") { sheet(it, sheet) } }
        }
    }

    private fun sheet(b: StringBuilder, s: Sheet) {
        val last = column(s.headers.lastIndex)
        b.append("<worksheet xmlns=\"$MAIN\"><sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><cols>")
        s.headers.forEachIndexed { i, header ->
            val longest = s.rows.asSequence().take(200).maxOfOrNull { width(it.getOrNull(i)) } ?: 0
            b.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"${maxOf(header.length, longest).coerceIn(8, 40) + 2}\" customWidth=\"1\"/>")
        }
        b.append("</cols><sheetData>")
        row(b, 1, s.headers.map { Cell.Text(it) }, style = 1)
        s.rows.forEachIndexed { i, cells -> row(b, i + 2, cells) }
        b.append("</sheetData><autoFilter ref=\"A1:$last${s.rows.size + 1}\"/></worksheet>")
    }

    private fun row(b: StringBuilder, number: Int, cells: List<Cell?>, style: Int = 0) {
        b.append("<row r=\"$number\">")
        cells.forEachIndexed { i, cell ->
            val ref = column(i) + number
            when (cell) {
                null -> Unit
                // Inline text is never read as a formula, so a name like "=1+1" stays a name.
                is Cell.Text -> b.append("<c r=\"$ref\" t=\"inlineStr\" s=\"$style\"><is><t xml:space=\"preserve\">").append(escape(cell.value)).append("</t></is></c>")
                is Cell.Money -> b.append("<c r=\"$ref\" s=\"2\"><v>").append(decimal(cell.paisa, 2)).append("</v></c>")
                is Cell.Qty -> b.append("<c r=\"$ref\" s=\"4\"><v>").append(decimal(cell.milli, 3)).append("</v></c>")
                is Cell.Date -> b.append("<c r=\"$ref\" s=\"3\"><v>").append(serial(cell.ms)).append("</v></c>")
            }
        }
        b.append("</row>")
    }

    private fun width(cell: Cell?): Int = when (cell) {
        null -> 0
        is Cell.Text -> cell.value.length
        is Cell.Date -> 16
        is Cell.Money, is Cell.Qty -> 12
    }

    /** 0 → A, 26 → AA */
    internal fun column(index: Int): String {
        var i = index + 1
        val name = StringBuilder()
        while (i > 0) {
            name.insert(0, 'A' + (i - 1) % 26)
            i = (i - 1) / 26
        }
        return name.toString()
    }

    private fun decimal(value: Long, places: Int): String = java.math.BigDecimal.valueOf(value, places).toPlainString()

    /** Excel counts days from 30 December 1899, without a time zone: Bangladesh time is written. */
    private fun serial(ms: Long): String {
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), Dates.zone)
        val minutes = ChronoUnit.MINUTES.between(EPOCH, time)
        return java.math.BigDecimal(minutes).divide(java.math.BigDecimal(1440), 8, java.math.RoundingMode.HALF_UP).toPlainString()
    }

    private fun sheetName(name: String): String = name.map { if (it in "[]:*?/\\'") '-' else it }.joinToString("").trim('-', ' ').take(31)

    /** Also drops characters XML does not allow, which would make Excel refuse the whole file. */
    private fun escape(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            i += Character.charCount(code)
            when {
                code == '&'.code -> append("&amp;")
                code == '<'.code -> append("&lt;")
                code == '>'.code -> append("&gt;")
                code == '"'.code -> append("&quot;")
                code == 0x9 || code == 0xA || code == 0xD || code in 0x20..0xD7FF || code in 0xE000..0xFFFD || code >= 0x10000 -> appendCodePoint(code)
            }
        }
    }

    private val EPOCH = LocalDateTime.of(1899, 12, 30, 0, 0)
    private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val DOC_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val SHEET_ML = "application/vnd.openxmlformats-officedocument.spreadsheetml"

    /** 0 text · 1 bold heading · 2 money · 3 date and time · 4 quantity */
    private const val STYLES = "<styleSheet xmlns=\"$MAIN\">" +
        "<numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"yyyy\\-mm\\-dd\\ hh:mm\"/><numFmt numFmtId=\"165\" formatCode=\"#,##0.###\"/></numFmts>" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"5\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"4\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs>" +
        "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
}
