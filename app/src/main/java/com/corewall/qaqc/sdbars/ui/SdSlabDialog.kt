package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corewall.qaqc.sdbars.engine.*

/**
 * تسليح البلاطة زي الشوب دروينج: بيانات البلاطة (الاسم، السُمك، الغطاء،
 * الأبعاد)، وبعدين الطبقات: B1 السفلي الخارجي، B2، T1 العلوي الخارجي، T2 —
 * لكل طبقة الاتجاه والقطر والتباعد. كل طبقة بتبقى سيخ بتوزيع (Rebar set)
 * عليه "26T12 @150 B1"، وبيدخل الـBBS بعدده الحقيقي.
 */
@Composable
fun SdSlabDialog(sd: SdBarsViewModel, slab: SdPolyline, onDismiss: () -> Unit) {
    val info0 = slab.slab ?: return
    val display = sd.doc.collectAsState().value.display
    val b = Bounds.of(slab.points)
    var name by remember { mutableStateOf(info0.name) }
    var thickness by remember { mutableStateOf(info0.thickness) }
    var cover by remember { mutableStateOf(info0.cover) }
    var width by remember { mutableStateOf(Math.round(b.width).toDouble()) }
    var height by remember { mutableStateOf(Math.round(b.height).toDouble()) }
    val rect = slab.points.size == 4
    val rows = remember {
        mutableStateListOf(
            LayerRow(true, SlabLayer.B1, true, 12, 150.0),
            LayerRow(true, SlabLayer.B2, false, 12, 150.0),
            LayerRow(false, SlabLayer.T1, true, 10, 200.0),
            LayerRow(false, SlabLayer.T2, false, 10, 200.0)
        )
    }
    var ends by remember { mutableStateOf(SlabBarEnds.STRAIGHT) }
    var presentation by remember { mutableStateOf(display.defaultPresentation) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Slab reinforcement") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SdSectionTitle("Slab")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdTextField("Name", name, { name = it.ifBlank { name } }, Modifier.weight(1f))
                    SdNumberField("Thickness", thickness, { v -> v?.let { if (it > 0) thickness = it } }, Modifier.weight(1f), suffix = "mm")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdNumberField("Width (X)", width, { v -> v?.let { if (it > 0) width = it } }, Modifier.weight(1f), suffix = "mm")
                    SdNumberField("Length (Y)", height, { v -> v?.let { if (it > 0) height = it } }, Modifier.weight(1f), suffix = "mm")
                }
                if (!rect) Text("Non-rectangular slab: bars are laid on the bounding rectangle — trim them after.", fontSize = 11.sp, color = SdColors.warn)
                SdNumberField("Concrete cover", cover, { v -> v?.let { if (it >= 0) cover = it } }, Modifier.fillMaxWidth(), suffix = "mm")

                SdSectionTitle("Layers")
                Text("B1 = bottom outer layer (placed first), T1 = top outer layer.", fontSize = 11.sp, color = SdColors.textMuted)
                rows.forEachIndexed { i, r ->
                    LayerEditor(r) { rows[i] = it }
                }

                SdSectionTitle("Bar ends")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SlabBarEnds.entries.forEach { e -> SdChip(e.label, ends == e, { ends = e }) }
                }
                SdSectionTitle("Show bars")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Presentation.entries.forEach { p -> SdChip(p.label, presentation == p, { presentation = p }) }
                }

                // معاينة الأعداد قبل الإنشاء
                val preview = rows.filter { it.on }.joinToString("\n") { r ->
                    val across = (if (r.alongX) height else width) - 2 * cover - r.diameter
                    val n = if (across < 0) 0 else SdBarSets.count(BarSet(LayoutRule.MAX_SPACING, r.spacing, 2, across))
                    val len = (if (r.alongX) width else height) - 2 * cover
                    "${r.layer.code}: ${n}T${r.diameter} @${SdCutting.fmt(r.spacing)}  ${if (r.alongX) "X" else "Y"}  L≈${SdCutting.fmt(Math.round(len).toDouble())}"
                }
                if (preview.isNotBlank()) Text(
                    preview, fontSize = 12.sp, color = SdColors.text,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SdColors.page).padding(10.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val info = info0.copy(name = name, thickness = thickness, cover = cover)
                sd.updateSlab(slab.id, info, if (rect) width else null, if (rect) height else null)
                sd.reinforceSlab(
                    slab.id,
                    rows.filter { it.on }.map { SdBarsViewModel.SlabLayerSpec(it.alongX, it.layer, it.diameter, it.spacing) },
                    ends, presentation
                )
                onDismiss()
            }) { Text("Place bars") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    sd.updateSlab(slab.id, info0.copy(name = name, thickness = thickness, cover = cover),
                        if (rect) width else null, if (rect) height else null)
                    onDismiss()
                }) { Text("Save slab only") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

private data class LayerRow(val alongX: Boolean, val layer: SlabLayer, val on: Boolean, val diameter: Int, val spacing: Double)

@Composable
private fun LayerEditor(r: LayerRow, onChange: (LayerRow) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (r.on) SdColors.accentSoft else SdColors.page).padding(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = r.on, onCheckedChange = { onChange(r.copy(on = it)) })
            Text(r.layer.code, fontWeight = FontWeight.Bold, color = SdColors.text)
            Text("  ${r.layer.label}", fontSize = 12.sp, color = SdColors.textMuted, modifier = Modifier.weight(1f))
        }
        if (!r.on) return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SdChip("Along X →", r.alongX, { onChange(r.copy(alongX = true)) })
            SdChip("Along Y ↑", !r.alongX, { onChange(r.copy(alongX = false)) })
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SdCutting.STANDARD_DIAMETERS.forEach { d -> SdChip("T$d", r.diameter == d, { onChange(r.copy(diameter = d)) }) }
        }
        Spacer(Modifier.height(4.dp))
        SdNumberField("Spacing", r.spacing, { v -> v?.let { if (it > 0) onChange(r.copy(spacing = it)) } }, Modifier.fillMaxWidth(), suffix = "mm")
    }
}
