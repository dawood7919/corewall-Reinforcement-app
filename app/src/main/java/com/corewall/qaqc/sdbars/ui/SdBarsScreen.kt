package com.corewall.qaqc.sdbars.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corewall.qaqc.sdbars.engine.*

/** رسومات صغيرة للأدوات اللي مالهاش أيقونة Material مناسبة. */
enum class Glyph { BAR, STIRRUP, LINE, ARC, ZOOM_IN, ZOOM_OUT }

private sealed interface ToolIcon {
    data class Vec(val v: ImageVector) : ToolIcon
    data class Draw(val g: Glyph) : ToolIcon
}

/** التبويبات: الرسم هو الشاشة؛ الجدول والبيانات بيتفتحوا بس لما تطلبهم. */
private enum class SdTab(val label: String) { DRAW("Drawing"), BBS("BBS"), DATA("Data") }

/**
 * SD Bars: قايمة المشاريع، ولما تفتح لوحة — مساحة الرسم.
 * الاتجاه ثابت LTR: الرسم الهندسي مابيتقلبش مع لغة التطبيق.
 */
@Composable
fun SdBarsScreen(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val sd: SdBarsViewModel = viewModel()
    val meta by sd.meta.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        MaterialTheme(colorScheme = SdColorScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
            Surface(modifier.fillMaxSize(), color = SdColors.page, contentColor = SdColors.text) {
                if (meta == null) SdProjectsHome(sd, onClose)
                else Workspace(sd)
            }
        }
    }
}

@Composable
private fun Workspace(sd: SdBarsViewModel) {
    val st = remember { SdCanvasState() }

    val meta by sd.meta.collectAsStateWithLifecycle()
    val message by sd.message.collectAsStateWithLifecycle()
    val request by sd.request.collectAsStateWithLifecycle()
    val doc by sd.doc.collectAsStateWithLifecycle()
    val summary by sd.summary.collectAsStateWithLifecycle()
    val multiMode by sd.multiMode.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(SdTab.DRAW) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }

    // الحفظ: عند الخروج من الشاشة، وعند خروج التطبيق للخلفية.
    DisposableEffect(sd) { onDispose { sd.flush() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { sd.flush() }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); sd.clearMessage() }
    }

    // الرجوع: يلغي الرسم الجاري ← يقفل الاختيار المتعدد ← يرجع للرسم ← يرجع للمشروع.
    BackHandler {
        when {
            st.draft != null -> st.cancelDraft()
            multiMode -> sd.setMultiMode(false)
            tab != SdTab.DRAW -> tab = SdTab.DRAW
            else -> sd.closeDrawing()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = SdColors.canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            TopBar(
                number = meta?.number ?: "", sub = listOfNotNull(
                    meta?.project?.ifBlank { null }, meta?.element?.ifBlank { null }
                ).joinToString(" · ").ifBlank { "Rev ${meta?.revision ?: ""}" },
                tab = tab, onTab = { tab = it }, bbsBadge = summary.incomplete,
                onBack = { sd.closeDrawing() },
                onInfo = { dialog = "meta" },
                onMenu = { key ->
                    when (key) {
                        "settings" -> sd.request(SdRequest.Settings)
                        "detailAll" -> { sd.detailBars(null); tab = SdTab.DRAW }
                        else -> dialog = key
                    }
                }
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab == SdTab.DRAW) DrawTab(sd, st, onData = { tab = SdTab.DATA }, onExport = { dialog = it })
                when (tab) {
                    SdTab.DRAW -> Unit
                    SdTab.BBS -> SdBbsTab(
                        sd,
                        onShow = { id -> sd.focusEntity(id); tab = SdTab.DRAW },
                        onEdit = { id -> sd.select(id); tab = SdTab.DATA },
                        modifier = Modifier.fillMaxSize()
                    )
                    SdTab.DATA -> SdPropertiesContent(sd, Modifier.fillMaxSize()) {
                        DrawingCard(
                            meta?.number ?: "…", meta?.revision ?: "", meta?.title ?: "",
                            listOfNotNull(meta?.project, meta?.building, meta?.floor, meta?.element)
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            onEdit = { dialog = "meta" },
                            onOpen = { dialog = "open" },
                            onRevisions = { dialog = "revisions" },
                            onExport = { dialog = "export" }
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    // ── نوافذ مطلوبة من اللوحة أو من التبويبات
    when (val r = request) {
        is SdRequest.EditLeg -> {
            val bar = (doc.byId(r.entityId) as? SdBarEntity)?.bar
            val name = when (r.kind) {
                SegKind.LEG -> "Dimension ${SdShapes.legName(r.index)}"
                SegKind.START_HOOK -> if (r.index == 1) "Start crank offset" else "Start end length"
                SegKind.END_HOOK -> if (r.index == 1) "End crank offset" else "End length"
                SegKind.DIAMETER -> "Outer diameter"
            }
            SdValueDialog("$name — ${bar?.mark ?: ""}", r.value, onDismiss = { sd.request(null) }) { v ->
                sd.applyLegEdit(r, v); sd.request(null)
            }
        }
        is SdRequest.EditBend -> SdValueDialog("Bend ${r.index + 1} angle", kotlin.math.abs(r.value), suffix = "°",
            onDismiss = { sd.request(null) }) { v ->
            sd.applyBendEdit(r.entityId, r.index, v); sd.request(null)
        }
        is SdRequest.EditDimension -> SdValueDialog("Dimension value", r.value, onDismiss = { sd.request(null) }) { v ->
            sd.applyDimensionEdit(r.entityId, v); sd.request(null)
        }
        is SdRequest.EditDescription -> (doc.byId(r.entityId) as? SdBarEntity)?.let { e ->
            SdDescriptionDialog(e.bar, onDismiss = { sd.request(null) },
                onResetPosition = { sd.updateBar(e.id) { it.copy(labelOffset = null) } }) { q, sp, custom ->
                sd.updateDescription(e.id, q, sp, custom); sd.request(null)
            }
        } ?: sd.request(null)
        is SdRequest.AddText -> SdTextDialog("Text", "", onDismiss = { sd.request(null) }) { t ->
            val h = SdViewport.gridStep(st.vp.scale, 40.0).coerceIn(10.0, 1000.0)
            sd.addEntity(SdText(SdIds.next(), r.at, t, h)); sd.request(null)
        }
        SdRequest.Settings -> SdSettingsDialog(doc.standard, onDismiss = { sd.request(null) }) { s ->
            sd.setStandard(s); sd.request(null)
        }
        SdRequest.ShapeLibrary -> SdShapeLibraryDialog(onDismiss = { sd.request(null) }) { shape, d, q ->
            val proto = SdShapes.create(shape, sd.doc.value.nextMark(), d, q, Pt(0.0, 0.0))
            val c = if (st.ready) st.vp.toWorld(st.widthPx / 2.0, st.heightPx / 2.0) else Pt(0.0, 0.0)
            val bc = SdBarGeometry.path(proto).bounds.center
            sd.addBar(proto.copy(origin = c - bc, element = meta?.element ?: ""))
            sd.setTool(SdTool.SELECT)
            tab = SdTab.DRAW
            sd.request(null)
        }
        null -> Unit
    }

    val slabDlg by sd.slabDialog.collectAsStateWithLifecycle()
    slabDlg?.let { sid ->
        (doc.byId(sid) as? SdPolyline)?.let { sl -> SdSlabDialog(sd, sl) { sd.openSlabDialog(null) } }
            ?: LaunchedEffect(sid) { sd.openSlabDialog(null) }
    }

    when (val dlg = dialog) {
        "meta" -> meta?.let { m ->
            SdMetaDialog("Drawing information", m, "Save", onDismiss = { dialog = null }) { sd.updateMeta(it); dialog = null }
        }
        "open" -> SdDrawingsDialog(sd, onDismiss = { dialog = null }, onNew = { dialog = "new" })
        "new" -> SdMetaDialog("New drawing", sd.newDrawingTemplate(), "Create", onDismiss = { dialog = null }) {
            sd.createDrawing(it); dialog = null; tab = SdTab.DRAW
        }
        "saveas" -> meta?.let { m ->
            SdSaveAsDialog(m, onDismiss = { dialog = null }) { n, t -> sd.saveAs(n, t); dialog = null }
        }
        "revisions" -> SdRevisionsDialog(sd) { dialog = null }
        "export" -> SdExportDialog(sd) { dialog = null }
        "rebar" -> SdRebarPicker(sd.barDiameter.value, sd.startEnd.value, sd.finishEnd.value, onDismiss = { dialog = null },
            onLibrary = { dialog = null; sd.request(SdRequest.ShapeLibrary) },
            onSlab = { dialog = null; sd.setTool(SdTool.SLAB) }) { stirrup, d, startEnd, finishEnd ->
            dialog = null
            sd.setBarDiameter(d)
            sd.setEnds(startEnd, finishEnd)
            sd.setTool(if (stirrup) SdTool.STIRRUP else SdTool.BAR)
        }
        "tools" -> SdToolsSheet(sd) { dialog = null }
        "display" -> SdDisplayDialog(doc.display, onDismiss = { dialog = null }) { d -> sd.setDisplay(d); dialog = null }
        else -> if (dlg != null && dlg.startsWith("bars:")) {
            val ids = dlg.removePrefix("bars:").split(',').filter { it.isNotBlank() }
            SdBarExportDialog(sd, ids) { dialog = null }
        }
    }
}

// ═════════════════════════════════════════════ الشريط العلوي

@Composable
private fun TopBar(
    number: String,
    sub: String,
    tab: SdTab,
    onTab: (SdTab) -> Unit,
    bbsBadge: Int,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onMenu: (String) -> Unit
) {
    var more by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(Color.White)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SdColors.text) }
            Column(Modifier.weight(1f).clickable(onClick = onInfo).padding(vertical = 4.dp)) {
                Text(number, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = SdColors.text, maxLines = 1)
                Text(sub, fontSize = 11.sp, color = SdColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // تبويبات صغيرة
            Row(
                Modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(SdColors.page).padding(3.dp)
            ) {
                SdTab.entries.forEach { t ->
                    val sel = t == tab
                    Box(
                        Modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp))
                            .background(if (sel) Color.White else Color.Transparent)
                            .then(if (sel) Modifier.border(1.dp, SdColors.outline, RoundedCornerShape(14.dp)) else Modifier)
                            .clickable { onTab(t) }.padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) SdColors.accent else SdColors.textMuted)
                            if (t == SdTab.BBS && bbsBadge > 0) {
                                Spacer(Modifier.width(3.dp))
                                Box(Modifier.size(6.dp).clip(CircleShape).background(SdColors.error))
                            }
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, "More", tint = SdColors.text) }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    @Composable
                    fun item(text: String, icon: ImageVector, key: String) = DropdownMenuItem(
                        text = { Text(text) }, leadingIcon = { Icon(icon, null) },
                        onClick = { more = false; onMenu(key) }
                    )
                    item("Drawing information", Icons.Filled.Info, "meta")
                    item("Drawings in project", Icons.Filled.FolderOpen, "open")
                    item("Save as…", Icons.Filled.Save, "saveas")
                    item("Revisions", Icons.Filled.History, "revisions")
                    HorizontalDivider()
                    item("Export sheet (PDF / Excel)", Icons.Filled.PictureAsPdf, "export")
                    item("Settings", Icons.Filled.Tune, "display")
                    item("Detailing standard", Icons.Filled.Settings, "settings")
                    HorizontalDivider()
                    item("Detail all bars (تفريد)", Icons.Filled.ViewModule, "detailAll")
                }
            }
        }
        HorizontalDivider(color = SdColors.outline)
    }
}

// ═════════════════════════════════════════════ تبويب الرسم

@Composable
private fun DrawTab(sd: SdBarsViewModel, st: SdCanvasState, onData: () -> Unit, onExport: (String) -> Unit) {
    val tool by sd.tool.collectAsStateWithLifecycle()
    val canUndo by sd.canUndo.collectAsStateWithLifecycle()
    val canRedo by sd.canRedo.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val doc by sd.doc.collectAsStateWithLifecycle()
    val editorId by sd.barEditor.collectAsStateWithLifecycle()
    val barDiameter by sd.barDiameter.collectAsStateWithLifecycle()
    val multiMode by sd.multiMode.collectAsStateWithLifecycle()
    val multi by sd.multi.collectAsStateWithLifecycle()
    val editing = editorId?.let { doc.byId(it) } as? SdBarEntity

    // السيخ اتمسح أو اتراجع عنه: المحرّر يتقفل.
    LaunchedEffect(editorId, editing == null) { if (editorId != null && editing == null) sd.openBarEditor(null) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val editorMax = maxHeight * 0.48f
        // فتح المحرّر: السيخ يتعرض كامل في النص اللي فوقه.
        LaunchedEffect(editorId) {
            val b = editorId?.let { sd.doc.value.byId(it) }?.let { SdHit.bounds(it) } ?: return@LaunchedEffect
            if (st.ready) st.vp = SdViewport.fit(b.inflate(250.0), st.widthPx.toDouble(), st.heightPx * 0.5, 56.0)
        }
        SdCanvas(sd, st)

        // ── الإحداثيات (فوق شمال)
        val c = st.cursor
        val dp = LocalDensity.current.density
        Text(
            (c?.let { "X ${SdCutting.fmt(it.x)}  Y ${SdCutting.fmt(it.y)}  ·  " } ?: "") +
                "grid ${SdCutting.fmt(SdViewport.gridStep(st.vp.scale, 16.0 * dp))} mm",
            fontSize = 10.sp, color = SdColors.textMuted, fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
        )

        // ── أزرار العرض (يمين)
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RoundButton("Zoom in", ToolIcon.Draw(Glyph.ZOOM_IN)) { st.zoom(1.4) }
            RoundButton("Zoom out", ToolIcon.Draw(Glyph.ZOOM_OUT)) { st.zoom(1 / 1.4) }
            RoundButton("Fit", ToolIcon.Vec(Icons.Filled.FitScreen)) { st.fit(sd.doc.value) }
        }

        // ── شريط الأمر الجاري (فوق في النص)
        ActiveCommand(sd, st, tool, barDiameter, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))

        when {
            editing != null -> SdBarEditor(
                sd, editing, doc.standard, editorMax,
                onMore = { sd.openBarEditor(null); onData() },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            multiMode -> MultiBar(
                count = multi.size,
                onAll = { sd.selectAllBars() },
                onPdf = { if (multi.isNotEmpty()) onExport("bars:" + multi.joinToString(",")) },
                onDone = { sd.setMultiMode(false) },
                onDelete = { sd.deleteMulti() },
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
            )
            else -> {
                val sel = selection?.let { doc.byId(it) }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                ) {
                    if (sel != null) {
                        SelectionCard(
                            sel, doc.standard,
                            onDims = { if (sel is SdBarEntity) sd.openBarEditor(sel.id) else onData() },
                            onDescription = { sd.request(SdRequest.EditDescription(sel.id)) },
                            onExport = { onExport("bars:${sel.id}") },
                            onCopy = { sd.copyBar(sel.id) },
                            onNewMark = { sd.duplicateAsNew(sel.id) },
                            onMirror = { lr -> sd.mirrorBar(sel.id, lr) },
                            onDetail = { (sel as? SdBarEntity)?.let { sd.detailBars(setOf(it.bar.mark)) } },
                            onDelete = { sd.deleteSelected() },
                            onRotate = { sd.rotateBarBy(sel.id, 90.0) },
                            onReinforce = { sd.openSlabDialog(sel.id) }
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        // يسار: تراجع/إعادة + اختيار متعدد + باقي الأدوات
                        Row(
                            Modifier.shadow(6.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
                                .background(Color.White).padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PillButton("Undo", Icons.AutoMirrored.Filled.Undo, enabled = canUndo) { sd.undo() }
                            PillButton("Redo", Icons.AutoMirrored.Filled.Redo, enabled = canRedo) { sd.redo() }
                            Box(Modifier.width(1.dp).height(24.dp).background(SdColors.outline))
                            PillButton("Select several", Icons.Filled.CheckCircle) { sd.setMultiMode(true) }
                            PillButton("More tools", Icons.Filled.Category) { onExport("tools") }
                        }
                        Spacer(Modifier.weight(1f))
                        // يمين: زرار السيخ الأساسي
                        Box(
                            Modifier.size(64.dp).shadow(10.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                                .background(SdColors.accent).clickable { onExport("rebar") },
                            contentAlignment = Alignment.Center
                        ) { GlyphIcon(Glyph.BAR, Color.White, 30.dp) }
                    }
                }
            }
        }
    }
}

/** الأمر الجاري: رسم سيخ/كانة أو أداة تانية — بزرار إلغاء، وأزرار إنهاء الخط المتصل. */
@Composable
private fun ActiveCommand(sd: SdBarsViewModel, st: SdCanvasState, tool: SdTool, diameter: Int, modifier: Modifier) {
    if (tool == SdTool.SELECT) return
    val interaction = remember(sd, st) { SdInteraction(sd, st, 0f, 1f) }
    val d = st.draft
    val text = when (tool) {
        SdTool.BAR -> "Bar T$diameter · tap each bend point, tap the last point again to finish"
        SdTool.STIRRUP -> "Stirrup T$diameter · drag from corner to corner"
        SdTool.PEN -> "Freehand"
        SdTool.LINE -> "Line · drag start to end"
        SdTool.POLYLINE -> "Polyline · tap points"
        SdTool.RECT -> "Rectangle · drag corner to corner"
        SdTool.ARC -> "Arc · tap start, middle, end"
        SdTool.CIRCLE -> "Circle · drag centre to radius"
        SdTool.DIMENSION -> "Dimension · tap a line or drag two points"
        SdTool.TEXT -> "Text · tap where it goes"
        SdTool.ARROW -> "Arrow · drag tail to head"
        SdTool.ERASER -> "Eraser · tap or swipe objects"
        SdTool.PAN -> "Pan"
        SdTool.SLAB -> "Slab · drag the slab outline corner to corner"
        SdTool.OPENING -> "Opening · drag the opening corner to corner"
        SdTool.SELECT -> ""
    }
    Column(
        modifier.padding(horizontal = 64.dp).shadow(6.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
            .background(SdColors.toolbar).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f, fill = false))
            TextButton(onClick = { st.cancelDraft(); sd.setTool(SdTool.SELECT) }) { Text("Done", color = Color.White, fontWeight = FontWeight.Bold) }
        }
        val poly = d as? SdDraft.Poly
        if (poly != null) Row {
            TextButton(enabled = poly.points.size >= 2, onClick = { interaction.finishPoly(false) }) { Text("Finish", color = Color.White) }
            TextButton(enabled = poly.points.size >= 3, onClick = { interaction.finishPoly(true) }) { Text("Close shape", color = Color.White) }
            TextButton(onClick = { st.cancelDraft() }) { Text("Restart", color = SdColors.toolbarMuted) }
        }
    }
}

@Composable
private fun SelectionCard(
    e: SdEntity, std: SdStandard,
    onDims: () -> Unit, onDescription: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit,
    onCopy: () -> Unit, onNewMark: () -> Unit, onMirror: (Boolean) -> Unit, onDetail: () -> Unit,
    onRotate: () -> Unit = {}, onReinforce: () -> Unit = {}
) {
    Column(
        Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            .background(Color.White).padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)
    ) {
        if (e is SdBarEntity) {
            val b = e.bar
            val cut = remember(b, std) { SdCutting.compute(b, std) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.mark, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SdColors.textMuted)
                Spacer(Modifier.width(8.dp))
                Text(if (b.detail) "Detail (تفريد)" else SdBarText.description(b), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = SdColors.text)
                Spacer(Modifier.weight(1f))
                Text(
                    cut.value?.let { "L ${SdCutting.fmt(it)}" } ?: "missing data",
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    color = if (cut.status == CutStatus.INCOMPLETE) SdColors.error else SdColors.textMuted,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ActionChip("Dimensions", Icons.Filled.Straighten, onDims)
                if (!b.detail) ActionChip("Description", Icons.Filled.TextFields, onDescription)
                ActionChip("Copy", Icons.Filled.ContentCopy, onCopy)
                ActionChip("Mirror ↔", Icons.Filled.Flip, { onMirror(true) })
                ActionChip("Mirror ↕", Icons.Filled.Flip, { onMirror(false) })
                ActionChip("Rotate 90°", Icons.Filled.RotateLeft, onRotate)
                if (!b.detail) ActionChip("New mark", Icons.Filled.AddBox, onNewMark)
                if (!b.detail) ActionChip("Detail", Icons.Filled.ViewModule, onDetail)
                ActionChip("Export", Icons.Filled.Share, onExport)
                ActionChip("Delete", Icons.Filled.Delete, onDelete, danger = true)
            }
        } else if (e is SdPolyline && e.slab != null) {
            val info = e.slab
            val bb = Bounds.of(e.points)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (info.kind == SlabKind.SLAB) "${info.name}  ·  h=${SdCutting.fmt(info.thickness)}" else "Opening",
                    fontWeight = FontWeight.Bold, fontSize = 16.sp, color = SdColors.text
                )
                Spacer(Modifier.weight(1f))
                Text("${SdCutting.fmt(Math.round(bb.width).toDouble())} × ${SdCutting.fmt(Math.round(bb.height).toDouble())}",
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = SdColors.textMuted, modifier = Modifier.padding(end = 8.dp))
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ActionChip(if (info.kind == SlabKind.SLAB) "Reinforce slab" else "Size", Icons.Filled.GridOn, onReinforce)
                ActionChip("Export", Icons.Filled.Share, onExport)
                ActionChip("Delete", Icons.Filled.Delete, onDelete, danger = true)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e::class.simpleName?.removePrefix("Sd") ?: "Object", fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    color = SdColors.text, modifier = Modifier.weight(1f))
                ActionChip("Properties", Icons.Filled.Edit, onDims)
                ActionChip("Delete", Icons.Filled.Delete, onDelete, danger = true)
            }
        }
    }
}

@Composable
private fun ActionChip(label: String, icon: ImageVector, onClick: () -> Unit, danger: Boolean = false) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (danger) SdColors.error else SdColors.accent)
        Text(" $label", color = if (danger) SdColors.error else SdColors.text, fontSize = 13.sp)
    }
}

@Composable
private fun MultiBar(count: Int, onAll: () -> Unit, onPdf: () -> Unit, onDone: () -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            .background(SdColors.toolbar).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("$count selected", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Drag a box or tap items · 2 fingers to move", color = SdColors.toolbarMuted, fontSize = 11.sp)
        }
        TextButton(onClick = onAll, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("All", color = Color.White) }
        IconButton(onClick = onDelete, enabled = count > 0) { Icon(Icons.Filled.Delete, "Delete selected", tint = SdColors.toolbarMuted) }
        Button(
            onClick = onPdf, enabled = count > 0,
            colors = ButtonDefaults.buttonColors(containerColor = SdColors.accent)
        ) { Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Text(" Export") }
        TextButton(onClick = onDone) { Text("Done", color = Color.White, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PillButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, label, tint = if (enabled) SdColors.text else SdColors.outline)
    }
}

@Composable
private fun RoundButton(label: String, icon: ToolIcon, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when (icon) {
            is ToolIcon.Vec -> Icon(icon.v, label, tint = SdColors.text, modifier = Modifier.size(20.dp))
            is ToolIcon.Draw -> GlyphIcon(icon.g, SdColors.text)
        }
    }
}

@Composable
fun GlyphIcon(g: Glyph, color: Color, size: androidx.compose.ui.unit.Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val s = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        when (g) {
            Glyph.BAR -> {
                // سيخ مثني بسُمك واضح.
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.2f, h * 0.12f); lineTo(w * 0.2f, h * 0.62f)
                    quadraticBezierTo(w * 0.2f, h * 0.82f, w * 0.4f, h * 0.82f)
                    lineTo(w * 0.88f, h * 0.82f)
                }
                drawPath(p, color, style = Stroke(w * 0.14f, cap = StrokeCap.Round))
            }
            Glyph.STIRRUP -> {
                drawRoundRect(color, Offset(w * 0.18f, h * 0.18f), Size(w * 0.64f, h * 0.64f),
                    androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = Stroke(w * 0.11f))
                drawLine(color, Offset(w * 0.26f, h * 0.26f), Offset(w * 0.46f, h * 0.46f), w * 0.11f, StrokeCap.Round)
            }
            Glyph.LINE -> {
                drawLine(color, Offset(w * 0.15f, h * 0.85f), Offset(w * 0.85f, h * 0.15f), s.width, StrokeCap.Round)
                drawCircle(color, 2.5.dp.toPx(), Offset(w * 0.15f, h * 0.85f))
                drawCircle(color, 2.5.dp.toPx(), Offset(w * 0.85f, h * 0.15f))
            }
            Glyph.ARC -> {
                drawArc(color, 200f, 140f, false, Offset(w * 0.1f, h * 0.3f), Size(w * 0.8f, h * 0.8f), style = s)
                drawCircle(color, 2.dp.toPx(), Offset(w * 0.5f, h * 0.7f))
            }
            Glyph.ZOOM_IN, Glyph.ZOOM_OUT -> {
                val c = Offset(w * 0.42f, h * 0.42f); val r = w * 0.3f
                drawCircle(color, r, c, style = s)
                drawLine(color, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.92f, h * 0.92f), s.width * 1.3f, StrokeCap.Round)
                drawLine(color, Offset(c.x - r * 0.55f, c.y), Offset(c.x + r * 0.55f, c.y), s.width, StrokeCap.Round)
                if (g == Glyph.ZOOM_IN) drawLine(color, Offset(c.x, c.y - r * 0.55f), Offset(c.x, c.y + r * 0.55f), s.width, StrokeCap.Round)
            }
        }
    }
}

// ═════════════════════════════════════════════ تبويب البيانات

@Composable
private fun DrawingCard(
    number: String, revision: String, title: String, info: String,
    onEdit: () -> Unit, onOpen: () -> Unit, onRevisions: () -> Unit, onExport: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White)
            .border(1.dp, SdColors.panelLine, RoundedCornerShape(14.dp)).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$number  ·  Rev $revision", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = SdColors.text)
                if (title.isNotBlank()) Text(title, fontSize = 13.sp, color = SdColors.text)
                Text(info.ifBlank { "Project / building / floor / element not set" }, fontSize = 12.sp, color = SdColors.textMuted)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit drawing information", tint = SdColors.accent) }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(Icons.Filled.FolderOpen, null, Modifier.size(16.dp)); Text(" Drawings", fontSize = 12.sp)
            }
            OutlinedButton(onClick = onRevisions, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(Icons.Filled.History, null, Modifier.size(16.dp)); Text(" Revisions", fontSize = 12.sp)
            }
            Button(onClick = onExport, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(Icons.Filled.PictureAsPdf, null, Modifier.size(16.dp)); Text(" Export", fontSize = 12.sp)
            }
        }
    }
}

// ═════════════════════════════════════════════ نوافذ الرسم

/** زرار السيخ: تختار سيخ ولا كانة، وبعدين القطر. */
@Composable
fun SdRebarPicker(
    initialDiameter: Int,
    initialStart: HookType?,
    initialFinish: HookType?,
    onDismiss: () -> Unit,
    onLibrary: () -> Unit,
    onSlab: () -> Unit = {},
    onStart: (stirrup: Boolean, diameter: Int, startEnd: HookType?, finishEnd: HookType?) -> Unit
) {
    var stirrup by remember { mutableStateOf<Boolean?>(null) }
    var dia by remember { mutableStateOf(initialDiameter) }
    var startEnd by remember { mutableStateOf(initialStart) }
    var finishEnd by remember { mutableStateOf(initialFinish) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(if (stirrup == null) "What do you want to draw?" else "Choose diameter") },
        text = {
            Column {
                if (stirrup == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TypeCard("Bar", "Tap the bend points", Glyph.BAR, Modifier.weight(1f)) { stirrup = false }
                        TypeCard("Stirrup", "Drag a rectangle", Glyph.STIRRUP, Modifier.weight(1f)) { stirrup = true }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SdColors.page)
                            .clickable(onClick = onSlab).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.GridOn, null, tint = SdColors.accent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Slab", fontWeight = FontWeight.Bold, color = SdColors.text)
                            Text("Drag the slab outline → bottom / top mesh, dimensions, BBS", fontSize = 11.sp, color = SdColors.textMuted)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onLibrary) { Icon(Icons.Filled.Category, null, Modifier.size(18.dp)); Text(" From shape library (L, U, Z, links…)") }
                } else {
                    FlowRowCompat(spacing = 8.dp) {
                        SdCutting.STANDARD_DIAMETERS.forEach { d ->
                            val sel = d == dia
                            Box(
                                Modifier.size(64.dp, 52.dp).clip(RoundedCornerShape(14.dp))
                                    .background(if (sel) SdColors.accent else SdColors.page)
                                    .clickable { dia = d },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("T$d", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = if (sel) Color.White else SdColors.text)
                            }
                        }
                    }
                    if (stirrup == false) {
                        Spacer(Modifier.height(14.dp))
                        Text("Bar ends", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SdColors.textMuted)
                        Spacer(Modifier.height(6.dp))
                        EndChoice("Start", startEnd) { startEnd = it }
                        Spacer(Modifier.height(6.dp))
                        EndChoice("End", finishEnd) { finishEnd = it }
                        Text("You can flip hooks up / down and change their sizes after drawing.",
                            fontSize = 11.sp, color = SdColors.textMuted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        },
        confirmButton = {
            val s = stirrup
            if (s != null) Button(onClick = { onStart(s, dia, startEnd, finishEnd) }, colors = ButtonDefaults.buttonColors(containerColor = SdColors.accent)) {
                Text("Start drawing")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (stirrup != null) stirrup = null else onDismiss() }) {
                Text(if (stirrup != null) "Back" else "Cancel")
            }
        }
    )
}

@Composable
private fun EndChoice(label: String, value: HookType?, onPick: (HookType?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, color = SdColors.text, modifier = Modifier.width(44.dp))
        SdChip("Straight", value == null, { onPick(null) })
        SdChip("Hook", value == HookType.HOOK, { onPick(HookType.HOOK) })
        SdChip("Crank", value == HookType.CRANK, { onPick(HookType.CRANK) })
    }
}

@Composable
private fun TypeCard(title: String, sub: String, glyph: Glyph, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(SdColors.page).border(1.dp, SdColors.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(vertical = 18.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(SdColors.accentSoft), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, SdColors.accent, 32.dp)
        }
        Spacer(Modifier.height(10.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = SdColors.text)
        Text(sub, fontSize = 11.sp, color = SdColors.textMuted)
    }
}

/** الوصف: العدد والتباعد ← "13T20 @200"، أو نص حر. */
@Composable
fun SdDescriptionDialog(
    bar: SdBar,
    onDismiss: () -> Unit,
    onResetPosition: () -> Unit,
    onOk: (Int, Double?, String?) -> Unit
) {
    var qty by remember { mutableStateOf(bar.quantity.toString()) }
    var spacing by remember { mutableStateOf(bar.spacing?.let { SdCutting.fmt(it) } ?: "") }
    var custom by remember { mutableStateOf(bar.description ?: "") }
    val q = qty.toIntOrNull()
    val sp = spacing.replace(',', '.').toDoubleOrNull()
    val preview = custom.trim().ifBlank {
        "${q ?: "?"}T${bar.diameter}" + (sp?.let { " @${SdCutting.fmt(it)}" } ?: "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Description — ${bar.mark}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SdColors.page).padding(14.dp),
                    contentAlignment = Alignment.Center
                ) { Text(preview, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = SdColors.text) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(qty, { t -> if (t.all(Char::isDigit)) qty = t }, label = { Text("Number of bars") },
                        singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    OutlinedTextField(spacing, { t -> if (t.all { it.isDigit() || it == '.' || it == ',' }) spacing = t },
                        label = { Text("Spacing @") }, suffix = { Text("mm") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                }
                OutlinedTextField(custom, { custom = it }, label = { Text("Custom text (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Text("Drag the description on the drawing to move it.", fontSize = 12.sp, color = SdColors.textMuted)
                TextButton(onClick = onResetPosition) { Text("Reset position") }
            }
        },
        confirmButton = {
            TextButton(enabled = q != null && q > 0, onClick = { onOk(q!!, sp, custom) }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** تصدير سيخ أو أكتر: صورة عالية الدقة أو PDF، وبعدها مشاركة/حفظ. */
@Composable
fun SdBarExportDialog(sd: SdBarsViewModel, ids: List<String>, onDismiss: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<java.io.File?>(null) }
    val doc by sd.doc.collectAsStateWithLifecycle()
    val items = ids.mapNotNull { doc.byId(it) }
    val bars = items.filterIsInstance<SdBarEntity>()
    val qty = remember(doc) { doc.quantityByMark() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                if (items.size == 1 && bars.size == 1) "Export ${bars[0].bar.mark}"
                else "Export ${items.size} item(s)" + if (bars.isNotEmpty()) " · ${bars.size} bar(s)" else ""
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (bars.isNotEmpty()) Text(
                    bars.joinToString("   ") { "${it.bar.mark}: ${SdBarText.label(it.bar, qty[it.bar.mark], doc.standard)}" },
                    fontSize = 13.sp, color = SdColors.textMuted, maxLines = 3
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExportCard("Image", "PNG · 4000 px", Icons.Filled.Visibility, Modifier.weight(1f), enabled = !busy) {
                        busy = true; sd.exportBars(ids, pdf = false) { f -> busy = false; file = f; f?.let(sd::share) }
                    }
                    ExportCard("PDF", "A4 · vector", Icons.Filled.PictureAsPdf, Modifier.weight(1f), enabled = !busy) {
                        busy = true; sd.exportBars(ids, pdf = true) { f -> busy = false; file = f; f?.let(sd::share) }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                file?.let { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, fontSize = 12.sp, color = SdColors.text, modifier = Modifier.weight(1f))
                        TextButton(onClick = { sd.share(f) }) { Text("Share again") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun ExportCard(title: String, sub: String, icon: ImageVector, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(SdColors.page).border(1.dp, SdColors.outline, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = SdColors.accent, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(6.dp))
        Text(title, fontWeight = FontWeight.Bold, color = SdColors.text)
        Text(sub, fontSize = 11.sp, color = SdColors.textMuted)
    }
}

/** باقي أدوات الرسم (مش الأساسية) + الشبكة والالتقاط. */
@Composable
fun SdToolsSheet(sd: SdBarsViewModel, onDismiss: () -> Unit) {
    val grid by sd.grid.collectAsStateWithLifecycle()
    val snap by sd.snap.collectAsStateWithLifecycle()
    val items = listOf(
        Triple("Slab", Icons.Filled.GridOn as Any, SdTool.SLAB),
        Triple("Opening", Icons.Filled.CropFree, SdTool.OPENING),
        Triple("Line", Glyph.LINE as Any, SdTool.LINE),
        Triple("Polyline", Icons.Filled.Timeline, SdTool.POLYLINE),
        Triple("Rectangle", Icons.Filled.CropSquare, SdTool.RECT),
        Triple("Arc", Glyph.ARC as Any, SdTool.ARC),
        Triple("Circle", Icons.Filled.RadioButtonUnchecked, SdTool.CIRCLE),
        Triple("Dimension", Icons.Filled.Straighten, SdTool.DIMENSION),
        Triple("Text", Icons.Filled.TextFields, SdTool.TEXT),
        Triple("Arrow", Icons.AutoMirrored.Filled.CallMade, SdTool.ARROW),
        Triple("Pen", Icons.Filled.Draw, SdTool.PEN),
        Triple("Eraser", Icons.Filled.DeleteSweep, SdTool.ERASER),
        Triple("Pan", Icons.Filled.PanTool, SdTool.PAN),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Drawing tools") },
        text = {
            Column {
                FlowRowCompat(spacing = 8.dp) {
                    items.forEach { (label, icon, tool) ->
                        Column(
                            Modifier.size(78.dp, 72.dp).clip(RoundedCornerShape(14.dp)).background(SdColors.page)
                                .clickable { sd.setTool(tool); onDismiss() },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            when (icon) {
                                is Glyph -> GlyphIcon(icon, SdColors.text)
                                is ImageVector -> Icon(icon, label, tint = SdColors.text, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(label, fontSize = 11.sp, color = SdColors.text)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Grid", modifier = Modifier.weight(1f), color = SdColors.text)
                    Switch(checked = grid, onCheckedChange = { sd.toggleGrid() })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Snap to grid & points", modifier = Modifier.weight(1f), color = SdColors.text)
                    Switch(checked = snap, onCheckedChange = { sd.toggleSnap() })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** إعدادات العرض: حجم الكتابة مع الزوم، شكل الأبعاد، الزوايا والوحدة. */
@Composable
fun SdDisplayDialog(current: SdDisplay, onDismiss: () -> Unit, onOk: (SdDisplay) -> Unit) {
    var d by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SdSectionTitle("Text size")
                TextScaling.entries.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { d = d.copy(textScaling = t) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = d.textScaling == t, onClick = { d = d.copy(textScaling = t) })
                        Text(t.label, color = SdColors.text, fontSize = 14.sp)
                    }
                }
                SdNumberField(
                    if (d.textScaling == TextScaling.DRAWING) "Text height on drawing" else "Text size (70 = normal)",
                    d.textHeight, { v -> v?.let { if (it in 5.0..1000.0) d = d.copy(textHeight = it) } },
                    Modifier.fillMaxWidth(), suffix = if (d.textScaling == TextScaling.DRAWING) "mm" else ""
                )
                SdSectionTitle("Dimensions")
                DimStyle.entries.forEach { st ->
                    Row(Modifier.fillMaxWidth().clickable { d = d.copy(dimStyle = st) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = d.dimStyle == st, onClick = { d = d.copy(dimStyle = st) })
                        Text(st.label, color = SdColors.text, fontSize = 14.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show bend angles", Modifier.weight(1f), color = SdColors.text)
                    Switch(checked = d.showAngles, onCheckedChange = { d = d.copy(showAngles = it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Write \"mm\" after numbers", Modifier.weight(1f), color = SdColors.text)
                    Switch(checked = d.showUnits, onCheckedChange = { d = d.copy(showUnits = it) })
                }

                SdSectionTitle("Bar graphics (detail level)")
                BarStyle.entries.forEach { st ->
                    Row(Modifier.fillMaxWidth().clickable { d = d.copy(barStyle = st) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = d.barStyle == st, onClick = { d = d.copy(barStyle = st) })
                        Text(st.label, color = SdColors.text, fontSize = 14.sp)
                    }
                }
                SwitchRow("Colour bars by diameter", d.colorByDiameter) { d = d.copy(colorByDiameter = it) }

                SdSectionTitle("Show on drawing")
                SwitchRow("Segment dimensions", d.showDimensions) { d = d.copy(showDimensions = it) }
                SwitchRow("Bar descriptions", d.showDescriptions) { d = d.copy(showDescriptions = it) }
                SwitchRow("Distribution lines (rebar sets)", d.showDistribution) { d = d.copy(showDistribution = it) }
                SwitchRow("Layer in description (B1/T1…)", d.labelWithLayer) { d = d.copy(labelWithLayer = it) }
                SwitchRow("Cutting length in description", d.labelWithLength) { d = d.copy(labelWithLength = it) }

                SdSectionTitle("Drawing & editing")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdNumberField("Length step (0 = off)", d.lengthStep, { v -> v?.let { if (it in 0.0..1000.0) d = d.copy(lengthStep = it) } }, Modifier.weight(1f), suffix = "mm")
                    SdNumberField("Angle step (0 = off)", d.angleStep, { v -> v?.let { if (it in 0.0..90.0) d = d.copy(angleStep = it) } }, Modifier.weight(1f), suffix = "°")
                }

                SdSectionTitle("Rebar sets & slabs — defaults")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SdNumberField("Spacing", d.defaultSpacing, { v -> v?.let { if (it > 0) d = d.copy(defaultSpacing = it) } }, Modifier.weight(1f), suffix = "mm")
                    SdNumberField("Slab thickness", d.slabThickness, { v -> v?.let { if (it > 0) d = d.copy(slabThickness = it) } }, Modifier.weight(1f), suffix = "mm")
                }
                Spacer(Modifier.height(4.dp))
                SdNumberField("Concrete cover", d.slabCover, { v -> v?.let { if (it >= 0) d = d.copy(slabCover = it) } }, Modifier.fillMaxWidth(), suffix = "mm")
                Presentation.entries.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { d = d.copy(defaultPresentation = p) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = d.defaultPresentation == p, onClick = { d = d.copy(defaultPresentation = p) })
                        Text(p.label, color = SdColors.text, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(d) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = SdColors.text, fontSize = 14.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
