package com.corewall.qaqc.sdbars.engine

/**
 * تفريد حديد التسليح — زي "Reinforcement elevation" في ASD: كل علامة
 * بتترسم لوحدها بره الرسم، بأبعادها وعلامتها وعددها الكلي وطول القص،
 * عشان الورشة تشكّل عليها.
 *
 * رسمة التفريد سيخ بعلم [SdBar.detail]: بيتبع شكل العلامة لما يتعدّل
 * (نفس العلامة = نفس التشكيل)، ومش بيتحسب في الجدول.
 */
object SdDetailing {

    /**
     * رسومات تفريد للعلامات [marks] (أو كل العلامات لو null) اللي لسه
     * مالهاش تفريد — مترتبة صفوف تحت الرسمة الحالية.
     */
    fun create(doc: SdDocument, marks: Set<String>? = null, newId: () -> String): List<SdBarEntity> {
        val detailed = doc.bars.filter { it.bar.detail }.map { it.bar.mark }.toSet()
        val sources = doc.bars.filter { !it.bar.detail }
            .distinctBy { it.bar.mark }
            .filter { (marks == null || it.bar.mark in marks) && it.bar.mark !in detailed }
            .sortedWith { a, b -> SdBbs.naturalCompare(a.bar.mark, b.bar.mark) }
        if (sources.isEmpty()) return emptyList()

        val all = doc.entities.map { SdHit.bounds(it) }.reduceOrNull { x, y -> x.union(y) }
            ?: Bounds(0.0, 0.0, 1000.0, 1000.0)
        val size = maxOf(all.width, all.height, 1000.0)
        val gap = maxOf(size * 0.12, 500.0)
        val rowWidth = maxOf(all.width, 4000.0)

        val out = mutableListOf<SdBarEntity>()
        var x = all.minX
        var rowTop = all.minY - gap
        var rowH = 0.0
        for (src in sources) {
            val bar = src.bar.copy(detail = true, labelOffset = null, description = null, spacing = null, set = null)
            val pb = SdBarGeometry.path(bar).bounds
            if (x > all.minX && x + pb.width > all.minX + rowWidth) {
                x = all.minX
                rowTop -= rowH + gap
                rowH = 0.0
            }
            val shift = Pt(x - pb.minX, rowTop - pb.maxY)
            out += SdBarEntity(newId(), bar.copy(origin = bar.origin + shift))
            x += pb.width + gap
            rowH = maxOf(rowH, pb.height)
        }
        return out
    }
}
