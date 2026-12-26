package com.corewall.qaqc.sdbars.engine

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * توزيع الأسياخ (Rebar Set) زي Revit، والبلاطات، وتعديل نقط السيخ.
 *
 * في Revit السيخ الواحد في الرسم بيمثّل مجموعة: قاعدة توزيع (Layout rule)
 * بتحدد العدد والتباعد على طول مسافة، وطريقة عرض (Presentation) بتحدد
 * أنهي أسياخ تترسم (الكل / الأول والأخير / الأوسط)، وخط توزيع عليه الوصف
 * (Multi-rebar annotation) "26T12 @150". ده نفس شكل لوح الشوب دروينج.
 */

/** قاعدة التوزيع — نفس أسماء Revit. */
@Serializable
enum class LayoutRule(val label: String) {
    MAX_SPACING("Maximum spacing"),
    FIXED_NUMBER("Fixed number"),
    NUMBER_WITH_SPACING("Number with spacing")
}

/** أنهي أسياخ من المجموعة تترسم — نفس Revit. */
@Serializable
enum class Presentation(val label: String) {
    ALL("Show all"),
    FIRST_LAST("Show first and last"),
    MIDDLE("Show middle")
}

/**
 * مجموعة توزيع. [length] مسافة التوزيع من أول سيخ لآخر سيخ (مم).
 * [angleDeg] اتجاه التوزيع في إطار السيخ المحلي (90 = عمودي شمال أول ضلع).
 */
@Serializable
data class BarSet(
    val rule: LayoutRule = LayoutRule.MAX_SPACING,
    val spacing: Double = 200.0,
    val count: Int = 2,
    val length: Double = 2000.0,
    val angleDeg: Double = 90.0,
    val presentation: Presentation = Presentation.FIRST_LAST
)

object SdBarSets {

    /** عدد الأسياخ. أقصى تباعد: ceil(L/s)+1 عشان التباعد الفعلي مايعدّيش s. */
    fun count(s: BarSet): Int = when (s.rule) {
        LayoutRule.MAX_SPACING ->
            if (s.spacing <= 0 || s.length <= 0) 1 else ceil(s.length / s.spacing - 1e-9).toInt() + 1
        LayoutRule.FIXED_NUMBER -> s.count.coerceAtLeast(1)
        LayoutRule.NUMBER_WITH_SPACING -> s.count.coerceAtLeast(1)
    }

    /** مسافة التوزيع الفعلية. */
    fun length(s: BarSet): Double = when (s.rule) {
        LayoutRule.NUMBER_WITH_SPACING -> (count(s) - 1) * s.spacing.coerceAtLeast(0.0)
        else -> s.length.coerceAtLeast(0.0)
    }

    /** التباعد الفعلي بين محاور الأسياخ. */
    fun actualSpacing(s: BarSet): Double {
        val n = count(s)
        return if (n <= 1) 0.0 else length(s) / (n - 1)
    }

    /** التباعد اللي بيتكتب في الوصف (@150): المكتوب للأقصى/العدد بتباعد، والفعلي للعدد الثابت. */
    fun labelSpacing(s: BarSet): Double = when (s.rule) {
        LayoutRule.FIXED_NUMBER -> actualSpacing(s)
        else -> s.spacing
    }

    /** اتجاه التوزيع في العالم (وحدة). */
    fun worldDir(bar: SdBar): Pt {
        val s = bar.set ?: return Pt(0.0, 1.0)
        var d = dirOf(s.angleDeg)
        if (bar.mirrored) d = Pt(d.x, -d.y)
        val r = Math.toRadians(bar.rotationDeg)
        return Pt(d.x * cos(r) - d.y * sin(r), d.x * sin(r) + d.y * cos(r))
    }

    /** زاوية محلية تدّي اتجاه عالمي [world] لسيخ بالدوران والعكس دول. */
    fun localAngleFor(world: Pt, rotationDeg: Double, mirrored: Boolean): Double {
        val r = Math.toRadians(-rotationDeg)
        var d = Pt(world.x * cos(r) - world.y * sin(r), world.x * sin(r) + world.y * cos(r))
        if (mirrored) d = Pt(d.x, -d.y)
        return Math.toDegrees(kotlin.math.atan2(d.y, d.x))
    }

    /** إزاحات كل الأسياخ (العالم) من السيخ الأول. */
    fun offsets(bar: SdBar): List<Pt> {
        val s = bar.set ?: return listOf(Pt(0.0, 0.0))
        val n = count(s)
        val step = actualSpacing(s)
        val d = worldDir(bar)
        return (0 until n).map { d * (it * step) }
    }

    /** الأسياخ اللي بتترسم حسب طريقة العرض. */
    fun visible(bar: SdBar): List<Int> {
        val s = bar.set ?: return listOf(0)
        val n = count(s)
        return when (s.presentation) {
            Presentation.ALL -> (0 until n).toList()
            Presentation.FIRST_LAST -> listOf(0, n - 1).distinct()
            Presentation.MIDDLE -> listOf(n / 2)
        }
    }

    /**
     * خط التوزيع: من نص أطول ضلع في أول سيخ لنفس النقطة في آخر سيخ.
     * عليه شرط عند كل سيخ والوصف — زي Multi-rebar annotation.
     */
    fun line(bar: SdBar): Pair<Pt, Pt>? {
        val s = bar.set ?: return null
        val segs = SdBarGeometry.path(bar).segs.filter { it.kind == SegKind.LEG || it.kind == SegKind.DIAMETER }
        val main = segs.maxByOrNull { it.a.dist(it.b) } ?: return null
        val a = main.a.mid(main.b)
        return a to (a + worldDir(bar) * length(s))
    }

    /** السيخ بعد ضبط العدد والتباعد من قاعدة التوزيع — بيتنادى مع كل تعديل. */
    fun normalize(bar: SdBar): SdBar {
        val s = bar.set ?: return bar
        val n = count(s)
        val sp = labelSpacing(s)
        val q = if (bar.quantity == n) bar.quantity else n
        val spacing = Math.round(sp * 10) / 10.0
        return if (q == bar.quantity && spacing == bar.spacing) bar else bar.copy(quantity = q, spacing = spacing)
    }

    /** مجموعة جديدة على سيخ: التوزيع عمودي على أول ضلع. */
    fun defaultFor(bar: SdBar, spacing: Double, length: Double, presentation: Presentation): BarSet =
        BarSet(LayoutRule.MAX_SPACING, spacing, 2, length, 90.0, presentation)
}

/** تعديل السيخ بالصوابع: مقابض نقط الثني، ومقبض نهاية التوزيع. */
object SdBarEdit {

    /** نقط أركان الأضلاع (العالم) — من غير الخطاطيف. فاضية للأقواس والدائري. */
    fun vertices(bar: SdBar): List<Pt> {
        if (bar.shape == BarShape.CIRCULAR || bar.legs.any { it.isArc } || bar.legs.isEmpty()) return emptyList()
        val legs = SdBarGeometry.path(bar).segs.filter { it.kind == SegKind.LEG }.sortedBy { it.index }
        if (legs.isEmpty()) return emptyList()
        return listOf(legs.first().a) + legs.map { it.b }
    }

    fun handles(bar: SdBar): List<Pt> {
        val v = vertices(bar)
        val end = SdBarSets.line(bar)?.second
        return if (end != null) v + end else v
    }

    /** تقريب الأطوال والزوايا لخطوات الرسم (مثلاً 10 مم و5°). */
    fun roundShape(bar: SdBar, lengthStep: Double, angleStep: Double): SdBar {
        fun r(v: Double, step: Double) = if (step <= 0) v else Math.round(v / step) * step
        return bar.copy(
            legs = bar.legs.map { if (it.isArc) it else it.copy(length = r(it.length, lengthStep).coerceAtLeast(lengthStep.coerceAtLeast(1.0))) },
            bends = bar.bends.map { b -> r(b, angleStep).let { if (it == 0.0 && b != 0.0) b else it } }
        )
    }

    /**
     * تحريك مقبض. [index] < عدد الأركان = ركن (الأضلاع والزوايا بتتحسب من
     * جديد والخطاطيف بتفضل في نفس الناحية)، غير كده = نهاية خط التوزيع.
     */
    fun moveHandle(e: SdBarEntity, index: Int, to: Pt, display: SdDisplay): SdBarEntity {
        val bar = e.bar
        val v = vertices(bar)
        if (index < v.size) return e.copy(bar = moveVertex(bar, v, index, to, display))
        val s = bar.set ?: return e
        val line = SdBarSets.line(bar) ?: return e
        val dir = SdBarSets.worldDir(bar)
        val proj = (to.x - line.first.x) * dir.x + (to.y - line.first.y) * dir.y
        val step = display.lengthStep.coerceAtLeast(1.0)
        val len = (Math.round(proj.coerceAtLeast(0.0) / step) * step)
        val ns = when (s.rule) {
            LayoutRule.NUMBER_WITH_SPACING ->
                s.copy(count = (if (s.spacing > 0) (len / s.spacing).roundToInt() + 1 else 1).coerceAtLeast(1))
            else -> s.copy(length = len)
        }
        return e.copy(bar = SdBarSets.normalize(bar.copy(set = ns)))
    }

    private fun moveVertex(bar: SdBar, v: List<Pt>, index: Int, to: Pt, display: SdDisplay): SdBar {
        val pts = v.toMutableList().also { it[index] = to }
        val raw = SdShapes.fromPolyline(pts, bar.mark, bar.diameter, bar.quantity) ?: return bar
        if (raw.legs.size != bar.legs.size) return bar // ركن اتلغى (نقطتين على بعض)
        // من غير تقريب الضلع/الزاوية اللي مش بتتحرك: نقرب بس اللي اتغيّر.
        val rounded = roundShape(raw, display.lengthStep, display.angleStep)
        val legs = raw.legs.indices.map { i ->
            val touched = i == index || i == index - 1
            if (touched) rounded.legs[i] else bar.legs[i]
        }
        val bends = raw.bends.indices.map { i ->
            val touched = i in (index - 2)..index
            if (touched) rounded.bends[i] else if (bar.mirrored) -bar.bends[i] else bar.bends[i]
        }
        // الخطاطيف: نفس الناحية في العالم بعد ما الإطار المحلي اتغيّر.
        fun side(bends: List<Double>) = if (bends.sum() < 0) -1.0 else 1.0
        val oldSide = side(bar.bends)
        val newSide = side(bends)
        fun keepHook(h: Hook?): Hook? = h?.let {
            val sgn = if (it.angleDeg < 0) -oldSide else oldSide
            val world = if (bar.mirrored) -sgn else sgn
            it.copy(angleDeg = if (world == newSide) abs(it.angleDeg) else -abs(it.angleDeg))
        }
        // البداية: لو اتحرك أول ركن، الأصل والدوران بيتغيّروا.
        val origin = pts[0]
        val rot = raw.rotationDeg
        val worldDir = bar.set?.let { SdBarSets.worldDir(bar) }
        return bar.copy(
            shape = if (bar.legs.size == 1) BarShape.STRAIGHT else if (bar.shape == BarShape.CUSTOM) BarShape.CUSTOM else bar.shape,
            legs = legs, bends = bends, origin = origin, rotationDeg = rot, mirrored = false,
            startHook = keepHook(bar.startHook), endHook = keepHook(bar.endHook),
            set = bar.set?.let { s -> s.copy(angleDeg = SdBarSets.localAngleFor(worldDir!!, rot, false)) }
        )
    }

    /** دوران السيخ (والتوزيع معاه) حوالين مركزه. */
    fun rotate(e: SdBarEntity, byDeg: Double): SdBarEntity = SdTransform.rotateBar(e, byDeg)
}

// ═════════════════════════════════════════════ البلاطات

@Serializable
enum class SlabKind { SLAB, OPENING }

/** بيانات بلاطة على Polyline مقفول: الاسم والسُمك والغطاء الخرساني. */
@Serializable
data class SlabInfo(
    val kind: SlabKind = SlabKind.SLAB,
    val name: String = "S1",
    val thickness: Double = 200.0,
    val cover: Double = 25.0
)

/** طبقة التسليح — B1 السفلي الخارجي … T1 العلوي الخارجي. */
@Serializable
enum class SlabLayer(val code: String, val label: String, val top: Boolean) {
    B1("B1", "Bottom — outer layer", false),
    B2("B2", "Bottom — second layer", false),
    T1("T1", "Top — outer layer", true),
    T2("T2", "Top — second layer", true)
}

/** أطراف أسياخ البلاطة. */
@Serializable
enum class SlabBarEnds(val label: String) {
    STRAIGHT("Straight"),
    HOOKS("90° hooks (leg = h − 2·cover)")
}

/**
 * تسليح البلاطة زي الشوب دروينج: سيخ واحد مرسوم بطول البلاطة ناقص
 * الغطاء من الناحيتين، ومجموعة توزيع على العرض كله (أول سيخ وآخر سيخ على
 * بُعد الغطاء + نص القطر من الحرف)، وعليه "26T12 @150 B1".
 *
 * للبلاطة الغير مستطيلة الحساب على المستطيل اللي حواليها — الفتحات
 * والأركان المقصوصة بتتظبط يدوي بعد كده.
 */
object SdSlabs {

    fun generate(
        slab: SdPolyline,
        info: SlabInfo,
        alongX: Boolean,
        layer: SlabLayer,
        diameter: Int,
        spacing: Double,
        ends: SlabBarEnds,
        presentation: Presentation,
        mark: String
    ): SdBar? {
        if (slab.points.size < 3) return null
        val b = Bounds.of(slab.points)
        val c = info.cover
        val d = diameter.toDouble()
        val span = (if (alongX) b.width else b.height) - 2 * c
        val across = (if (alongX) b.height else b.width) - 2 * c - d
        if (span <= 0 || across < 0 || spacing <= 0) return null
        val legLen = Math.round(span).toDouble()
        val hookLeg = info.thickness - 2 * c
        val hooks = ends == SlabBarEnds.HOOKS && hookLeg > 0
        val origin = if (alongX) Pt(b.minX + c, b.minY + c + d / 2) else Pt(b.minX + c + d / 2, b.minY + c)
        val base = SdBar(
            mark = mark, diameter = diameter, shape = BarShape.STRAIGHT, quantity = 1,
            legs = listOf(Leg(legLen)), origin = origin, rotationDeg = if (alongX) 0.0 else 90.0,
            // في المسقط الجنش بيبان ناحية جوّه البلاطة.
            startHook = if (hooks) Hook(90.0, Math.round(hookLeg).toDouble()) else null,
            endHook = if (hooks) Hook(90.0, Math.round(hookLeg).toDouble()) else null,
            layer = layer.code,
            set = BarSet(LayoutRule.MAX_SPACING, spacing, 2, Math.round(across).toDouble(),
                if (alongX) 90.0 else -90.0, presentation)
        )
        return SdBarSets.normalize(base)
    }
}
