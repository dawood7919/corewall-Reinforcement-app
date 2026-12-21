package com.corewall.qaqc.sdbars.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corewall.qaqc.sdbars.engine.*

/** رسومات صغيرة للأدوات اللي مالهاش أيقونة Material مناسبة. */
private enum class Glyph { LINE, ARC, ZOOM_IN, ZOOM_OUT }

private sealed interface ToolIcon {
    data class Vec(val v: ImageVector) : ToolIcon
    data class Draw(val g: Glyph) : ToolIcon
}

private data class ToolItem(
    val label: String,
    val icon: ToolIcon,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * مساحة عمل SD Bars. اللوحة هي قلب الشاشة؛ كل حاجة تانية (الأدوات،
 * الخصائص، الجدول) حواليها وبتتقفل عشان توسّعها.
 */
@Composable
fun SdBarsScreen(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val sd: SdBarsViewModel = viewModel()
    val st = remember { SdCanvasState() }

    val meta by sd.meta.collectAsStateWithLifecycle()
    val tool by sd.tool.collectAsStateWithLifecycle()
    val grid by sd.grid.collectAsStateWithLifecycle()
    val snap by sd.snap.collectAsStateWithLifecycle()
    val layout by sd.layout.collectAsStateWithLifecycle()
    val dirty by sd.dirty.collectAsStateWithLifecycle()
    val canUndo by sd.canUndo.collectAsStateWithLifecycle()
    val canRedo by sd.canRedo.collectAsStateWithLifecycle()
    val message by sd.message.collectAsStateWithLifecycle()
    val request by sd.request.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val doc by sd.doc.collectAsStateWithLifecycle()

    var dialog by remember { mutableStateOf<String?>(null) }
    var bbsState by remember { mutableStateOf(BbsPanelState.EXPANDED) }
    var bbsHeight by remember { mutableStateOf(220.dp) }
    var phoneProps by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }

    // الحفظ: عند الخروج من الشاشة، وعند خروج التطبيق للخلفية.
    DisposableEffect(sd) { onDispose { sd.flush() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { sd.flush() }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); sd.clearMessage() }
    }

    BackHandler(enabled = st.draft != null) { st.cancelDraft() }

    val tools = listOf(
        ToolItem("Select", ToolIcon.Vec(Icons.Filled.HighlightAlt), tool == SdTool.SELECT) { sd.setTool(SdTool.SELECT) },
        ToolItem("Pen", ToolIcon.Vec(Icons.Filled.Draw), tool == SdTool.PEN) { sd.setTool(SdTool.PEN) },
        ToolItem("Line", ToolIcon.Draw(Glyph.LINE), tool == SdTool.LINE) { sd.setTool(SdTool.LINE) },
        ToolItem("Polyline", ToolIcon.Vec(Icons.Filled.Timeline), tool == SdTool.POLYLINE) { sd.setTool(SdTool.POLYLINE) },
        ToolItem("Rectangle", ToolIcon.Vec(Icons.Filled.CropSquare), tool == SdTool.RECT) { sd.setTool(SdTool.RECT) },
        ToolItem("Arc", ToolIcon.Draw(Glyph.ARC), tool == SdTool.ARC) { sd.setTool(SdTool.ARC) },
        ToolItem("Circle", ToolIcon.Vec(Icons.Filled.RadioButtonUnchecked), tool == SdTool.CIRCLE) { sd.setTool(SdTool.CIRCLE) },
        ToolItem("Dimension", ToolIcon.Vec(Icons.Filled.Straighten), tool == SdTool.DIMENSION) { sd.setTool(SdTool.DIMENSION) },
        ToolItem("Text", ToolIcon.Vec(Icons.Filled.TextFields), tool == SdTool.TEXT) { sd.setTool(SdTool.TEXT) },
        ToolItem("Arrow", ToolIcon.Vec(Icons.AutoMirrored.Filled.CallMade), tool == SdTool.ARROW) { sd.setTool(SdTool.ARROW) },
        ToolItem("Eraser", ToolIcon.Vec(Icons.Filled.DeleteSweep), tool == SdTool.ERASER) { sd.setTool(SdTool.ERASER) },
        ToolItem("Shapes", ToolIcon.Vec(Icons.Filled.Category)) { sd.request(SdRequest.ShapeLibrary) },
        ToolItem("Undo", ToolIcon.Vec(Icons.AutoMirrored.Filled.Undo), enabled = canUndo) { sd.undo() },
        ToolItem("Redo", ToolIcon.Vec(Icons.AutoMirrored.Filled.Redo), enabled = canRedo) { sd.redo() },
        ToolItem("Grid", ToolIcon.Vec(Icons.Filled.GridOn), grid) { sd.toggleGrid() },
        ToolItem("Snap", ToolIcon.Vec(Icons.Filled.GpsFixed), snap) { sd.toggleSnap() },
        ToolItem("Zoom in", ToolIcon.Draw(Glyph.ZOOM_IN)) { st.zoom(1.4) },
        ToolItem("Zoom out", ToolIcon.Draw(Glyph.ZOOM_OUT)) { st.zoom(1 / 1.4) },
        ToolItem("Fit", ToolIcon.Vec(Icons.Filled.FitScreen)) { st.fit(sd.doc.value) },
        ToolItem("Pan", ToolIcon.Vec(Icons.Filled.PanTool), tool == SdTool.PAN) { sd.setTool(SdTool.PAN) },
    )

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = SdColors.canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val totalH = maxHeight
            Column(Modifier.fillMaxSize()) {
                TopBar(
                    sd, wide, dirty,
                    onBack = { sd.flush(); onClose() },
                    onMeta = { dialog = "meta" },
                    onMenu = { dialog = it },
                    toolsOpen = toolsOpen,
                    onToggleTools = { toolsOpen = !toolsOpen },
                    onLayout = { l ->
                        sd.setLayout(l)
                        if (l.bbs && bbsState == BbsPanelState.HIDDEN) bbsState = BbsPanelState.EXPANDED
                    },
                    layout = layout
                )
                if (!wide && toolsOpen) ToolStrip(tools)
                Row(Modifier.weight(1f)) {
                    if (wide && toolsOpen) ToolRail(tools)
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(0.dp))) {
                            SdCanvas(sd, st)
                            CanvasOverlay(sd, st, tool)
                            if (!wide && layout.properties && selection != null) {
                                ExtendedFloatingActionButton(
                                    onClick = { phoneProps = true },
                                    icon = { Icon(Icons.Filled.Edit, null) },
                                    text = { Text("Properties") },
                                    containerColor = SdColors.toolbar,
                                    contentColor = SdColors.toolbarText,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                                )
                            }
                        }
                        if (layout.bbs && bbsState != BbsPanelState.HIDDEN) {
                            SdBbsPanel(
                                sd, bbsState, { bbsState = it }, bbsHeight, { bbsHeight = it },
                                maxHeight = (totalH * 0.7f).coerceAtLeast(160.dp)
                            )
                        }
                        StatusBar(sd, st, tool,
                            bbsHidden = layout.bbs && bbsState == BbsPanelState.HIDDEN,
                            onRestoreBbs = { bbsState = BbsPanelState.EXPANDED })
                    }
                    if (wide && layout.properties) {
                        SdPropertiesContent(sd, Modifier.width(340.dp).fillMaxHeight())
                    }
                }
            }
        }
    }

    if (phoneProps && selection != null) {
        PropertiesSheet(sd) { phoneProps = false }
    }

    // ── نوافذ مطلوبة من اللوحة أو من اللوحات الجانبية
    when (val r = request) {
        is SdRequest.EditLeg -> {
            val bar = (doc.byId(r.entityId) as? SdBarEntity)?.bar
            val name = when (r.kind) {
                SegKind.LEG -> "Dimension ${SdShapes.legName(r.index)}"
                SegKind.START_HOOK -> "Start hook length"
                SegKind.END_HOOK -> "End hook length"
                SegKind.DIAMETER -> "Outer diameter"
            }
            SdValueDialog("$name — ${bar?.mark ?: ""}", r.value, onDismiss = { sd.request(null) }) { v ->
                sd.applyLegEdit(r, v); sd.request(null)
            }
        }
        is SdRequest.EditDimension -> SdValueDialog("Dimension value", r.value, onDismiss = { sd.request(null) }) { v ->
            sd.applyDimensionEdit(r.entityId, v); sd.request(null)
        }
        is SdRequest.AddText -> SdTextDialog("Text", "", onDismiss = { sd.request(null) }) { t ->
            // ارتفاع نص مقروء في التكبير الحالي (~40px)، مقرّب لرقم نضيف.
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
            sd.request(null)
        }
        null -> Unit
    }

    when (dialog) {
        "meta" -> meta?.let { m ->
            SdMetaDialog("Drawing information", m, "Save", onDismiss = { dialog = null }) { sd.updateMeta(it); dialog = null }
        }
        "new" -> SdMetaDialog("New drawing", sd.newDrawingTemplate(), "Create", onDismiss = { dialog = null }) {
            sd.createDrawing(it); dialog = null
        }
        "open" -> SdDrawingsDialog(sd, onDismiss = { dialog = null }, onNew = { dialog = "new" })
        "saveas" -> meta?.let { m ->
            SdSaveAsDialog(m, onDismiss = { dialog = null }) { n, t -> sd.saveAs(n, t); dialog = null }
        }
        "revisions" -> SdRevisionsDialog(sd) { dialog = null }
        "export" -> SdExportDialog(sd) { dialog = null }
        "settings" -> { sd.request(SdRequest.Settings); dialog = null }
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PropertiesSheet(sd: SdBarsViewModel, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = SdColors.panel) {
        SdPropertiesContent(sd, Modifier.fillMaxWidth().heightIn(max = 560.dp))
    }
}

// ═════════════════════════════════════════════ الشريط العلوي

@Composable
private fun TopBar(
    sd: SdBarsViewModel,
    wide: Boolean,
    dirty: Boolean,
    onBack: () -> Unit,
    onMeta: () -> Unit,
    onMenu: (String) -> Unit,
    toolsOpen: Boolean,
    onToggleTools: () -> Unit,
    onLayout: (SdLayout) -> Unit,
    layout: SdLayout
) {
    val meta by sd.meta.collectAsStateWithLifecycle()
    var more by remember { mutableStateOf(false) }
    var layoutMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(SdColors.toolbar).heightIn(min = 52.dp).padding(end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SdColors.toolbarText) }
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(SdColors.toolActive),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Architecture, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.clickable(onClick = onMeta)) {
            Text("SD Bars", color = SdColors.toolbarText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(
                meta?.let { "${it.number} · Rev ${it.revision}" } ?: "…",
                color = SdColors.toolbarMuted, fontSize = 11.sp, maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val m = meta
            MetaChip("Project", m?.project, onMeta)
            MetaChip("Building", m?.building, onMeta)
            MetaChip("Floor", m?.floor, onMeta)
            MetaChip("Element", m?.element, onMeta)
        }
        IconButton(onClick = { sd.save() }) {
            Box {
                Icon(Icons.Filled.Save, "Save", tint = SdColors.toolbarText)
                if (dirty) Box(
                    Modifier.size(8.dp).align(Alignment.TopEnd).clip(CircleShape).background(Color(0xFFFFB74D))
                )
            }
        }
        if (wide) IconButton(onClick = onToggleTools) {
            Icon(if (toolsOpen) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Toggle tools", tint = SdColors.toolbarText)
        }
        Box {
            IconButton(onClick = { layoutMenu = true }) { Icon(Icons.Filled.ViewColumn, "Layout", tint = SdColors.toolbarText) }
            DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                SdLayout.entries.forEach { l ->
                    DropdownMenuItem(
                        text = { Text(l.label) },
                        leadingIcon = { if (l == layout) Icon(Icons.Filled.Check, null) },
                        onClick = { layoutMenu = false; onLayout(l) }
                    )
                }
                if (!wide) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(if (toolsOpen) "Hide toolbar" else "Show toolbar") },
                        onClick = { layoutMenu = false; onToggleTools() }
                    )
                }
            }
        }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, "More", tint = SdColors.toolbarText) }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                @Composable
                fun item(text: String, icon: ImageVector, key: String) = DropdownMenuItem(
                    text = { Text(text) }, leadingIcon = { Icon(icon, null) },
                    onClick = { more = false; onMenu(key) }
                )
                item("New drawing", Icons.Filled.Add, "new")
                item("Open / manage drawings", Icons.Filled.FolderOpen, "open")
                item("Save as…", Icons.Filled.Save, "saveas")
                item("Drawing information", Icons.Filled.Info, "meta")
                item("Revisions", Icons.Filled.History, "revisions")
                HorizontalDivider()
                item("Export PDF / Excel", Icons.Filled.PictureAsPdf, "export")
                item("Detailing standard", Icons.Filled.Settings, "settings")
            }
        }
    }
}

@Composable
private fun MetaChip(label: String, value: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 3.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(SdColors.toolbarHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(label, color = SdColors.toolbarMuted, fontSize = 9.sp)
        Text(
            value?.ifBlank { "—" } ?: "—", color = SdColors.toolbarText, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)
        )
    }
}

// ═════════════════════════════════════════════ شريط الأدوات

@Composable
private fun ToolRail(tools: List<ToolItem>) {
    Column(
        Modifier.width(64.dp).fillMaxHeight().background(SdColors.toolbar).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        tools.forEachIndexed { i, t ->
            if (i == 11 || i == 12 || i == 14 || i == 16) HorizontalDivider(Modifier.width(40.dp), color = SdColors.toolbarHigh)
            ToolButton(t)
        }
    }
}

@Composable
private fun ToolStrip(tools: List<ToolItem>) {
    Row(
        Modifier.fillMaxWidth().background(SdColors.toolbar).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tools.forEach { ToolButton(it) }
    }
}

@Composable
private fun ToolButton(t: ToolItem) {
    val bg = if (t.active) SdColors.toolActive else Color.Transparent
    val fg = when {
        !t.enabled -> SdColors.toolbarMuted.copy(alpha = 0.4f)
        t.active -> Color.White
        else -> SdColors.toolbarText
    }
    Column(
        Modifier
            .padding(2.dp)
            .size(width = 58.dp, height = 54.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(enabled = t.enabled, onClick = t.onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when (val ic = t.icon) {
            is ToolIcon.Vec -> Icon(ic.v, t.label, tint = fg, modifier = Modifier.size(22.dp))
            is ToolIcon.Draw -> GlyphIcon(ic.g, fg)
        }
        Text(t.label, color = fg, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun GlyphIcon(g: Glyph, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width; val h = size.height
        val s = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        when (g) {
            Glyph.LINE -> {
                drawLine(color, Offset(w * 0.15f, h * 0.85f), Offset(w * 0.85f, h * 0.15f), s.width, StrokeCap.Round)
                drawCircle(color, 2.5.dp.toPx(), Offset(w * 0.15f, h * 0.85f))
                drawCircle(color, 2.5.dp.toPx(), Offset(w * 0.85f, h * 0.15f))
            }
            Glyph.ARC -> {
                drawArc(color, 200f, 140f, false, Offset(w * 0.1f, h * 0.3f), androidx.compose.ui.geometry.Size(w * 0.8f, h * 0.8f), style = s)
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

// ═════════════════════════════════════════════ فوق اللوحة

@Composable
private fun BoxScope.CanvasOverlay(sd: SdBarsViewModel, st: SdCanvasState, tool: SdTool) {
    val interaction = remember(sd, st) { SdInteraction(sd, st, 0f, 1f) }
    val d = st.draft
    if (d is SdDraft.Poly || d is SdDraft.Arc3) {
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                .clip(RoundedCornerShape(20.dp)).background(SdColors.toolbar.copy(alpha = 0.92f))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (d is SdDraft.Poly) {
                Text("${d.points.size} pts", color = SdColors.toolbarText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
                TextButton(enabled = d.points.size >= 2, onClick = { interaction.finishPoly(false) }) { Text("Finish", color = Color.White) }
                TextButton(enabled = d.points.size >= 3, onClick = { interaction.finishPoly(true) }) { Text("Close", color = Color.White) }
            } else if (d is SdDraft.Arc3) {
                Text("Arc: tap ${3 - d.points.size} more point(s)", color = SdColors.toolbarText, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 6.dp))
            }
            TextButton(onClick = { st.cancelDraft() }) { Text("Cancel", color = Color(0xFFFFB74D)) }
        }
    }
    val hint = when (tool) {
        SdTool.SELECT -> "Tap to select · drag to move · tap a dimension value to edit it"
        SdTool.PEN -> "Draw freehand — strokes are kept as editable vector points"
        SdTool.LINE -> "Drag from start to end point"
        SdTool.POLYLINE -> "Tap each point · tap the last point to finish · tap the first to close"
        SdTool.RECT -> "Drag corner to corner"
        SdTool.ARC -> "Tap start, a point on the arc, then end"
        SdTool.CIRCLE -> "Drag from centre to radius"
        SdTool.DIMENSION -> "Tap a line or bar leg, or drag between two points"
        SdTool.TEXT -> "Tap where the text goes"
        SdTool.ARROW -> "Drag from tail to head"
        SdTool.ERASER -> "Tap or swipe over objects to delete them"
        SdTool.PAN -> "Drag to pan · pinch to zoom"
    }
    if (d == null) {
        Text(
            hint,
            color = SdColors.textMuted, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 22.dp)
                .clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.85f))
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun StatusBar(
    sd: SdBarsViewModel, st: SdCanvasState, tool: SdTool,
    bbsHidden: Boolean, onRestoreBbs: () -> Unit
) {
    val snap by sd.snap.collectAsStateWithLifecycle()
    val grid by sd.grid.collectAsStateWithLifecycle()
    val c = st.cursor
    val dp = androidx.compose.ui.platform.LocalDensity.current.density
    Row(
        Modifier.fillMaxWidth().background(SdColors.toolbar).heightIn(min = 26.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val style = Modifier.padding(end = 12.dp)
        Text(tool.label, color = SdColors.toolbarText, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = style)
        Text(
            c?.let { "X ${SdCutting.fmt(it.x)}  Y ${SdCutting.fmt(it.y)}" } ?: "X —  Y —",
            color = SdColors.toolbarMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = style
        )
        Text(
            "Grid ${SdCutting.fmt(SdViewport.gridStep(st.vp.scale, 16.0 * dp))} mm",
            color = SdColors.toolbarMuted, fontSize = 11.sp, modifier = style
        )
        Text(
            (if (snap) "SNAP" else "snap off") + if (grid) " · GRID" else "",
            color = if (snap) Color(0xFF81D4FA) else SdColors.toolbarMuted, fontSize = 11.sp, modifier = style
        )
        Spacer(Modifier.weight(1f))
        if (bbsHidden) {
            Text(
                "Show BBS", color = Color(0xFF81D4FA), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onRestoreBbs).padding(4.dp)
            )
        }
    }
}
