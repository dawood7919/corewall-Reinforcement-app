package com.corewall.qaqc.sdbars.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.corewall.qaqc.sdbars.engine.*
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max

/**
 * تصدير المختار (سيخ أو أكتر، وخطوط وأشكال وأبعاد ونصوص) كصورة PNG عالية
 * الدقة أو PDF.
 *
 * مرسوم من الهندسة نفسها — مش لقطة شاشة: السيخ بسُمكه الحقيقي وثنياته
 * بنصف قطرها الحقيقي، والأبعاد بنفس شكل إعدادات اللوحة، والوصف (13T20 @200).
 */
object SdBarExporter {

    /** أطول ضلع في الصورة بالبكسل. 4000 = واضحة جداً حتى لو اتطبعت A3. */
    const val IMAGE_LONG_SIDE = 4000

    private val STEEL_DARK = Color.rgb(43, 52, 64)
    private val STEEL_MID = Color.rgb(107, 119, 133)
    private val STEEL_LIGHT = Color.rgb(213, 220, 227)
    private val DIM = Color.rgb(148, 163, 184)
    private val DIM_TEXT = Color.rgb(30, 41, 59)
    private val ANGLE = Color.rgb(100, 116, 139)
    private val DESC = Color.rgb(15, 23, 42)
    private val MUTED = Color.rgb(100, 116, 139)
    private val LINE = Color.rgb(51, 65, 85)

    /** اللي بيتصدّر: الكائنات + بيانات الرسمة اللي محتاجينها للكتابة. */
    class Job(
        val entities: List<SdEntity>,
        val std: SdStandard,
        val display: SdDisplay,
        val qtyByMark: Map<String, Int>,
        val title: String
    ) {
        val bars: List<SdBar> get() = entities.filterIsInstance<SdBarEntity>().map { it.bar }
    }

    fun exportPng(job: Job, out: File): File {
        val world = worldBounds(job.entities)
        val aspect = world.width / world.height
        val (w, h) = if (aspect >= 1) IMAGE_LONG_SIDE to max(800, (IMAGE_LONG_SIDE / aspect).toInt() + 260)
        else max(800, (IMAGE_LONG_SIDE * aspect).toInt()) to IMAGE_LONG_SIDE + 260
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            val u = max(w, h) / 1000.0
            render(c, job, world, Box(0.0, 0.0, w.toDouble(), h.toDouble()), u)
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
        return out
    }

    /** PDF مقاس A4 أو A3 عرضي — صفحة واحدة، كل المختار. */
    fun exportPdf(job: Job, out: File, a3: Boolean = false): File {
        val wPt = if (a3) 1191 else 842
        val hPt = if (a3) 842 else 595
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, 1).create())
            val u = max(wPt, hPt) / 1000.0
            render(page.canvas, job, worldBounds(job.entities), Box(0.0, 0.0, wPt.toDouble(), hPt.toDouble()), u)
            pdf.finishPage(page)
            out.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
        return out
    }

    /** مسافة الوصف الافتراضية تحت السيخ في التصدير: 8% من حجم الرسم. */
    fun lift(entities: List<SdEntity>): Double {
        val b = entities.map { SdHit.bounds(it) }.reduceOrNull { x, y -> x.union(y) } ?: return 150.0
        return max(max(b.width, b.height) * 0.08, 120.0)
    }

    fun worldBounds(entities: List<SdEntity>): Bounds {
        var b: Bounds? = null
        val lift = lift(entities)
        for (e in entities) {
            var eb = SdHit.bounds(e)
            if (e is SdBarEntity) {
                val a = SdBarText.anchor(e.bar, lift)
                // الوصف بيتعلّق تحت النقطة: نسيب مكان لسطر النص.
                eb = eb.union(Bounds(a.x, a.y - lift * 0.6, a.x, a.y))
            }
            b = b?.union(eb) ?: eb
        }
        val r = b ?: Bounds(0.0, 0.0, 1000.0, 1000.0)
        val size = max(max(r.width, r.height), 500.0)
        val pad = size * 0.12
        // مربع على الأقل بالعرض أو الطول عشان سيخ مستقيم مايبقاش شريط رفيع.
        val padY = max(pad, (size * 0.25 - r.height / 2))
        return Bounds(r.minX - pad, r.minY - padY, r.maxX + pad, r.maxY + padY)
    }

    /**
     * الرسم نفسه. [u] وحدة مقياس الصفحة (1/1000 من أطول ضلع) — النصوص
     * والخطوط بتتحسب بيها فتطلع بنفس الشكل في PNG وPDF.
     */
    private fun render(c: Canvas, job: Job, world: Bounds, page: Box, u: Double) {
        // شريط عنوان صغير فوق.
        val headH = 34 * u
        c.drawText(job.title, (18 * u).toFloat(), (22 * u).toFloat(), text(13 * u, DESC, bold = true))
        val bars = job.bars
        val sub = if (bars.isEmpty()) "${job.entities.size} object(s)"
        else "${bars.size} bar(s) · " + bars.joinToString("  ") { "${it.mark}: ${SdBarText.label(it, job.qtyByMark[it.mark], job.std)}" }
        c.drawText(ellipsize(sub, text(9 * u, MUTED), page.w - 36 * u), (18 * u).toFloat(), (31 * u).toFloat(), text(9 * u, MUTED))

        val area = Box(page.x + 10 * u, page.y + headH, page.w - 20 * u, page.h - headH - 10 * u)
        val k = minOf(area.w / world.width, area.h / world.height)
        val ox = area.x + (area.w - world.width * k) / 2
        val oy = area.y + (area.h - world.height * k) / 2
        fun px(p: Pt) = Pt(ox + (p.x - world.minX) * k, oy + (world.maxY - p.y) * k)

        val labelLift = lift(job.entities)
        // الأشكال الأول، والأسياخ فوقيها.
        for (e in job.entities) if (e !is SdBarEntity) drawOther(c, e, job, ::px, k, u)
        for (e in job.entities) if (e is SdBarEntity) drawBar(c, e.bar, job, ::px, k, u, labelLift)
    }

    private fun drawOther(c: Canvas, e: SdEntity, job: Job, px: (Pt) -> Pt, k: Double, u: Double) {
        val p = paint(LINE, 1.4 * u)
        when (e) {
            is SdLine -> line(c, px(e.a), px(e.b), p)
            is SdArrow -> { line(c, px(e.a), px(e.b), p); arrowHead(c, px(e.a), px(e.b), 9 * u, LINE) }
            is SdPolyline -> stroke(c, (if (e.closed) e.points + e.points.first() else e.points).map(px), p)
            is SdRect -> stroke(c, SdSnap.rectCorners(e).let { it + it.first() }.map(px), p)
            is SdCircle -> { val cc = px(e.c); c.drawCircle(cc.x.toFloat(), cc.y.toFloat(), (e.r * k).toFloat(), p) }
            is SdArc -> stroke(c, SdHit.arcPoints(e).map(px), p)
            is SdFreehand -> stroke(c, e.points.map(px), p)
            is SdText -> {
                val at = px(e.at)
                c.drawText(e.text, at.x.toFloat(), at.y.toFloat(), text(max(e.heightMm * k, 6 * u), DESC))
            }
            is SdDimension -> {
                val n = (e.b - e.a).unit().perpLeft()
                val label = e.textOverride ?: (SdCutting.fmt(e.value) + if (job.display.showUnits) " mm" else "")
                dimension(c, px(e.a), px(e.b), Pt(n.x, -n.y), e.offset * k, label, job.display.dimStyle, u, lineOnly = true)
            }
            is SdBarEntity -> Unit
        }
    }

    private fun drawBar(c: Canvas, bar: SdBar, job: Job, px: (Pt) -> Pt, k: Double, u: Double, labelLift: Double) {
        val path = SdBarGeometry.path(bar)
        val d = bar.diameter.toDouble()
        val r = bar.bendRadius ?: job.std.radiusFor(bar.diameter)
        val centre = if (bar.shape == BarShape.CIRCULAR) path.points else SdBarGeometry.filleted(path.points, r + d / 2)
        val pts = centre.map(px)
        val w = max(d * k, 2.2 * u)

        // ── السيخ: ظل أسطواني + ريش
        stroke(c, pts, paint(STEEL_DARK, w))
        stroke(c, pts, paint(STEEL_MID, w * 0.72))
        stroke(c, pts, paint(STEEL_LIGHT, w * 0.26))
        if (w > 5 * u) ribs(c, pts, w, 0.65 * d * k)

        // ── الأبعاد (خارج الشكل) بنفس شكل إعدادات اللوحة
        val cen = px(path.centroid)
        val unit = if (job.display.showUnits) " mm" else ""
        val style = job.display.dimStyle
        for (s in path.segs) {
            val a = px(s.a); val b = px(s.b)
            if (s.kind == SegKind.DIAMETER) {
                dimension(c, a, b, Pt(0.0, -1.0), 0.0, SdCutting.fmt(s.value) + unit, style, u, lineOnly = false)
                continue
            }
            if (a.dist(b) < 4 * u) continue
            var nrm = (b - a).unit().perpLeft()
            val mid = px(s.anchor)
            if ((mid.x - cen.x) * nrm.x + (mid.y - cen.y) * nrm.y < 0) nrm = nrm * -1.0
            val off = if (style == DimStyle.TEXT_ONLY) w / 2 + 3 * u else 16 * u + w / 2
            dimension(c, a, b, nrm, off, SdCutting.fmt(s.value) + unit, style, u, lineOnly = false)
        }

        // ── زوايا الثني جوّه الأركان
        if (job.display.showAngles) {
            val aP = text(9.5 * u, ANGLE, bold = true, align = Paint.Align.CENTER)
            for (bm in SdBarGeometry.bendMarks(bar)) {
                val v = px(bm.at)
                val inside = Pt(bm.inside.x, -bm.inside.y)
                val at = v + inside * (24 * u + w)
                c.drawText("${SdCutting.fmt(abs(bm.angle))}°", at.x.toFloat(), (at.y + 3.5 * u).toFloat(), aP)
            }
        }

        // ── الوصف تحت السيخ: "B01  13T20 @200" — وخط إشارة لو اتسحب بعيد.
        val anchorW = SdBarText.anchor(bar, labelLift)
        val a = px(anchorW)
        val label = SdBarText.label(bar, job.qtyByMark[bar.mark], job.std)
        val dP = text(13 * u, DESC, bold = true)
        val mP = text(10 * u, MUTED, bold = true)
        val lw = dP.measureText(label)
        val mw = mP.measureText(bar.mark + "  ")
        val left = a.x - (lw + mw) / 2
        val base = a.y + 13 * u
        c.drawText(bar.mark + "  ", left.toFloat(), base.toFloat(), mP)
        c.drawText(label, (left + mw).toFloat(), base.toFloat(), dP)
        val lineP = paint(DESC, 1.1 * u)
        val ul = base + 3 * u
        c.drawLine(left.toFloat(), ul.toFloat(), (left + mw + lw).toFloat(), ul.toFloat(), lineP)
        if (bar.labelOffset != null) {
            val from = Pt(a.x, a.y - 2 * u)
            val target = px(SdBarText.leaderTarget(bar, anchorW))
            if (from.dist(target) > 45 * u) {
                c.drawLine(from.x.toFloat(), from.y.toFloat(), target.x.toFloat(), target.y.toFloat(), lineP)
                c.drawCircle(target.x.toFloat(), target.y.toFloat(), (2.2 * u).toFloat(), fill(DESC))
            }
        }
    }

    // ═════════════════════════════════════════ أدوات

    private fun paint(color: Int, w: Double) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = w.toFloat(); this.color = color
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    private fun text(size: Double, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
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

    private fun line(c: Canvas, a: Pt, b: Pt, p: Paint) =
        c.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), p)

    private fun stroke(c: Canvas, pts: List<Pt>, p: Paint) {
        if (pts.size < 2) return
        val path = Path()
        path.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
        for (i in 1 until pts.size) path.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
        c.drawPath(path, p)
    }

    private fun ribs(c: Canvas, pts: List<Pt>, w: Double, step: Double) {
        if (step <= 0.5) return
        val p = paint(Color.argb(150, 43, 52, 64), max(0.8, w * 0.09))
        var carry = step / 2
        var count = 0
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            val len = a.dist(b)
            if (len < 1e-6) continue
            val uu = (b - a) * (1 / len)
            val n = uu.perpLeft()
            val dir = (n * 0.906 + uu * 0.423) * (w * 0.46)
            var t = carry
            while (t < len && count < 20000) {
                val cc = a + uu * t
                c.drawLine((cc.x - dir.x).toFloat(), (cc.y - dir.y).toFloat(), (cc.x + dir.x).toFloat(), (cc.y + dir.y).toFloat(), p)
                t += step; count++
            }
            carry = t - len
        }
    }

    private fun arrowHead(c: Canvas, from: Pt, tip: Pt, size: Double, color: Int) {
        val d = (tip - from).unit()
        val n = d.perpLeft()
        val base = tip - d * size
        val path = Path()
        path.moveTo(tip.x.toFloat(), tip.y.toFloat())
        val l = base + n * (size * 0.35); val r = base - n * (size * 0.35)
        path.lineTo(l.x.toFloat(), l.y.toFloat())
        path.lineTo(r.x.toFloat(), r.y.toFloat())
        path.close()
        c.drawPath(path, fill(color))
    }

    /**
     * بُعد. TEXT_ONLY للسيخ = الرقم بس جنب الضلع (زي ASD/BBS). أبعاد
     * المستخدم المرسومة ([lineOnly]) دايماً بخط، بشرطة أو سهم حسب الإعداد.
     */
    private fun dimension(
        c: Canvas, a: Pt, b: Pt, nrm: Pt, off: Double, label: String, style: DimStyle, u: Double, lineOnly: Boolean
    ) {
        val tp = text(10 * u, DIM_TEXT, bold = true, align = Paint.Align.CENTER)
        val da = a + nrm * off; val db = b + nrm * off
        val textOnly = style == DimStyle.TEXT_ONLY && !lineOnly
        if (!textOnly) {
            val lp = paint(DIM, 0.9 * u)
            if (abs(off) > 0.01) {
                val s = if (off >= 0) 1.0 else -1.0
                line(c, a + nrm * (3 * u * s), da + nrm * (4 * u * s), lp)
                line(c, b + nrm * (3 * u * s), db + nrm * (4 * u * s), lp)
            }
            line(c, da, db, lp)
            if (style == DimStyle.ARROWS) {
                if (da.dist(db) > 16 * u) {
                    arrowHead(c, db, da, 6 * u, DIM)
                    arrowHead(c, da, db, 6 * u, DIM)
                }
            } else {
                // شرطة مايلة 45° عند كل طرف (زي الرسم المعماري).
                val dir = (db - da).unit()
                val t = (dir + dir.perpLeft()).unit() * (4 * u)
                val tick = paint(DIM_TEXT, 1.3 * u)
                line(c, da - t, da + t, tick)
                line(c, db - t, db + t, tick)
            }
        }
        var ang = Math.toDegrees(atan2(db.y - da.y, db.x - da.x))
        if (ang > 90) ang -= 180
        if (ang <= -90) ang += 180
        val mid = da.mid(db)
        // الرقم على الجنب البعيد عن السيخ.
        val textOff = if (nrm.y > 0.3) 11 * u else -3 * u
        c.save()
        c.rotate(ang.toFloat(), mid.x.toFloat(), mid.y.toFloat())
        c.drawText(label, mid.x.toFloat(), (mid.y + textOff).toFloat(), tp)
        c.restore()
    }
}
