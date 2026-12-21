package com.corewall.qaqc.sdbars.engine

/**
 * وصف السيخ على الرسم — زي ASD: "13T20 @200".
 * لو المهندس كتب وصف بإيده بيتعرض زي ما هو.
 */
object SdBarText {

    fun auto(bar: SdBar): String =
        "${bar.quantity}T${bar.diameter}" + (bar.spacing?.let { " @${SdCutting.fmt(it)}" } ?: "")

    fun description(bar: SdBar): String = bar.description?.takeIf { it.isNotBlank() } ?: auto(bar)

    /**
     * المسافة الافتراضية تحت السيخ على الشاشة (~60dp) بالمليمتر — بعد أرقام
     * الأبعاد اللي تحت السيخ عشان مايتداخلوش. [scale] بكسل لكل مم.
     */
    fun liftFor(scale: Double, dp: Float): Double = 60.0 * dp / scale.coerceAtLeast(1e-9)

    /** الإزاحة الافتراضية: الوصف تحت السيخ بمسافة [lift] (مم بالعالم). */
    fun defaultOffset(lift: Double): Pt = Pt(0.0, -lift)

    /**
     * نص أعلى الوصف بالعالم: نص أسفل حدود السيخ + الإزاحة. الوصف تابع للسيخ:
     * لما السيخ يتحرك الوصف يتحرك معاه، والإزاحة بتتغيّر بس لما تسحبه.
     * [lift] المسافة الافتراضية لو الوصف لسه ماتحركش.
     */
    fun anchor(bar: SdBar, lift: Double): Pt {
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
