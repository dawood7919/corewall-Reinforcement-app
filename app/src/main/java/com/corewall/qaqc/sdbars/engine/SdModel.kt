package com.corewall.qaqc.sdbars.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * SD Bars — نموذج الرسمة.
 *
 * كوتلن خالص من غير أندرويد: كل الهندسة والحسابات بتتختبر على الـJVM.
 *
 * ## الإحداثيات
 * الوحدة **مليمتر حقيقي**، ومحور Y لفوق (زي أوتوكاد). الشاشة بتشوف نفس
 * الأرقام عن طريق [SdViewport] بس — مفيش أي إحداثي شاشة بيتخزّن. فالتكبير
 * أو دقة الجهاز مايقدروش يغيّروا طول سيخ.
 *
 * ## الرسمة متجهات
 * كل حاجة كائن هندسي قابل للتعديل ([SdEntity])، ومفيش Bitmap بيتخزّن.
 */

@Serializable
data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Double) = Pt(x * k, y * k)
    fun len(): Double = kotlin.math.hypot(x, y)
    fun dist(o: Pt): Double = kotlin.math.hypot(x - o.x, y - o.y)
    fun mid(o: Pt) = Pt((x + o.x) / 2, (y + o.y) / 2)
    fun unit(): Pt { val l = len(); return if (l < 1e-12) Pt(1.0, 0.0) else Pt(x / l, y / l) }
    /** عمودي على اليسار (دوران +90°). */
    fun perpLeft() = Pt(-y, x)
}

/** أي كائن على اللوحة. [id] ثابت طول عمر الكائن — الجدول والرسمة بيتربطوا بيه. */
@Serializable
sealed interface SdEntity {
    val id: String
}

@Serializable
@SerialName("line")
data class SdLine(override val id: String, val a: Pt, val b: Pt) : SdEntity

@Serializable
@SerialName("polyline")
data class SdPolyline(
    override val id: String,
    val points: List<Pt>,
    val closed: Boolean = false,
    /** لو مش null: ده حدود بلاطة أو فتحة في بلاطة (شوب دروينج البلاطات). */
    val slab: SlabInfo? = null
) : SdEntity

/** مستطيل بركنين متقابلين. */
@Serializable
@SerialName("rect")
data class SdRect(override val id: String, val a: Pt, val b: Pt) : SdEntity

@Serializable
@SerialName("circle")
data class SdCircle(override val id: String, val c: Pt, val r: Double) : SdEntity

/** قوس: مركز ونصف قطر وزاوية بداية ومقدار المسح (موجب = عكس عقارب الساعة). */
@Serializable
@SerialName("arc")
data class SdArc(
    override val id: String,
    val c: Pt,
    val r: Double,
    val startDeg: Double,
    val sweepDeg: Double
) : SdEntity

@Serializable
@SerialName("freehand")
data class SdFreehand(override val id: String, val points: List<Pt>) : SdEntity

/** نص؛ [heightMm] ارتفاع الحرف بالمليمتر الحقيقي على الرسمة. */
@Serializable
@SerialName("text")
data class SdText(
    override val id: String,
    val at: Pt,
    val text: String,
    val heightMm: Double = 100.0
) : SdEntity

@Serializable
@SerialName("arrow")
data class SdArrow(override val id: String, val a: Pt, val b: Pt) : SdEntity

/**
 * بُعد محاذي بين نقطتين.
 *
 * [offset] المسافة العمودية لخط البُعد عن الخط a→b (مم، موجب = يسار الاتجاه).
 * [textShift] إزاحة النص على طول خط البُعد (مم) — للتظبيط اليدوي.
 * [targetId] لو البُعد مربوط بخط، تعديل الرقم بيغيّر طول الخط نفسه.
 * [textOverride] نص بديل اختياري (الرقم الحقيقي بيتعرض لو null).
 */
@Serializable
@SerialName("dim")
data class SdDimension(
    override val id: String,
    val a: Pt,
    val b: Pt,
    val offset: Double = 300.0,
    val textShift: Double = 0.0,
    val targetId: String? = null,
    val textOverride: String? = null
) : SdEntity {
    val value: Double get() = a.dist(b)
}

/** سيخ تسليح — الكائن اللي جدول الـBBS مبني عليه. */
@Serializable
@SerialName("bar")
data class SdBarEntity(override val id: String, val bar: SdBar) : SdEntity

/** أشكال المكتبة. [code] كود BS 8666 الأقرب للمرجعية في الجدول. */
@Serializable
enum class BarShape(val label: String, val code: String) {
    STRAIGHT("Straight bar", "00"),
    L_SHAPE("L shape", "11"),
    U_SHAPE("U shape", "21"),
    Z_SHAPE("Z shape", "41"),
    RECT_STIRRUP("Rectangular stirrup", "51"),
    SQUARE_STIRRUP("Square stirrup", "51"),
    CIRCULAR("Circular bar", "77"),
    CLOSED_LINK("Closed link", "63"),
    OPEN_LINK("Open link", "21"),
    CUSTOM("Custom shape", "99")
}

/**
 * ضلع في السيخ.
 *
 * مستقيم: [length] = البُعد الخارجي (زي ما بيتكتب في BBS حسب BS 8666).
 * قوس: [arcRadius] نصف قطر خط المنتصف و[arcSweepDeg] زاوية الانحناء —
 * الطول المحسوب على خط المنتصف.
 */
@Serializable
data class Leg(
    val length: Double = 0.0,
    val arcRadius: Double? = null,
    val arcSweepDeg: Double? = null
) {
    val isArc: Boolean get() = arcRadius != null && arcSweepDeg != null

    /** الطول المفرود للضلع نفسه (من غير خصومات الثني). */
    fun developed(): Double =
        if (isArc) arcRadius!! * Math.toRadians(kotlin.math.abs(arcSweepDeg!!)) else length
}

/** نوع طرف السيخ: جنش (ثنية وامتداد) أو تكسيح (ميل بإزاحة وبعدين يكمّل موازي). */
@Serializable
enum class HookType { HOOK, CRANK }

/**
 * طرف السيخ.
 * - [HookType.HOOK] جنش: ثنية بزاوية [angleDeg] وبعدها امتداد مستقيم [length].
 * - [HookType.CRANK] تكسيح: ميل بزاوية [angleDeg] لحد إزاحة عمودية [offset]،
 *   وبعدين السيخ يرجع موازي لاتجاهه ويكمّل [length].
 * إشارة [angleDeg] بتحدد الناحية (فوق/تحت): السالب = الناحية التانية.
 */
@Serializable
data class Hook(
    val angleDeg: Double,
    val length: Double,
    val type: HookType = HookType.HOOK,
    val offset: Double = 0.0
) {
    /** طول الجزء المايل في التكسيح. */
    fun inclineLength(): Double {
        val s = kotlin.math.sin(Math.toRadians(kotlin.math.abs(angleDeg)))
        return if (s < 1e-9) 0.0 else offset / s
    }

    /** الطول المفرود لطرف السيخ (من غير خصومات الثني). */
    fun developed(): Double = if (type == HookType.CRANK) inclineLength() + length else length

    /** نفس الطرف للناحية التانية (فوق ↔ تحت). */
    fun flipped(): Hook = copy(angleDeg = -angleDeg)

    companion object {
        /** جنش افتراضي: 90° وامتداد 12d — بيتعدّل من المحرّر. */
        fun defaultHook(d: Int) = Hook(90.0, 12.0 * d)
        /** تكسيح افتراضي: ميل 45° وإزاحة 10d (100 مم على الأقل) وامتداد 20d. */
        fun defaultCrank(d: Int) = Hook(45.0, 20.0 * d, HookType.CRANK, maxOf(10.0 * d, 100.0))
    }
}

/**
 * بيانات سيخ واحد (علامة واحدة بعددها).
 *
 * [bends] زوايا الانحراف بين ضلع والتالي بالدرجات — موجب = لف شمال
 * (عكس عقارب الساعة). عددها دايماً `legs.size - 1`.
 * [bendRadius] نصف قطر الثني الداخلي؛ null = حسب المواصفة المختارة.
 * [circleDiameter]/[lap] للشكل الدائري بس.
 * [cuttingOverride] طول قص يدوي — بيظهر بتحذير واضح.
 */
@Serializable
data class SdBar(
    val mark: String,
    val diameter: Int,
    val grade: String = "B500B",
    val shape: BarShape,
    val quantity: Int,
    val legs: List<Leg> = emptyList(),
    val bends: List<Double> = emptyList(),
    val startHook: Hook? = null,
    val endHook: Hook? = null,
    val bendRadius: Double? = null,
    val circleDiameter: Double? = null,
    val lap: Double? = null,
    val origin: Pt = Pt(0.0, 0.0),
    val rotationDeg: Double = 0.0,
    val cuttingOverride: Double? = null,
    val element: String = "",
    val notes: String = "",
    /** التباعد بالمليمتر (للوصف "13T20 @200")؛ null = مش متحدد. */
    val spacing: Double? = null,
    /** وصف السيخ على الرسم؛ null = تلقائي من العدد والقطر والتباعد. */
    val description: String? = null,
    /** مكان الوصف (نص أعلاه) بالنسبة لنص أسفل السيخ (مم)؛ null = الافتراضي تحت السيخ. */
    val labelOffset: Pt? = null,
    /** نسخة معكوسة (Mirror) — نفس التشكيل بالظبط، مرسوم بالمقلوب. */
    val mirrored: Boolean = false,
    /**
     * تفريد: رسمة السيخ لوحده بأبعاده للورشة (زي Reinforcement elevation في
     * ASD). بتتبع شكل العلامة دايماً، ومش بتتحسب في الجدول.
     */
    val detail: Boolean = false,
    /** توزيع زي Revit (Rebar set): العدد والتباعد بيتحسبوا منه. */
    val set: BarSet? = null,
    /** طبقة التسليح في البلاطة (B1/B2/T1/T2) — بتتكتب في الوصف. */
    val layer: String = ""
)

/**
 * الأسياخ اللي ليها نفس العلامة = نفس التشكيل (زي "Position" في ASD):
 * النسخ والعكس بيحتفظوا بالعلامة، وأي تعديل في الشكل بيتطبّق على كل النسخ،
 * والجدول بيجمع أعدادهم في صف واحد. العدد والمكان والوصف لكل نسخة لوحدها.
 */
object SdMarks {
    fun sameShape(a: SdBar, b: SdBar): Boolean =
        a.diameter == b.diameter && a.grade == b.grade && a.shape == b.shape && a.legs == b.legs &&
            a.bends == b.bends && a.startHook == b.startHook && a.endHook == b.endHook &&
            a.bendRadius == b.bendRadius && a.circleDiameter == b.circleDiameter && a.lap == b.lap &&
            a.cuttingOverride == b.cuttingOverride

    fun withShapeOf(target: SdBar, src: SdBar): SdBar = target.copy(
        diameter = src.diameter, grade = src.grade, shape = src.shape, legs = src.legs, bends = src.bends,
        startHook = src.startHook, endHook = src.endHook, bendRadius = src.bendRadius,
        circleDiameter = src.circleDiameter, lap = src.lap, cuttingOverride = src.cuttingOverride
    )
}

/** شكل كتابة الأبعاد على السيخ. */
@Serializable
enum class DimStyle(val label: String) {
    TEXT_ONLY("Number beside segment"),
    TICKS("Dimension line with ticks"),
    ARROWS("Dimension line with arrows")
}

/** حجم الكتابة: جزء من الرسم (بيكبر ويصغر مع الزوم) أو ثابت على الشاشة. */
@Serializable
enum class TextScaling(val label: String) {
    DRAWING("Scale with drawing (like CAD)"),
    SCREEN("Fixed size on screen")
}

/** شكل رسم السيخ — زي مستويات التفاصيل في Revit. */
@Serializable
enum class BarStyle(val label: String) {
    REALISTIC("Realistic (shaded + ribs)"),
    SOLID("Solid (true thickness)"),
    CENTERLINE("Single line (centreline)")
}

/**
 * إعدادات عرض الرسمة والرسم. [textHeight] ارتفاع الأرقام بالمليمتر على
 * الرسمة. [lengthStep]/[angleStep] تقريب الأطوال والزوايا وانت بترسم أو
 * بتسحب نقطة (0 = من غير تقريب).
 */
@Serializable
data class SdDisplay(
    val textScaling: TextScaling = TextScaling.DRAWING,
    val textHeight: Double = 70.0,
    val dimStyle: DimStyle = DimStyle.TEXT_ONLY,
    val showAngles: Boolean = true,
    val showUnits: Boolean = false,
    val barStyle: BarStyle = BarStyle.REALISTIC,
    val colorByDiameter: Boolean = false,
    val showDimensions: Boolean = true,
    val showDescriptions: Boolean = true,
    val showDistribution: Boolean = true,
    val labelWithLayer: Boolean = true,
    val labelWithLength: Boolean = false,
    val lengthStep: Double = 10.0,
    val angleStep: Double = 5.0,
    val defaultSpacing: Double = 200.0,
    val defaultPresentation: Presentation = Presentation.FIRST_LAST,
    val slabCover: Double = 25.0,
    val slabThickness: Double = 200.0
)

/** طريقة حساب طول القص. */
@Serializable
enum class CuttingMethod(val label: String) {
    /** مجموع الأبعاد الخارجية ناقص خصم كل ثنية على خط المنتصف (دقيق). */
    CENTRELINE("Centreline with bend deductions"),
    /** جمع الأبعاد كما هي — بتحذير، للمراجعة بس. */
    SIMPLE_SUM("Simple sum (no deductions)")
}

/**
 * مواصفة التفصيل. الافتراضي BS 8666:2020:
 * • أقل نصف قطر ثني للجدولة r = 2d للأقطار ≤ 16، و3.5d للأكبر (جدول 2).
 * • طول القص بيتقرّب لفوق لأقرب 25 مم.
 * أي مشروع بمواصفة تانية يغيّر القيم دي من الإعدادات.
 */
@Serializable
data class SdStandard(
    val name: String = "BS 8666:2020",
    val method: CuttingMethod = CuttingMethod.CENTRELINE,
    val smallBarMaxDiameter: Int = 16,
    val smallBarRadiusFactor: Double = 2.0,
    val largeBarRadiusFactor: Double = 3.5,
    val roundUpTo: Int = 25,
    val showUnits: Boolean = true
) {
    fun radiusFor(diameter: Int): Double =
        diameter * if (diameter <= smallBarMaxDiameter) smallBarRadiusFactor else largeBarRadiusFactor

    companion object {
        val BS8666 = SdStandard()
    }
}

/** الرسمة كلها — ده اللي بيتخزّن JSON في Room. */
@Serializable
data class SdDocument(
    val entities: List<SdEntity> = emptyList(),
    val standard: SdStandard = SdStandard.BS8666,
    val display: SdDisplay = SdDisplay()
) {
    fun byId(id: String): SdEntity? = entities.firstOrNull { it.id == id }
    val bars: List<SdBarEntity> get() = entities.filterIsInstance<SdBarEntity>()

    /**
     * استبدال كائن. لو سيخ واتغيّر شكله، كل النسخ اللي ليها نفس العلامة
     * بتاخد نفس الشكل — العلامة الواحدة = تشكيل واحد.
     */
    fun replace(entity: SdEntity): SdDocument {
        val e = norm(entity)
        val old = byId(e.id)
        var out = entities.map { if (it.id == e.id) e else it }
        if (e is SdBarEntity && old is SdBarEntity && old.bar.mark == e.bar.mark && !SdMarks.sameShape(old.bar, e.bar)) {
            out = out.map {
                if (it is SdBarEntity && it.id != e.id && it.bar.mark == e.bar.mark) it.copy(bar = SdMarks.withShapeOf(it.bar, e.bar))
                else it
            }
        }
        return copy(entities = out)
    }

    /** إجمالي العدد لكل علامة (من غير رسومات التفريد). */
    fun quantityByMark(): Map<String, Int> =
        bars.filter { !it.bar.detail }.groupBy { it.bar.mark }.mapValues { (_, v) -> v.sumOf { it.bar.quantity } }

    fun remove(ids: Set<String>): SdDocument =
        copy(entities = entities.filterNot { it.id in ids })

    fun add(e: SdEntity): SdDocument = copy(entities = entities + norm(e))

    /** العدد والتباعد من التوزيع (Rebar set) دايماً متظبطين. */
    private fun norm(e: SdEntity): SdEntity =
        if (e is SdBarEntity && e.bar.set != null) e.copy(bar = SdBarSets.normalize(e.bar)) else e

    /** أول علامة متاحة بنمط "B01"، "B02"… */
    fun nextMark(): String {
        val used = bars.map { it.bar.mark }.toSet()
        var i = 1
        while (true) {
            val m = "B" + i.toString().padStart(2, '0')
            if (m !in used) return m
            i++
        }
    }
}

object SdJson {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encode(doc: SdDocument): String = json.encodeToString(SdDocument.serializer(), doc)

    /** ملف تالف مايقفلش التطبيق — بيرجع رسمة فاضية، والنداء بيقرّر يعمل إيه. */
    fun decode(text: String): SdDocument? =
        if (text.isBlank()) SdDocument() else runCatching {
            json.decodeFromString(SdDocument.serializer(), text)
        }.getOrNull()
}

/** معرّفات قصيرة وفريدة للكائنات. */
object SdIds {
    private var counter = 0L
    fun next(prefix: String = "e"): String {
        counter++
        return prefix + java.lang.Long.toString(System.nanoTime(), 36) + counter.toString(36)
    }
}
