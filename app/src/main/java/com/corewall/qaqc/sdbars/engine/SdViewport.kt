package com.corewall.qaqc.sdbars.engine

import kotlin.math.ln
import kotlin.math.pow

/**
 * التحويل بين العالم (مم، Y لفوق) والشاشة (بكسل، Y لتحت).
 *
 *     sx = x·scale + tx
 *     sy = −y·scale + ty
 *
 * [scale] بكسل لكل مليمتر. ده المكان **الوحيد** اللي الشاشة بتقابل فيه
 * الهندسة: الكائنات متخزّنة بالمليمتر، والتكبير بيغيّر [scale] بس.
 */
data class SdViewport(val scale: Double = 0.2, val tx: Double = 0.0, val ty: Double = 0.0) {

    fun toScreen(p: Pt): Pt = Pt(p.x * scale + tx, -p.y * scale + ty)
    fun toWorld(sx: Double, sy: Double): Pt = Pt((sx - tx) / scale, -(sy - ty) / scale)
    fun toWorld(s: Pt): Pt = toWorld(s.x, s.y)

    fun pan(dx: Double, dy: Double) = copy(tx = tx + dx, ty = ty + dy)

    /** تكبير حوالين نقطة على الشاشة — النقطة اللي تحت الصوابع بتفضل مكانها. */
    fun zoomAt(factor: Double, sx: Double, sy: Double): SdViewport {
        val ns = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val f = ns / scale
        return SdViewport(ns, sx - (sx - tx) * f, sy - (sy - ty) * f)
    }

    /** مقياس الشاشة الحالي كنسبة رسم (1:N) على شاشة ~160dpi. */
    companion object {
        const val MIN_SCALE = 0.002
        const val MAX_SCALE = 40.0

        fun fit(b: Bounds, width: Double, height: Double, marginPx: Double = 48.0): SdViewport {
            val w = (width - 2 * marginPx).coerceAtLeast(10.0)
            val h = (height - 2 * marginPx).coerceAtLeast(10.0)
            val bw = b.width.coerceAtLeast(100.0)
            val bh = b.height.coerceAtLeast(100.0)
            val s = minOf(w / bw, h / bh).coerceIn(MIN_SCALE, MAX_SCALE)
            val c = b.center
            return SdViewport(s, width / 2 - c.x * s, height / 2 + c.y * s)
        }

        /**
         * مسافة الشبكة: أصغر خطوة "مستديرة" (1، 2، 5 × 10ⁿ مم) بتطلع على
         * الشاشة [minPx] بكسل على الأقل. كده الشبكة مقروءة في أي تكبير.
         */
        fun gridStep(scale: Double, minPx: Double = 24.0): Double {
            val raw = minPx / scale
            val exp = kotlin.math.floor(ln(raw) / ln(10.0))
            val base = 10.0.pow(exp)
            for (m in listOf(1.0, 2.0, 5.0, 10.0)) if (base * m >= raw) return base * m
            return base * 10
        }
    }
}
