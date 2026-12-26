package com.corewall.qaqc.sdbars.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.corewall.qaqc.sdbars.engine.*

/** شكل تحت الرسم لسه ما اتثبّتش. كله بإحداثيات العالم (مم). */
sealed interface SdDraft {
    data class Two(val tool: SdTool, val a: Pt, val b: Pt) : SdDraft
    data class Poly(val points: List<Pt>, val hover: Pt?, val bar: Boolean = false) : SdDraft
    data class Arc3(val points: List<Pt>, val hover: Pt?) : SdDraft
    data class Free(val points: List<Pt>) : SdDraft
}

/** رقم بُعد مرسوم على اللوحة ومكانه على الشاشة — عشان اللمس عليه يفتح تعديله. */
data class LabelHit(
    val entityId: String,
    val kind: SegKind?,
    val index: Int,
    val value: Double,
    val box: LabelBox,
    /** رقم زاوية ثنية (مش طول) — [index] رقم الثنية. */
    val bend: Boolean = false,
    /** وصف السيخ ("13T20 @200") — بيتسحب لمكانه، والنقرة بتعدّله. */
    val desc: Boolean = false
)

/**
 * حالة اللوحة اللي بتتغيّر مع كل حركة صباع: المنظر، الرسم الجاري، والمؤشر.
 * برّه الـViewModel عن قصد — دي حالة شاشة، مش بيانات رسمة.
 */
class SdCanvasState {
    var vp by mutableStateOf(SdViewport())
    var widthPx by mutableStateOf(0f)
    var heightPx by mutableStateOf(0f)
    var draft by mutableStateOf<SdDraft?>(null)
    var cursor by mutableStateOf<Pt?>(null)
    var snapKind by mutableStateOf(SnapKind.NONE)

    /** بتتكتب من الرسم في كل إطار؛ مش State عشان ماتعملش إعادة رسم. */
    var labelHits: List<LabelHit> = emptyList()
    var fitSeen = -1
    /** مسافة الوصف الافتراضية (بكسل) من آخر رسم — للسحب. */
    var annLiftPx = 60f

    val ready get() = widthPx > 0 && heightPx > 0

    fun fit(doc: SdDocument) {
        if (!ready) return
        val b = SdHit.docBounds(doc) ?: Bounds(-500.0, -500.0, 3500.0, 2500.0)
        vp = SdViewport.fit(b, widthPx.toDouble(), heightPx.toDouble(), 72.0)
    }

    fun centerOn(b: Bounds) {
        if (!ready) return
        val fitsW = b.width * vp.scale < widthPx * 0.8
        val fitsH = b.height * vp.scale < heightPx * 0.8
        vp = if (fitsW && fitsH) {
            val c = b.center
            vp.copy(tx = widthPx / 2 - c.x * vp.scale, ty = heightPx / 2 + c.y * vp.scale)
        } else SdViewport.fit(b, widthPx.toDouble(), heightPx.toDouble(), 96.0)
    }

    fun zoom(factor: Double) {
        vp = vp.zoomAt(factor, widthPx / 2.0, heightPx / 2.0)
    }

    fun cancelDraft() { draft = null; cursor = null; snapKind = SnapKind.NONE }
}

/**
 * محرّك التفاعل: بيترجم اللمس لأوامر رسم وتعديل. مفيش أي Compose هنا —
 * اللوحة بتبعت أحداث (نزول، حركة، رفع، تكبير) والكلاس ده بيقرّر.
 *
 * كل النقط بتعدّي على الالتقاط ([snapped]) قبل ما تبقى هندسة، فالخط اللي
 * بيترسم بالصباع بيطلع على أطراف وشبكة حقيقية.
 */
class SdInteraction(
    private val sd: SdBarsViewModel,
    private val st: SdCanvasState,
    private val slopPx: Float,
    private val dp: Float
) {
    private enum class Mode { NONE, PAN, MOVE, HANDLE, DIM_LABEL, DESC_DRAG, WINDOW, ERASE, DRAW_TWO, DRAW_FREE, TAP }

    private var mode = Mode.NONE
    private var downScreen = Pt(0.0, 0.0)
    private var lastScreen = Pt(0.0, 0.0)
    private var moved = false
    private var pickedId: String? = null
    private var handleIndex = -1
    private var checkpointed = false
    private var startedDraft = false
    private var moveStartWorld = Pt(0.0, 0.0)
    private var moveApplied = Pt(0.0, 0.0)
    private var tapLabel: LabelHit? = null

    private val tolPx get() = 14.0 * dp
    private fun tolMm() = tolPx / st.vp.scale
    private fun gridStep() = SdViewport.gridStep(st.vp.scale, 16.0 * dp)

    /**
     * النقطة بعد الالتقاط: نقط الكائنات أولاً، وبعدها اتجاه الخط (لمضاعفات
     * 15°) بطول على الشبكة، وأخيراً الشبكة نفسها.
     */
    fun snapped(screen: Pt, from: Pt? = null, exclude: Set<String> = emptySet()): Pt {
        val w = st.vp.toWorld(screen)
        val doc = sd.doc.value
        val snapOn = sd.snap.value
        val gridOn = snapOn && sd.grid.value
        val step = gridStep()
        var r = SdSnap.snap(w, doc, st.vp, snapOn, false, step, tolPx, exclude)
        if (r.kind == SnapKind.NONE && from != null && snapOn) {
            val a = SdSnap.snapAngle(from, w)
            if (a.kind == SnapKind.ANGLE) {
                var p = a.point
                if (gridOn) {
                    val len = Math.round(from.dist(p) / step) * step
                    p = from + (p - from).unit() * len
                }
                r = SnapResult(p, SnapKind.ANGLE)
            }
        }
        if (r.kind == SnapKind.NONE && gridOn) r = SdSnap.snap(w, doc, st.vp, false, true, step)
        st.cursor = r.point
        st.snapKind = r.kind
        return r.point
    }

    // ═══════════════════════════════════════ الأحداث

    fun onDown(screen: Pt) {
        downScreen = screen; lastScreen = screen
        moved = false; checkpointed = false; tapLabel = null
        val world = st.vp.toWorld(screen)
        val doc = sd.doc.value
        when (val tool = sd.tool.value) {
            SdTool.PAN -> mode = Mode.PAN
            SdTool.SELECT -> {
                // اختيار متعدد: النقرة بتضيف/تشيل، والسحب بيرسم مستطيل تحديد
                // (اللي جوّاه بالكامل بيتحدد). التحريك بصباعين.
                if (sd.multiMode.value) {
                    mode = Mode.WINDOW
                    pickedId = SdHit.pick(world, doc, tolMm())?.id
                    st.draft = SdDraft.Two(SdTool.SELECT, world, world)
                    return
                }
                // الوصف أولاً: هو اللي المهندس بيمسكه ويحرّكه.
                hitLabel(screen)?.takeIf { it.desc }?.let { l ->
                    mode = Mode.DESC_DRAG; pickedId = l.entityId; tapLabel = l
                    moveStartWorld = world; moveApplied = Pt(0.0, 0.0)
                    return
                }
                val sel = sd.selection.value?.let { doc.byId(it) }
                if (sel != null) {
                    val idx = SdTransform.handles(sel).indexOfFirst { st.vp.toScreen(it).dist(screen) < 22 * dp }
                    if (idx >= 0) {
                        mode = Mode.HANDLE; pickedId = sel.id; handleIndex = idx
                        return
                    }
                    if (sel is SdDimension && hitLabel(screen)?.entityId == sel.id) {
                        mode = Mode.DIM_LABEL; pickedId = sel.id
                        return
                    }
                }
                val label = hitLabel(screen)
                if (label != null) {
                    mode = Mode.TAP; tapLabel = label
                    return
                }
                val picked = SdHit.pick(world, doc, tolMm())
                if (picked != null) {
                    mode = Mode.MOVE; pickedId = picked.id
                    moveStartWorld = world; moveApplied = Pt(0.0, 0.0)
                } else mode = Mode.PAN
            }
            SdTool.ERASER -> { mode = Mode.ERASE; eraseAt(screen) }
            SdTool.PEN -> { mode = Mode.DRAW_FREE; st.draft = SdDraft.Free(listOf(world)) }
            SdTool.LINE, SdTool.ARROW, SdTool.RECT, SdTool.CIRCLE, SdTool.DIMENSION, SdTool.STIRRUP, SdTool.SLAB, SdTool.OPENING -> {
                mode = Mode.DRAW_TWO
                val d = st.draft as? SdDraft.Two
                if (d == null || d.tool != tool) {
                    val a = snapped(screen)
                    st.draft = SdDraft.Two(tool, a, a)
                    startedDraft = true
                } else {
                    startedDraft = false
                    st.draft = d.copy(b = snapped(screen, d.a))
                }
            }
            SdTool.BAR, SdTool.POLYLINE, SdTool.ARC, SdTool.TEXT -> {
                mode = Mode.TAP
                hover(screen)
            }
        }
    }

    fun onMove(screen: Pt) {
        if (!moved && screen.dist(downScreen) > slopPx) moved = true
        when (mode) {
            Mode.PAN -> if (moved) st.vp = st.vp.pan(screen.x - lastScreen.x, screen.y - lastScreen.y)
            Mode.WINDOW -> if (moved) (st.draft as? SdDraft.Two)?.let { st.draft = it.copy(b = st.vp.toWorld(screen)) }
            Mode.MOVE -> if (moved) {
                val id = pickedId ?: return
                if (!checkpointed) { sd.checkpoint(); checkpointed = true; sd.select(id) }
                val total = st.vp.toWorld(screen) - moveStartWorld
                val step = gridStep()
                val snappedTotal = if (sd.snap.value && sd.grid.value)
                    Pt(Math.round(total.x / step) * step, Math.round(total.y / step) * step) else total
                val inc = snappedTotal - moveApplied
                if (inc.x != 0.0 || inc.y != 0.0) {
                    moveApplied = snappedTotal
                    sd.live { d -> d.byId(id)?.let { d.replace(SdTransform.move(it, inc)) } ?: d }
                }
            }
            Mode.HANDLE -> if (moved) {
                val id = pickedId ?: return
                if (!checkpointed) { sd.checkpoint(); checkpointed = true }
                val e = sd.doc.value.byId(id) ?: return
                val handles = SdTransform.handles(e)
                val anchor = when {
                    handles.size == 2 -> handles[1 - handleIndex]
                    handleIndex > 0 -> handles[handleIndex - 1]
                    handles.size > 1 -> handles[1]
                    else -> null
                }
                val p = snapped(screen, anchor, setOf(id))
                sd.live { d ->
                    d.replace(
                        if (e is SdBarEntity) SdBarEdit.moveHandle(e, handleIndex, p, d.display)
                        else SdTransform.moveHandle(e, handleIndex, p)
                    )
                }
            }
            Mode.DIM_LABEL -> if (moved) {
                val id = pickedId ?: return
                if (!checkpointed) { sd.checkpoint(); checkpointed = true }
                val dim = sd.doc.value.byId(id) as? SdDimension ?: return
                val w = st.vp.toWorld(screen)
                val dir = (dim.b - dim.a).unit()
                val n = dir.perpLeft()
                val rel = w - dim.a
                val off = rel.x * n.x + rel.y * n.y
                val midRel = w - dim.a.mid(dim.b)
                val shift = midRel.x * dir.x + midRel.y * dir.y
                sd.live { d -> d.replace(dim.copy(offset = off, textShift = shift)) }
            }
            Mode.DESC_DRAG -> if (moved) {
                val id = pickedId ?: return
                if (!checkpointed) { sd.checkpoint(); checkpointed = true; sd.select(id) }
                val total = st.vp.toWorld(screen) - moveStartWorld
                val inc = total - moveApplied
                moveApplied = total
                sd.live { d ->
                    val e = d.byId(id) as? SdBarEntity ?: return@live d
                    val off = (e.bar.labelOffset ?: SdBarText.defaultOffset(SdBarText.liftFor(st.annLiftPx + (e.bar.diameter * st.vp.scale / 2).toFloat(), st.vp.scale))) + inc
                    d.replace(e.copy(bar = e.bar.copy(labelOffset = off)))
                }
            }
            Mode.ERASE -> eraseAt(screen)
            Mode.DRAW_FREE -> {
                val d = st.draft as? SdDraft.Free ?: return
                val w = st.vp.toWorld(screen)
                if (d.points.isEmpty() || st.vp.toScreen(d.points.last()).dist(screen) > 2 * dp) {
                    st.draft = d.copy(points = d.points + w)
                }
            }
            Mode.DRAW_TWO -> {
                val d = st.draft as? SdDraft.Two ?: return
                st.draft = d.copy(b = snapped(screen, d.a))
            }
            Mode.TAP -> hover(screen)
            Mode.NONE -> Unit
        }
        lastScreen = screen
    }

    fun onUp(screen: Pt) {
        val tool = sd.tool.value
        when (mode) {
            Mode.PAN -> if (!moved && tool == SdTool.SELECT) {
                if (sd.multiMode.value) pickedId?.let(sd::toggleMulti) else sd.select(null)
            }
            Mode.WINDOW -> {
                val d = st.draft as? SdDraft.Two
                st.draft = null
                if (moved && d != null) sd.selectWindow(d.a, st.vp.toWorld(screen))
                else pickedId?.let(sd::toggleMulti)
            }
            Mode.DESC_DRAG -> if (!moved) pickedId?.let { sd.select(it); sd.request(SdRequest.EditDescription(it)) }
            Mode.MOVE -> if (!moved) sd.select(pickedId)
            Mode.TAP -> when (tool) {
                SdTool.SELECT -> tapLabel?.let(::openLabel)
                SdTool.POLYLINE, SdTool.BAR -> polyTap(screen)
                SdTool.ARC -> arcTap(screen)
                SdTool.TEXT -> sd.request(SdRequest.AddText(snapped(screen)))
                else -> Unit
            }
            Mode.DRAW_FREE -> finishFree()
            Mode.DRAW_TWO -> {
                val d = st.draft as? SdDraft.Two
                if (d != null) {
                    if (moved || !startedDraft) commitTwo(d)
                    else if (tool == SdTool.DIMENSION) autoDimension(screen)
                    // نقرة واحدة من غير سحب = النقطة الأولى، والتانية بالنقرة الجاية.
                }
            }
            else -> Unit
        }
        mode = Mode.NONE
    }

    /** صباع تاني نزل: الأمر الجاري بيقف والإيماءة بتبقى تكبير/تحريك. */
    fun onCancelSingle() {
        when (mode) {
            Mode.DRAW_FREE -> st.draft = null
            Mode.DRAW_TWO -> if (startedDraft) st.draft = null
            Mode.WINDOW -> st.draft = null
            else -> Unit
        }
        mode = Mode.NONE
    }

    fun onTransform(panX: Float, panY: Float, zoom: Float, cx: Float, cy: Float) {
        st.vp = st.vp.zoomAt(zoom.toDouble(), cx.toDouble(), cy.toDouble()).pan(panX.toDouble(), panY.toDouble())
    }

    fun onScroll(delta: Float, cx: Float, cy: Float) {
        st.vp = st.vp.zoomAt(if (delta > 0) 1 / 1.15 else 1.15, cx.toDouble(), cy.toDouble())
    }

    /** حركة القلم من غير لمس (S Pen hover) — معاينة النقطة الجاية. */
    fun onHover(screen: Pt) {
        when (sd.tool.value) {
            SdTool.BAR, SdTool.POLYLINE, SdTool.ARC -> hover(screen)
            SdTool.LINE, SdTool.ARROW, SdTool.RECT, SdTool.CIRCLE, SdTool.DIMENSION, SdTool.STIRRUP, SdTool.SLAB, SdTool.OPENING -> {
                val d = st.draft as? SdDraft.Two
                if (d != null) st.draft = d.copy(b = snapped(screen, d.a)) else snapped(screen)
            }
            else -> Unit
        }
    }

    // ═══════════════════════════════════════ التفاصيل

    private fun hitLabel(screen: Pt): LabelHit? {
        val pad = 6 * dp
        return st.labelHits.lastOrNull {
            kotlin.math.abs(it.box.cx - screen.x) * 2 <= it.box.w + pad * 2 &&
                kotlin.math.abs(it.box.cy - screen.y) * 2 <= it.box.h + pad * 2
        }
    }

    private fun openLabel(l: LabelHit) {
        sd.select(l.entityId)
        sd.request(
            if (l.bend) SdRequest.EditBend(l.entityId, l.index, l.value)
            else if (l.kind == null) SdRequest.EditDimension(l.entityId, l.value)
            else SdRequest.EditLeg(l.entityId, l.kind, l.index, l.value)
        )
    }

    private fun eraseAt(screen: Pt) {
        val hit = SdHit.pick(st.vp.toWorld(screen), sd.doc.value, tolMm()) ?: return
        if (!checkpointed) { sd.checkpoint(); checkpointed = true }
        sd.live { it.remove(setOf(hit.id)) }
    }

    private fun hover(screen: Pt) {
        when (val d = st.draft) {
            is SdDraft.Poly -> st.draft = d.copy(hover = snapped(screen, d.points.lastOrNull()))
            is SdDraft.Arc3 -> st.draft = d.copy(hover = snapped(screen))
            else -> snapped(screen)
        }
    }

    private fun polyTap(screen: Pt) {
        val d = st.draft as? SdDraft.Poly
        val p = snapped(screen, d?.points?.lastOrNull())
        if (d == null) { st.draft = SdDraft.Poly(listOf(p), null, bar = sd.tool.value == SdTool.BAR); return }
        val first = d.points.first()
        val last = d.points.last()
        when {
            d.points.size >= 3 && st.vp.toScreen(first).dist(screen) < tolPx -> finishPoly(closed = true)
            st.vp.toScreen(last).dist(screen) < tolPx -> finishPoly(closed = false)
            else -> st.draft = d.copy(points = d.points + p, hover = null)
        }
    }

    fun finishPoly(closed: Boolean) {
        val d = st.draft as? SdDraft.Poly ?: return
        st.cancelDraft()
        if (d.points.size < 2) return
        if (d.bar) sd.createBarFromPoints(d.points, closed)
        else sd.addEntity(SdPolyline(SdIds.next(), d.points, closed && d.points.size >= 3))
    }

    private fun arcTap(screen: Pt) {
        val d = st.draft as? SdDraft.Arc3 ?: SdDraft.Arc3(emptyList(), null)
        val pts = d.points + snapped(screen)
        if (pts.size < 3) { st.draft = SdDraft.Arc3(pts, null); return }
        st.cancelDraft()
        val arc = SdTransform.arcFrom3(pts[0], pts[1], pts[2], SdIds.next())
        if (arc == null) sd.toast("The three points are in a line — no arc")
        else sd.addEntity(arc)
    }

    private fun finishFree() {
        val d = st.draft as? SdDraft.Free ?: return
        st.cancelDraft()
        val pts = SdTransform.simplify(d.points, 1.5 * dp / st.vp.scale)
        if (pts.size >= 2 && Bounds.of(pts).let { it.width + it.height } > 0) {
            sd.addEntity(SdFreehand(SdIds.next(), pts))
        }
    }

    private fun commitTwo(d: SdDraft.Two) {
        st.cancelDraft()
        val a = d.a; val b = d.b
        if (a.dist(b) < 1e-6) return
        val id = SdIds.next()
        val e: SdEntity? = when (d.tool) {
            SdTool.LINE -> SdLine(id, a, b)
            SdTool.ARROW -> SdArrow(id, a, b)
            SdTool.RECT -> if (a.x != b.x && a.y != b.y) SdRect(id, a, b) else null
            SdTool.CIRCLE -> SdCircle(id, a, a.dist(b))
            SdTool.DIMENSION -> SdDimension(id, a, b, offset = niceOffset())
            SdTool.STIRRUP -> { sd.createStirrup(a, b); null }
            SdTool.SLAB -> { sd.createSlab(a, b, opening = false); null }
            SdTool.OPENING -> { sd.createSlab(a, b, opening = true); null }
            else -> null
        }
        e?.let { sd.addEntity(it) }
    }

    /** نقرة على خط بأداة البُعد = بُعد مربوط بالخط ده على طول. */
    private fun autoDimension(screen: Pt) {
        val w = st.vp.toWorld(screen)
        val doc = sd.doc.value
        val hit = doc.entities.asReversed().firstOrNull {
            (it is SdLine || it is SdArrow) && SdHit.distance(w, it) <= tolMm()
        }
        val (a, b, target) = when (hit) {
            is SdLine -> Triple(hit.a, hit.b, hit.id)
            is SdArrow -> Triple(hit.a, hit.b, null)
            else -> return
        }
        st.cancelDraft()
        sd.addEntity(SdDimension(SdIds.next(), a, b, offset = niceOffset(), targetId = target))
    }

    private fun niceOffset(): Double {
        val raw = 36 * dp / st.vp.scale
        val step = SdViewport.gridStep(st.vp.scale, 8.0 * dp)
        return (Math.round(raw / step) * step).coerceAtLeast(step)
    }
}
