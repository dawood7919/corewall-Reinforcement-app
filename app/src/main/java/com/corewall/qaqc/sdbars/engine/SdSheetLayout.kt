package com.corewall.qaqc.sdbars.engine

/** مقاس الورق بالمليمتر (طولي). */
enum class Paper(val wMm: Double, val hMm: Double) { A4(210.0, 297.0), A3(297.0, 420.0) }

/** مستطيل على الورقة بالمليمتر — نقطة الأصل فوق شمال، Y لتحت (زي PDF Canvas). */
data class Box(val x: Double, val y: Double, val w: Double, val h: Double) {
    val right get() = x + w
    val bottom get() = y + h
}

data class SheetSpec(
    val paper: Paper = Paper.A3,
    val landscape: Boolean = true,
    /** 1:N؛ null = أكبر مقياس قياسي يدخّل الرسمة. */
    val scale: Int? = null,
    val includeBbs: Boolean = true
)

data class SheetFrame(
    val width: Double,
    val height: Double,
    val border: Box,
    val drawing: Box,
    val bbs: Box?,
    val notes: Box,
    val title: Box
)

/**
 * تخطيط لوحة التصنيع: إطار، منطقة رسم بمقياس حقيقي، جدول BBS، ملاحظات،
 * وجدول عنوان. حساب خالص — الرسم نفسه في `SdPdfExporter`.
 */
object SdSheetLayout {

    const val MARGIN = 10.0
    const val TITLE_H = 52.0
    const val NOTES_H = 26.0
    const val ROW_H = 6.0
    const val HEADER_H = 8.0

    val STANDARD_SCALES = listOf(1, 2, 5, 10, 15, 20, 25, 30, 40, 50, 75, 100, 150, 200, 250, 500)

    fun frame(spec: SheetSpec): SheetFrame {
        val w = if (spec.landscape) spec.paper.hMm else spec.paper.wMm
        val h = if (spec.landscape) spec.paper.wMm else spec.paper.hMm
        val border = Box(MARGIN, MARGIN, w - 2 * MARGIN, h - 2 * MARGIN)
        val pad = 4.0
        return if (spec.landscape) {
            val rightW = if (spec.includeBbs) border.w * 0.44 else 175.0.coerceAtMost(border.w * 0.5)
            val rightX = border.right - rightW
            val title = Box(rightX, border.bottom - TITLE_H, rightW, TITLE_H)
            val bbs = if (spec.includeBbs) Box(rightX, border.y, rightW, title.y - border.y - pad) else null
            val notes = Box(border.x, border.bottom - NOTES_H, rightX - border.x - pad, NOTES_H)
            val drawing = Box(border.x, border.y, rightX - border.x - pad, notes.y - border.y - pad)
            SheetFrame(w, h, border, drawing, bbs, notes, title)
        } else {
            val title = Box(border.x, border.bottom - TITLE_H, border.w, TITLE_H)
            val notes = Box(border.x, title.y - NOTES_H - pad, border.w, NOTES_H)
            val bbsH = if (spec.includeBbs) border.h * 0.34 else 0.0
            val bbs = if (spec.includeBbs) Box(border.x, notes.y - bbsH - pad, border.w, bbsH) else null
            val drawTop = border.y
            val drawBottom = (bbs?.y ?: notes.y) - pad
            val drawing = Box(border.x, drawTop, border.w, drawBottom - drawTop)
            SheetFrame(w, h, border, drawing, bbs, notes, title)
        }
    }

    /**
     * المقياس: لو المهندس اختار 1:N وبيدخل، بيتستخدم. لو مش داخل أو مفيش
     * اختيار، أصغر N قياسي بيدخّل الرسمة. [fits] بيقول لو اختياره اتغيّر.
     */
    data class ScaleChoice(val denominator: Int, val requested: Int?, val fits: Boolean)

    fun chooseScale(world: Bounds, area: Box, requested: Int?, paddingMm: Double = 8.0): ScaleChoice {
        val aw = (area.w - 2 * paddingMm).coerceAtLeast(1.0)
        val ah = (area.h - 2 * paddingMm).coerceAtLeast(1.0)
        fun ok(n: Int) = world.width / n <= aw && world.height / n <= ah
        if (requested != null && ok(requested)) return ScaleChoice(requested, requested, true)
        val auto = STANDARD_SCALES.firstOrNull(::ok)
            ?: run {
                // أكبر من كل القياسي: أقرب مضاعف 100 بيدخّلها.
                val need = maxOf(world.width / aw, world.height / ah)
                (kotlin.math.ceil(need / 100.0) * 100).toInt()
            }
        return ScaleChoice(auto, requested, requested == null)
    }

    /** عدد صفوف الجدول اللي بتدخل في صندوق. */
    fun rowsFitting(box: Box): Int =
        ((box.h - HEADER_H - ROW_H * 2) / ROW_H).toInt().coerceAtLeast(0)

    /**
     * تقسيم صفوف الجدول على صفحات: الأولى جنب الرسمة، والباقي صفحات تكملة
     * بجدول كامل العرض. سطر الإجمالي محسوب حسابه في آخر صفحة.
     */
    fun paginate(rows: Int, firstPage: Int, nextPages: Int): List<IntRange> {
        if (rows == 0) return listOf(IntRange.EMPTY)
        val out = mutableListOf<IntRange>()
        var start = 0
        // صفحة أولى مافيهاش مكان لجدول = الرسمة لوحدها، والجدول من التانية.
        var cap = if (firstPage > 0) firstPage else { out += IntRange.EMPTY; nextPages.coerceAtLeast(1) }
        while (start < rows) {
            val end = (start + cap).coerceAtMost(rows)
            out += start until end
            start = end
            cap = nextPages.coerceAtLeast(1)
        }
        return out
    }

    /** إطار صفحة التكملة: الجدول بياخد كل المساحة فوق جدول العنوان. */
    fun continuationTable(frame: SheetFrame): Box =
        Box(frame.border.x, frame.border.y, frame.border.w, frame.title.y - frame.border.y - 4.0)
}
