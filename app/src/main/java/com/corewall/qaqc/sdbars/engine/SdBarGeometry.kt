package com.corewall.qaqc.sdbars.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** نوع الجزء اللي عليه بُعد في السيخ. */
enum class SegKind { LEG, START_HOOK, END_HOOK, DIAMETER }

/**
 * جزء من السيخ عليه رقم: من [a] لـ[b] في إحداثيات العالم (مم).
 * [value] الرقم اللي بيتكتب (البُعد الحقيقي، مش طول الخط على الشاشة).
 * [anchor] منتصف الجزء — للقوس بيبقى على القوس نفسه.
 */
data class BarSeg(
    val kind: SegKind,
    val index: Int,
    val a: Pt,
    val b: Pt,
    val anchor: Pt,
    val value: Double
)

/** شكل السيخ المرسوم: خط متصل بنقطه + الأجزاء اللي عليها أبعاد. */
data class BarPath(val points: List<Pt>, val segs: List<BarSeg>) {
    val bounds: Bounds get() = Bounds.of(points)
    val centroid: Pt
        get() = if (points.isEmpty()) Pt(0.0, 0.0)
        else Pt(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size)
}

data class Bounds(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    val width get() = maxX - minX
    val height get() = maxY - minY
    val center get() = Pt((minX + maxX) / 2, (minY + maxY) / 2)
    fun union(o: Bounds) = Bounds(
        kotlin.math.min(minX, o.minX), kotlin.math.min(minY, o.minY),
        max(maxX, o.maxX), max(maxY, o.maxY)
    )
    fun inflate(d: Double) = Bounds(minX - d, minY - d, maxX + d, maxY + d)
    fun contains(p: Pt) = p.x in minX..maxX && p.y in minY..maxY

    companion object {
        fun of(points: List<Pt>): Bounds {
            if (points.isEmpty()) return Bounds(0.0, 0.0, 0.0, 0.0)
            var a = points[0].x; var b = points[0].y; var c = a; var d = b
            for (p in points) {
                if (p.x < a) a = p.x; if (p.y < b) b = p.y
                if (p.x > c) c = p.x; if (p.y > d) d = p.y
            }
            return Bounds(a, b, c, d)
        }
    }
}

fun dirOf(deg: Double): Pt {
    val r = Math.toRadians(deg)
    return Pt(cos(r), sin(r))
}

/**
 * بيحوّل بيانات السيخ (أضلاع + زوايا + خطاطيف) لشكل مرسوم بالمليمتر.
 *
 * الشكل بيترسم بالأبعاد الخارجية بأركان حادة — نفس رسم كشوف الـBBS. حساب
 * طول القص الحقيقي (بنصف قطر الثني) في [SdCutting]، مش هنا.
 */
object SdBarGeometry {

    /** الخطاطيف بتتني لجوّه الشكل: نفس اتجاه أغلب اللفّات. */
    fun hookSide(bar: SdBar): Double {
        val s = bar.bends.sum()
        return if (s < 0) -1.0 else 1.0
    }

    fun path(bar: SdBar): BarPath {
        val raw = localPath(bar)
        // المعكوس: انعكاس في الإطار المحلي (y ← −y) قبل الدوران.
        val local = if (!bar.mirrored) raw else BarPath(
            raw.points.map { Pt(it.x, -it.y) },
            raw.segs.map { it.copy(a = Pt(it.a.x, -it.a.y), b = Pt(it.b.x, -it.b.y), anchor = Pt(it.anchor.x, -it.anchor.y)) }
        )
        val rot = bar.rotationDeg
        if (rot == 0.0 && bar.origin == Pt(0.0, 0.0)) return local
        fun tf(p: Pt): Pt {
            val r = Math.toRadians(rot)
            val c = cos(r); val s = sin(r)
            return Pt(p.x * c - p.y * s + bar.origin.x, p.x * s + p.y * c + bar.origin.y)
        }
        return BarPath(
            local.points.map(::tf),
            local.segs.map { it.copy(a = tf(it.a), b = tf(it.b), anchor = tf(it.anchor)) }
        )
    }

    /** الشكل في إطاره المحلي: البداية عند (0,0) والاتجاه الأول على +X. */
    fun localPath(bar: SdBar): BarPath {
        if (bar.shape == BarShape.CIRCULAR) return circle(bar)

        val pts = mutableListOf(Pt(0.0, 0.0))
        val segs = mutableListOf<BarSeg>()
        var pos = Pt(0.0, 0.0)
        var heading = 0.0

        bar.legs.forEachIndexed { i, leg ->
            if (leg.isArc) {
                val sweep = leg.arcSweepDeg!!
                val r = abs(leg.arcRadius!!)
                val sign = if (sweep >= 0) 1.0 else -1.0
                val center = pos + dirOf(heading).perpLeft() * (r * sign)
                val startAng = Math.toDegrees(kotlin.math.atan2(pos.y - center.y, pos.x - center.x))
                val n = max(4, (abs(sweep) / 5).toInt())
                val start = pos
                var mid = pos
                for (k in 1..n) {
                    val a = startAng + sweep * k / n
                    val p = center + dirOf(a) * r
                    pts += p
                    if (k == n / 2) mid = p
                }
                pos = pts.last()
                heading += sweep
                segs += BarSeg(SegKind.LEG, i, start, pos, mid, leg.developed())
            } else {
                val start = pos
                pos = pos + dirOf(heading) * leg.length
                pts += pos
                segs += BarSeg(SegKind.LEG, i, start, pos, start.mid(pos), leg.length)
            }
            if (i < bar.bends.size) heading += bar.bends[i]
        }

        val side = hookSide(bar)
        bar.endHook?.let { h ->
            val sgn = if (h.angleDeg < 0) -side else side
            val a = abs(h.angleDeg)
            if (h.type == HookType.CRANK) {
                val incDir = dirOf(heading + sgn * a)
                val p1 = pos + incDir * h.inclineLength()
                val p2 = p1 + dirOf(heading) * h.length
                pts += p1; pts += p2
                // بعد الإزاحة: عمودي من خط السيخ لحد بداية الجزء الموازي.
                val foot = pos + dirOf(heading) * (h.inclineLength() * kotlin.math.cos(Math.toRadians(a)))
                segs += BarSeg(SegKind.END_HOOK, 1, foot, p1, foot.mid(p1), h.offset)
                segs += BarSeg(SegKind.END_HOOK, 0, p1, p2, p1.mid(p2), h.length)
            } else {
                val hd = heading + sgn * a
                val end = pos + dirOf(hd) * h.length
                pts += end
                segs += BarSeg(SegKind.END_HOOK, 0, pos, end, pos.mid(end), h.length)
            }
        }
        bar.startHook?.let { h ->
            val sgn = if (h.angleDeg < 0) -side else side
            val a = abs(h.angleDeg)
            val start = Pt(0.0, 0.0)
            if (h.type == HookType.CRANK) {
                val p1 = start + dirOf(180.0 - sgn * a) * h.inclineLength()
                val p2 = p1 + dirOf(180.0) * h.length
                pts.add(0, p1); pts.add(0, p2)
                val foot = start + dirOf(180.0) * (h.inclineLength() * kotlin.math.cos(Math.toRadians(a)))
                segs.add(0, BarSeg(SegKind.START_HOOK, 1, foot, p1, foot.mid(p1), h.offset))
                segs.add(0, BarSeg(SegKind.START_HOOK, 0, p1, p2, p1.mid(p2), h.length))
            } else {
                val hd = 180.0 - sgn * a
                val end = start + dirOf(hd) * h.length
                pts.add(0, end)
                segs.add(0, BarSeg(SegKind.START_HOOK, 0, start, end, start.mid(end), h.length))
            }
        }
        return BarPath(pts, segs)
    }

    /**
     * خط منتصف السيخ زي ما بيتصنع: كل ركن حاد بيتلف بنصف قطر خط المنتصف
     * (r + d/2) — ده اللي بيدّي الرسم شكل السيخ الحقيقي زي Revit.
     *
     * الأركان الأصغر من [minTurnDeg] مابتتلفّش (دي نقاط تقسيم الأقواس).
     * لو الضلع أقصر من اللفّتين اللي على طرفيه، اللفّة بتصغر بدل ما تعدّي.
     */
    fun filleted(points: List<Pt>, rc: Double, minTurnDeg: Double = 8.0, arcStepDeg: Double = 10.0): List<Pt> {
        if (points.size < 3 || rc <= 0) return points
        val out = mutableListOf(points.first())
        for (i in 1 until points.size - 1) {
            val p0 = points[i - 1]; val p = points[i]; val p1 = points[i + 1]
            val vIn = p - p0; val vOut = p1 - p
            val lIn = vIn.len(); val lOut = vOut.len()
            if (lIn < 1e-9 || lOut < 1e-9) { out += p; continue }
            val u1 = vIn * (1 / lIn); val u2 = vOut * (1 / lOut)
            val cross = u1.x * u2.y - u1.y * u2.x
            val dot = (u1.x * u2.x + u1.y * u2.y).coerceIn(-1.0, 1.0)
            val turn = Math.toDegrees(kotlin.math.atan2(cross, dot))
            val a = abs(turn)
            if (a < minTurnDeg) { out += p; continue }
            // ركن 180° (دبوس شعر) مالوش مماس محدد — بيترسم نص دايرة.
            val half = Math.toRadians(minOf(a, 179.0) / 2)
            var t = rc * kotlin.math.tan(half)
            val limit = minOf(lIn, lOut) / 2
            val r = if (t > limit) { t = limit; limit / kotlin.math.tan(half) } else rc
            val start = p - u1 * t
            val sign = if (turn >= 0) 1.0 else -1.0
            val center = start + u1.perpLeft() * (r * sign)
            val a0 = Math.toDegrees(kotlin.math.atan2(start.y - center.y, start.x - center.x))
            val n = max(2, kotlin.math.ceil(a / arcStepDeg).toInt())
            out += start
            for (k in 1..n) out += center + dirOf(a0 + turn * k / n) * r
        }
        out += points.last()
        return out
    }

    /** ركن ثني: مكانه، واتجاه "جوّه" الزاوية (لمكان رقمها)، وقيمة الثنية. */
    data class BendMark(val index: Int, val at: Pt, val inside: Pt, val angle: Double)

    /**
     * الطرف رايح فين في الرسم: "Up" / "Down" / "Left" / "Right" — للزرار اللي
     * بيقلب الجنش أو التكسيح فوق وتحت.
     */
    fun hookDirection(bar: SdBar, end: Boolean): String? {
        val kind = if (end) SegKind.END_HOOK else SegKind.START_HOOK
        val h = (if (end) bar.endHook else bar.startHook) ?: return null
        val segs = path(bar).segs.filter { it.kind == kind }
        val s = segs.firstOrNull { it.index == if (h.type == HookType.CRANK) 1 else 0 } ?: return null
        val v = s.b - s.a
        return if (abs(v.y) >= abs(v.x)) (if (v.y >= 0) "Up" else "Down") else (if (v.x >= 0) "Right" else "Left")
    }

    fun bendMarks(bar: SdBar): List<BendMark> {
        if (bar.shape == BarShape.CIRCULAR || bar.bends.isEmpty()) return emptyList()
        val legs = path(bar).segs.filter { it.kind == SegKind.LEG }.sortedBy { it.index }
        return bar.bends.indices.mapNotNull { i ->
            val a = legs.getOrNull(i) ?: return@mapNotNull null
            val b = legs.getOrNull(i + 1) ?: return@mapNotNull null
            val back = (a.a - a.b).unit()
            val fwd = (b.b - b.a).unit()
            var inside = back + fwd
            inside = if (inside.len() < 1e-6) back.perpLeft() else inside.unit()
            BendMark(i, a.b, inside, bar.bends[i])
        }
    }

    private fun circle(bar: SdBar): BarPath {
        val d = bar.circleDiameter ?: 0.0
        val r = d / 2
        val n = 72
        val pts = (0..n).map { k -> dirOf(360.0 * k / n) * r }
        val seg = BarSeg(SegKind.DIAMETER, 0, Pt(-r, 0.0), Pt(r, 0.0), Pt(0.0, 0.0), d)
        return BarPath(pts, listOf(seg))
    }
}

/**
 * مكتبة الأشكال: كل شكل بأبعاد مبدئية بتتعدّل بعد كده.
 *
 * الأرقام المبدئية رسم بس، مش قيم هندسية: المهندس بيكتب الأبعاد
 * الحقيقية. أطوال الخطاطيف بتبدأ **صفر** عن قصد — الحساب بيقول إنها
 * ناقصة بدل ما يفترض قيمة تمشي في الجدول من غير ما حد يراجعها.
 */
object SdShapes {

    fun legName(i: Int): String =
        if (i < 26) ('A' + i).toString() else "L${i + 1}"

    fun create(shape: BarShape, mark: String, diameter: Int, quantity: Int, origin: Pt): SdBar {
        val base = SdBar(
            mark = mark, diameter = diameter, shape = shape,
            quantity = quantity, origin = origin
        )
        return when (shape) {
            BarShape.STRAIGHT -> base.copy(legs = listOf(Leg(3000.0)))
            BarShape.L_SHAPE -> base.copy(
                legs = listOf(Leg(1200.0), Leg(600.0)), bends = listOf(90.0), rotationDeg = -90.0
            )
            BarShape.U_SHAPE -> base.copy(
                legs = listOf(Leg(600.0), Leg(1200.0), Leg(600.0)),
                bends = listOf(90.0, 90.0), rotationDeg = -90.0
            )
            BarShape.Z_SHAPE -> base.copy(
                legs = listOf(Leg(600.0), Leg(900.0), Leg(600.0)), bends = listOf(90.0, -90.0)
            )
            BarShape.RECT_STIRRUP -> base.copy(
                legs = listOf(Leg(300.0), Leg(600.0), Leg(300.0), Leg(600.0)),
                bends = listOf(90.0, 90.0, 90.0),
                startHook = Hook(135.0, 0.0), endHook = Hook(135.0, 0.0)
            )
            BarShape.SQUARE_STIRRUP -> base.copy(
                legs = List(4) { Leg(400.0) }, bends = listOf(90.0, 90.0, 90.0),
                startHook = Hook(135.0, 0.0), endHook = Hook(135.0, 0.0)
            )
            BarShape.CLOSED_LINK -> base.copy(
                legs = listOf(Leg(300.0), Leg(600.0), Leg(300.0), Leg(600.0)),
                bends = listOf(90.0, 90.0, 90.0),
                startHook = Hook(90.0, 0.0), endHook = Hook(90.0, 0.0)
            )
            BarShape.OPEN_LINK -> base.copy(
                legs = listOf(Leg(300.0), Leg(600.0), Leg(300.0)),
                bends = listOf(90.0, 90.0), rotationDeg = -90.0,
                startHook = Hook(135.0, 0.0), endHook = Hook(135.0, 0.0)
            )
            BarShape.CIRCULAR -> base.copy(circleDiameter = 1000.0, lap = null)
            BarShape.CUSTOM -> base.copy(
                legs = listOf(Leg(1000.0), Leg(500.0)), bends = listOf(90.0)
            )
        }
    }

    /**
     * أضلاع مربوطة ببعض في الشكل: الكانة المستطيلة A=C وB=D، والمربعة كلها
     * واحد. تعديل ضلع بيعدّل شريكه عشان الشكل مايتكسرش.
     */
    fun linkedLegs(shape: BarShape, index: Int, count: Int): Set<Int> = when (shape) {
        BarShape.RECT_STIRRUP, BarShape.CLOSED_LINK ->
            if (count == 4) setOf(index % 2, index % 2 + 2) else setOf(index)
        BarShape.SQUARE_STIRRUP -> (0 until count).toSet()
        else -> setOf(index)
    }

    fun setLeg(bar: SdBar, index: Int, length: Double): SdBar {
        if (index !in bar.legs.indices) return bar
        val linked = linkedLegs(bar.shape, index, bar.legs.size)
        return bar.copy(legs = bar.legs.mapIndexed { i, leg ->
            if (i in linked && !leg.isArc) leg.copy(length = length)
            else if (i == index && leg.isArc) {
                // القوس: الطول المفرود ثابت النسبة لنصف القطر — بنغيّر نصف القطر.
                val sweep = Math.toRadians(abs(leg.arcSweepDeg!!))
                if (sweep > 1e-9) leg.copy(arcRadius = length / sweep) else leg
            } else leg
        })
    }

    fun setBend(bar: SdBar, index: Int, angle: Double): SdBar =
        if (index !in bar.bends.indices) bar
        else bar.copy(bends = bar.bends.mapIndexed { i, a -> if (i == index) angle else a })

    /**
     * تغيير الشكل بعد الإنشاء: الشكل الجديد بأبعاده المبدئية، بس بياخد
     * أطوال الأضلاع الموجودة في نفس الترتيب، والعلامة والقطر والعدد والمكان.
     */
    fun changeShape(bar: SdBar, shape: BarShape): SdBar {
        if (shape == bar.shape) return bar
        val fresh = create(shape, bar.mark, bar.diameter, bar.quantity, bar.origin)
        val legs = fresh.legs.mapIndexed { i, leg ->
            val old = bar.legs.getOrNull(i)
            if (old != null && !old.isArc && old.length > 0) leg.copy(length = old.length) else leg
        }
        return fresh.copy(
            legs = legs,
            grade = bar.grade,
            element = bar.element,
            notes = bar.notes,
            bendRadius = bar.bendRadius,
            circleDiameter = fresh.circleDiameter?.let { bar.circleDiameter ?: it },
            lap = if (shape == BarShape.CIRCULAR) bar.lap else null
        )
    }

    /**
     * رسم يدوي ← سيخ: كل ضلع في الخط المتصل بيبقى ضلع، والزوايا بينهم
     * بتتحسب من الاتجاهات. الأطوال بتتقرّب لأقرب 1 مم.
     */
    fun fromPolyline(points: List<Pt>, mark: String, diameter: Int, quantity: Int): SdBar? {
        val p = dedupe(points)
        if (p.size < 2) return null
        val legs = mutableListOf<Leg>()
        val headings = mutableListOf<Double>()
        for (i in 0 until p.size - 1) {
            val v = p[i + 1] - p[i]
            legs += Leg(Math.round(v.len()).toDouble())
            headings += Math.toDegrees(kotlin.math.atan2(v.y, v.x))
        }
        val bends = (0 until headings.size - 1).map { i ->
            var d = headings[i + 1] - headings[i]
            while (d > 180) d -= 360
            while (d < -180) d += 360
            Math.round(d * 10) / 10.0
        }
        return SdBar(
            mark = mark, diameter = diameter,
            shape = if (legs.size == 1) BarShape.STRAIGHT else BarShape.CUSTOM,
            quantity = quantity, legs = legs, bends = bends,
            origin = p[0], rotationDeg = headings[0]
        )
    }

    /** قوس مرسوم ← سيخ بضلع قوسي واحد. */
    fun fromArc(arc: SdArc, mark: String, diameter: Int, quantity: Int): SdBar {
        val start = arc.c + dirOf(arc.startDeg) * arc.r
        val tangent = if (arc.sweepDeg >= 0) arc.startDeg + 90 else arc.startDeg - 90
        return SdBar(
            mark = mark, diameter = diameter, shape = BarShape.CUSTOM, quantity = quantity,
            legs = listOf(Leg(arcRadius = arc.r, arcSweepDeg = arc.sweepDeg)),
            origin = start, rotationDeg = tangent
        )
    }

    private fun dedupe(points: List<Pt>): List<Pt> {
        val out = mutableListOf<Pt>()
        for (pt in points) if (out.isEmpty() || out.last().dist(pt) > 0.5) out += pt
        return out
    }
}
