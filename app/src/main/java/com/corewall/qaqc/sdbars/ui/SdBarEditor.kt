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
            Modifier.fillMaxWidth().background(SdColors.toolbar).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${bar.mark}  ·  ${bar.quantity} × T${bar.diameter}  ·  ${bar.shape.label}",
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1
                )
                Text(
                    cut.value?.let { "Cutting length ${SdCutting.fmt(it)} mm" }
                        ?: ("Enter: " + cut.missing.joinToString(", ")),
                    color = if (cut.status == CutStatus.INCOMPLETE) Color(0xFFFF8A80) else Color(0xFFB9F6CA),
                    fontSize = 12.sp, maxLines = 1
                )
            }
            IconButton(onClick = { sd.deleteEntities(setOf(id)); sd.openBarEditor(null) }) {
                Icon(Icons.Filled.Delete, "Delete bar", tint = SdColors.toolbarMuted)
            }
            FilledTonalButton(onClick = { sd.openBarEditor(null) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Text(" Done")
            }
        }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            // ── القطر والعدد
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SdCutting.STANDARD_DIAMETERS.forEach { d ->
                    SdChip("T$d", bar.diameter == d, { sd.updateBar(id) { it.copy(diameter = d) }; sd.setBarDiameter(d) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SdNumberField(
                    "Quantity", bar.quantity.toDouble(),
                    { v -> v?.let { q -> sd.updateBar(id) { it.copy(quantity = q.toInt().coerceAtLeast(1)) } } },
                    Modifier.weight(1f), suffix = "no.", decimals = false
                )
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
                bar.startHook?.let { h -> HookLine("Start hook", h) { nh -> sd.updateBar(id) { it.copy(startHook = nh) } } }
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
                bar.endHook?.let { h -> HookLine("End hook", h) { nh -> sd.updateBar(id) { it.copy(endHook = nh) } } }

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
                    if (bar.startHook == null) TextButton(onClick = { sd.updateBar(id) { it.copy(startHook = Hook(90.0, 0.0)) } }) { Text("+ Start hook") }
                    if (bar.endHook == null) TextButton(onClick = { sd.updateBar(id) { it.copy(endHook = Hook(90.0, 0.0)) } }) { Text("+ End hook") }
                }
            }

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
        Modifier.size(32.dp).clip(CircleShape).background(SdColors.toolbar),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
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
                color = SdColors.angle, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun HookLine(label: String, h: Hook, onChange: (Hook?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Badge("H")
        SdNumberField("$label length", h.length, { v -> v?.let { onChange(h.copy(length = it)) } }, Modifier.weight(1f))
        SdNumberField("Angle", h.angleDeg, { v -> v?.let { a -> if (a > 0 && a <= 180) onChange(h.copy(angleDeg = a)) } },
            Modifier.weight(0.7f), suffix = "°")
        TextButton(onClick = { onChange(null) }) { Text("✕", color = SdColors.textMuted, fontFamily = FontFamily.Default) }
    }
}
