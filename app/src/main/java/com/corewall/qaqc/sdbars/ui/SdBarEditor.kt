package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corewall.qaqc.sdbars.engine.*

/**
 * محرّر أبعاد السيخ تحت اللوحة — نفس فكرة ASD: ترسم الشكل، وبعدين تكتب
 * طول كل ضلع وزاوية كل ثنية، والرسم فوق بيتعدّل في نفس اللحظة.
 * مش نافذة: اللوحة فاضلة ظاهرة فوقه عشان تشوف التغيير.
 */
@Composable
fun SdBarEditor(
    sd: SdBarsViewModel,
    e: SdBarEntity,
    std: SdStandard,
    maxHeight: Dp,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bar = e.bar
    val id = e.id
    val display = sd.doc.collectAsState().value.display
    val cut = remember(bar, std) { SdCutting.compute(bar, std) }
    val statusColor = when (cut.status) {
        CutStatus.OK -> SdColors.ok
        CutStatus.INCOMPLETE -> SdColors.error
        CutStatus.OVERRIDDEN -> SdColors.warn
    }
    Column(
        modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(Color.White)
            .heightIn(max = maxHeight)
    ) {
        // ── الرأس: العلامة + طول القص + تم
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(bar.mark, color = SdColors.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("  ${SdBarText.description(bar)}", color = SdColors.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                    Text(
                        "  " + (cut.value?.let { "Cutting length ${SdCutting.fmt(it)} mm" }
                            ?: ("Enter: " + cut.missing.joinToString(", "))),
                        color = if (cut.status == CutStatus.INCOMPLETE) SdColors.error else SdColors.textMuted,
                        fontSize = 12.sp, maxLines = 1
                    )
                }
            }
            IconButton(onClick = { sd.deleteEntities(setOf(id)); sd.openBarEditor(null) }) {
                Icon(Icons.Filled.Delete, "Delete bar", tint = SdColors.textMuted)
            }
            Button(
                onClick = { sd.openBarEditor(null) }, contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SdColors.accent)
            ) { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Text(" Done") }
        }
        HorizontalDivider(color = SdColors.outline)

        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            // ── القطر والعدد
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SdCutting.STANDARD_DIAMETERS.forEach { d ->
                    SdChip("T$d", bar.diameter == d, { sd.updateBar(id) { it.copy(diameter = d) }; sd.setBarDiameter(d) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (bar.set == null) SdNumberField(
                    "Quantity", bar.quantity.toDouble(),
                    { v -> v?.let { q -> sd.updateBar(id) { it.copy(quantity = q.toInt().coerceAtLeast(1)) } } },
                    Modifier.weight(1f), suffix = "no.", decimals = false
                ) else Column(Modifier.weight(1f)) {
                    Text("Quantity (from distribution)", fontSize = 11.sp, color = SdColors.textMuted)
                    Text("${bar.quantity} no.", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SdColors.text)
                }
                SdTextField("Mark", bar.mark, { m -> if (m.isNotBlank()) sd.updateBar(id) { it.copy(mark = m.trim()) } }, Modifier.weight(1f))
            }

            if (bar.shape == BarShape.CIRCULAR) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdNumberField("Outer diameter", bar.circleDiameter,
                        { v -> sd.updateBar(id) { it.copy(circleDiameter = v) } }, Modifier.weight(1f), allowEmpty = true)
                    SdNumberField("Lap length", bar.lap,
                        { v -> sd.updateBar(id) { it.copy(lap = v) } }, Modifier.weight(1f), allowEmpty = true)
                }
            } else {
                SdSectionTitle("Segments — outside dimensions")
                bar.legs.forEachIndexed { i, leg ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Badge(SdShapes.legName(i))
                        SdNumberField(
                            if (leg.isArc) "Length (arc)" else "Length",
                            leg.developed(),
                            { v -> v?.let { len -> if (len > 0) sd.updateBar(id, "leg$i") { SdShapes.setLeg(it, i, len) } } },
                            Modifier.weight(1f)
                        )
                    }
                    if (i < bar.bends.size) BendLine(i, bar.bends[i],
                        onAngle = { a -> sd.applyBendEdit(id, i, a) },
                        onFlip = { sd.updateBar(id) { SdShapes.setBend(it, i, -it.bends[i]) } })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        sd.updateBar(id) {
                            it.copy(shape = BarShape.CUSTOM, legs = it.legs + Leg(500.0),
                                bends = if (it.legs.isEmpty()) it.bends else it.bends + 90.0)
                        }
                    }) { Text("+ Segment") }
                    if (bar.legs.size > 1) TextButton(onClick = {
                        sd.updateBar(id) { it.copy(shape = BarShape.CUSTOM, legs = it.legs.dropLast(1), bends = it.bends.dropLast(1)) }
                    }) { Text("− Last segment") }
                }

                SdSectionTitle("Bar ends — hook / crank")
                EndEditor("Start", bar.startHook, bar.diameter, SdBarGeometry.hookDirection(bar, end = false)) { nh ->
                    sd.updateBar(id) { it.copy(startHook = nh) }
                }
                Spacer(Modifier.height(6.dp))
                EndEditor("End", bar.endHook, bar.diameter, SdBarGeometry.hookDirection(bar, end = true)) { nh ->
                    sd.updateBar(id) { it.copy(endHook = nh) }
                }
            }

            if (!bar.detail) {
                SdSectionTitle("Distribution — rebar set (Revit)")
                SetEditor(bar, display) { ns -> sd.setBarSet(id, ns) }
            }

            SdSectionTitle("Placement")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SdNumberField("Rotation", Math.round(bar.rotationDeg * 10) / 10.0,
                    { v -> v?.let { a -> sd.rotateBarBy(id, a - bar.rotationDeg) } }, Modifier.weight(1f), suffix = "°")
                SdChip("↺ 90°", false, { sd.rotateBarBy(id, 90.0) })
                SdChip("↻ 90°", false, { sd.rotateBarBy(id, -90.0) })
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SdNumberField("Start X", Math.round(bar.origin.x).toDouble(),
                    { v -> v?.let { x -> sd.moveBarBy(id, x - bar.origin.x, 0.0) } }, Modifier.weight(1f))
                SdNumberField("Start Y", Math.round(bar.origin.y).toDouble(),
                    { v -> v?.let { y -> sd.moveBarBy(id, 0.0, y - bar.origin.y) } }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SdChip("Mirror ↔", false, { sd.mirrorBar(id, true) })
                SdChip("Mirror ↕", false, { sd.mirrorBar(id, false) })
            }

            SdSectionTitle("Material & bending")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SdTextField("Steel grade", bar.grade, { g -> if (g.isNotBlank()) sd.updateBar(id) { it.copy(grade = g.trim()) } }, Modifier.weight(1f))
                SdNumberField("Bend radius (empty = standard)", bar.bendRadius,
                    { v -> sd.updateBar(id) { it.copy(bendRadius = v?.takeIf { r -> r > 0 }) } }, Modifier.weight(1f), allowEmpty = true)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Layer", fontSize = 12.sp, color = SdColors.textMuted)
                SdChip("—", bar.layer.isBlank(), { sd.updateBar(id) { it.copy(layer = "") } })
                SlabLayer.entries.forEach { l ->
                    SdChip(l.code, bar.layer == l.code, { sd.updateBar(id) { it.copy(layer = l.code) } })
                }
            }
            Spacer(Modifier.height(6.dp))
            SdTextField("Notes", bar.notes, { n -> sd.updateBar(id) { it.copy(notes = n) } }, Modifier.fillMaxWidth())

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Bend radius ${SdCutting.fmt(cut.radius)} mm (${std.name})" +
                        (cut.value?.let { " · weight ${fx(it * bar.quantity / 1000.0 * SdWeight.unitWeight(bar.diameter), 2)} kg" } ?: ""),
                    fontSize = 12.sp, color = SdColors.textMuted, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onMore) { Text("All properties") }
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(SdColors.accentSoft),
        contentAlignment = Alignment.Center
    ) { Text(text, color = SdColors.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

/** زاوية الثنية + اتجاهها (يمين/شمال) — بين ضلعين. */
@Composable
private fun BendLine(i: Int, angle: Double, onAngle: (Double) -> Unit, onFlip: () -> Unit) {
    Row(
        Modifier.padding(start = 40.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SdNumberField(
            "Bend ${i + 1} angle", kotlin.math.abs(angle),
            { v -> v?.let { a -> if (a in 0.0..180.0) onAngle(a) } },
            Modifier.weight(1f), suffix = "°"
        )
        Box(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                .border(1.dp, SdColors.panelLine, RoundedCornerShape(10.dp))
                .clickable(onClick = onFlip).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (angle >= 0) "↺ Left" else "↻ Right",
                color = SdColors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
            )
        }
    }
}

/**
 * طرف السيخ: من غير / جنش / تكسيح، وزرار يقلبه فوق ↔ تحت.
 * [direction] الاتجاه الحالي في الرسم ("Up"/"Down"/…) عشان الزرار يقول الحقيقة.
 */
@Composable
private fun EndEditor(label: String, h: Hook?, diameter: Int, direction: String?, onChange: (Hook?) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SdColors.page).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SdColors.text, modifier = Modifier.width(44.dp))
            SdChip("None", h == null, { onChange(null) })
            SdChip("Hook", h?.type == HookType.HOOK, { if (h?.type != HookType.HOOK) onChange(Hook.defaultHook(diameter)) })
            SdChip("Crank", h?.type == HookType.CRANK, { if (h?.type != HookType.CRANK) onChange(Hook.defaultCrank(diameter)) })
        }
        if (h != null) {
            if (h.type == HookType.HOOK) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(90.0, 135.0, 180.0).forEach { a ->
                        SdChip("${a.toInt()}°", kotlin.math.abs(h.angleDeg) == a,
                            { onChange(h.copy(angleDeg = if (h.angleDeg < 0) -a else a)) })
                    }
                    SdNumberField("Length", h.length, { v -> v?.let { if (it > 0) onChange(h.copy(length = it)) } }, Modifier.weight(1f))
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SdNumberField("Offset", h.offset, { v -> v?.let { if (it > 0) onChange(h.copy(offset = it)) } }, Modifier.weight(1f))
                    SdNumberField("Angle", kotlin.math.abs(h.angleDeg),
                        { v -> v?.let { a -> if (a > 0 && a < 90) onChange(h.copy(angleDeg = if (h.angleDeg < 0) -a else a)) } },
                        Modifier.weight(0.8f), suffix = "°")
                    SdNumberField("Length", h.length, { v -> v?.let { if (it > 0) onChange(h.copy(length = it)) } }, Modifier.weight(1f))
                }
            }
            // قلب الطرف للناحية التانية (فوق ↔ تحت).
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .border(1.dp, SdColors.accent, RoundedCornerShape(10.dp))
                    .clickable { onChange(h.flipped()) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text("⇅  Flip ${if (h.type == HookType.CRANK) "crank" else "hook"}", color = SdColors.accent,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (direction != null) Text("   (now $direction)", color = SdColors.textMuted, fontSize = 12.sp)
            }
        }
    }
}

/**
 * التوزيع زي Revit: قاعدة (أقصى تباعد / عدد ثابت / عدد بتباعد)، والمسافة،
 * وطريقة العرض (الكل / الأول والأخير / الأوسط)، واتجاه التوزيع.
 */
@Composable
private fun SetEditor(bar: SdBar, display: SdDisplay, onChange: (BarSet?) -> Unit) {
    val s = bar.set
    if (s == null) {
        Text(
            "One bar. Add a distribution to place a set of bars at a spacing — quantity is calculated.",
            fontSize = 12.sp, color = SdColors.textMuted
        )
        TextButton(onClick = {
            val b = SdBarGeometry.path(bar).bounds
            val len = maxOf(b.width, b.height, 1000.0)
            onChange(SdBarSets.defaultFor(bar, bar.spacing ?: display.defaultSpacing, Math.round(len / 10) * 10.0, display.defaultPresentation))
        }) { Text("+ Add distribution") }
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LayoutRule.entries.forEach { r -> SdChip(r.label, s.rule == r, { onChange(s.copy(rule = r, count = SdBarSets.count(s))) }) }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (s.rule) {
            LayoutRule.MAX_SPACING -> {
                SdNumberField("Max spacing", s.spacing, { v -> v?.let { if (it > 0) onChange(s.copy(spacing = it)) } }, Modifier.weight(1f))
                SdNumberField("Array length", s.length, { v -> v?.let { if (it >= 0) onChange(s.copy(length = it)) } }, Modifier.weight(1f))
            }
            LayoutRule.FIXED_NUMBER -> {
                SdNumberField("Number", s.count.toDouble(), { v -> v?.let { if (it >= 1) onChange(s.copy(count = it.toInt())) } }, Modifier.weight(1f), decimals = false)
                SdNumberField("Array length", s.length, { v -> v?.let { if (it >= 0) onChange(s.copy(length = it)) } }, Modifier.weight(1f))
            }
            else -> {
                SdNumberField("Number", s.count.toDouble(), { v -> v?.let { if (it >= 1) onChange(s.copy(count = it.toInt())) } }, Modifier.weight(1f), decimals = false)
                SdNumberField("Spacing", s.spacing, { v -> v?.let { if (it > 0) onChange(s.copy(spacing = it)) } }, Modifier.weight(1f))
            }
        }
    }
    Text(
        "${SdBarSets.count(s)} bars · actual spacing ${SdCutting.fmt(Math.round(SdBarSets.actualSpacing(s) * 10) / 10.0)} mm · " +
            "length ${SdCutting.fmt(SdBarSets.length(s))} mm",
        fontSize = 12.sp, color = SdColors.textMuted, modifier = Modifier.padding(vertical = 4.dp)
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Presentation.entries.forEach { p -> SdChip(p.label, s.presentation == p, { onChange(s.copy(presentation = p)) }) }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        SdChip("⇅ Flip side", false, { onChange(s.copy(angleDeg = s.angleDeg + 180.0)) })
        SdChip("Along bar", kotlin.math.abs(kotlin.math.sin(Math.toRadians(s.angleDeg))) < 0.01,
            { onChange(s.copy(angleDeg = 0.0)) })
        SdChip("Across bar", kotlin.math.abs(kotlin.math.cos(Math.toRadians(s.angleDeg))) < 0.01,
            { onChange(s.copy(angleDeg = 90.0)) })
        TextButton(onClick = { onChange(null) }) { Text("Remove", color = SdColors.error) }
    }
    Text("Tip: drag the round handle at the end of the distribution line to change its length.",
        fontSize = 11.sp, color = SdColors.textMuted)
}
