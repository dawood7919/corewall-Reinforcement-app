package com.corewall.qaqc.sdbars.engine

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * تصدير الـBBS لملف Excel حقيقي (.xlsx) — من غير مكتبة.
 *
 * الـxlsx أصلاً ZIP فيه XML (التطبيق بيقراه بنفس الطريقة في
 * `SheetReader`). مكتبة زي Apache POI بتزوّد الـAPK بعشرات الميجات عشان
 * جدول واحد. هنا الشيت بمعادلات حقيقية (الطول الكلي = القص × العدد، الوزن
 * = d²/162 …) والقيم المحسوبة متخزّنة جنبها، فالملف بيتقري صح حتى في
 * برنامج مابيعيدش الحساب.
 */
object SdXlsx {

    data class Meta(
        val project: String = "",
        val building: String = "",
        val floor: String = "",
        val element: String = "",
        val drawingNo: String = "",
        val revision: String = "",
        val date: String = "",
        val engineer: String = ""
    )

    private const val FIRST_ROW = 6 // سطور العنوان فوق الجدول

    fun write(rows: List<BbsRow>, meta: Meta, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            fun put(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", WORKBOOK)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", bbsSheet(rows, meta))
            put("xl/worksheets/sheet2.xml", summarySheet(rows))
        }
    }

    // ───────────────────────────────────────── شيت الجدول

    fun bbsSheet(rows: List<BbsRow>, meta: Meta): String {
        val sb = StringBuilder()
        sb.append(SHEET_HEAD)
        sb.append("<cols>")
        val widths = listOf(6, 12, 22, 10, 40, 10, 16, 16, 14, 16, 12)
        widths.forEachIndexed { i, w -> sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>") }
        sb.append("</cols><sheetData>")

        row(sb, 1, listOf(str("Bar Bending Schedule — SD Bars", STYLE_TITLE)))
        row(sb, 2, listOf(str("Project"), str(meta.project), str(""), str("Building"), str(meta.building)))
        row(sb, 3, listOf(str("Floor"), str(meta.floor), str(""), str("Element"), str(meta.element)))
        row(sb, 4, listOf(
            str("Drawing No."), str(meta.drawingNo), str(""), str("Rev. ${meta.revision}  ·  ${meta.date}"),
            str(meta.engineer)
        ))

        val header = listOf(
            "No.", "Bar Mark", "Shape", "Diameter (mm)", "Dimensions (mm)", "Quantity",
            "Cutting Length (mm)", "Total Length (m)", "Unit Weight (kg/m)", "Total Weight (kg)", "Status"
        )
        row(sb, FIRST_ROW - 1, header.map { str(it, STYLE_HEADER) })

        rows.forEachIndexed { i, r ->
            val n = FIRST_ROW + i
            val cut = r.cuttingLength
            row(sb, n, listOf(
                num(r.no.toDouble()),
                str(r.mark),
                str("${r.shape.code} ${r.shape.label}"),
                num(r.diameter.toDouble()),
                str(r.dimensions),
                num(r.quantity.toDouble()),
                if (cut != null) num(cut) else str("INCOMPLETE"),
                if (cut != null) formula("G$n*F$n/1000", r.totalLengthM!!, STYLE_DEC) else str(""),
                formula("D$n*D$n/162", r.unitWeight, STYLE_DEC),
                if (cut != null) formula("H$n*I$n", r.totalWeight!!, STYLE_DEC) else str(""),
                str(r.status.name)
            ))
        }
        val last = FIRST_ROW + rows.size - 1
        val tot = last + 2
        val ok = rows.filter { it.complete }
        if (rows.isNotEmpty()) {
            row(sb, tot, listOf(
                str(""), str("TOTAL", STYLE_HEADER), str(""), str(""), str(""),
                formula("SUM(F$FIRST_ROW:F$last)", rows.sumOf { it.quantity }.toDouble(), STYLE_HEADER),
                str(""),
                formula("SUM(H$FIRST_ROW:H$last)", ok.sumOf { it.totalLengthM!! }, STYLE_DEC_BOLD),
                str(""),
                formula("SUM(J$FIRST_ROW:J$last)", ok.sumOf { it.totalWeight!! }, STYLE_DEC_BOLD)
            ))
        }
        sb.append("</sheetData>")
        sb.append("<pageSetup orientation=\"landscape\" paperSize=\"9\"/>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    // ───────────────────────────────────────── شيت الملخّص بالقطر

    fun summarySheet(rows: List<BbsRow>): String {
        val sb = StringBuilder()
        sb.append(SHEET_HEAD)
        sb.append("<cols><col min=\"1\" max=\"4\" width=\"18\" customWidth=\"1\"/></cols><sheetData>")
        row(sb, 1, listOf(str("Summary by diameter", STYLE_TITLE)))
        row(sb, 3, listOf("Diameter (mm)", "Total Length (m)", "Unit Weight (kg/m)", "Total Weight (kg)").map { str(it, STYLE_HEADER) })
        val last = FIRST_ROW + rows.size - 1
        val diameters = rows.map { it.diameter }.distinct().sorted()
        diameters.forEachIndexed { i, d ->
            val n = 4 + i
            val ok = rows.filter { it.complete && it.diameter == d }
            val len = ok.sumOf { it.totalLengthM!! }
            val range = "BBS!\$D\$$FIRST_ROW:\$D\$$last"
            row(sb, n, listOf(
                num(d.toDouble()),
                formula("SUMIF($range,A$n,BBS!\$H\$$FIRST_ROW:\$H\$$last)", len, STYLE_DEC),
                formula("A$n*A$n/162", SdWeight.unitWeight(d), STYLE_DEC),
                formula("SUMIF($range,A$n,BBS!\$J\$$FIRST_ROW:\$J\$$last)", ok.sumOf { it.totalWeight!! }, STYLE_DEC)
            ))
        }
        if (diameters.isNotEmpty()) {
            val end = 3 + diameters.size
            val n = end + 2
            val ok = rows.filter { it.complete }
            row(sb, n, listOf(
                str("TOTAL", STYLE_HEADER),
                formula("SUM(B4:B$end)", ok.sumOf { it.totalLengthM!! }, STYLE_DEC_BOLD),
                str(""),
                formula("SUM(D4:D$end)", ok.sumOf { it.totalWeight!! }, STYLE_DEC_BOLD)
            ))
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    // ───────────────────────────────────────── خلايا

    private sealed interface Cell
    private data class S(val v: String, val style: Int) : Cell
    private data class N(val v: Double, val style: Int) : Cell
    private data class F(val f: String, val cached: Double, val style: Int) : Cell

    private fun str(v: String, style: Int = 0): Cell = S(v, style)
    private fun num(v: Double, style: Int = 0): Cell = N(v, style)
    private fun formula(f: String, cached: Double, style: Int = 0): Cell = F(f, cached, style)

    fun colName(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) { val m = (n - 1) % 26; sb.insert(0, ('A' + m)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun row(sb: StringBuilder, r: Int, cells: List<Cell>) {
        sb.append("<row r=\"$r\">")
        cells.forEachIndexed { c, cell ->
            val ref = colName(c) + r
            when (cell) {
                is S -> if (cell.v.isNotEmpty() || cell.style != 0) sb.append(
                    "<c r=\"$ref\" t=\"inlineStr\" s=\"${cell.style}\"><is><t xml:space=\"preserve\">${esc(cell.v)}</t></is></c>"
                )
                is N -> sb.append("<c r=\"$ref\" s=\"${cell.style}\"><v>${numText(cell.v)}</v></c>")
                is F -> sb.append("<c r=\"$ref\" s=\"${cell.style}\"><f>${esc(cell.f)}</f><v>${numText(cell.cached)}</v></c>")
            }
        }
        sb.append("</row>")
    }

    private fun numText(v: Double): String =
        if (v == Math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()

    fun esc(s: String): String = buildString {
        for (ch in s) when (ch) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> if (ch.code < 0x20 && ch != '\n' && ch != '\t') append(' ') else append(ch)
        }
    }

    private const val STYLE_HEADER = 1
    private const val STYLE_TITLE = 2
    private const val STYLE_DEC = 3
    private const val STYLE_DEC_BOLD = 4

    private const val SHEET_HEAD =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"

    private const val CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
            "</Types>"

    private const val ROOT_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private const val WORKBOOK =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets><sheet name=\"BBS\" sheetId=\"1\" r:id=\"rId1\"/>" +
            "<sheet name=\"Summary\" sheetId=\"2\" r:id=\"rId2\"/></sheets>" +
            "<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>"

    private const val WORKBOOK_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/>" +
            "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
            "</Relationships>"

    /** ٠ عادي · ١ عنوان عمود · ٢ عنوان الشيت · ٣ رقم عشري · ٤ رقم عشري عريض. */
    private const val STYLES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.000\"/></numFmts>" +
            "<fonts count=\"3\">" +
            "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
            "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
            "<font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font>" +
            "</fonts>" +
            "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill>" +
            "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFDCE6F2\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
            "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>" +
            "<border><left style=\"thin\"/><right style=\"thin\"/><top style=\"thin\"/><bottom style=\"thin\"/><diagonal/></border></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"5\">" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\"/>" +
            "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
            "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"164\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/>" +
            "</cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
            "</styleSheet>"
}
