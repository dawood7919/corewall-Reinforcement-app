package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.engine.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor

/**
 * لوحة الرسم. كل كائن بيترسم من الهندسة المتخزّنة بالمليمتر في كل إطار —
 * مفيش صورة متخزّنة. سُمك السيخ على الشاشة = قطره الحقيقي × التكبير (بحد
 * أدنى عشان يتشاف)، فالنسب الهندسية صح في أي تكبير.
 */
@Composable
fun SdCanvas(sd: SdBarsViewModel, st: SdCanvasState, modifier: Modifier = Modifier) {
    val doc by sd.doc.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val multi by sd.multi.collectAsStateWithLifecycle()
    val grid by sd.grid.collectAsStateWithLifecycle()
    val tool by sd.tool.collectAsStateWithLifecycle()
    val focus by sd.focus.collectAsStateWithLifecycle()
    val fitRequest by sd.fitRequest.collectAsStateWithLifecycle()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val dp = density.density
    val slop = LocalViewConfiguration.current.touchSlop
    val interaction = remember(sd, st) { SdInteraction(sd, st, slop, dp) }

    // طلب الملاءمة بيتنفّذ مرة واحدة — مش كل ما اللوحة ترجع للعرض بعد تبويب تاني.
    LaunchedEffect(fitRequest, st.ready) {
        if (st.ready && st.fitSeen != fitRequest) { st.fitSeen = fitRequest; st.fit(sd.doc.value) }
    }
    LaunchedEffect(focus) {
        val id = focus ?: return@LaunchedEffect
        sd.doc.value.byId(id)?.let { st.centerOn(SdHit.bounds(it).inflate(300.0)) }
        sd.consumeFocus()
    }
    // تغيير الأداة بيلغي أي رسم نص-نص للأداة القديمة.
    LaunchedEffect(tool) { st.cancelDraft() }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged {
                val first = !st.ready
                st.widthPx = it.width.toFloat(); st.heightPx = it.height.toFloat()
                if (first) st.fit(sd.doc.value)
            }
            .pointerInput(interaction) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    interaction.onDown(Pt(down.position.x.toDouble(), down.position.y.toDouble()))
                    var multi = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.count { it.pressed }
                        if (pressed == 0) {
                            if (!multi) {
                                val p = ev.changes.first().position
                                interaction.onUp(Pt(p.x.toDouble(), p.y.toDouble()))
                            }
                            break
                        }
                        if (pressed >= 2) {
                            if (!multi) { multi = true; interaction.onCancelSingle() }
                            val zoom = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            val c = ev.calculateCentroid(useCurrent = true)
                            interaction.onTransform(pan.x, pan.y, zoom, c.x, c.y)
                        } else if (!multi) {
                            val p = ev.changes.first { it.pressed }.position
                            interaction.onMove(Pt(p.x.toDouble(), p.y.toDouble()))
                        }
                        ev.changes.forEach { it.consume() }
                    }
                }
            }
            .pointerInput(interaction) {
                // عجلة الماوس والقلم وهو فوق الشاشة (من غير لمس).
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: continue
                        when (ev.type) {
                            PointerEventType.Scroll -> {
                                interaction.onScroll(ch.scrollDelta.y, ch.position.x, ch.position.y)
                                ch.consume()
                            }
                            PointerEventType.Move -> if (!ch.pressed) {
                                interaction.onHover(Pt(ch.position.x.toDouble(), ch.position.y.toDouble()))
                            }
                            else -> Unit
                        }
                    }
                }
            }
    ) {
        val vp = st.vp
        drawRect(SdColors.canvas)
        if (grid) drawGrid(vp, dp)
        drawAxes(vp, dp)
        val hits = mutableListOf<LabelHit>()
        val ann = Ann.of(doc, vp.scale, dp, this.density, this.fontScale)
        val labels = LabelCollector(measurer, dp, ann)
        st.annLiftPx = ann.liftPx
        for (e in doc.entities) {
            val sel = e.id == selection || e.id in multi
            drawEntity(e, vp, dp, sel, labels, measurer, doc.standard, ann)
        }
        labels.flush(this, hits)
        st.labelHits = hits
        selection?.let { id -> doc.byId(id)?.let { drawHandles(it, vp, dp) } }
        st.draft?.let { drawDraft(it, vp, dp, measurer) }
        st.cursor?.let { if (st.draft != null || tool != SdTool.SELECT) drawSnap(it, st.snapKind, vp, dp) }
        // من غير مساطر: الشاشة أنضف، والإحداثيات في الركن.
    }
}

// ═════════════════════════════════════════════════ أدوات

private fun Pt.o() = Offset(x.toFloat(), y.toFloat())

private fun DrawScope.polyline(pts: List<Offset>, color: Color, width: Float, closed: Boolean = false, dash: Boolean = false) {
    if (pts.size < 2) return
    val p = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        if (closed) close()
    }
    drawPath(
        p, color,
        style = Stroke(
            width, cap = StrokeCap.Round, join = StrokeJoin.Round,
            pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(14f, 9f)) else null
        )
    )
}

private fun DrawScope.arrowHead(from: Offset, tip: Offset, size: Float, color: Color) {
    val d = (Pt(tip.x.toDouble(), tip.y.toDouble()) - Pt(from.x.toDouble(), from.y.toDouble())).unit()
    val n = d.perpLeft()
    val base = Pt(tip.x - d.x * size, tip.y - d.y * size)
    val p = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo((base.x + n.x * size * 0.35).toFloat(), (base.y + n.y * size * 0.35).toFloat())
        lineTo((base.x - n.x * size * 0.35).toFloat(), (base.y - n.y * size * 0.35).toFloat())
        close()
    }
    drawPath(p, color)
}

private fun fmtLen(v: Double) = SdCutting.fmt(v)

// ═════════════════════════════════════════════════ الشبكة والمحاور والمساطر

private fun DrawScope.drawGrid(vp: SdViewport, dp: Float) {
    val step = SdViewport.gridStep(vp.scale, 16.0 * dp)
    val major = step * 5
    val tl = vp.toWorld(0.0, 0.0)
    val br = vp.toWorld(size.width.toDouble(), size.height.toDouble())
    var x = floor(tl.x / step) * step
    while (x <= br.x) {
        val sx = (x * vp.scale + vp.tx).toFloat()
        val isMajor = abs(x / major - Math.round(x / major)) < 1e-6
        drawLine(if (isMajor) SdColors.gridMajor else SdColors.gridMinor, Offset(sx, 0f), Offset(sx, size.height), 1f)
        x += step
    }
    var y = floor(br.y / step) * step
    while (y <= tl.y) {
        val sy = (-y * vp.scale + vp.ty).toFloat()
        val isMajor = abs(y / major - Math.round(y / major)) < 1e-6
        drawLine(if (isMajor) SdColors.gridMajor else SdColors.gridMinor, Offset(0f, sy), Offset(size.width, sy), 1f)
        y += step
    }
}

private fun DrawScope.drawAxes(vp: SdViewport, dp: Float) {
    val o = vp.toScreen(Pt(0.0, 0.0)).o()
    val len = 40 * dp
    drawLine(SdColors.axisX, o, Offset(o.x + len, o.y), 2 * dp)
    drawLine(SdColors.axisY, o, Offset(o.x, o.y - len), 2 * dp)
    arrowHead(o, Offset(o.x + len, o.y), 8 * dp, SdColors.axisX)
    arrowHead(o, Offset(o.x, o.y - len), 8 * dp, SdColors.axisY)
}

private fun DrawScope.drawRulers(vp: SdViewport, dp: Float, m: TextMeasurer) {
    val h = 18 * dp
    drawRect(SdColors.ruler, Offset(0f, 0f), Size(size.width, h))
    drawRect(SdColors.ruler, Offset(0f, 0f), Size(h, size.height))
    val step = SdViewport.gridStep(vp.scale, 70.0 * dp)
    val style = TextStyle(color = SdColors.toolbarMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    val tl = vp.toWorld(0.0, 0.0)
    val br = vp.toWorld(size.width.toDouble(), size.height.toDouble())
    var x = ceil(tl.x / step) * step
    while (x <= br.x) {
        val sx = (x * vp.scale + vp.tx).toFloat()
        if (sx > h) {
            drawLine(SdColors.toolbarMuted, Offset(sx, h - 6 * dp), Offset(sx, h), 1f)
            drawText(m.measure(fmtLen(x), style), topLeft = Offset(sx + 2 * dp, 2 * dp))
        }
        x += step
    }
    var y = ceil(br.y / step) * step
    while (y <= tl.y) {
        val sy = (-y * vp.scale + vp.ty).toFloat()
        if (sy > h) {
            drawLine(SdColors.toolbarMuted, Offset(h - 6 * dp, sy), Offset(h, sy), 1f)
            rotate(-90f, Offset(2 * dp, sy - 2 * dp)) {
                drawText(m.measure(fmtLen(y), style), topLeft = Offset(2 * dp, sy - 2 * dp))
            }
        }
        y += step
    }
    drawRect(SdColors.toolbar, Offset(0f, 0f), Size(h, h))
    drawText(m.measure("mm", style.copy(fontSize = 7.sp)), topLeft = Offset(1.5f * dp, 3 * dp))
}

// ═════════════════════════════════════════════════ الكائنات

/**
 * أرقام الأبعاد بتتجمّع الأول وبتترسم في الآخر: كده بتبقى فوق كل الخطوط،
 * وبتتوزّع مع بعض عشان مايغطّوش على بعض.
 */
/**
 * حجم الكتابة على اللوحة حسب الإعدادات. DRAWING: الأرقام جزء من الرسم
 * (ارتفاعها بالمليمتر) فبتكبر وتصغر مع الزوم زي أوتوكاد. SCREEN: ثابتة.
 */
private class Ann(
    val textPx: Float,
    val density: Float,
    val fontScale: Float,
    val style: DimStyle,
    val angles: Boolean,
    val units: Boolean,
    val qty: Map<String, Int>,
    val display: SdDisplay
) {
    /** مسافة الوصف تحت السيخ (بعد أرقام الأبعاد) بالبكسل. */
    val liftPx: Float get() = textPx * (if (style == DimStyle.TEXT_ONLY) 2.3f else 3.7f)

    /** أصغر من كده مالهاش لازمة تتكتب — هتبقى نقط. */
    val visible: Boolean get() = textPx >= 5f
    fun sp(factor: Float) = (textPx * factor / density / fontScale).sp

    companion object {
        fun of(doc: SdDocument, scale: Double, dp: Float, density: Float, fontScale: Float): Ann {
            val d = doc.display
            val px = if (d.textScaling == TextScaling.DRAWING) (d.textHeight * scale).toFloat()
            else 12f * dp * fontScale * (d.textHeight / 70.0).toFloat()
            return Ann(px.coerceAtMost(400f), density, fontScale, d.dimStyle, d.showAngles, d.showUnits, doc.quantityByMark(), d)
        }
    }
}

private class LabelCollector(val m: TextMeasurer, val dp: Float, val ann: Ann) {
    val units: Boolean get() = ann.units
    /** أماكن ثابتة (الوصف) — مش بتتزق، بس لازم تتداس. */
    val extraHits = mutableListOf<LabelHit>()
    class Item(
        val text: String, val center: Pt, val push: Pt, val angle: Float,
        val hit: LabelHit?, val color: Color
    )
    val items = mutableListOf<Item>()
    val style = TextStyle(fontSize = ann.sp(1f), fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)

    fun add(value: Double, override: String?, center: Pt, push: Pt, angle: Float, hit: LabelHit?, color: Color) {
        if (!ann.visible) return
        val t = override ?: (fmtLen(value) + if (units) " mm" else "")
        items += Item(t, center, push, angle, hit, color)
    }

    fun flush(scope: DrawScope, out: MutableList<LabelHit>) {
        val layouts = items.map { m.measure(it.text, style.copy(color = it.color)) }
        val boxes = items.mapIndexed { i, it ->
            val l = layouts[i]
            // صندوق محاذي للمحاور يغطّي النص بعد الدوران.
            val rad = Math.toRadians(it.angle.toDouble())
            val w = abs(l.size.width * kotlin.math.cos(rad)) + abs(l.size.height * kotlin.math.sin(rad))
            val h = abs(l.size.width * kotlin.math.sin(rad)) + abs(l.size.height * kotlin.math.cos(rad))
            LabelBox(it.center.x, it.center.y, w, h)
        }
        val placed = SdLabels.place(boxes, items.map { it.push }, minOf(14.0 * dp, ann.textPx * 0.9))
        items.forEachIndexed { i, it ->
            val b = placed[i]
            val l = layouts[i]
            val c = Offset(b.cx.toFloat(), b.cy.toFloat())
            with(scope) {
                drawRoundRectBehind(c, l.size.width.toFloat(), l.size.height.toFloat(), it.angle)
                rotate(it.angle, c) {
                    drawText(l, topLeft = Offset(c.x - l.size.width / 2f, c.y - l.size.height / 2f))
                }
            }
            it.hit?.let { h -> out += h.copy(box = b) }
        }
        // الوصف في الآخر: lastOrNull في الالتقاط بيدّيله الأولوية.
        out += extraHits
    }

    private fun DrawScope.drawRoundRectBehind(c: Offset, w: Float, h: Float, angle: Float) {
        rotate(angle, c) {
            drawRect(
                SdColors.canvas.copy(alpha = 0.85f),
                Offset(c.x - w / 2f - ann.textPx * 0.15f, c.y - h / 2f), Size(w + ann.textPx * 0.3f, h)
            )
        }
    }
}

/** زاوية نص مقروء (مايتقلبش راسه تحت). */
private fun readableAngle(a: Offset, b: Offset): Float {
    var ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
    if (ang > 90f) ang -= 180f
    if (ang <= -90f) ang += 180f
    return ang
}

/**
 * بُعد على الشاشة: خطوط امتداد + خط بأسهم + الرقم. [nrm] اتجاه الإزاحة
 * على الشاشة، [off] الإزاحة بالبكسل.
 */
private fun DrawScope.dimensionLines(
    a: Offset, b: Offset, nrm: Pt, off: Float, dp: Float, color: Color, style: DimStyle = DimStyle.ARROWS
): Pair<Offset, Offset> {
    val n = Offset(nrm.x.toFloat(), nrm.y.toFloat())
    val da = a + n * off
    val db = b + n * off
    if (style == DimStyle.TEXT_ONLY) return da to db
    if (abs(off) > 1f) {
        val sgn = if (off >= 0) 1f else -1f
        drawLine(color, a + n * (3 * dp * sgn), da + n * (5 * dp * sgn), 1f * dp)
        drawLine(color, b + n * (3 * dp * sgn), db + n * (5 * dp * sgn), 1f * dp)
    }
    drawLine(color, da, db, 1f * dp)
    if (style == DimStyle.ARROWS) {
        if ((db - da).getDistance() > 20 * dp) {
            arrowHead(db, da, 8 * dp, color)
            arrowHead(da, db, 8 * dp, color)
        }
    } else {
        // شرطة مايلة 45° عند كل طرف.
        val len = (db - da).getDistance().coerceAtLeast(1f)
        val dir = (db - da) / len
        val t = (dir + Offset(dir.y, -dir.x)) * (4.5f * dp / 1.4142f)
        drawLine(SdColors.dimText, da - t, da + t, 1.6f * dp)
        drawLine(SdColors.dimText, db - t, db + t, 1.6f * dp)
    }
    return da to db
}

private fun DrawScope.drawEntity(
    e: SdEntity, vp: SdViewport, dp: Float, sel: Boolean, labels: LabelCollector, m: TextMeasurer,
    std: SdStandard, ann: Ann
) {
    val color = if (sel) SdColors.selected else SdColors.object_
    val w = (if (sel) 2.5f else 1.6f) * dp
    when (e) {
        is SdLine -> drawLine(color, vp.toScreen(e.a).o(), vp.toScreen(e.b).o(), w, StrokeCap.Round)
        is SdArrow -> {
            val a = vp.toScreen(e.a).o(); val b = vp.toScreen(e.b).o()
            drawLine(color, a, b, w, StrokeCap.Round)
            arrowHead(a, b, 12 * dp, color)
        }
        is SdPolyline -> {
            val pts = e.points.map { vp.toScreen(it).o() }
            val info = e.slab
            if (info == null) polyline(pts, color, w, e.closed)
            else drawSlab(pts, info, sel, dp, m, ann)
        }
        is SdRect -> polyline(SdSnap.rectCorners(e).map { vp.toScreen(it).o() }, color, w, closed = true)
        is SdCircle -> drawCircle(color, (e.r * vp.scale).toFloat(), vp.toScreen(e.c).o(), style = Stroke(w))
        is SdArc -> polyline(SdHit.arcPoints(e).map { vp.toScreen(it).o() }, color, w)
        is SdFreehand -> polyline(e.points.map { vp.toScreen(it).o() }, color, w)
        is SdText -> {
            val px = (e.heightMm * vp.scale).toFloat().coerceAtLeast(6f)
            val style = TextStyle(color = if (sel) SdColors.selected else SdColors.text, fontSize = (px / density / fontScale).sp)
            val l = m.measure(e.text, style)
            val p = vp.toScreen(e.at).o()
            drawText(l, topLeft = Offset(p.x, p.y - l.size.height))
        }
        is SdDimension -> {
            val a = vp.toScreen(e.a).o(); val b = vp.toScreen(e.b).o()
            val nw = (e.b - e.a).unit().perpLeft()
            val nrm = Pt(nw.x, -nw.y)
            val off = (e.offset * vp.scale).toFloat()
            val c = if (sel) SdColors.selected else SdColors.dim
            val (da, db) = dimensionLines(a, b, nrm, off, dp, c,
                if (ann.style == DimStyle.TEXT_ONLY) DimStyle.TICKS else ann.style)
            val dir = (Pt(db.x.toDouble(), db.y.toDouble()) - Pt(da.x.toDouble(), da.y.toDouble())).unit()
            val shift = e.textShift * vp.scale
            val mid = Pt((da.x + db.x) / 2.0 + dir.x * shift, (da.y + db.y) / 2.0 + dir.y * shift) + nrm * (9.0 * dp)
            labels.add(
                e.value, e.textOverride, mid, nrm, readableAngle(da, db),
                LabelHit(e.id, null, 0, e.value, LabelBox(0.0, 0.0, 0.0, 0.0)),
                if (sel) SdColors.selected else SdColors.dimText
            )
        }
        is SdBarEntity -> drawBar(e, vp, dp, sel, labels, m, std, ann)
    }
}

private fun DrawScope.drawBar(
    e: SdBarEntity, vp: SdViewport, dp: Float, sel: Boolean, labels: LabelCollector, m: TextMeasurer,
    std: SdStandard, ann: Ann
) {
    val bar = e.bar
    val path = SdBarGeometry.path(bar)
    val pts = path.points.map { vp.toScreen(it).o() }
    val color = if (sel) SdColors.selected else SdColors.bar
    // مجموعة (Rebar set): الأسياخ اللي طريقة العرض بتقول عليها + خط التوزيع.
    val offsets = SdBarSets.offsets(bar)
    for (i in SdBarSets.visible(bar)) {
        val o = offsets[i]
        drawRebar(if (i == 0) path.points else path.points.map { it + o }, bar, std, vp, dp, sel, ann.display)
    }
    if (ann.display.showDistribution) SdBarSets.line(bar)?.let { (la, lb) ->
        val a = vp.toScreen(la).o(); val b = vp.toScreen(lb).o()
        val lc = if (sel) SdColors.selected else SdColors.dimText
        drawLine(lc, a, b, 1.2f * dp)
        val len = (b - a).getDistance()
        val dir = if (len < 1e-3f) Offset(0f, 1f) else (b - a) / len
        val t = (dir + Offset(dir.y, -dir.x)) * (5f * dp / 1.4142f)
        val n = offsets.size
        val stepPx = if (n > 1) len / (n - 1) else 0f
        // شرطة عند كل سيخ لو المسافة على الشاشة كفاية، وعند الطرفين دايماً.
        val every = stepPx >= 5f * dp && n <= 400
        for (k in 0 until n) {
            if (!every && k != 0 && k != n - 1) continue
            val c = a + dir * (stepPx * k)
            val big = k == 0 || k == n - 1
            drawLine(lc, c - t * (if (big) 1f else 0.6f), c + t * (if (big) 1f else 0.6f), (if (big) 1.6f else 1f) * dp)
        }
    }
    val sb = Bounds.of(pts.map { Pt(it.x.toDouble(), it.y.toDouble()) })

    // الوصف ("B01  13T20 @200") تحت السيخ — بيتسحب لأي مكان وبيفضل تابع للسيخ.
    run {
        if (!ann.visible || !ann.display.showDescriptions) return@run
        val anchorW = SdBarText.anchor(bar, SdBarText.liftFor(ann.liftPx + (bar.diameter * vp.scale / 2).toFloat(), vp.scale))
        val a = vp.toScreen(anchorW).o()
        val ink = if (sel) SdColors.selected else SdColors.text
        val markL = m.measure(bar.mark + "  ", TextStyle(color = if (bar.detail) SdColors.accent else SdColors.textMuted, fontSize = ann.sp(1f), fontWeight = FontWeight.Bold))
        val descL = m.measure(SdBarText.label(bar, ann.qty[bar.mark], std, ann.display), TextStyle(color = ink, fontSize = ann.sp(1.25f), fontWeight = FontWeight.Bold))
        val tw = markL.size.width + descL.size.width
        val left = a.x - tw / 2f
        val top = a.y
        val baseY = top + descL.size.height
        drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(left - 6 * dp, top - 3 * dp), Size(tw + 12 * dp, descL.size.height + 8 * dp),
            androidx.compose.ui.geometry.CornerRadius(4 * dp))
        drawText(markL, topLeft = Offset(left, baseY - markL.size.height - 1 * dp))
        drawText(descL, topLeft = Offset(left + markL.size.width, top))
        val ul = baseY + 2 * dp
        drawLine(ink, Offset(left, ul), Offset(left + tw, ul), 1.4f * dp)
        // خط إشارة بس لو الوصف اتسحب بعيد عن السيخ.
        if (bar.labelOffset != null) {
            val from = Offset(a.x, top - 3 * dp)
            val target = vp.toScreen(SdBarText.leaderTarget(bar, vp.toWorld(Pt(from.x.toDouble(), from.y.toDouble())))).o()
            if ((from - target).getDistance() > 70 * dp) {
                drawLine(ink.copy(alpha = 0.7f), from, target, 1.1f * dp)
                drawCircle(ink.copy(alpha = 0.7f), 3 * dp, target)
            }
        }
        labels.extraHits += LabelHit(
            e.id, null, 0, 0.0,
            LabelBox(a.x.toDouble(), (top + descL.size.height / 2f).toDouble(), tw + 16.0 * dp, descL.size.height + 16.0 * dp),
            desc = true
        )
    }

    // سيخ صغير جداً على الشاشة: الأرقام هتغطّيه — العلامة كفاية لحد ما يكبّر.
    if (sb.width + sb.height < 40 * dp) return

    if (!ann.visible) return
    if (!ann.display.showDimensions) return
    val centre = vp.toScreen(path.centroid)
    val barHalf = (bar.diameter * vp.scale / 2).toFloat()
    val off = if (ann.style == DimStyle.TEXT_ONLY) barHalf else barHalf + ann.textPx * 1.6f
    for (s in path.segs) {
        val a = vp.toScreen(s.a).o(); val b = vp.toScreen(s.b).o()
        if (s.kind == SegKind.DIAMETER) {
            val (da, db) = dimensionLines(a, b, Pt(0.0, 0.0), 0f, dp, SdColors.dim)
            val mid = Pt((da.x + db.x) / 2.0, (da.y + db.y) / 2.0 - 10 * dp)
            labels.add(s.value, null, mid, Pt(0.0, -1.0), 0f,
                LabelHit(e.id, s.kind, s.index, s.value, LabelBox(0.0, 0.0, 0.0, 0.0)), SdColors.dimText)
            continue
        }
        val ab = Pt((b.x - a.x).toDouble(), (b.y - a.y).toDouble())
        if (ab.len() < 6 * dp) continue
        var nrm = ab.unit().perpLeft()
        val anchor = vp.toScreen(s.anchor)
        if ((anchor.x - centre.x) * nrm.x + (anchor.y - centre.y) * nrm.y < 0) nrm = nrm * -1.0
        val (da, db) = dimensionLines(a, b, nrm, off, dp, if (sel) SdColors.selected else SdColors.dim, ann.style)
        val mid = Pt((da.x + db.x) / 2.0, (da.y + db.y) / 2.0) + nrm * (ann.textPx * 0.75)
        labels.add(
            s.value, null, mid, nrm, readableAngle(da, db),
            LabelHit(e.id, s.kind, s.index, s.value, LabelBox(0.0, 0.0, 0.0, 0.0)),
            if (sel) SdColors.selected else SdColors.dimText
        )
    }

    // أرقام زوايا الثني جوّه كل ركن — بتتداس وتتعدّل زي الأطوال.
    if (ann.angles) for (bm in SdBarGeometry.bendMarks(bar)) {
        val v = vp.toScreen(bm.at)
        val inside = Pt(bm.inside.x, -bm.inside.y)
        val at = v + inside * (ann.textPx * 2.2 + barHalf)
        labels.add(
            abs(bm.angle), "${SdCutting.fmt(abs(bm.angle))}°", at, inside, 0f,
            LabelHit(e.id, null, bm.index, bm.angle, LabelBox(0.0, 0.0, 0.0, 0.0), bend = true),
            if (sel) SdColors.selected else SdColors.angle
        )
    }
}

/**
 * السيخ زي ما بيتصنع: خط المنتصف ملفوف بنصف قطر الثني الحقيقي، وسُمكه
 * القطر الحقيقي، ومتظلّل كأسطوانة وعليه ريش (نتوءات) — شكل Revit.
 * لو صغير على الشاشة بيترسم خط عادي.
 */
private fun DrawScope.drawRebar(
    world: List<Pt>, bar: SdBar, std: SdStandard, vp: SdViewport, dp: Float, sel: Boolean, display: SdDisplay
) {
    val d = bar.diameter.toDouble()
    val r = bar.bendRadius ?: std.radiusFor(bar.diameter)
    val centre = if (bar.shape == BarShape.CIRCULAR) world else SdBarGeometry.filleted(world, r + d / 2)
    val pts = centre.map { vp.toScreen(it).o() }
    if (pts.size < 2) return
    val w = (d * vp.scale).toFloat()
    val tint = if (display.colorByDiameter) SdColors.forDiameter(bar.diameter) else null
    val path = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
    }
    fun st(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (display.barStyle == BarStyle.CENTERLINE || w < 3f * dp) {
        if (sel) drawPath(path, SdColors.selected.copy(alpha = 0.35f), style = st(7f * dp))
        drawPath(path, if (sel) SdColors.selected else tint ?: SdColors.bar, style = st(maxOf(if (display.barStyle == BarStyle.CENTERLINE) 1.8f * dp else w, 2.2f * dp)))
        return
    }
    if (sel) drawPath(path, SdColors.selected.copy(alpha = 0.45f), style = st(w + 8f * dp))
    if (display.barStyle == BarStyle.SOLID) {
        drawPath(path, tint ?: SdColors.steelDark, style = st(w))
        return
    }
    drawPath(path, SdColors.steelDark, style = st(w))
    drawPath(path, tint ?: SdColors.steelMid, style = st(w * 0.72f))
    drawPath(path, SdColors.steelLight, style = st(w * 0.26f))

    // الريش: خطوط مايلة عرض السيخ كل ~0.65d.
    if (w < 7f * dp) return
    val step = (0.65 * d * vp.scale).toFloat()
    val ribW = maxOf(1f, w * 0.09f)
    val ribColor = SdColors.steelDark.copy(alpha = 0.6f)
    var carry = step / 2
    var count = 0
    for (k in 1 until pts.size) {
        val a = pts[k - 1]; val b = pts[k]
        val seg = b - a
        val len = seg.getDistance()
        if (len < 1e-3f) continue
        val u = seg / len
        val n = Offset(-u.y, u.x)
        // ميل الريشة ~25° عن العمودي.
        val dir = (n * 0.906f + u * 0.423f) * (w * 0.46f)
        var t = carry
        while (t < len && count < 4000) {
            val c = a + u * t
            drawLine(ribColor, c - dir, c + dir, ribW, StrokeCap.Round)
            t += step; count++
        }
        carry = t - len
    }
}

private fun DrawScope.drawHandles(e: SdEntity, vp: SdViewport, dp: Float) {
    val s = 9 * dp
    val hs = SdTransform.handles(e)
    val setEnd = if (e is SdBarEntity && e.bar.set != null) hs.size - 1 else -1
    hs.forEachIndexed { i, it ->
        val p = vp.toScreen(it).o()
        if (i == setEnd) {
            drawCircle(Color.White, 7 * dp, p)
            drawCircle(SdColors.selected, 7 * dp, p, style = Stroke(2f * dp))
            return@forEachIndexed
        }
        drawRect(Color.White, Offset(p.x - s / 2, p.y - s / 2), Size(s, s))
        drawRect(SdColors.selected, Offset(p.x - s / 2, p.y - s / 2), Size(s, s), style = Stroke(1.5f * dp))
    }
}

// ═════════════════════════════════════════════════ الرسم الجاري والالتقاط

private fun DrawScope.drawDraft(d: SdDraft, vp: SdViewport, dp: Float, m: TextMeasurer) {
    val c = SdColors.draft
    val w = 1.8f * dp
    val readout = TextStyle(color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    fun info(text: String, at: Offset) {
        val l = m.measure(text, readout)
        val tl = Offset(at.x + 14 * dp, at.y - 14 * dp - l.size.height)
        drawRect(SdColors.toolbar.copy(alpha = 0.9f), tl - Offset(4 * dp, 2 * dp),
            Size(l.size.width + 8 * dp, l.size.height + 4 * dp))
        drawText(l, topLeft = tl)
    }
    fun lenAng(a: Pt, b: Pt): String {
        val v = b - a
        val ang = Math.toDegrees(atan2(v.y, v.x))
        return "L=${fmtLen(v.len())}  ∠${fmtLen(ang)}°"
    }
    when (d) {
        is SdDraft.Two -> {
            val a = vp.toScreen(d.a).o(); val b = vp.toScreen(d.b).o()
            when (d.tool) {
                SdTool.RECT, SdTool.STIRRUP, SdTool.SLAB, SdTool.OPENING -> {
                    polyline(listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y)), c, w, closed = true, dash = true)
                    info("${fmtLen(abs(d.b.x - d.a.x))} × ${fmtLen(abs(d.b.y - d.a.y))}", b)
                }
                SdTool.SELECT -> {
                    // مستطيل التحديد: اللي جوّاه بالكامل هيتحدد.
                    val tl = Offset(minOf(a.x, b.x), minOf(a.y, b.y))
                    drawRect(SdColors.accent.copy(alpha = 0.08f), tl, Size(abs(b.x - a.x), abs(b.y - a.y)))
                    polyline(listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y)), SdColors.accent, 1.5f * dp, closed = true, dash = true)
                }
                SdTool.CIRCLE -> {
                    drawCircle(c, (d.a.dist(d.b) * vp.scale).toFloat(), a,
                        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 9f))))
                    drawLine(c, a, b, 1f * dp)
                    info("R=${fmtLen(d.a.dist(d.b))}", b)
                }
                else -> {
                    polyline(listOf(a, b), c, w, dash = true)
                    if (d.tool == SdTool.ARROW) arrowHead(a, b, 12 * dp, c)
                    info(lenAng(d.a, d.b), b)
                }
            }
            drawCircle(c, 3.5f * dp, a)
        }
        is SdDraft.Poly -> {
            val pts = d.points.map { vp.toScreen(it).o() }
            if (d.bar) polyline(pts, SdColors.steelMid, 5f * dp) else polyline(pts, c, w)
            pts.forEach { drawCircle(c, 3.5f * dp, it) }
            d.hover?.let { h ->
                val hp = vp.toScreen(h).o()
                pts.lastOrNull()?.let { polyline(listOf(it, hp), c, w, dash = true) }
                d.points.lastOrNull()?.let { info(lenAng(it, h), hp) }
            }
        }
        is SdDraft.Arc3 -> {
            val all = d.points + listOfNotNull(d.hover)
            all.forEach { drawCircle(c, 3.5f * dp, vp.toScreen(it).o()) }
            if (all.size == 3) {
                SdTransform.arcFrom3(all[0], all[1], all[2], "draft")?.let { arc ->
                    polyline(SdHit.arcPoints(arc).map { vp.toScreen(it).o() }, c, w, dash = true)
                    info("R=${fmtLen(arc.r)}  ${fmtLen(abs(arc.sweepDeg))}°", vp.toScreen(all[2]).o())
                }
            } else if (all.size == 2) {
                polyline(all.map { vp.toScreen(it).o() }, c, 1f * dp, dash = true)
            }
        }
        is SdDraft.Free -> polyline(d.points.map { vp.toScreen(it).o() }, c, w)
    }
}

private fun DrawScope.drawSnap(p: Pt, kind: SnapKind, vp: SdViewport, dp: Float) {
    val o = vp.toScreen(p).o()
    val s = 7 * dp
    val c = SdColors.snap
    val st = Stroke(1.6f * dp)
    when (kind) {
        SnapKind.END -> drawRect(c, Offset(o.x - s, o.y - s), Size(2 * s, 2 * s), style = st)
        SnapKind.MID -> polyline(listOf(Offset(o.x, o.y - s), Offset(o.x + s, o.y + s), Offset(o.x - s, o.y + s)), c, 1.6f * dp, closed = true)
        SnapKind.CENTER -> drawCircle(c, s, o, style = st)
        SnapKind.GRID -> {
            drawLine(c, Offset(o.x - s, o.y - s), Offset(o.x + s, o.y + s), 1.4f * dp)
            drawLine(c, Offset(o.x - s, o.y + s), Offset(o.x + s, o.y - s), 1.4f * dp)
        }
        SnapKind.ANGLE -> {
            drawLine(c, Offset(o.x - s, o.y), Offset(o.x + s, o.y), 1.4f * dp)
            drawLine(c, Offset(o.x, o.y - s), Offset(o.x, o.y + s), 1.4f * dp)
        }
        SnapKind.NONE -> drawCircle(c, 2.5f * dp, o)
    }
}

/**
 * بلاطة: خرسانة رمادي فاتح بحدود سميكة واسمها وسُمكها؛ الفتحة بعلامة X
 * وحدود متقطعة — نفس رموز لوح الشوب دروينج.
 */
private fun DrawScope.drawSlab(pts: List<Offset>, info: SlabInfo, sel: Boolean, dp: Float, m: TextMeasurer, ann: Ann) {
    if (pts.size < 3) return
    val path = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
        close()
    }
    val edge = if (sel) SdColors.selected else SdColors.object_
    if (info.kind == SlabKind.OPENING) {
        drawPath(path, Color.White)
        val xs = pts.map { it.x }; val ys = pts.map { it.y }
        val tl = Offset(xs.min(), ys.min()); val br = Offset(xs.max(), ys.max())
        drawLine(edge.copy(alpha = 0.6f), tl, br, 1f * dp)
        drawLine(edge.copy(alpha = 0.6f), Offset(br.x, tl.y), Offset(tl.x, br.y), 1f * dp)
        drawPath(path, edge, style = Stroke(1.6f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * dp, 6f * dp))))
        return
    }
    drawPath(path, SdColors.concrete)
    drawPath(path, edge, style = Stroke((if (sel) 3f else 2.2f) * dp, join = StrokeJoin.Miter))
    if (!ann.visible) return
    val xs = pts.map { it.x }; val ys = pts.map { it.y }
    val l = m.measure(
        "${info.name}  (h=${SdCutting.fmt(info.thickness)})",
        TextStyle(color = SdColors.textMuted, fontSize = ann.sp(1.1f), fontWeight = FontWeight.Bold)
    )
    drawText(l, topLeft = Offset(xs.min() + 6 * dp, ys.min() + 4 * dp))
}
