package com.corewall.qaqc.sdbars.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/* ═════════════════════════════════════════════ الالتقاط (Snap) */

enum class SnapKind { NONE, GRID, END, MID, CENTER, ANGLE }

data class SnapResult(val point: Pt, val kind: SnapKind)

/**
 * الالتقاط: نقط الكائنات أولاً (طرف، منتصف، مركز)، وبعدها الشبكة.
 * المسافة بالبكسل عشان الإحساس واحد في أي تكبير.
 */
object SdSnap {

    private val END = SnapKind.END
    private val MID = SnapKind.MID
    private val CENTER = SnapKind.CENTER

    fun snapPoints(e: SdEntity): List<Pair<Pt, SnapKind>> = when (e) {
        is SdLine -> listOf(e.a to END, e.b to END, e.a.mid(e.b) to MID)
        is SdArrow -> listOf(e.a to END, e.b to END)
        is SdPolyline -> e.points.map { it to END } +
            e.points.zipWithNext { a, b -> a.mid(b) to MID }
        is SdRect -> rectCorners(e).map { it to END } + (e.a.mid(e.b) to CENTER)
        is SdCircle -> listOf(e.c to CENTER) +
            (0 until 4).map { e.c + dirOf(it * 90.0) * e.r to END }
        is SdArc -> listOf(
            e.c to CENTER,
            e.c + dirOf(e.startDeg) * e.r to END,
            e.c + dirOf(e.startDeg + e.sweepDeg) * e.r to END
        )
        is SdFreehand -> listOfNotNull(e.points.firstOrNull(), e.points.lastOrNull()).map { it to END }
        is SdText -> listOf(e.at to END)
        is SdDimension -> listOf(e.a to END, e.b to END)
        is SdBarEntity -> {
            val p = SdBarGeometry.path(e.bar)
            if (e.bar.shape == BarShape.CIRCULAR) listOf(e.bar.origin to CENTER)
            else p.points.map { it to END } + p.segs.map { it.anchor to MID }
        }
    }

    fun snap(
        world: Pt,
        doc: SdDocument,
        vp: SdViewport,
        objectSnap: Boolean,
        gridSnap: Boolean,
        gridStep: Double,
        tolPx: Double = 22.0,
        exclude: Set<String> = emptySet()
    ): SnapResult {
        if (objectSnap) {
            val tol = tolPx / vp.scale
            var best: Pair<Pt, SnapKind>? = null
            var bestD = tol
            for (e in doc.entities) {
                if (e.id in exclude) continue
                for (sp in snapPoints(e)) {
                    val d = sp.first.dist(world)
                    // الطرف بيكسب المنتصف لو الاتنين قريبين بنفس القدر.
                    val bias = if (sp.second == SnapKind.END) 0.85 else 1.0
                    if (d * bias < bestD) { bestD = d * bias; best = sp }
                }
            }
            if (best != null) return SnapResult(best.first, best.second)
        }
        if (gridSnap && gridStep > 0) {
            return SnapResult(
                Pt(Math.round(world.x / gridStep) * gridStep, Math.round(world.y / gridStep) * gridStep),
                SnapKind.GRID
            )
        }
        return SnapResult(world, SnapKind.NONE)
    }

    /**
     * اتجاه الخط بيلتقط لمضاعفات 15° لو قريب منها بأقل من [tolDeg] —
     * الأسياخ في الغالب أفقية ورأسية، والصباع مش بيرسم خط مستقيم بالظبط.
     */
    fun snapAngle(from: Pt, to: Pt, stepDeg: Double = 15.0, tolDeg: Double = 4.0): SnapResult {
        val v = to - from
        val len = v.len()
        if (len < 1e-9) return SnapResult(to, SnapKind.NONE)
        val ang = Math.toDegrees(atan2(v.y, v.x))
        val near = Math.round(ang / stepDeg) * stepDeg
        if (abs(ang - near) > tolDeg) return SnapResult(to, SnapKind.NONE)
        return SnapResult(from + dirOf(near) * len, SnapKind.ANGLE)
    }

    fun rectCorners(r: SdRect) = listOf(r.a, Pt(r.b.x, r.a.y), r.b, Pt(r.a.x, r.b.y))
}

/* ═════════════════════════════════════════════ الاختيار (Hit test) */

object SdHit {
    /** تحديد بمستطيل: الكائنات اللي جوّه المستطيل بالكامل. */
    fun inside(doc: SdDocument, a: Pt, b: Pt): List<String> {
        val r = Bounds(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
        return doc.entities.filter {
            val e = bounds(it)
            e.minX >= r.minX && e.maxX <= r.maxX && e.minY >= r.minY && e.maxY <= r.maxY
        }.map { it.id }
    }


    fun distToSeg(p: Pt, a: Pt, b: Pt): Double {
        val ab = b - a
        val l2 = ab.x * ab.x + ab.y * ab.y
        if (l2 < 1e-12) return p.dist(a)
        val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / l2).coerceIn(0.0, 1.0)
        return p.dist(Pt(a.x + ab.x * t, a.y + ab.y * t))
    }

    fun distToPolyline(p: Pt, pts: List<Pt>, closed: Boolean = false): Double {
        if (pts.isEmpty()) return Double.MAX_VALUE
        if (pts.size == 1) return p.dist(pts[0])
        var best = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) best = minOf(best, distToSeg(p, pts[i], pts[i + 1]))
        if (closed) best = minOf(best, distToSeg(p, pts.last(), pts.first()))
        return best
    }

    fun arcPoints(a: SdArc, n: Int = 48): List<Pt> =
        (0..n).map { k -> a.c + dirOf(a.startDeg + a.sweepDeg * k / n) * a.r }

    /** المسافة بالمليمتر من نقطة لكائن. */
    fun distance(p: Pt, e: SdEntity): Double = when (e) {
        is SdLine -> distToSeg(p, e.a, e.b)
        is SdArrow -> distToSeg(p, e.a, e.b)
        is SdPolyline -> distToPolyline(p, e.points, e.closed)
        is SdRect -> distToPolyline(p, SdSnap.rectCorners(e), closed = true)
        is SdCircle -> abs(p.dist(e.c) - e.r)
        is SdArc -> distToPolyline(p, arcPoints(e))
        is SdFreehand -> distToPolyline(p, e.points)
        is SdText -> {
            val w = e.heightMm * 0.6 * e.text.length.coerceAtLeast(1)
            val b = Bounds(e.at.x, e.at.y, e.at.x + w, e.at.y + e.heightMm)
            if (b.contains(p)) 0.0 else distToPolyline(
                p, listOf(Pt(b.minX, b.minY), Pt(b.maxX, b.minY), Pt(b.maxX, b.maxY), Pt(b.minX, b.maxY)), true
            )
        }
        is SdDimension -> {
            val n = (e.b - e.a).unit().perpLeft() * e.offset
            minOf(distToSeg(p, e.a + n, e.b + n), distToSeg(p, e.a, e.a + n), distToSeg(p, e.b, e.b + n))
        }
        is SdBarEntity -> {
            val pts = SdBarGeometry.path(e.bar).points
            var best = distToPolyline(p, pts)
            // المجموعة: آخر سيخ وخط التوزيع بيتداسوا كمان.
            SdBarSets.offsets(e.bar).lastOrNull()?.takeIf { it.len() > 0 }?.let { o ->
                best = minOf(best, distToPolyline(p, pts.map { it + o }))
            }
            SdBarSets.line(e.bar)?.let { (a, b) -> best = minOf(best, distToPolyline(p, listOf(a, b))) }
            best
        }
    }

    /** أعلى كائن تحت اللمسة (آخر واحد اترسم). */
    fun pick(p: Pt, doc: SdDocument, tolMm: Double): SdEntity? =
        doc.entities.asReversed().firstOrNull { distance(p, it) <= tolMm }

    fun bounds(e: SdEntity): Bounds = when (e) {
        is SdLine -> Bounds.of(listOf(e.a, e.b))
        is SdArrow -> Bounds.of(listOf(e.a, e.b))
        is SdPolyline -> Bounds.of(e.points)
        is SdRect -> Bounds.of(listOf(e.a, e.b))
        is SdCircle -> Bounds(e.c.x - e.r, e.c.y - e.r, e.c.x + e.r, e.c.y + e.r)
        is SdArc -> Bounds.of(arcPoints(e))
        is SdFreehand -> Bounds.of(e.points)
        is SdText -> Bounds(e.at.x, e.at.y, e.at.x + e.heightMm * 0.6 * e.text.length, e.at.y + e.heightMm)
        is SdDimension -> {
            val n = (e.b - e.a).unit().perpLeft() * e.offset
            Bounds.of(listOf(e.a, e.b, e.a + n, e.b + n))
        }
        is SdBarEntity -> {
            val b = SdBarGeometry.path(e.bar).bounds
            val last = SdBarSets.offsets(e.bar).last()
            b.union(Bounds(b.minX + last.x, b.minY + last.y, b.maxX + last.x, b.maxY + last.y))
        }
    }

    fun docBounds(doc: SdDocument): Bounds? =
        doc.entities.map(::bounds).reduceOrNull { a, b -> a.union(b) }
}

/* ═════════════════════════════════════════════ التعديل */

object SdTransform {

    fun move(e: SdEntity, d: Pt): SdEntity = when (e) {
        is SdLine -> e.copy(a = e.a + d, b = e.b + d)
        is SdArrow -> e.copy(a = e.a + d, b = e.b + d)
        is SdPolyline -> e.copy(points = e.points.map { it + d })
        is SdRect -> e.copy(a = e.a + d, b = e.b + d)
        is SdCircle -> e.copy(c = e.c + d)
        is SdArc -> e.copy(c = e.c + d)
        is SdFreehand -> e.copy(points = e.points.map { it + d })
        is SdText -> e.copy(at = e.at + d)
        is SdDimension -> e.copy(a = e.a + d, b = e.b + d)
        is SdBarEntity -> e.copy(bar = e.bar.copy(origin = e.bar.origin + d))
    }

    /** نقط التحكّم اللي بتتسحب في وضع الاختيار. */
    fun handles(e: SdEntity): List<Pt> = when (e) {
        is SdLine -> listOf(e.a, e.b)
        is SdArrow -> listOf(e.a, e.b)
        is SdPolyline -> e.points
        is SdRect -> listOf(e.a, e.b)
        is SdCircle -> listOf(e.c + Pt(e.r, 0.0))
        is SdDimension -> listOf(e.a, e.b)
        is SdBarEntity -> SdBarEdit.handles(e.bar)
        else -> emptyList()
    }

    fun moveHandle(e: SdEntity, index: Int, to: Pt): SdEntity = when (e) {
        is SdLine -> if (index == 0) e.copy(a = to) else e.copy(b = to)
        is SdArrow -> if (index == 0) e.copy(a = to) else e.copy(b = to)
        is SdPolyline -> e.copy(points = e.points.mapIndexed { i, p -> if (i == index) to else p })
        is SdRect -> if (index == 0) e.copy(a = to) else e.copy(b = to)
        is SdCircle -> e.copy(r = to.dist(e.c).coerceAtLeast(1.0))
        is SdDimension -> if (index == 0) e.copy(a = to) else e.copy(b = to)
        is SdBarEntity -> SdBarEdit.moveHandle(e, index, to, SdDisplay())
        else -> e
    }

    /** طول خط جديد: النقطة الأولى ثابتة والتانية بتتحرك على نفس الاتجاه. */
    fun setLength(a: Pt, b: Pt, length: Double): Pt = a + (b - a).unit() * length

    /**
     * تعديل رقم بُعد: لو مربوط بخط، الخط نفسه بيتغيّر. بيرجّع الرسمة الجديدة.
     */
    fun setDimensionValue(doc: SdDocument, dim: SdDimension, value: Double): SdDocument {
        if (value <= 0) return doc
        val newB = setLength(dim.a, dim.b, value)
        var out = doc.replace(dim.copy(b = newB, textOverride = null))
        val target = dim.targetId?.let { doc.byId(it) }
        if (target is SdLine) {
            out = out.replace(
                if (target.a.dist(dim.a) < 1e-6) target.copy(b = newB)
                else if (target.b.dist(dim.a) < 1e-6) target.copy(a = newB)
                else target.copy(b = setLength(target.a, target.b, value))
            )
        }
        return out
    }

    /** دوران سيخ حوالين مركزه. */
    fun rotateBar(e: SdBarEntity, byDeg: Double): SdBarEntity {
        val c = SdBarGeometry.path(e.bar).bounds.center
        val r = Math.toRadians(byDeg)
        val o = e.bar.origin - c
        val no = Pt(o.x * cos(r) - o.y * sin(r), o.x * sin(r) + o.y * cos(r)) + c
        return e.copy(bar = e.bar.copy(origin = no, rotationDeg = normDeg(e.bar.rotationDeg + byDeg)))
    }

    /**
     * Mirror حوالين محور بيعدّي بمركز السيخ. [leftRight] = عكس يمين/شمال
     * (محور رأسي)، غير كده فوق/تحت. نفس التشكيل — العلامة مابتتغيّرش.
     */
    fun mirrorBar(e: SdBarEntity, leftRight: Boolean): SdBarEntity {
        val b = e.bar
        val c = SdBarGeometry.path(b).bounds.center
        val o = b.origin
        return if (leftRight) e.copy(bar = b.copy(
            origin = Pt(2 * c.x - o.x, o.y), rotationDeg = normDeg(180.0 - b.rotationDeg), mirrored = !b.mirrored,
            labelOffset = b.labelOffset?.let { Pt(-it.x, it.y) }
        )) else e.copy(bar = b.copy(
            origin = Pt(o.x, 2 * c.y - o.y), rotationDeg = normDeg(-b.rotationDeg), mirrored = !b.mirrored
        ))
    }

    fun normDeg(d: Double): Double {
        var x = d % 360.0
        if (x > 180) x -= 360
        if (x <= -180) x += 360
        return x
    }

    /** قوس من ٣ نقط: بداية، نقطة عليه، نهاية. null لو النقط على خط واحد. */
    fun arcFrom3(p1: Pt, p2: Pt, p3: Pt, id: String): SdArc? {
        val ax = p1.x; val ay = p1.y; val bx = p2.x; val by = p2.y; val cx = p3.x; val cy = p3.y
        val d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
        if (abs(d) < 1e-9) return null
        val ux = ((ax * ax + ay * ay) * (by - cy) + (bx * bx + by * by) * (cy - ay) + (cx * cx + cy * cy) * (ay - by)) / d
        val uy = ((ax * ax + ay * ay) * (cx - bx) + (bx * bx + by * by) * (ax - cx) + (cx * cx + cy * cy) * (bx - ax)) / d
        val c = Pt(ux, uy)
        val r = hypot(ax - ux, ay - uy)
        val a1 = Math.toDegrees(atan2(ay - uy, ax - ux))
        val a2 = Math.toDegrees(atan2(by - uy, bx - ux))
        val a3 = Math.toDegrees(atan2(cy - uy, cx - ux))
        fun ccw(from: Double, to: Double): Double { var s = to - from; while (s < 0) s += 360; return s }
        val s13 = ccw(a1, a3)
        val s12 = ccw(a1, a2)
        val sweep = if (s12 <= s13) s13 else s13 - 360
        return SdArc(id, c, r, a1, sweep)
    }

    /**
     * تبسيط الرسم الحر (Douglas–Peucker): الخط المرسوم بالصباع مئات النقط،
     * والسيخ محتاج أضلاع قليلة واضحة.
     */
    fun simplify(points: List<Pt>, tol: Double): List<Pt> {
        if (points.size < 3) return points
        var maxD = 0.0; var idx = 0
        for (i in 1 until points.size - 1) {
            val d = SdHit.distToSeg(points[i], points.first(), points.last())
            if (d > maxD) { maxD = d; idx = i }
        }
        return if (maxD > tol) {
            simplify(points.subList(0, idx + 1), tol).dropLast(1) + simplify(points.subList(idx, points.size), tol)
        } else listOf(points.first(), points.last())
    }
}

/* ═════════════════════════════════════════════ التراجع والإعادة */

/**
 * تراجع/إعادة بلقطات: كل أمر بيحفظ الرسمة **قبله**. الرسمة immutable،
 * فاللقطة مرجع مش نسخة عميقة — رخيصة حتى مع ١٠٠ خطوة.
 */
class SdHistory(private val limit: Int = 100) {
    private val past = ArrayDeque<SdDocument>()
    private val future = ArrayDeque<SdDocument>()

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(before: SdDocument) {
        past.addLast(before)
        if (past.size > limit) past.removeFirst()
        future.clear()
    }

    fun undo(current: SdDocument): SdDocument? {
        val prev = past.removeLastOrNull() ?: return null
        future.addLast(current)
        return prev
    }

    fun redo(current: SdDocument): SdDocument? {
        val next = future.removeLastOrNull() ?: return null
        past.addLast(current)
        return next
    }

    fun clear() { past.clear(); future.clear() }
}

/* ═════════════════════════════════════════════ أماكن أرقام الأبعاد */

/** مستطيل نص على الشاشة (بكسل). */
data class LabelBox(val cx: Double, val cy: Double, val w: Double, val h: Double) {
    fun overlaps(o: LabelBox) =
        abs(cx - o.cx) * 2 < (w + o.w) && abs(cy - o.cy) * 2 < (h + o.h)
}

object SdLabels {
    /**
     * منع تداخل الأرقام: كل رقم بيتجرّب في مكانه، ولو بيغطي رقم اتحط قبله
     * بيتزق على اتجاه العمودي بتاعه لحد [maxSteps] خطوات.
     */
    fun place(
        boxes: List<LabelBox>,
        pushDirs: List<Pt>,
        stepPx: Double,
        maxSteps: Int = 4
    ): List<LabelBox> {
        val placed = mutableListOf<LabelBox>()
        boxes.forEachIndexed { i, b0 ->
            var b = b0
            var k = 0
            while (k < maxSteps && placed.any { it.overlaps(b) }) {
                k++
                val d = pushDirs[i]
                b = b0.copy(cx = b0.cx + d.x * stepPx * k, cy = b0.cy + d.y * stepPx * k)
            }
            placed += b
        }
        return placed
    }
}
