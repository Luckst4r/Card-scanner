package com.luckst4r.cardscanner.export

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a single-sheet .xlsx file that opens in Excel, Google Sheets and LibreOffice.
 * Hand-rolled (an .xlsx is a zip of XML files) because Apache POI is too heavy for Android,
 * and streamed row by row so 100k cards do not need to fit in memory.
 * Cells are text, numbers or blank. The header row is bold and frozen, with a filter.
 */
class XlsxWriter(private val sheetName: String, private val columns: List<String>) {

    /** Writes the workbook. [rows] is consumed once, in order. Returns the number of data rows. */
    fun write(out: OutputStream, rows: Sequence<List<Any?>>): Int {
        var rowCount = 0
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            val lastCol = columnName(columns.size - 1)
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val w = zip.bufferedWriter(Charsets.UTF_8)
            val widths = columns.indices.joinToString("") { i ->
                val width = (columns[i].length + 4).coerceIn(10, 40)
                "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$width\" customWidth=\"1\"/>"
            }
            w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
<cols>$widths</cols>
<sheetData>""")
            val sb = StringBuilder()
            appendRow(sb, 1, columns, bold = true)
            for (row in rows) {
                rowCount++
                appendRow(sb, rowCount + 1, row, bold = false)
                if (sb.length > 64_000) { w.write(sb.toString()); sb.setLength(0) }
            }
            w.write(sb.toString())
            val range = "A1:$lastCol${rowCount + 1}"
            w.write("</sheetData><autoFilter ref=\"$range\"/></worksheet>")
            w.flush()
            zip.closeEntry()

            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            val abs = "${'$'}A${'$'}1:${'$'}$lastCol${'$'}${rowCount + 1}"
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="${escape(sheetName)}" sheetId="1" r:id="rId1"/></sheets>
<definedNames><definedName name="_xlnm._FilterDatabase" localSheetId="0" hidden="1">'${escape(sheetName)}'!$abs</definedName></definedNames>
</workbook>""")
        }
        return rowCount
    }

    private fun appendRow(sb: StringBuilder, r: Int, values: List<Any?>, bold: Boolean) {
        sb.append("<row r=\"").append(r).append("\">")
        val style = if (bold) " s=\"1\"" else ""
        values.forEachIndexed { i, v ->
            val ref = columnName(i) + r
            when (v) {
                null -> {}
                is Number -> if (v.toDouble().isFinite()) {
                    sb.append("<c r=\"").append(ref).append("\"").append(style).append("><v>")
                        .append(v.toString()).append("</v></c>")
                }
                else -> {
                    val text = v.toString()
                    if (text.isNotEmpty()) {
                        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(style)
                            .append("><is><t xml:space=\"preserve\">").append(escape(text)).append("</t></is></c>")
                    }
                }
            }
        }
        sb.append("</row>")
    }

    companion object {
        /** 0 -> A, 25 -> Z, 26 -> AA. */
        fun columnName(index: Int): String {
            var n = index + 1
            val sb = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                sb.insert(0, ('A' + rem))
                n = (n - 1) / 26
            }
            return sb.toString()
        }

        fun escape(s: String): String {
            val sb = StringBuilder(s.length)
            for (ch in s) {
                when {
                    ch == '&' -> sb.append("&amp;")
                    ch == '<' -> sb.append("&lt;")
                    ch == '>' -> sb.append("&gt;")
                    ch == '"' -> sb.append("&quot;")
                    // Drop control characters that are not legal in XML.
                    ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> {}
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        private const val WORKBOOK_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>
<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""
    }
}
