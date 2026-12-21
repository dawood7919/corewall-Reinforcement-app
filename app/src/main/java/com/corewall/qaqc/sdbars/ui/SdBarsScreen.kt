package com.corewall.qaqc.sdbars.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
private enum class Glyph { BAR, LINE, ARC, ZOOM_IN, ZOOM_OUT }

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

/** التبويبات: الرسم هو الشاشة؛ الجدول والبيانات بيتفتحوا بس لما تطلبهم. */
private enum class SdTab(val label: String) { DRAW("Drawing"), BBS("BBS"), DATA("Data") }

/**
 * مساحة عمل SD Bars.
 *
 * تبويب الرسم = لوحة بس: شريط أدوات عايم تحت، وأزرار التكبير على الجنب.
 * الجدول والخصائص وبيانات اللوحة كل واحد في تبويبه — مفيش لوحات فوق الرسم.
 *
 * الاتجاه ثابت LTR: الرسم الهندسي ومحاوره ومساطره مابيتقلبوش مع لغة التطبيق.
 */
@Composable
fun SdBarsScreen(onClose: () -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Workspace(onClose, modifier)
    }
}

@Composable
private fun Workspace(onClose: () -> Unit, modifier: Modifier) {
    val sd: SdBarsViewModel = viewModel()
    val st = remember { SdCanvasState() }

    val meta by sd.meta.collectAsStateWithLifecycle()
    val dirty by sd.dirty.collectAsStateWithLifecycle()
    val message by sd.message.collectAsStateWithLifecycle()
    val request by sd.request.collectAsStateWithLifecycle()
    val doc by sd.doc.collectAsStateWithLifecycle()
    val summary by sd.summary.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(SdTab.DRAW) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }

    // الحفظ: عند الخروج من الشاشة، وعند خروج التطبيق للخلفية.
    DisposableEffect(sd) { onDispose { sd.flush() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { sd.flush() }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); sd.clearMessage() }
    }

    BackHandler(enabled = tab != SdTab.DRAW || st.draft != null) {
        if (st.draft != null) st.cancelDraft() else tab = SdTab.DRAW
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = SdColors.canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TopBar(
                tab = tab,
                onTab = { tab = it },
                bbsBadge = summary.incomplete,
                dirty = dirty,
                onBack = { sd.flush(); onClose() },
                onSave = { sd.save() },
                onMenu = { key -> if (key == "settings") sd.request(SdRequest.Settings) else dialog = key }
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // الرسم بيفضل متركّب حتى وإنت في تبويب تاني: التكبير والمكان
                // بيفضلوا زي ما هم لما ترجع.
                DrawTab(sd, st, visible = tab == SdTab.DRAW, onEdit = { tab = SdTab.DATA })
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
                SegKind.START_HOOK -> "Start hook length"
                SegKind.END_HOOK -> "End hook length"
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
            tab = SdTab.DRAW
            sd.request(null)
        }
        null -> Unit
    }

    when (dialog) {
        "meta" -> meta?.let { m ->
            SdMetaDialog("Drawing information", m, "Save", onDismiss = { dialog = null }) { sd.updateMeta(it); dialog = null }
        }
        "new" -> SdMetaDialog("New drawing", sd.newDrawingTemplate(), "Create", onDismiss = { dialog = null }) {
            sd.createDrawing(it); dialog = null; tab = SdTab.DRAW
        }
        "open" -> SdDrawingsDialog(sd, onDismiss = { dialog = null }, onNew = { dialog = "new" })
        "saveas" -> meta?.let { m ->
            SdSaveAsDialog(m, onDismiss = { dialog = null }) { n, t -> sd.saveAs(n, t); dialog = null }
        }
        "revisions" -> SdRevisionsDialog(sd) { dialog = null }
        "export" -> SdExportDialog(sd) { dialog = null }
        else -> Unit
    }
}

// ═════════════════════════════════════════════ الشريط العلوي

@Composable
private fun TopBar(
    tab: SdTab,
    onTab: (SdTab) -> Unit,
    bbsBadge: Int,
    dirty: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onMenu: (String) -> Unit
) {
    var more by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(SdColors.toolbar).height(52.dp).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SdColors.toolbarText) }

        // تبويبات مقسّمة — المختار بلون واضح.
        Row(
            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp)).background(SdColors.toolbarHigh).padding(3.dp)
        ) {
            SdTab.entries.forEach { t ->
                val sel = t == tab
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(15.dp))
                        .background(if (sel) Color.White else Color.Transparent)
                        .clickable { onTab(t) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.label, fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) SdColors.toolbar else SdColors.toolbarText
                        )
                        if (t == SdTab.BBS && bbsBadge > 0) {
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(SdColors.error))
                        }
                    }
                }
            }
        }

        IconButton(onClick = onSave) {
            Box {
                Icon(Icons.Filled.Save, "Save", tint = SdColors.toolbarText)
                if (dirty) Box(Modifier.size(8.dp).align(Alignment.TopEnd).clip(CircleShape).background(Color(0xFFFFB74D)))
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

// ═════════════════════════════════════════════ تبويب الرسم

@Composable
private fun DrawTab(sd: SdBarsViewModel, st: SdCanvasState, visible: Boolean, onEdit: () -> Unit) {
    val tool by sd.tool.collectAsStateWithLifecycle()
    val grid by sd.grid.collectAsStateWithLifecycle()
    val snap by sd.snap.collectAsStateWithLifecycle()
    val canUndo by sd.canUndo.collectAsStateWithLifecycle()
    val canRedo by sd.canRedo.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val doc by sd.doc.collectAsStateWithLifecycle()
    val meta by sd.meta.collectAsStateWithLifecycle()
    val editorId by sd.barEditor.collectAsStateWithLifecycle()
    val barDiameter by sd.barDiameter.collectAsStateWithLifecycle()
    val editing = editorId?.let { doc.byId(it) } as? SdBarEntity

    // السيخ اتمسح أو اتراجع عنه: المحرّر يتقفل.
    LaunchedEffect(editorId, editing == null) { if (editorId != null && editing == null) sd.openBarEditor(null) }

    val tools = listOf(
        ToolItem("Select", ToolIcon.Vec(Icons.Filled.HighlightAlt), tool == SdTool.SELECT) { sd.setTool(SdTool.SELECT) },
        ToolItem("Draw bar", ToolIcon.Draw(Glyph.BAR), tool == SdTool.BAR) { sd.setTool(SdTool.BAR) },
        ToolItem("Pan", ToolIcon.Vec(Icons.Filled.PanTool), tool == SdTool.PAN) { sd.setTool(SdTool.PAN) },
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
    )

    // مخفي = مش مترسوم ومش بياخد لمس، بس حالته (التكبير) محفوظة.
    if (!visible) return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val editorMax = maxHeight * 0.48f
        // فتح المحرّر: السيخ يتعرض كامل في النص اللي فوقه.
        LaunchedEffect(editorId) {
            val b = editorId?.let { sd.doc.value.byId(it) }?.let { SdHit.bounds(it) } ?: return@LaunchedEffect
            if (st.ready) st.vp = SdViewport.fit(b.inflate(250.0), st.widthPx.toDouble(), st.heightPx * 0.5, 56.0)
        }
        SdCanvas(sd, st)

        // ── رقم اللوحة والإحداثيات (فوق شمال، بعد المسطرة)
        Column(Modifier.align(Alignment.TopStart).padding(start = 26.dp, top = 26.dp)) {
            Text(
                meta?.let { "${it.number}  Rev ${it.revision}" } ?: "",
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SdColors.textMuted
            )
            val c = st.cursor
            val dp = LocalDensity.current.density
            Text(
                (c?.let { "X ${SdCutting.fmt(it.x)}  Y ${SdCutting.fmt(it.y)}  ·  " } ?: "") +
                    "grid ${SdCutting.fmt(SdViewport.gridStep(st.vp.scale, 16.0 * dp))}",
                fontSize = 10.sp, color = SdColors.textMuted, fontFamily = FontFamily.Monospace
            )
        }

        // ── أزرار العرض (يمين)
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RoundButton("Zoom in", ToolIcon.Draw(Glyph.ZOOM_IN)) { st.zoom(1.4) }
            RoundButton("Zoom out", ToolIcon.Draw(Glyph.ZOOM_OUT)) { st.zoom(1 / 1.4) }
            RoundButton("Fit", ToolIcon.Vec(Icons.Filled.FitScreen)) { st.fit(sd.doc.value) }
            Spacer(Modifier.height(4.dp))
            RoundButton("Grid", ToolIcon.Vec(Icons.Filled.GridOn), active = grid) { sd.toggleGrid() }
            RoundButton("Snap", ToolIcon.Vec(Icons.Filled.GpsFixed), active = snap) { sd.toggleSnap() }
        }

        DraftControls(sd, st)

        // ── محرّر الأبعاد (بعد رسم سيخ أو Edit) بياخد مكان شريط الأدوات
        if (editing != null) {
            SdBarEditor(
                sd, editing, doc.standard, editorMax,
                onMore = { sd.openBarEditor(null); onEdit() },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        } else Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val sel = selection?.let { doc.byId(it) }
            if (sel != null) {
                SelectionChip(
                    sel, doc.standard,
                    onEdit = { if (sel is SdBarEntity) sd.openBarEditor(sel.id) else onEdit() },
                    onDelete = { sd.deleteSelected() }
                )
                Spacer(Modifier.height(6.dp))
            }
            if (tool == SdTool.BAR) {
                // قطر السيخ اللي هيترسم + طريقة الرسم.
                Column(
                    Modifier.shadow(4.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                        .background(Color.White).padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        "Tap each bend point · tap the last point again to finish · tap the first to close",
                        fontSize = 11.sp, color = SdColors.textMuted
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SdCutting.STANDARD_DIAMETERS.forEach { d ->
                            SdChip("T$d", barDiameter == d, { sd.setBarDiameter(d) })
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            ToolDock(
                tools = tools,
                activeLabel = tools.firstOrNull { it.active }?.label ?: "",
                canUndo = canUndo, canRedo = canRedo,
                onUndo = { sd.undo() }, onRedo = { sd.redo() },
                onShapes = { sd.request(SdRequest.ShapeLibrary) }
            )
        }
    }
}

@Composable
private fun SelectionChip(e: SdEntity, std: SdStandard, onEdit: () -> Unit, onDelete: () -> Unit) {
    val text = when (e) {
        is SdBarEntity -> {
            val b = e.bar
            val cut = SdCutting.compute(b, std)
            "${b.mark} · ${b.quantity} × T${b.diameter} · " +
                (cut.value?.let { "L ${SdCutting.fmt(it)} mm" } ?: "missing data")
        }
        is SdDimension -> "Dimension ${SdCutting.fmt(e.value)} mm"
        is SdLine -> "Line ${SdCutting.fmt(e.a.dist(e.b))} mm"
        else -> e::class.simpleName?.removePrefix("Sd") ?: "Object"
    }
    val warn = e is SdBarEntity && SdCutting.compute(e.bar, std).status == CutStatus.INCOMPLETE
    Row(
        Modifier.shadow(4.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .background(Color.White).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (warn) {
            Icon(Icons.Filled.ErrorOutline, null, tint = SdColors.error, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SdColors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
        TextButton(onClick = onEdit) { Text("Edit") }
        IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.Delete, "Delete", tint = SdColors.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ToolDock(
    tools: List<ToolItem>,
    activeLabel: String,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onShapes: () -> Unit
) {
    Column(
        Modifier.shadow(8.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(SdColors.toolbar)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // ثابتين على الشمال: مكتبة الأشكال (أهم مدخل للأسياخ) + تراجع/إعادة.
            DockButton(ToolItem("Bar shapes", ToolIcon.Vec(Icons.Filled.Category), onClick = onShapes), accent = true)
            DockButton(ToolItem("Undo", ToolIcon.Vec(Icons.AutoMirrored.Filled.Undo), enabled = canUndo, onClick = onUndo))
            DockButton(ToolItem("Redo", ToolIcon.Vec(Icons.AutoMirrored.Filled.Redo), enabled = canRedo, onClick = onRedo))
            Box(Modifier.width(1.dp).height(28.dp).background(SdColors.toolbarHigh))
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                tools.forEach { DockButton(it) }
            }
        }
        Text(
            activeLabel, color = SdColors.toolbarMuted, fontSize = 10.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 3.dp)
        )
    }
}

@Composable
private fun DockButton(t: ToolItem, accent: Boolean = false) {
    val fg = when {
        !t.enabled -> SdColors.toolbarMuted.copy(alpha = 0.35f)
        t.active || accent -> Color.White
        else -> SdColors.toolbarText
    }
    Box(
        Modifier.padding(3.dp).size(44.dp).clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    t.active -> SdColors.toolActive
                    accent -> SdColors.toolbarHigh
                    else -> Color.Transparent
                }
            )
            .clickable(enabled = t.enabled, onClick = t.onClick),
        contentAlignment = Alignment.Center
    ) {
        when (val ic = t.icon) {
            is ToolIcon.Vec -> Icon(ic.v, t.label, tint = fg, modifier = Modifier.size(22.dp))
            is ToolIcon.Draw -> GlyphIcon(ic.g, fg)
        }
    }
}

@Composable
private fun RoundButton(label: String, icon: ToolIcon, active: Boolean = false, onClick: () -> Unit) {
    val fg = if (active) Color.White else SdColors.toolbar
    Box(
        Modifier.size(42.dp).shadow(3.dp, CircleShape).clip(CircleShape)
            .background(if (active) SdColors.toolActive else Color.White)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when (icon) {
            is ToolIcon.Vec -> Icon(icon.v, label, tint = fg, modifier = Modifier.size(20.dp))
            is ToolIcon.Draw -> GlyphIcon(icon.g, fg)
        }
    }
}

@Composable
private fun GlyphIcon(g: Glyph, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width; val h = size.height
        val s = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        when (g) {
            Glyph.BAR -> {
                // سيخ مثني بسُمك واضح — أيقونة أداة رسم السيخ.
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.2f, h * 0.12f); lineTo(w * 0.2f, h * 0.62f)
                    quadraticBezierTo(w * 0.2f, h * 0.82f, w * 0.4f, h * 0.82f)
                    lineTo(w * 0.88f, h * 0.82f)
                }
                drawPath(p, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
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

/** أزرار إنهاء الخط المتصل والقوس — بتظهر بس وإنت بترسمهم. */
@Composable
private fun BoxScope.DraftControls(sd: SdBarsViewModel, st: SdCanvasState) {
    val interaction = remember(sd, st) { SdInteraction(sd, st, 0f, 1f) }
    val d = st.draft
    if (d !is SdDraft.Poly && d !is SdDraft.Arc3) return
    Row(
        Modifier.align(Alignment.TopCenter).padding(top = 64.dp)
            .shadow(4.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .background(SdColors.toolbar).padding(horizontal = 6.dp),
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
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit drawing information", tint = SdColors.toolActive) }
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
