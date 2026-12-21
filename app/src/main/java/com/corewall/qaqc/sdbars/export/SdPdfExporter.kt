package com.corewall.qaqc.sdbars.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.corewall.qaqc.sdbars.data.SdDrawingEntity
import com.corewall.qaqc.sdbars.data.SdRevisionEntity
import com.corewall.qaqc.sdbars.engine.*
import java.io.File
import kotlin.math.atan2

/**
 * لوحة تصنيع PDF من **بيانات الرسمة نفسها** — مش لقطة شاشة.
 *
 * كل خط بيترسم متجه بمقياس حقيقي (1:N)، فاللوحة بتتطبع على A3/A4 وتتقاس
 * بالمسطرة. الكانفاس متكبّر بمعامل مم←نقطة، فكل الأرقام تحت بالمليمتر على
 * الورقة: سُمك الخط، ارتفاع الحرف، والمسافات.
 */
object SdPdfExporter {

    data class Result(val file: File, val pages: Int, val scale: SdSheetLayout.ScaleChoice, val incomplete: Int)

    private const val PT_PER_MM = 72.0 / 25.4

    // سُمك الخطوط بالمليمتر — أوزان رسم هندسي قياسية.
    private const val W_BAR = 0.50
    private const val W_OBJ = 0.35
    private const val W_THIN = 0.18
    private const val W_FRAME = 0.50
    private const val TXT = 2.5
    private const val TXT_SMALL = 2.0

    private val INK = Color.rgb(20, 20, 20)
    private val BAR = Color.rgb(13, 43, 78)
    private val DIM = Color.rgb(55, 71, 79)
    private val RED = Color.rgb(198, 40, 40)

    fun export(
        doc: SdDocument,
        meta: SdDrawingEntity,
        rows: List<BbsRow>,
        revisions: List<SdRevisionEntity>,
        spec: SheetSpec,
        out: File
    ): Result {
        val frame = SdSheetLayout.frame(spec)
        val world = (SdHit.docBounds(doc) ?: Bounds(0.0, 0.0, 1000.0, 1000.0))
        // مساحة للأرقام حوالين الأسياخ (بالعالم) — بتتحسب بعد المقياس تحت.
        val prelim = SdSheetLayout.chooseScale(world, frame.drawing, spec.scale)
        val labelRoom = 12.0 * prelim.denominator
        val scale = SdSheetLayout.chooseScale(world.inflate(labelRoom), frame.drawing, spec.scale)

        val firstCap = frame.bbs?.let { SdSheetLayout.rowsFitting(it) } ?: 0
        val nextBox = SdSheetLayout.continuationTable(frame)
        val nextCap = SdSheetLayout.rowsFitting(nextBox)
        val pages = if (spec.includeBbs) SdSheetLayout.paginate(rows.size, firstCap, nextCap)
        else listOf(IntRange.EMPTY)
        val summary = SdBbs.summary(rows)

        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { i, range ->
                val info = PdfDocument.PageInfo.Builder(
                    (frame.width * PT_PER_MM).toInt(), (frame.height * PT_PER_MM).toInt(), i + 1
                ).create()
                val page = pdf.startPage(info)
                val c = page.canvas
                c.scale(PT_PER_MM.toFloat(), PT_PER_MM.toFloat())
                drawFrame(c, frame)
                if (i == 0) {
                    drawDrawing(c, doc, world.inflate(labelRoom), frame.drawing, scale.denominator)
                    drawNotes(c, frame.notes, doc, meta, revisions, summary)
                    frame.bbs?.let { drawTable(c, it, rows, range, isLast = i == pages.lastIndex, summary) }
                } else {
                    drawTable(c, nextBox, rows, range, isLast = i == pages.lastIndex, summary)
                }
                drawTitle(c, frame.title, meta, spec, scale, i + 1, pages.size)
                pdf.finishPage(page)
            }
            out.parentFile?.mkdirs()
            out.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
        return Result(out, pages.size, scale, summary.incomplete)
    }

    // ═════════════════════════════════════════ أدوات رسم

    private fun stroke(w: Double, color: Int = INK) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = w.toFloat(); this.color = color
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    private fun text(size: Double, color: Int = INK, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size.toFloat(); this.color = color; textAlign = align
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun ellipsize(s: String, p: Paint, maxW: Double): String {
        if (p.measureText(s) <= maxW) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    private fun rect(c: Canvas, b: Box, p: Paint) =
        c.drawRect(b.x.toFloat(), b.y.toFloat(), b.right.toFloat(), b.bottom.toFloat(), p)

    private fun fmt(v: Double) = SdCutting.fmt(v)

    // ═════════════════════════════════════════ الإطار

    private fun drawFrame(c: Canvas, f: SheetFrame) {
        rect(c, f.border, stroke(W_FRAME))
        rect(c, f.drawing, stroke(W_THIN, Color.LTGRAY))
    }

    // ═════════════════════════════════════════ الرسمة بمقياس

    private fun drawDrawing(c: Canvas, doc: SdDocument, world: Bounds, area: Box, n: Int) {
        val k = 1.0 / n
        val ox = area.x + (area.w - world.width * k) / 2
        val oy = area.y + (area.h - world.height * k) / 2
        fun px(p: Pt) = Pt(ox + (p.x - world.minX) * k, oy + (world.maxY - p.y) * k)

        c.save()
        c.clipRect(area.x.toFloat(), area.y.toFloat(), area.right.toFloat(), area.bottom.toFloat())

        val objPaint = stroke(W_OBJ)
        val qty = doc.quantityByMark()
        for (e in doc.entities) {
            when (e) {
                is SdLine -> line(c, px(e.a), px(e.b), objPaint)
                is SdArrow -> { line(c, px(e.a), px(e.b), objPaint); arrowHead(c, px(e.a), px(e.b), 2.5, fill(INK)) }
                is SdPolyline -> poly(c, e.points.map(::px), e.closed, objPaint)
                is SdRect -> poly(c, SdSnap.rectCorners(e).map(::px), true, objPaint)
                is SdCircle -> { val q = px(e.c); c.drawCircle(q.x.toFloat(), q.y.toFloat(), (e.r * k).toFloat(), objPaint) }
                is SdArc -> poly(c, SdHit.arcPoints(e).map(::px), false, objPaint)
                is SdFreehand -> poly(c, e.points.map(::px), false, objPaint)
                is SdText -> {
                    val q = px(e.at)
                    val p = text((e.heightMm * k).coerceAtLeast(TXT_SMALL))
                    c.drawText(e.text, q.x.toFloat(), q.y.toFloat(), p)
                }
                is SdDimension -> {
                    val n2 = (e.b - e.a).unit().perpLeft()
                    val label = e.textOverride ?: fmt(e.value)
                    dimension(c, px(e.a), px(e.b), Pt(n2.x, -n2.y), e.offset * k, label, e.textShift * k)
                }
                is SdBarEntity -> drawBar(c, e.bar, doc.standard, ::px, k, qty[e.bar.mark])
            }
        }
        c.restore()
    }

    private fun drawBar(c: Canvas, bar: SdBar, std: SdStandard, px: (Pt) -> Pt, k: Double, totalQty: Int?) {
        val path = SdBarGeometry.path(bar)
        val pts = path.points.map(px)
        poly(c, pts, false, stroke(W_BAR, BAR))
        val centre = px(path.centroid)
        val unit = if (std.showUnits) " mm" else ""
        for (s in path.segs) {
            val a = px(s.a); val b = px(s.b)
            if (s.kind == SegKind.DIAMETER) {
                dimension(c, a, b, Pt(0.0, -1.0), 0.0, fmt(s.value) + unit, 0.0)
                continue
            }
            var nrm = (b - a).unit().perpLeft()
            val mid = px(s.anchor)
            if ((mid.x - centre.x) * nrm.x + (mid.y - centre.y) * nrm.y < 0) nrm = nrm * -1.0
            dimension(c, a, b, nrm, 5.0, fmt(s.value) + unit, 0.0)
        }
        // علامة السيخ: "B01 – 4 T12" فوق الشكل.
        val bb = Bounds.of(pts)
        val tag = "${bar.mark} – ${SdBarText.label(bar, totalQty, std)}"
        val tp = text(3.0, BAR, bold = true)
        c.drawText(tag, bb.minX.toFloat(), (bb.minY - 7.0).toFloat(), tp)
    }

    private fun line(c: Canvas, a: Pt, b: Pt, p: Paint) =
        c.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), p)

    private fun poly(c: Canvas, pts: List<Pt>, closed: Boolean, p: Paint) {
        if (pts.size < 2) return
        val path = Path()
        path.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
        for (i in 1 until pts.size) path.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
        if (closed) path.close()
        c.drawPath(path, p)
    }

    private fun arrowHead(c: Canvas, from: Pt, tip: Pt, size: Double, p: Paint) {
        val d = (tip - from).unit()
        val n = d.perpLeft()
        val base = tip - d * size
        val path = Path()
        path.moveTo(tip.x.toFloat(), tip.y.toFloat())
        val l = base + n * (size * 0.35); val r = base - n * (size * 0.35)
        path.lineTo(l.x.toFloat(), l.y.toFloat())
        path.lineTo(r.x.toFloat(), r.y.toFloat())
        path.close()
        c.drawPath(path, p)
    }

    /**
     * بُعد هندسي على الورقة: خطوط امتداد، خط بُعد بأسهم، ورقم موازي له.
     * [nrm] اتجاه الإزاحة (في إحداثيات الورقة)، [off] الإزاحة بالمليمتر.
     */
    private fun dimension(c: Canvas, a: Pt, b: Pt, nrm: Pt, off: Double, label: String, shift: Double) {
        val thin = stroke(W_THIN, DIM)
        val gap = 1.0
        val ext = 1.5
        val da = a + nrm * off; val db = b + nrm * off
        if (off > 0.01) {
            line(c, a + nrm * gap, da + nrm * ext, thin)
            line(c, b + nrm * gap, db + nrm * ext, thin)
        }
        line(c, da, db, thin)
        if (da.dist(db) > 4.0) {
            arrowHead(c, db, da, 2.0, fill(DIM))
            arrowHead(c, da, db, 2.0, fill(DIM))
        }
        var ang = Math.toDegrees(atan2(db.y - da.y, db.x - da.x))
        if (ang > 90) ang -= 180
        if (ang <= -90) ang += 180
        val mid = da.mid(db) + (db - da).unit() * shift
        val tp = text(TXT, DIM, align = Paint.Align.CENTER)
        c.save()
        c.rotate(ang.toFloat(), mid.x.toFloat(), mid.y.toFloat())
        c.drawText(label, mid.x.toFloat(), (mid.y - 0.8).toFloat(), tp)
        c.restore()
    }

    // ═════════════════════════════════════════ الجدول

    private val COLS = listOf(
        "No." to 5.0, "Mark" to 9.0, "Shape" to 7.0, "Dia." to 6.0, "Dimensions (mm)" to 30.0,
        "Qty" to 6.0, "Cut L (mm)" to 10.0, "Total L (m)" to 10.0, "kg/m" to 8.0, "Weight (kg)" to 10.0
    )

    private fun drawTable(c: Canvas, box: Box, rows: List<BbsRow>, range: IntRange, isLast: Boolean, s: BbsSummary) {
        val head = text(TXT_SMALL, INK, bold = true)
        val body = text(TXT_SMALL)
        val thin = stroke(W_THIN)
        val weightSum = COLS.sumOf { it.second }
        val widths = COLS.map { it.second / weightSum * box.w }
        val title = text(3.0, INK, bold = true)
        c.drawText("BAR BENDING SCHEDULE", box.x.toFloat(), (box.y + 4.0).toFloat(), title)

        var y = box.y + 6.0
        fun rowLine(cells: List<String>, p: Paint, h: Double, shade: Int? = null) {
            if (shade != null) rect(c, Box(box.x, y, box.w, h), fill(shade))
            var x = box.x
            cells.forEachIndexed { i, s ->
                val w = widths[i]
                c.drawText(ellipsize(s, p, w - 1.6), (x + 0.8).toFloat(), (y + h - 1.6).toFloat(), p)
                c.drawLine(x.toFloat(), y.toFloat(), x.toFloat(), (y + h).toFloat(), thin)
                x += w
            }
            c.drawLine(x.toFloat(), y.toFloat(), x.toFloat(), (y + h).toFloat(), thin)
            c.drawLine(box.x.toFloat(), y.toFloat(), (box.x + box.w).toFloat(), y.toFloat(), thin)
            y += h
            c.drawLine(box.x.toFloat(), y.toFloat(), (box.x + box.w).toFloat(), y.toFloat(), thin)
        }
        rowLine(COLS.map { it.first }, head, SdSheetLayout.HEADER_H - 2.0, Color.rgb(220, 230, 242))
        for (i in range) {
            val r = rows[i]
            rowLine(
                listOf(
                    r.no.toString(), r.mark, r.shape.code, "T${r.diameter}", r.dimensions,
                    r.quantity.toString(),
                    r.cuttingLength?.let(::fmt) ?: "INCOMPLETE",
                    r.totalLengthM?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "—",
                    String.format(java.util.Locale.US, "%.3f", r.unitWeight),
                    r.totalWeight?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "—"
                ),
                if (r.cuttingLength == null) text(TXT_SMALL, RED) else body,
                SdSheetLayout.ROW_H
            )
        }
        if (isLast) {
            rowLine(
                listOf(
                    "", "TOTAL", "", "", s.weightByDiameter.entries.joinToString("  ") {
                        "T${it.key}: ${String.format(java.util.Locale.US, "%.1f", it.value)}"
                    },
                    s.totalQuantity.toString(), "",
                    String.format(java.util.Locale.US, "%.2f", s.totalLengthM), "",
                    String.format(java.util.Locale.US, "%.2f", s.totalWeight)
                ),
                head, SdSheetLayout.ROW_H, Color.rgb(240, 240, 240)
            )
        } else {
            c.drawText("Continued on next sheet", box.x.toFloat(), (y + 4.0).toFloat(), text(TXT_SMALL, DIM))
        }
    }

    // ═════════════════════════════════════════ الملاحظات

    private fun drawNotes(
        c: Canvas, box: Box, doc: SdDocument, meta: SdDrawingEntity,
        revisions: List<SdRevisionEntity>, s: BbsSummary
    ) {
        rect(c, box, stroke(W_THIN))
        val head = text(2.6, INK, bold = true)
        val p = text(TXT_SMALL)
        val std = doc.standard
        var y = box.y + 4.0
        c.drawText("GENERAL NOTES", (box.x + 2).toFloat(), y.toFloat(), head)
        val grades = doc.bars.map { it.bar.grade }.filter { it.isNotBlank() }.distinct().joinToString(", ")
        val lines = mutableListOf(
            "1. All dimensions are in millimetres. Do not scale from this drawing.",
            "2. Cutting lengths to ${std.name}: ${std.method.label.lowercase()}, rounded up to ${std.roundUpTo} mm.",
            "3. Bend radius r = ${fmt(std.smallBarRadiusFactor)}d (d ≤ ${std.smallBarMaxDiameter}), " +
                "${fmt(std.largeBarRadiusFactor)}d above, unless stated per bar." +
                if (grades.isNotBlank()) " Steel grade: $grades." else "",
            "4. Total steel weight ${String.format(java.util.Locale.US, "%.2f", s.totalWeight)} kg (unit weight d²/162 kg/m)."
        )
        if (meta.notes.isNotBlank()) lines += "5. ${meta.notes}"
        if (s.incomplete > 0) lines += "⚠ ${s.incomplete} bar(s) have incomplete cutting lengths — NOT FOR FABRICATION."
        val revText = revisions.take(3).joinToString("   ") { "Rev ${it.revision}: ${it.note}" }
        if (revText.isNotBlank()) lines += "Revisions — $revText"
        val maxW = box.w - 4
        for (l in lines) {
            y += 3.2
            if (y > box.bottom - 1) break
            c.drawText(ellipsize(l, if (l.startsWith("⚠")) text(TXT_SMALL, RED, bold = true) else p, maxW),
                (box.x + 2).toFloat(), y.toFloat(), if (l.startsWith("⚠")) text(TXT_SMALL, RED, bold = true) else p)
        }
    }

    // ═════════════════════════════════════════ جدول العنوان

    private fun drawTitle(
        c: Canvas, box: Box, m: SdDrawingEntity, spec: SheetSpec,
        scale: SdSheetLayout.ScaleChoice, page: Int, pages: Int
    ) {
        val frame = stroke(W_FRAME)
        val thin = stroke(W_THIN)
        rect(c, box, frame)
        val label = text(1.8, DIM)
        val value = text(2.8, INK, bold = true)
        val scaleText = "1:${scale.denominator}" +
            if (scale.requested != null && !scale.fits) " (1:${scale.requested} did not fit)" else ""
        val cells = listOf(
            "PROJECT" to m.project, "BUILDING" to m.building,
            "FLOOR / LEVEL" to m.floor, "STRUCTURAL ELEMENT" to m.element,
            "DRAWING TITLE" to m.title, "DRAWING No." to m.number,
            "REVISION" to m.revision, "DATE" to m.drawingDate,
            "ENGINEER" to m.engineer, "SCALE" to "$scaleText @ ${spec.paper.name}",
            "SHEET" to "$page of $pages", "SOFTWARE" to "SD Bars · Core Wall QA/QC"
        )
        val cols = 3
        val rowsN = (cells.size + cols - 1) / cols
        val cw = box.w / cols
        val ch = box.h / rowsN
        cells.forEachIndexed { i, (k, v) ->
            val cx = box.x + (i % cols) * cw
            val cy = box.y + (i / cols) * ch
            c.drawRect(cx.toFloat(), cy.toFloat(), (cx + cw).toFloat(), (cy + ch).toFloat(), thin)
            c.drawText(k, (cx + 1.5).toFloat(), (cy + 3.0).toFloat(), label)
            c.drawText(ellipsize(v.ifBlank { "—" }, value, cw - 3), (cx + 1.5).toFloat(), (cy + ch - 2.5).toFloat(), value)
        }
    }
}
