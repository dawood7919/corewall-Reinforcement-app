package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.engine.*

/** لوحة الخصائص — بتتعرض جنب اللوحة على التابلت، وكـbottom sheet على الموبايل. */
@Composable
fun SdPropertiesContent(
    sd: SdBarsViewModel,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit = {}
) {
    val doc by sd.doc.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val e = selection?.let { doc.byId(it) }
    Column(
        modifier
            .background(SdColors.panel)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        header()
        Text("Selected object", fontWeight = FontWeight.Bold, color = SdColors.text, fontSize = 16.sp)
        when (e) {
            null -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nothing selected.\n\nTap a bar or object on the canvas, or a row in the BBS. " +
                        "Add bars from the Shape Library, or draw a line/polyline and convert it to a bar.",
                    color = SdColors.textMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                StandardSection(sd, doc.standard)
            }
            is SdBarEntity -> BarProperties(sd, e, doc.standard)
            else -> EntityProperties(sd, e)
        }
    }
}

@Composable
private fun BarProperties(sd: SdBarsViewModel, e: SdBarEntity, std: SdStandard) {
    val bar = e.bar
    val id = e.id
    val cut = remember(bar, std) { SdCutting.compute(bar, std) }

    SdSectionTitle("Bar")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SdTextField("Bar mark", bar.mark, { m -> sd.updateBar(id) { it.copy(mark = m.trim()) } }, Modifier.weight(1f))
        SdNumberField(
            "Quantity", bar.quantity.toDouble(),
            { q -> q?.let { v -> sd.updateBar(id) { it.copy(quantity = v.toInt().coerceAtLeast(0)) } } },
            Modifier.weight(1f), suffix = "no.", decimals = false
        )
    }

    SdSectionTitle("Diameter")
    FlowRowCompat {
        for (d in SdCutting.STANDARD_DIAMETERS) {
            SdChip("T$d", bar.diameter == d, { sd.updateBar(id) { it.copy(diameter = d) } })
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SdNumberField(
            "Custom Ø", bar.diameter.toDouble(),
            { v -> v?.let { d -> if (d >= 4 && d <= 60) sd.updateBar(id) { it.copy(diameter = d.toInt()) } } },
            Modifier.weight(1f), decimals = false
        )
        SdTextField("Steel grade", bar.grade, { g -> sd.updateBar(id) { it.copy(grade = g.trim()) } }, Modifier.weight(1f))
    }

    SdSectionTitle("Shape")
    ShapePicker(bar.shape) { s -> sd.updateBar(id) { SdShapes.changeShape(it, s) } }
    SdTextField("Structural element", bar.element, { t -> sd.updateBar(id) { it.copy(element = t.trim()) } }, Modifier.fillMaxWidth())

    if (bar.shape == BarShape.CIRCULAR) {
        SdSectionTitle("Circular bar")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SdNumberField("Outer diameter", bar.circleDiameter,
                { v -> sd.updateBar(id) { it.copy(circleDiameter = v) } }, Modifier.weight(1f), allowEmpty = true)
            SdNumberField("Lap length", bar.lap,
                { v -> sd.updateBar(id) { it.copy(lap = v) } }, Modifier.weight(1f), allowEmpty = true)
        }
    } else {
        SdSectionTitle("Segment dimensions (outside)")
        bar.legs.forEachIndexed { i, leg ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SdNumberField(
                    "${SdShapes.legName(i)}" + if (leg.isArc) " (arc, developed)" else "",
                    leg.developed(),
                    { v -> v?.let { len -> if (len > 0) sd.updateBar(id, "leg$i") { SdShapes.setLeg(it, i, len) } } },
                    Modifier.weight(1f)
                )
                if (i < bar.bends.size) {
                    SdNumberField(
                        "Bend ${i + 1}", bar.bends[i],
                        { v -> v?.let { a -> if (a > -180 && a < 180) sd.updateBar(id) { SdShapes.setBend(it, i, a) } } },
                        Modifier.weight(0.8f), suffix = "°", allowNegative = true
                    )
                } else Spacer(Modifier.weight(0.8f))
            }
        }
        if (bar.shape == BarShape.CUSTOM || bar.shape == BarShape.STRAIGHT) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    sd.updateBar(id) {
                        it.copy(
                            shape = if (it.legs.isNotEmpty()) BarShape.CUSTOM else it.shape,
                            legs = it.legs + Leg(500.0),
                            bends = if (it.legs.isEmpty()) it.bends else it.bends + 90.0
                        )
                    }
                }) { Icon(Icons.Filled.Add, null); Text(" Add segment") }
                if (bar.legs.size > 1) TextButton(onClick = {
                    sd.updateBar(id) { it.copy(legs = it.legs.dropLast(1), bends = it.bends.dropLast(1)) }
                }) { Icon(Icons.Filled.Remove, null); Text(" Remove last") }
            }
        }

        SdSectionTitle("Hooks")
        HookRow("Start hook", bar.startHook) { h -> sd.updateBar(id) { it.copy(startHook = h) } }
        HookRow("End hook", bar.endHook) { h -> sd.updateBar(id) { it.copy(endHook = h) } }
    }

    SdSectionTitle("Bending")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SdNumberField(
            "Bend radius (blank = ${SdCutting.fmt(std.radiusFor(bar.diameter))} std)", bar.bendRadius,
            { v -> sd.updateBar(id) { it.copy(bendRadius = v?.takeIf { r -> r > 0 }) } },
            Modifier.weight(1f), allowEmpty = true
        )
        SdNumberField(
            "Rotation", bar.rotationDeg,
            { v -> v?.let { r -> sd.updateBar(id) { it.copy(rotationDeg = SdTransform.normDeg(r)) } } },
            Modifier.weight(0.7f), suffix = "°", allowNegative = true
        )
    }

    SdSectionTitle("Cutting length")
    CuttingCard(cut, bar)
    SdNumberField(
        "Manual override (blank = calculated)", bar.cuttingOverride,
        { v -> sd.updateBar(id) { it.copy(cuttingOverride = v?.takeIf { c -> c > 0 }) } },
        Modifier.fillMaxWidth(), allowEmpty = true
    )
    val uw = SdWeight.unitWeight(bar.diameter)
    val total = cut.value?.let { it * bar.quantity / 1000.0 }
    Text(
        "Unit weight ${fx(uw, 3)} kg/m · Total length " +
            (total?.let { fx(it, 2) + " m" } ?: "—") + " · Total weight " +
            (total?.let { fx(it * uw, 2) + " kg" } ?: "—"),
        fontSize = 12.sp, color = SdColors.textMuted, modifier = Modifier.padding(top = 4.dp)
    )

    SdSectionTitle("Notes")
    SdTextField("Notes", bar.notes, { t -> sd.updateBar(id) { it.copy(notes = t) } }, Modifier.fillMaxWidth(), singleLine = false)

    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { sd.updateEntity(id) { SdTransform.rotateBar(it as SdBarEntity, 90.0) } }) {
            Icon(Icons.Filled.RotateRight, null, Modifier.size(18.dp)); Text(" 90°")
        }
        OutlinedButton(onClick = { sd.duplicateSelected() }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)) }
        OutlinedButton(onClick = { sd.deleteSelected() }) { Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = SdColors.error) }
    }
}

@Composable
private fun HookRow(label: String, hook: Hook?, onChange: (Hook?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(checked = hook != null, onCheckedChange = { on -> onChange(if (on) Hook(90.0, 0.0) else null) })
        if (hook == null) {
            Text(label + " — none", color = SdColors.textMuted, fontSize = 13.sp)
        } else {
            SdNumberField("$label angle", hook.angleDeg,
                { v -> v?.let { a -> if (a > 0 && a <= 180) onChange(hook.copy(angleDeg = a)) } },
                Modifier.weight(0.8f), suffix = "°")
            SdNumberField("Length", hook.length,
                { v -> v?.let { l -> onChange(hook.copy(length = l)) } }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CuttingCard(cut: CutResult, bar: SdBar) {
    val (color, label) = when (cut.status) {
        CutStatus.OK -> SdColors.ok to "Calculated"
        CutStatus.INCOMPLETE -> SdColors.error to "Incomplete — missing data"
        CutStatus.OVERRIDDEN -> SdColors.warn to "Manual override"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, color, RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (cut.status) {
                    CutStatus.OK -> Icons.Filled.CheckCircle
                    CutStatus.INCOMPLETE -> Icons.Filled.ErrorOutline
                    CutStatus.OVERRIDDEN -> Icons.Filled.WarningAmber
                }, null, tint = color, modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                cut.value?.let { "${SdCutting.fmt(it)} mm" } ?: "—",
                fontWeight = FontWeight.Bold, fontSize = 20.sp, color = SdColors.text, fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.width(8.dp))
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (cut.missing.isNotEmpty()) {
            Text("Enter: " + cut.missing.joinToString(", "), color = SdColors.error, fontSize = 12.sp)
        }
        cut.warnings.forEach { Text("⚠ $it", color = SdColors.warn, fontSize = 12.sp) }
        Spacer(Modifier.height(4.dp))
        Text("Breakdown (r = ${SdCutting.fmt(cut.radius)} mm, Ø${bar.diameter})", fontSize = 11.sp, color = SdColors.textMuted)
        cut.steps.forEach { s ->
            Row {
                Text(s.label, fontSize = 12.sp, color = SdColors.text, modifier = Modifier.weight(1f))
                Text(s.value?.let { SdCutting.fmt(it) } ?: "?", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = SdColors.text)
            }
        }
    }
}

@Composable
fun ShapePicker(current: BarShape, onPick: (BarShape) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("${current.label}  (code ${current.code})", modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ExpandMore, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BarShape.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text("${s.label}  ·  ${s.code}") },
                    onClick = { open = false; onPick(s) }
                )
            }
        }
    }
}

@Composable
private fun StandardSection(sd: SdBarsViewModel, std: SdStandard) {
    SdSectionTitle("Detailing standard")
    Text(std.name, fontWeight = FontWeight.SemiBold, color = SdColors.text, fontSize = 13.sp)
    Text(
        "Bend radius ${SdCutting.fmt(std.smallBarRadiusFactor)}d for Ø ≤ ${std.smallBarMaxDiameter}, " +
            "${SdCutting.fmt(std.largeBarRadiusFactor)}d above · round up to ${std.roundUpTo} mm · ${std.method.label}",
        fontSize = 12.sp, color = SdColors.textMuted
    )
    TextButton(onClick = { sd.request(SdRequest.Settings) }) { Icon(Icons.Filled.Settings, null); Text(" Change standard") }
}

@Composable
private fun EntityProperties(sd: SdBarsViewModel, e: SdEntity) {
    val id = e.id
    val kind = when (e) {
        is SdLine -> "Line"; is SdPolyline -> if (e.closed) "Closed polyline" else "Polyline"
        is SdRect -> "Rectangle"; is SdCircle -> "Circle"; is SdArc -> "Arc"
        is SdFreehand -> "Freehand"; is SdText -> "Text"; is SdArrow -> "Arrow"
        is SdDimension -> "Dimension"; is SdBarEntity -> "Bar"
    }
    SdSectionTitle(kind)
    when (e) {
        is SdLine -> SdNumberField("Length", e.a.dist(e.b),
            { v -> v?.let { l -> if (l > 0) sd.updateEntity(id) { _ -> e.copy(b = SdTransform.setLength(e.a, e.b, l)) } } },
            Modifier.fillMaxWidth())
        is SdArrow -> SdNumberField("Length", e.a.dist(e.b),
            { v -> v?.let { l -> if (l > 0) sd.updateEntity(id) { _ -> e.copy(b = SdTransform.setLength(e.a, e.b, l)) } } },
            Modifier.fillMaxWidth())
        is SdRect -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val w = kotlin.math.abs(e.b.x - e.a.x); val h = kotlin.math.abs(e.b.y - e.a.y)
            SdNumberField("Width", w, { v -> v?.let { nw -> if (nw > 0) sd.updateEntity(id) { _ ->
                e.copy(b = Pt(e.a.x + if (e.b.x >= e.a.x) nw else -nw, e.b.y)) } } }, Modifier.weight(1f))
            SdNumberField("Height", h, { v -> v?.let { nh -> if (nh > 0) sd.updateEntity(id) { _ ->
                e.copy(b = Pt(e.b.x, e.a.y + if (e.b.y >= e.a.y) nh else -nh)) } } }, Modifier.weight(1f))
        }
        is SdCircle -> SdNumberField("Diameter", e.r * 2,
            { v -> v?.let { d -> if (d > 0) sd.updateEntity(id) { _ -> e.copy(r = d / 2) } } }, Modifier.fillMaxWidth())
        is SdArc -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SdNumberField("Radius", e.r, { v -> v?.let { r -> if (r > 0) sd.updateEntity(id) { _ -> e.copy(r = r) } } }, Modifier.weight(1f))
            SdNumberField("Sweep", e.sweepDeg, { v -> v?.let { s -> if (s != 0.0 && kotlin.math.abs(s) < 360) sd.updateEntity(id) { _ -> e.copy(sweepDeg = s) } } },
                Modifier.weight(1f), suffix = "°", allowNegative = true)
        }
        is SdPolyline -> Text("${e.points.size} points · length ${SdCutting.fmt(polyLen(e.points, e.closed))} mm", fontSize = 13.sp, color = SdColors.text)
        is SdFreehand -> Text("${e.points.size} points · length ${SdCutting.fmt(polyLen(e.points, false))} mm", fontSize = 13.sp, color = SdColors.text)
        is SdText -> {
            SdTextField("Text", e.text, { t -> if (t.isNotBlank()) sd.updateEntity(id) { _ -> e.copy(text = t) } }, Modifier.fillMaxWidth())
            SdNumberField("Text height", e.heightMm, { v -> v?.let { h -> if (h > 0) sd.updateEntity(id) { _ -> e.copy(heightMm = h) } } }, Modifier.fillMaxWidth())
        }
        is SdDimension -> {
            SdNumberField("Value", e.value, { v -> v?.let { d -> if (d > 0) sd.applyDimensionEdit(id, d) } }, Modifier.fillMaxWidth())
            if (e.targetId != null) Text("Linked: changing the value resizes the measured line.", fontSize = 12.sp, color = SdColors.textMuted)
            SdNumberField("Offset", e.offset, { v -> v?.let { o -> sd.updateEntity(id) { _ -> e.copy(offset = o) } } },
                Modifier.fillMaxWidth(), allowNegative = true)
            SdTextField("Text override (blank = measured)", e.textOverride ?: "",
                { t -> sd.updateEntity(id) { _ -> e.copy(textOverride = t.ifBlank { null }) } }, Modifier.fillMaxWidth())
        }
        is SdBarEntity -> Unit
    }
    val convertible = e is SdLine || e is SdPolyline || e is SdFreehand || e is SdArc || e is SdRect || e is SdCircle
    if (convertible) {
        Spacer(Modifier.height(8.dp))
        Button(onClick = { sd.convertToBar(id) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Architecture, null); Text(" Convert to reinforcement bar")
        }
        Text(
            "Each segment becomes a bar leg with its real length; bend angles come from the drawing.",
            fontSize = 11.sp, color = SdColors.textMuted
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { sd.duplicateSelected() }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Text(" Duplicate") }
        OutlinedButton(onClick = { sd.deleteSelected() }) { Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = SdColors.error); Text(" Delete") }
    }
}

private fun polyLen(p: List<Pt>, closed: Boolean): Double {
    var s = 0.0
    for (i in 1 until p.size) s += p[i - 1].dist(p[i])
    if (closed && p.size > 2) s += p.last().dist(p.first())
    return s
}

/** صف بيلف لسطر جديد من غير FlowRow (اللي محتاج opt-in في الإصدار ده). */
@Composable
fun FlowRowCompat(spacing: androidx.compose.ui.unit.Dp = 6.dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val maxW = constraints.maxWidth
        var x = 0; var y = 0; var lineH = 0
        val pos = placeables.map { p ->
            if (x > 0 && x + p.width > maxW) { x = 0; y += lineH + gap; lineH = 0 }
            val at = x to y
            x += p.width + gap; lineH = maxOf(lineH, p.height)
            at
        }
        layout(maxW, y + lineH) {
            placeables.forEachIndexed { i, p -> p.place(pos[i].first, pos[i].second) }
        }
    }
}
