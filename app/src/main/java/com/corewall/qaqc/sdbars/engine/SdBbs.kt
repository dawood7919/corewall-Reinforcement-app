package com.corewall.qaqc.sdbars.engine

/**
 * صف في جدول BBS — **محسوب** من سيخ في الرسمة، مش متخزّن لوحده.
 *
 * ده اللي بيضمن إن الجدول دايماً بيمثّل الرسمة: مفيش نسخة تانية من البيانات
 * ممكن تتأخر عنها. أي تعديل في السيخ = صف جديد في نفس اللحظة.
 */
data class BbsRow(
    val no: Int,
    /** الكائنات اللي الصف جاي منها (أكتر من واحد لو الصفوف متجمّعة). */
    val entityIds: List<String>,
    val mark: String,
    val shape: BarShape,
    val diameter: Int,
    val dimensions: String,
    val quantity: Int,
    val cuttingLength: Double?,
    val unitWeight: Double,
    val element: String,
    val status: CutStatus
) {
    /** الطول الكلي بالمتر؛ null لو طول القص ناقص. */
    val totalLengthM: Double? get() = cuttingLength?.let { it * quantity / 1000.0 }
    val totalWeight: Double? get() = totalLengthM?.let { it * unitWeight }
    val complete: Boolean get() = cuttingLength != null && quantity > 0
}

enum class BbsSort { NO, MARK, DIAMETER, QUANTITY, CUTTING, WEIGHT }

data class BbsQuery(
    val search: String = "",
    val diameter: Int? = null,
    val sort: BbsSort = BbsSort.NO,
    val ascending: Boolean = true,
    val groupSimilar: Boolean = false
)

data class BbsSummary(
    val rows: Int,
    val totalQuantity: Int,
    val totalLengthM: Double,
    val totalWeight: Double,
    val weightByDiameter: Map<Int, Double>,
    val lengthByDiameter: Map<Int, Double>,
    val weightByElement: Map<String, Double>,
    /** صفوف طولها ناقص — مش داخلة في الإجماليات. */
    val incomplete: Int
)

object SdBbs {

    fun dimensionsText(bar: SdBar): String {
        if (bar.shape == BarShape.CIRCULAR) {
            return "D=${bar.circleDiameter?.let(SdCutting::fmt) ?: "?"}" +
                " lap=${bar.lap?.let(SdCutting::fmt) ?: "?"}"
        }
        val parts = mutableListOf<String>()
        bar.startHook?.let { parts += endText("h1", it) }
        bar.legs.forEachIndexed { i, leg ->
            val n = SdShapes.legName(i)
            parts += if (leg.isArc) "$n=R${SdCutting.fmt(leg.arcRadius!!)}/${SdCutting.fmt(leg.arcSweepDeg!!)}°"
            else "$n=${SdCutting.fmt(leg.length)}"
        }
        bar.endHook?.let { parts += endText("h2", it) }
        return parts.joinToString(" ")
    }

    private fun endText(n: String, h: Hook): String =
        if (h.type == HookType.CRANK) "$n=crank ${SdCutting.fmt(h.offset)}/${SdCutting.fmt(h.length)}"
        else "$n=${SdCutting.fmt(h.length)}"

    /**
     * صفوف الرسمة: صف لكل علامة (زي Position في ASD) — النسخ بنفس العلامة
     * بتتجمع أعدادها. رسومات التفريد مش داخلة (دي عرض بس). لو علامة واحدة
     * عليها شكلين مختلفين (كتبت نفس العلامة بإيدك) بيطلعوا صفين.
     */
    fun rows(doc: SdDocument, defaultElement: String = ""): List<BbsRow> {
        val groups = LinkedHashMap<List<Any?>, MutableList<SdBarEntity>>()
        for (e in doc.bars) {
            if (e.bar.detail) continue
            val b = e.bar
            val key = listOf(b.mark, b.diameter, b.grade, b.shape, b.legs, b.bends, b.startHook, b.endHook,
                b.bendRadius, b.circleDiameter, b.lap, b.cuttingOverride)
            groups.getOrPut(key) { mutableListOf() } += e
        }
        val detailIds = doc.bars.filter { it.bar.detail }.groupBy { it.bar.mark }
        return groups.values.mapIndexed { i, g ->
            val bar = g.first().bar
            val cut = SdCutting.compute(bar, doc.standard)
            val q = g.sumOf { it.bar.quantity }
            BbsRow(
                no = i + 1,
                entityIds = g.map { it.id } + (detailIds[bar.mark]?.map { it.id } ?: emptyList()),
                mark = bar.mark,
                shape = bar.shape,
                diameter = bar.diameter,
                dimensions = dimensionsText(bar),
                quantity = q,
                cuttingLength = cut.value,
                unitWeight = SdWeight.unitWeight(bar.diameter),
                element = bar.element.ifBlank { defaultElement },
                status = if (q <= 0) CutStatus.INCOMPLETE else cut.status
            )
        }
    }

    /**
     * تجميع المتشابه: نفس العلامة والقطر والشكل والأبعاد وطول القص والعنصر =
     * صف واحد بعدد مجموع. علامات مختلفة مابتتجمّعش أبداً — العلامة هي اللي
     * الورشة بتطلع بيها.
     */
    fun group(rows: List<BbsRow>): List<BbsRow> =
        rows.groupBy { listOf(it.mark, it.diameter, it.shape, it.dimensions, it.cuttingLength, it.element) }
            .values
            .mapIndexed { i, g ->
                g.first().copy(
                    no = i + 1,
                    entityIds = g.flatMap { it.entityIds },
                    quantity = g.sumOf { it.quantity },
                    status = if (g.all { it.status == CutStatus.OK }) CutStatus.OK
                    else if (g.any { it.status == CutStatus.INCOMPLETE }) CutStatus.INCOMPLETE
                    else CutStatus.OVERRIDDEN
                )
            }

    fun apply(rows: List<BbsRow>, q: BbsQuery): List<BbsRow> {
        var out = if (q.groupSimilar) group(rows) else rows
        if (q.search.isNotBlank()) out = out.filter { it.mark.contains(q.search.trim(), ignoreCase = true) }
        if (q.diameter != null) out = out.filter { it.diameter == q.diameter }
        val cmp: Comparator<BbsRow> = when (q.sort) {
            BbsSort.NO -> compareBy { it.no }
            BbsSort.MARK -> Comparator { a, b -> naturalCompare(a.mark, b.mark) }
            BbsSort.DIAMETER -> compareBy<BbsRow> { it.diameter }.thenBy { it.no }
            BbsSort.QUANTITY -> compareBy<BbsRow> { it.quantity }.thenBy { it.no }
            BbsSort.CUTTING -> compareBy<BbsRow> { it.cuttingLength ?: -1.0 }.thenBy { it.no }
            BbsSort.WEIGHT -> compareBy<BbsRow> { it.totalWeight ?: -1.0 }.thenBy { it.no }
        }
        out = out.sortedWith(if (q.ascending) cmp else cmp.reversed())
        return out
    }

    fun summary(rows: List<BbsRow>): BbsSummary {
        val ok = rows.filter { it.complete }
        return BbsSummary(
            rows = rows.size,
            totalQuantity = rows.sumOf { it.quantity },
            totalLengthM = ok.sumOf { it.totalLengthM!! },
            totalWeight = ok.sumOf { it.totalWeight!! },
            weightByDiameter = ok.groupBy { it.diameter }
                .mapValues { (_, v) -> v.sumOf { it.totalWeight!! } }.toSortedMap(),
            lengthByDiameter = ok.groupBy { it.diameter }
                .mapValues { (_, v) -> v.sumOf { it.totalLengthM!! } }.toSortedMap(),
            weightByElement = ok.groupBy { it.element.ifBlank { "—" } }
                .mapValues { (_, v) -> v.sumOf { it.totalWeight!! } },
            incomplete = rows.count { !it.complete }
        )
    }

    /** "B2" قبل "B10". */
    fun naturalCompare(a: String, b: String): Int {
        val ra = Regex("\\d+|\\D+").findAll(a).map { it.value }.toList()
        val rb = Regex("\\d+|\\D+").findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]; val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                x.toBigInteger().compareTo(y.toBigInteger())
            } else x.compareTo(y, ignoreCase = true)
            if (c != 0) return c
        }
        return ra.size - rb.size
    }
}
