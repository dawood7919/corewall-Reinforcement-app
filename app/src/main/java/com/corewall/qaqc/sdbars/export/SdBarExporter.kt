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
 * تصدير أسياخ مختارة (واحد أو أكتر) كصورة PNG عالية الدقة أو PDF.
 *
 * مرسوم من الهندسة نفسها — مش لقطة شاشة: السيخ بسُمكه الحقيقي وثنياته
 * بنصف قطرها الحقيقي، والأبعاد والزوايا والوصف (13T20 @200).
 */
object SdBarExporter {

    /** أطول ضلع في الصورة بالبكسل. 4000 = واضحة جداً حتى لو اتطبعت A3. */
    const val IMAGE_LONG_SIDE = 4000

    private val STEEL_DARK = Color.rgb(43, 54, 64)
    private val STEEL_MID = Color.rgb(111, 128, 143)
    private val STEEL_LIGHT = Color.rgb(211, 220, 228)
    private val DIM = Color.rgb(55, 71, 79)
    private val DIM_TEXT = Color.rgb(13, 71, 161)
    private val ANGLE = Color.rgb(106, 27, 154)
    private val DESC = Color.rgb(20, 20, 20)
    private val MUTED = Color.rgb(110, 120, 130)

    fun exportPng(bars: List<SdBar>, std: SdStandard, title: String, out: File): File {
        val world = worldBounds(bars)
        val aspect = world.width / world.height
        val (w, h) = if (aspect >= 1) IMAGE_LONG_SIDE to max(800, (IMAGE_LONG_SIDE / aspect).toInt() + 260)
        else max(800, (IMAGE_LONG_SIDE * aspect).toInt()) to IMAGE_LONG_SIDE + 260
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            val u = max(w, h) / 1000.0
            render(c, bars, std, world, Box(0.0, 0.0, w.toDouble(), h.toDouble()), u, title)
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
        return out
    }

    /** PDF مقاس A4 أو A3 عرضي — صفحة واحدة، كل الأسياخ المختارة. */
    fun exportPdf(bars: List<SdBar>, std: SdStandard, title: String, out: File, a3: Boolean = false): File {
        val wPt = if (a3) 1191 else 842
        val hPt = if (a3) 842 else 595
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, 1).create())
            val u = max(wPt, hPt) / 1000.0
            render(page.canvas, bars, std, worldBounds(bars), Box(0.0, 0.0, wPt.toDouble(), hPt.toDouble()), u, title)
            pdf.finishPage(page)
            out.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
        return out
    }

    /** حدود الأسياخ ووصفها، بهامش للأرقام. */
    /** مسافة الوصف الافتراضية تحت السيخ في التصدير: 8% من حجم الأسياخ. */
    fun lift(bars: List<SdBar>): Double {
        val b = bars.map { SdBarGeometry.path(it).bounds }.reduceOrNull { x, y -> x.union(y) } ?: return 150.0
        return max(max(b.width, b.height) * 0.08, 120.0)
    }

    fun worldBounds(bars: List<SdBar>): Bounds {
        var b: Bounds? = null
        val lift = lift(bars)
        for (bar in bars) {
            val pb = SdBarGeometry.path(bar).bounds
            val a = SdBarText.anchor(bar, lift)
            // الوصف بيتعلّق تحت النقطة: نسيب مكان لسطر النص.
            val withLabel = pb.union(Bounds(a.x, a.y - lift * 0.6, a.x, a.y))
            b = b?.union(withLabel) ?: withLabel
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
    private fun render(c: Canvas, bars: List<SdBar>, std: SdStandard, world: Bounds, page: Box, u: Double, title: String) {
        // شريط عنوان صغير فوق.
        val headH = 34 * u
        val tp = text(13 * u, DESC, bold = true)
        c.drawText(title, (18 * u).toFloat(), (22 * u).toFloat(), tp)
        val sub = "${bars.size} bar(s) · " + bars.joinToString("  ") { "${it.mark}: ${SdBarText.description(it)}" }
        c.drawText(ellipsize(sub, text(9 * u, MUTED), page.w - 36 * u), (18 * u).toFloat(), (31 * u).toFloat(), text(9 * u, MUTED))

        val area = Box(page.x + 10 * u, page.y + headH, page.w - 20 * u, page.h - headH - 10 * u)
        val k = minOf(area.w / world.width, area.h / world.height)
        val ox = area.x + (area.w - world.width * k) / 2
        val oy = area.y + (area.h - world.height * k) / 2
        fun px(p: Pt) = Pt(ox + (p.x - world.minX) * k, oy + (world.maxY - p.y) * k)

        val labelLift = lift(bars)
        for (bar in bars) drawBar(c, bar, std, ::px, k, u, labelLift)
    }

    private fun drawBar(c: Canvas, bar: SdBar, std: SdStandard, px: (Pt) -> Pt, k: Double, u: Double, labelLift: Double) {
        val path = SdBarGeometry.path(bar)
        val d = bar.diameter.toDouble()
        val r = bar.bendRadius ?: std.radiusFor(bar.diameter)
        val centre = if (bar.shape == BarShape.CIRCULAR) path.points else SdBarGeometry.filleted(path.points, r + d / 2)
        val pts = centre.map(px)
        val w = max(d * k, 2.2 * u)

        // ── السيخ: ظل أسطواني + ريش
        stroke(c, pts, STEEL_DARK, w)
        stroke(c, pts, STEEL_MID, w * 0.72)
        stroke(c, pts, STEEL_LIGHT, w * 0.26)
        if (w > 5 * u) ribs(c, pts, w, 0.65 * d * k)

        // ── الأبعاد (خارج الشكل)
        val cen = px(path.centroid)
        val off = 16 * u
        val dimP = paint(DIM, 0.9 * u)
        val tP = text(10 * u, DIM_TEXT, bold = true, align = Paint.Align.CENTER)
        val unit = if (std.showUnits) " mm" else ""
        for (s in path.segs) {
            val a = px(s.a); val b = px(s.b)
            if (s.kind == SegKind.DIAMETER) {
                dimension(c, a, b, Pt(0.0, -1.0), 0.0, SdCutting.fmt(s.value) + unit, dimP, tP, u)
                continue
            }
            if (a.dist(b) < 4 * u) continue
            var nrm = (b - a).unit().perpLeft()
            val mid = px(s.anchor)
            if ((mid.x - cen.x) * nrm.x + (mid.y - cen.y) * nrm.y < 0) nrm = nrm * -1.0
            dimension(c, a, b, nrm, off + w / 2, SdCutting.fmt(s.value) + unit, dimP, tP, u)
        }

        // ── زوايا الثني جوّه الأركان
        val aP = text(9.5 * u, ANGLE, bold = true, align = Paint.Align.CENTER)
        for (bm in SdBarGeometry.bendMarks(bar)) {
            val v = px(bm.at)
            val inside = Pt(bm.inside.x, -bm.inside.y)
            val at = v + inside * (24 * u + w)
            c.drawText("${SdCutting.fmt(abs(bm.angle))}°", at.x.toFloat(), (at.y + 3.5 * u).toFloat(), aP)
        }

        // ── الوصف تحت السيخ: "B01  13T20 @200" — وخط إشارة لو اتسحب بعيد.
        val anchorW = SdBarText.anchor(bar, labelLift)
        val a = px(anchorW)
        val label = SdBarText.description(bar)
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

    private fun stroke(c: Canvas, pts: List<Pt>, color: Int, w: Double) {
        if (pts.size < 2) return
        val path = Path()
        path.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
        for (i in 1 until pts.size) path.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
        c.drawPath(path, paint(color, w))
    }

    private fun ribs(c: Canvas, pts: List<Pt>, w: Double, step: Double) {
        if (step <= 0.5) return
        val p = paint(Color.argb(150, 43, 54, 64), max(0.8, w * 0.09))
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

    private fun dimension(c: Canvas, a: Pt, b: Pt, nrm: Pt, off: Double, label: String, line: Paint, tp: Paint, u: Double) {
        val da = a + nrm * off; val db = b + nrm * off
        if (off > 0.01) {
            c.drawLine((a + nrm * (3 * u)).x.toFloat(), (a + nrm * (3 * u)).y.toFloat(), (da + nrm * (4 * u)).x.toFloat(), (da + nrm * (4 * u)).y.toFloat(), line)
            c.drawLine((b + nrm * (3 * u)).x.toFloat(), (b + nrm * (3 * u)).y.toFloat(), (db + nrm * (4 * u)).x.toFloat(), (db + nrm * (4 * u)).y.toFloat(), line)
        }
        c.drawLine(da.x.toFloat(), da.y.toFloat(), db.x.toFloat(), db.y.toFloat(), line)
        if (da.dist(db) > 16 * u) {
            arrowHead(c, db, da, 6 * u, DIM)
            arrowHead(c, da, db, 6 * u, DIM)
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
