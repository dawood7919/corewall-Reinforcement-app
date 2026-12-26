package com.corewall.qaqc.sdbars.engine

/**
 * وصف السيخ على الرسم — زي ASD: "13T20 @200".
 * لو المهندس كتب وصف بإيده بيتعرض زي ما هو.
 */
object SdBarText {

    fun auto(bar: SdBar): String =
        "${bar.quantity}T${bar.diameter}" + (bar.spacing?.let { " @${SdCutting.fmt(it)}" } ?: "") +
            (bar.layer.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")

    fun description(bar: SdBar): String = bar.description?.takeIf { it.isNotBlank() } ?: auto(bar)

    /**
     * النص اللي بيتكتب على الرسم. التفريد بيكتب العدد الكلي للعلامة وطول
     * القص: "26T20  L=4200". [totalQty] = إجمالي العلامة في الرسمة.
     */
    fun label(bar: SdBar, totalQty: Int?, std: SdStandard, display: SdDisplay = SdDisplay()): String {
        if (!bar.detail) {
            var t = description(bar)
            if (!display.labelWithLayer && bar.description.isNullOrBlank() && bar.layer.isNotBlank()) t = t.removeSuffix(" ${bar.layer}")
            if (display.labelWithLength) SdCutting.compute(bar, std).value?.let { t += "  L=${SdCutting.fmt(it)}" }
            return t
        }
        val cut = SdCutting.compute(bar, std).value
        return "${totalQty ?: 0}T${bar.diameter}  L=" + (cut?.let { SdCutting.fmt(it) } ?: "?")
    }

    /** المسافة الافتراضية تحت السيخ بالمليمتر لمسافة [px] بكسل على الشاشة ([scale] بكسل/مم). */
    fun liftFor(px: Float, scale: Double): Double = px / scale.coerceAtLeast(1e-9)

    /** الإزاحة الافتراضية: الوصف تحت السيخ بمسافة [lift] (مم بالعالم). */
    fun defaultOffset(lift: Double): Pt = Pt(0.0, -lift)

    /**
     * نص أعلى الوصف بالعالم: نص أسفل حدود السيخ + الإزاحة. الوصف تابع للسيخ:
     * لما السيخ يتحرك الوصف يتحرك معاه، والإزاحة بتتغيّر بس لما تسحبه.
     * [lift] المسافة الافتراضية لو الوصف لسه ماتحركش.
     */
    fun anchor(bar: SdBar, lift: Double): Pt {
        // سيخ عليه توزيع: الوصف على خط التوزيع (زي Multi-rebar annotation في Revit).
        SdBarSets.line(bar)?.let { (a, b) ->
            val mid = a.mid(b)
            val along = (b - a).let { if (it.len() < 1e-9) SdBarSets.worldDir(bar) else it.unit() }
            // جنب الخط من ناحية السيخ نفسه — مايقعش على الخط.
            val side = Pt(-along.y, along.x)
            return mid + (bar.labelOffset ?: (side * (lift * 0.6) + Pt(0.0, lift * 0.25)))
        }
        val b = SdBarGeometry.path(bar).bounds
        val bottom = Pt((b.minX + b.maxX) / 2, b.minY)
        return bottom + (bar.labelOffset ?: defaultOffset(lift))
    }

    /** أقرب نقطة على السيخ للوصف — لخط الإشارة (leader). */
    fun leaderTarget(bar: SdBar, from: Pt): Pt {
        val pts = SdBarGeometry.path(bar).points
        var best = pts.firstOrNull() ?: return from
        var bd = Double.MAX_VALUE
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            val ab = b - a
            val l2 = ab.x * ab.x + ab.y * ab.y
            val t = if (l2 < 1e-12) 0.0 else (((from.x - a.x) * ab.x + (from.y - a.y) * ab.y) / l2).coerceIn(0.0, 1.0)
            val p = a + ab * t
            val d = p.dist(from)
            if (d < bd) { bd = d; best = p }
        }
        return best
    }
}
