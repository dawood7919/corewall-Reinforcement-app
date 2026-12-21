package com.corewall.qaqc.sdbars.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.tan

enum class CutStatus { OK, INCOMPLETE, OVERRIDDEN }

/** سطر في تفصيل الحساب — بيتعرض للمهندس كما هو. */
data class CutStep(val label: String, val value: Double?)

/**
 * نتيجة حساب طول القص.
 *
 * [value] الطول المعتمد للجدول (بعد التقريب أو اليدوي) — null لو البيانات
 * ناقصة. [calculated] المحسوب قبل التقريب. [missing] البيانات الناقصة
 * بالاسم عشان المهندس يعرف يكمّل إيه بالظبط.
 */
data class CutResult(
    val value: Double?,
    val calculated: Double?,
    val status: CutStatus,
    val radius: Double,
    val steps: List<CutStep>,
    val missing: List<String>,
    val warnings: List<String>
)

/**
 * طول القص من أبعاد السيخ.
 *
 * الأبعاد في BBS **خارجية** (BS 8666). جمعها مباشرةً بيزوّد عند كل ثنية،
 * لأن البُعدين الخارجيين بيتقابلوا في ركن وهمي بره القوس. الطول الحقيقي على
 * **خط منتصف** السيخ، فالخصم لكل ثنية بزاوية انحراف θ:
 *
 *     δ(θ) = 2(r + d)·tan(θ/2) − θ·(r + d/2)
 *
 * r نصف قطر الثني الداخلي، d القطر. عند 90° ده بيدّي 0.43r + 1.21d، ودي
 * نفس معاملات BS 8666 للشكل 12؛ والشكل 11 بيقرّبها لـ 0.5r + d.
 *
 * ثنية 180°: البُعد قبلها بيتقاس لحد بره القوس والخطّاف بعدها امتداده
 * المستقيم، فالفرق = (r + d) − π(r + d/2).
 *
 * الدائري: π(D − d) + الوصلة، D القطر الخارجي.
 *
 * مفيش قيمة بتتخمّن: أي رقم ناقص بيرجّع INCOMPLETE باسم الناقص.
 */
object SdCutting {

    /** خصم ثنية واحدة؛ null لو الزاوية خارج (0, 180]. */
    fun deduction(angleDeg: Double, r: Double, d: Double): Double? {
        val a = abs(angleDeg)
        if (a <= 0.0 || a > 180.0 + 1e-9) return null
        if (a >= 179.999) return (r + d) - PI * (r + d / 2)
        val t = Math.toRadians(a)
        return 2 * (r + d) * tan(t / 2) - t * (r + d / 2)
    }

    /** المسافة من الركن الخارجي لنقطة بداية القوس — أقل طول ضلع يستوعب الثنية. */
    fun setback(angleDeg: Double, r: Double, d: Double): Double {
        val a = abs(angleDeg)
        if (a >= 179.999) return r + d
        return (r + d) * tan(Math.toRadians(a) / 2)
    }

    fun roundUp(value: Double, step: Int): Double =
        if (step <= 1) ceil(value - 1e-9) else ceil(value / step - 1e-9) * step

    fun compute(bar: SdBar, std: SdStandard): CutResult {
        val d = bar.diameter.toDouble()
        val r = bar.bendRadius ?: std.radiusFor(bar.diameter)
        val steps = mutableListOf<CutStep>()
        val missing = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (bar.diameter <= 0) missing += "Diameter"
        if (bar.diameter > 0 && bar.diameter !in STANDARD_DIAMETERS && bar.bendRadius == null) {
            warnings += "T${bar.diameter} is not a standard size: bend radius taken from the " +
                "${std.name} rule (${fmt(r)} mm). Verify it."
        }
        if (bar.bendRadius != null) warnings += "Bend radius set manually: ${fmt(r)} mm."

        var calculated: Double? = null

        if (bar.shape == BarShape.CIRCULAR) {
            val dia = bar.circleDiameter
            if (dia == null || dia <= 0) missing += "Circle diameter D"
            if (bar.lap == null) missing += "Lap length"
            if (dia != null && dia <= d) missing += "Circle diameter D must exceed bar diameter"
            if (missing.isEmpty()) {
                val circ = PI * (dia!! - d)
                steps += CutStep("π × (D − d) = π × (${fmt(dia)} − ${fmt(d)})", circ)
                steps += CutStep("+ Lap", bar.lap)
                calculated = circ + bar.lap!!
            }
        } else {
            if (bar.legs.isEmpty()) missing += "At least one leg"
            if (bar.bends.size != (bar.legs.size - 1).coerceAtLeast(0)) {
                missing += "Bend angle for every joint"
            }
            bar.legs.forEachIndexed { i, leg ->
                val n = SdShapes.legName(i)
                if (leg.isArc) {
                    if (leg.arcRadius!! <= 0) missing += "Arc radius of $n"
                    if (leg.arcSweepDeg!! == 0.0) missing += "Arc angle of $n"
                } else if (leg.length <= 0) missing += "Dimension $n"
            }
            bar.bends.forEachIndexed { i, a ->
                if (abs(a) <= 0 || abs(a) > 180) missing += "Valid bend angle after ${SdShapes.legName(i)} (0–180°)"
            }
            fun hookCheck(h: Hook?, name: String) {
                if (h == null) return
                if (h.type == HookType.CRANK) {
                    if (h.length <= 0) missing += "$name crank length"
                    if (h.offset <= 0) missing += "$name crank offset"
                    if (abs(h.angleDeg) <= 0 || abs(h.angleDeg) >= 90) missing += "$name crank angle (0–90°)"
                } else {
                    if (h.length <= 0) missing += "$name hook length"
                    if (abs(h.angleDeg) <= 0 || abs(h.angleDeg) > 180) missing += "$name hook angle (0–180°)"
                }
            }
            hookCheck(bar.startHook, "Start")
            hookCheck(bar.endHook, "End")

            if (missing.isEmpty()) {
                var sum = 0.0
                bar.legs.forEachIndexed { i, leg ->
                    val n = SdShapes.legName(i)
                    val v = leg.developed()
                    steps += CutStep(
                        if (leg.isArc) "$n (arc R${fmt(leg.arcRadius!!)}, ${fmt(leg.arcSweepDeg!!)}°, centreline)"
                        else n,
                        v
                    )
                    sum += v
                }
                fun endStep(h: Hook?, name: String) {
                    if (h == null) return
                    if (h.type == HookType.CRANK) {
                        steps += CutStep("$name crank ${fmt(abs(h.angleDeg))}°, offset ${fmt(h.offset)}: incline", h.inclineLength())
                        steps += CutStep("$name crank straight", h.length)
                    } else steps += CutStep("$name hook ${fmt(abs(h.angleDeg))}°", h.length)
                    sum += h.developed()
                }
                endStep(bar.startHook, "Start")
                endStep(bar.endHook, "End")
                steps += CutStep("Σ dimensions", sum)

                if (std.method == CuttingMethod.SIMPLE_SUM) {
                    warnings += "Simple sum: bend deductions are not applied. Review before fabrication."
                    calculated = sum
                } else {
                    val angles = buildList {
                        // القوس نفسه محسوب على خط المنتصف، فالخصم للثنيات الحادة بس.
                        addAll(bar.bends)
                        // التكسيح فيه ثنيتين بنفس الزاوية (رايح وراجع).
                        bar.startHook?.let { add(it.angleDeg); if (it.type == HookType.CRANK) add(it.angleDeg) }
                        bar.endHook?.let { add(it.angleDeg); if (it.type == HookType.CRANK) add(it.angleDeg) }
                    }
                    var total = 0.0
                    angles.groupBy { Math.round(abs(it) * 10) / 10.0 }.forEach { (a, list) ->
                        val one = deduction(a, r, d)!!
                        val all = one * list.size
                        total += all
                        steps += CutStep(
                            "Bend ${fmt(a)}° × ${list.size} (r=${fmt(r)}, d=${fmt(d)}): ${fmt(one)} each",
                            -all
                        )
                    }
                    calculated = sum - total
                    legShortWarnings(bar, r, d, warnings)
                }
            }
        }

        if (calculated != null) steps += CutStep("Calculated length", calculated)
        val rounded = calculated?.let {
            val v = roundUp(it, std.roundUpTo)
            if (std.roundUpTo > 1) steps += CutStep("Rounded up to ${std.roundUpTo} mm", v)
            v
        }

        val override = bar.cuttingOverride
        if (override != null) {
            warnings += "Manual cutting length ${fmt(override)} mm" +
                (rounded?.let { " (calculated ${fmt(it)} mm)" } ?: " (calculation incomplete)") + "."
            return CutResult(override, calculated, CutStatus.OVERRIDDEN, r, steps, missing, warnings)
        }
        return if (missing.isNotEmpty() || rounded == null)
            CutResult(null, null, CutStatus.INCOMPLETE, r, steps, missing, warnings)
        else CutResult(rounded, calculated, CutStatus.OK, r, steps, missing, warnings)
    }

    /** ضلع أقصر من مساحة الثنيتين اللي على طرفيه = الشكل مايتصنّعش كده. */
    private fun legShortWarnings(bar: SdBar, r: Double, d: Double, out: MutableList<String>) {
        bar.legs.forEachIndexed { i, leg ->
            if (leg.isArc) return@forEachIndexed
            var need = 0.0
            if (i > 0) need += setback(bar.bends[i - 1], r, d)
            else bar.startHook?.let { need += setback(it.angleDeg, r, d) }
            if (i < bar.bends.size) need += setback(bar.bends[i], r, d)
            else bar.endHook?.let { need += setback(it.angleDeg, r, d) }
            if (leg.length < need - 1e-6) {
                out += "${SdShapes.legName(i)} = ${fmt(leg.length)} is shorter than its bends need (${fmt(need)} mm)."
            }
        }
    }

    val STANDARD_DIAMETERS = listOf(8, 10, 12, 14, 16, 20, 25, 32)

    fun fmt(v: Double): String =
        if (abs(v - Math.round(v)) < 0.05) Math.round(v).toString()
        else String.format(java.util.Locale.US, "%.1f", v)
}

/** وزن الحديد: d²/162 كجم/متر (d بالمليمتر). */
object SdWeight {
    fun unitWeight(diameter: Int): Double = diameter.toDouble() * diameter / 162.0
}
