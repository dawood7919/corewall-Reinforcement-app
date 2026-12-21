package com.corewall.qaqc.sdbars.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.data.SdDrawingEntity
import com.corewall.qaqc.sdbars.engine.*
import com.corewall.qaqc.sdbars.export.SdPdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ═════════════════════════════════════════════ إدخال قيمة بُعد

@Composable
fun SdValueDialog(title: String, initial: Double, suffix: String = "mm", onDismiss: () -> Unit, onOk: (Double) -> Unit) {
    var text by remember { mutableStateOf(SdCutting.fmt(initial)) }
    val v = text.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                suffix = { Text(suffix) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = v == null || v <= 0
            )
        },
        confirmButton = { TextButton(enabled = v != null && v > 0, onClick = { onOk(v!!) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SdTextDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 1) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onOk(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ═════════════════════════════════════════════ مكتبة الأشكال

@Composable
fun SdShapeLibraryDialog(onDismiss: () -> Unit, onAdd: (BarShape, Int, Int) -> Unit) {
    var shape by remember { mutableStateOf(BarShape.STRAIGHT) }
    var dia by remember { mutableStateOf(12) }
    var qty by remember { mutableStateOf("1") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reinforcement shape library") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRowCompat(spacing = 8.dp) {
                    BarShape.entries.forEach { s ->
                        val sel = s == shape
                        Column(
                            Modifier
                                .width(96.dp)
                                .border(
                                    if (sel) 2.dp else 1.dp,
                                    if (sel) SdColors.toolActive else SdColors.panelLine,
                                    RoundedCornerShape(8.dp)
                                )
                                .background(if (sel) SdColors.accentSoft else Color.White, RoundedCornerShape(8.dp))
                                .clickable { shape = s }
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ShapePreview(s, Modifier.size(70.dp, 54.dp))
                            Text(s.label, fontSize = 11.sp, maxLines = 2, color = SdColors.text)
                            Text("Code ${s.code}", fontSize = 10.sp, color = SdColors.textMuted)
                        }
                    }
                }
                SdSectionTitle("Diameter")
                FlowRowCompat {
                    SdCutting.STANDARD_DIAMETERS.forEach { d -> SdChip("T$d", d == dia, { dia = d }) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = qty, onValueChange = { t -> if (t.all(Char::isDigit)) qty = t },
                    label = { Text("Quantity") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text(
                    "The shape is created with placeholder sizes. Enter the real dimensions by tapping each value " +
                        "on the drawing or in Properties. Hook lengths start empty so the cutting length shows as " +
                        "incomplete until you enter them.",
                    fontSize = 11.sp, color = SdColors.textMuted, modifier = Modifier.padding(top = 6.dp)
                )
            }
        },
        confirmButton = {
            val q = qty.toIntOrNull()
            TextButton(enabled = q != null && q > 0, onClick = { onAdd(shape, dia, q!!) }) { Text("Add to drawing") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** معاينة الشكل من نفس محرّك الهندسة — مش صورة. */
@Composable
fun ShapePreview(shape: BarShape, modifier: Modifier) {
    val path = remember(shape) { SdBarGeometry.path(SdShapes.create(shape, "", 12, 1, Pt(0.0, 0.0)).let {
        // الخطاطيف بطول صفر مش هتبان — طول رمزي للمعاينة بس.
        it.copy(
            startHook = it.startHook?.copy(length = 120.0),
            endHook = it.endHook?.copy(length = 120.0)
        )
    }) }
    Canvas(modifier) {
        val b = path.bounds
        val vp = SdViewport.fit(b, size.width.toDouble(), size.height.toDouble(), 6.0)
        val pts = path.points.map { vp.toScreen(it) }
        if (pts.size < 2) return@Canvas
        val p = Path().apply {
            moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
            pts.drop(1).forEach { lineTo(it.x.toFloat(), it.y.toFloat()) }
        }
        drawPath(p, SdColors.bar, style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ═════════════════════════════════════════════ بيانات اللوحة

@Composable
fun SdMetaDialog(
    title: String,
    initial: SdDrawingEntity,
    confirm: String,
    onDismiss: () -> Unit,
    onOk: (SdDrawingEntity) -> Unit
) {
    var m by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable
                fun f(label: String, v: String, set: (String) -> Unit, lines: Boolean = false) =
                    OutlinedTextField(
                        value = v, onValueChange = set, label = { Text(label) },
                        singleLine = !lines, minLines = if (lines) 2 else 1, modifier = Modifier.fillMaxWidth()
                    )
                f("Project", m.project, { m = m.copy(project = it) })
                f("Building", m.building, { m = m.copy(building = it) })
                f("Floor / Level", m.floor, { m = m.copy(floor = it) })
                f("Structural element", m.element, { m = m.copy(element = it) })
                f("Drawing number", m.number, { m = m.copy(number = it) })
                f("Drawing title", m.title, { m = m.copy(title = it) })
                f("Revision", m.revision, { m = m.copy(revision = it) })
                f("Drawing date", m.drawingDate, { m = m.copy(drawingDate = it) })
                f("Engineer", m.engineer, { m = m.copy(engineer = it) })
                f("Notes", m.notes, { m = m.copy(notes = it) }, lines = true)
            }
        },
        confirmButton = { TextButton(enabled = m.number.isNotBlank(), onClick = { onOk(m) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ═════════════════════════════════════════════ إدارة اللوحات

@Composable
fun SdDrawingsDialog(sd: SdBarsViewModel, onDismiss: () -> Unit, onNew: () -> Unit) {
    val list by sd.drawings.collectAsStateWithLifecycle()
    val current by sd.meta.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<SdDrawingEntity?>(null) }
    var deleting by remember { mutableStateOf<SdDrawingEntity?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Drawings") },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(list, key = { it.id }) { d ->
                    val isCur = d.id == current?.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (isCur) SdColors.accentSoft else Color.Transparent)
                            .clickable { sd.openDrawing(d.id); onDismiss() }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${d.number}  Rev ${d.revision}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                listOf(d.title, d.element, d.floor).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 12.sp, color = SdColors.textMuted
                            )
                            Text("Updated ${fmt.format(Date(d.updatedAt))}", fontSize = 11.sp, color = SdColors.textMuted)
                        }
                        IconButton(onClick = { renaming = d }) { Icon(Icons.Filled.DriveFileRenameOutline, "Rename") }
                        IconButton(onClick = { sd.duplicateDrawing(d.id) }) { Icon(Icons.Filled.ContentCopy, "Duplicate") }
                        IconButton(onClick = { deleting = d }) { Icon(Icons.Filled.Delete, "Delete", tint = SdColors.error) }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Icon(Icons.Filled.Add, null); Text(" New drawing") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
    renaming?.let { d ->
        var num by remember(d.id) { mutableStateOf(d.number) }
        var t by remember(d.id) { mutableStateOf(d.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename drawing") },
            text = {
                Column {
                    OutlinedTextField(num, { num = it }, label = { Text("Drawing number") }, singleLine = true)
                    OutlinedTextField(t, { t = it }, label = { Text("Title") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = num.isNotBlank(), onClick = { sd.renameDrawing(d.id, num.trim(), t.trim()); renaming = null }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${d.number}?") },
            text = { Text("The drawing and all its issued revisions will be deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { sd.deleteDrawing(d.id); deleting = null }) { Text("Delete", color = SdColors.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun SdSaveAsDialog(current: SdDrawingEntity, onDismiss: () -> Unit, onOk: (String, String) -> Unit) {
    var num by remember { mutableStateOf(current.number + "-A") }
    var t by remember { mutableStateOf(current.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as new drawing") },
        text = {
            Column {
                OutlinedTextField(num, { num = it }, label = { Text("Drawing number") }, singleLine = true)
                OutlinedTextField(t, { t = it }, label = { Text("Title") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = num.isNotBlank(), onClick = { onOk(num.trim(), t.trim()) }) { Text("Save as") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ═════════════════════════════════════════════ المراجعات

@Composable
fun SdRevisionsDialog(sd: SdBarsViewModel, onDismiss: () -> Unit) {
    val revs by sd.revisions.collectAsStateWithLifecycle()
    val meta by sd.meta.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    val next = remember(meta?.revision) { nextRevision(meta?.revision ?: "0") }
    var rev by remember(next) { mutableStateOf(next) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Revisions — ${meta?.number ?: ""}") },
        text = {
            Column {
                Text("Current revision: ${meta?.revision ?: "-"}", fontWeight = FontWeight.SemiBold)
                SdSectionTitle("Issue new revision")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(rev, { rev = it }, label = { Text("Rev") }, singleLine = true, modifier = Modifier.width(80.dp))
                    OutlinedTextField(note, { note = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                TextButton(
                    enabled = rev.isNotBlank(),
                    onClick = { sd.issueRevision(rev.trim(), note.trim()); note = "" }
                ) { Icon(Icons.Filled.History, null); Text(" Issue revision ${rev.trim()}") }
                SdSectionTitle("History")
                if (revs.isEmpty()) Text("No revisions issued yet.", color = SdColors.textMuted, fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(revs, key = { it.id }) { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Rev ${r.revision}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                if (r.note.isNotBlank()) Text(r.note, fontSize = 12.sp)
                                Text(fmt.format(Date(r.createdAt)), fontSize = 11.sp, color = SdColors.textMuted)
                            }
                            TextButton(onClick = { sd.restoreRevision(r); onDismiss() }) { Text("Restore") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** 0→1, A→B, P1→P2؛ غير كده بيرجع نفس القيمة والمهندس يكتب. */
fun nextRevision(r: String): String {
    val t = r.trim()
    t.toIntOrNull()?.let { return (it + 1).toString() }
    if (t.length == 1 && t[0] in 'A'..'Y') return (t[0] + 1).toString()
    val m = Regex("^(.*?)(\\d+)$").find(t) ?: return t
    return m.groupValues[1] + (m.groupValues[2].toInt() + 1)
}

// ═════════════════════════════════════════════ الإعدادات (المواصفة)

@Composable
fun SdSettingsDialog(current: SdStandard, onDismiss: () -> Unit, onOk: (SdStandard) -> Unit) {
    var s by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Detailing standard & calculation rules") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(s.name, { s = s.copy(name = it) }, label = { Text("Standard name") }, singleLine = true)
                SdSectionTitle("Cutting length method")
                CuttingMethod.entries.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { s = s.copy(method = m) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = s.method == m, onClick = { s = s.copy(method = m) })
                        Text(m.label, fontSize = 13.sp)
                    }
                }
                SdSectionTitle("Minimum bend radius")
                SdNumberField("Small bars up to Ø", s.smallBarMaxDiameter.toDouble(),
                    { v -> v?.let { s = s.copy(smallBarMaxDiameter = it.toInt()) } }, Modifier.fillMaxWidth(), decimals = false)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SdNumberField("Small bar r / d", s.smallBarRadiusFactor,
                        { v -> v?.let { if (it > 0) s = s.copy(smallBarRadiusFactor = it) } }, Modifier.weight(1f), suffix = "")
                    SdNumberField("Large bar r / d", s.largeBarRadiusFactor,
                        { v -> v?.let { if (it > 0) s = s.copy(largeBarRadiusFactor = it) } }, Modifier.weight(1f), suffix = "")
                }
                SdNumberField("Round cutting length up to", s.roundUpTo.toDouble(),
                    { v -> v?.let { s = s.copy(roundUpTo = it.toInt().coerceAtLeast(1)) } }, Modifier.fillMaxWidth(), decimals = false)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(s.showUnits, { s = s.copy(showUnits = it) })
                    Text("Show \"mm\" after dimension values", fontSize = 13.sp)
                }
                TextButton(onClick = { s = SdStandard.BS8666 }) { Text("Reset to BS 8666:2020") }
                Text(
                    "Changes apply to every bar in this drawing and are part of undo history.",
                    fontSize = 11.sp, color = SdColors.textMuted
                )
            }
        },
        confirmButton = { TextButton(onClick = { onOk(s) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ═════════════════════════════════════════════ التصدير

@Composable
fun SdExportDialog(sd: SdBarsViewModel, onDismiss: () -> Unit) {
    var paper by remember { mutableStateOf(Paper.A3) }
    var landscape by remember { mutableStateOf(true) }
    var scale by remember { mutableStateOf<Int?>(null) }
    var includeBbs by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SdPdfExporter.Result?>(null) }
    var excel by remember { mutableStateOf<File?>(null) }
    val summary by sd.summary.collectAsStateWithLifecycle()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export fabrication drawing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val r = result
                if (r != null) {
                    PdfPreview(r.file, Modifier.fillMaxWidth().heightIn(max = 360.dp))
                    Text(
                        "${r.file.name} · ${r.pages} page(s) · scale 1:${r.scale.denominator}" +
                            if (!r.scale.fits) " (drawing larger than sheet at this scale)" else "",
                        fontSize = 12.sp
                    )
                    if (r.incomplete > 0) Text(
                        "⚠ ${r.incomplete} bar(s) have incomplete cutting lengths. The sheet is marked NOT FOR FABRICATION.",
                        color = SdColors.error, fontSize = 12.sp
                    )
                    Row {
                        Button(onClick = { sd.share(r.file) }) { Icon(Icons.Filled.Share, null); Text(" Share PDF") }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { result = null }) { Text("Change settings") }
                    }
                } else {
                    SdSectionTitle("Paper")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Paper.entries.forEach { p -> SdChip(p.name, paper == p, { paper = p }) }
                        Spacer(Modifier.width(8.dp))
                        SdChip("Landscape", landscape, { landscape = true })
                        SdChip("Portrait", !landscape, { landscape = false })
                    }
                    SdSectionTitle("Drawing scale")
                    FlowRowCompat {
                        SdChip("Auto", scale == null, { scale = null })
                        listOf(5, 10, 20, 25, 50, 100).forEach { n -> SdChip("1:$n", scale == n, { scale = n }) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(includeBbs, { includeBbs = it })
                        Text("Include BBS table on the sheet", fontSize = 13.sp)
                    }
                    if (summary.incomplete > 0) Text(
                        "⚠ ${summary.incomplete} row(s) are incomplete and will be flagged on the sheet.",
                        color = SdColors.warn, fontSize = 12.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(enabled = !busy, onClick = {
                        busy = true
                        sd.exportPdf(SheetSpec(paper, landscape, scale, includeBbs)) { res -> busy = false; result = res }
                    }) {
                        Icon(Icons.Filled.PictureAsPdf, null); Text(if (busy) " Generating…" else " Generate PDF preview")
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                SdSectionTitle("Excel BBS")
                Text("Editable .xlsx with formulas and a summary sheet by diameter.", fontSize = 12.sp, color = SdColors.textMuted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        sd.exportExcel { f -> busy = false; excel = f }
                    }) { Icon(Icons.Filled.TableView, null); Text(" Export Excel") }
                    excel?.let { f ->
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { sd.share(f) }) { Icon(Icons.Filled.Share, null); Text(" Share") }
                    }
                }
                excel?.let { Text(it.name, fontSize = 12.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun PdfPreview(file: File, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        r.openPage(0).use { page ->
                            val w = 1400
                            val h = (w.toFloat() * page.height / page.width).toInt()
                            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            b.eraseColor(android.graphics.Color.WHITE)
                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        }
                    }
                }
            }.getOrNull()
        }
    }
    val b = bmp
    if (b == null) {
        Box(modifier.height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        Image(
            b.asImageBitmap(), "PDF preview", contentScale = ContentScale.Fit,
            modifier = modifier.border(1.dp, SdColors.panelLine)
        )
    }
}

