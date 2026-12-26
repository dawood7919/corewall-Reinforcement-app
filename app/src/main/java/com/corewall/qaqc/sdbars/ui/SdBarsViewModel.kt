package com.corewall.qaqc.sdbars.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.corewall.qaqc.CoreWallApp
import com.corewall.qaqc.data.db.AppDatabase
import com.corewall.qaqc.sdbars.data.SdDrawingEntity
import com.corewall.qaqc.sdbars.data.SdRevisionEntity
import com.corewall.qaqc.sdbars.engine.*
import com.corewall.qaqc.sdbars.export.SdBarExporter
import com.corewall.qaqc.sdbars.export.SdPdfExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

enum class SdTool(val label: String) {
    SELECT("Select"), BAR("Draw bar"), STIRRUP("Draw stirrup"), PEN("Pen"), LINE("Line"), POLYLINE("Polyline"), RECT("Rectangle"),
    ARC("Arc"), CIRCLE("Circle"), DIMENSION("Dimension"), TEXT("Text"), ARROW("Arrow"),
    ERASER("Eraser"), PAN("Pan"), SLAB("Slab"), OPENING("Opening")
}

/** تخطيطات مساحة الشغل (A–D في المواصفة). */
enum class SdLayout(val label: String, val properties: Boolean, val bbs: Boolean) {
    CAD_ONLY("CAD only", false, false),
    CAD_PROPERTIES("CAD + Properties", true, false),
    CAD_BBS("CAD + BBS", false, true),
    FULL("Full workspace", true, true)
}

/** بيانات اللوحة وقت إصدار مراجعة — بتترجع مع الرسمة. */
@Serializable
data class SdMetaSnapshot(
    val project: String, val building: String, val floor: String, val element: String,
    val number: String, val title: String, val revision: String, val drawingDate: String,
    val engineer: String, val notes: String
)

/** طلبات بتفتح نافذة في الواجهة. */
sealed interface SdRequest {
    data class EditLeg(val entityId: String, val kind: SegKind, val index: Int, val value: Double) : SdRequest
    data class EditDimension(val entityId: String, val value: Double) : SdRequest
    data class AddText(val at: Pt) : SdRequest
    data class EditDescription(val entityId: String) : SdRequest
    data class EditBend(val entityId: String, val index: Int, val value: Double) : SdRequest
    data object Settings : SdRequest
    data object ShapeLibrary : SdRequest
}

/**
 * ViewModel مساحة SD Bars — مستقل تماماً عن `MainViewModel` والأدوار.
 *
 * الرسمة ([doc]) immutable؛ أي تعديل = رسمة جديدة + لقطة في التراجع +
 * حفظ تلقائي بعد ثانية ونص من آخر تعديل. الـBBS ([rows]) **مشتق** من
 * الرسمة، فمستحيل يتأخر عنها.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SdBarsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).sdBarsDao()
    private val files = (app as CoreWallApp).filesManager
    private val history = SdHistory()

    val drawings: StateFlow<List<SdDrawingEntity>> = dao.observeDrawings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _meta = MutableStateFlow<SdDrawingEntity?>(null)
    val meta: StateFlow<SdDrawingEntity?> = _meta.asStateFlow()

    private val _doc = MutableStateFlow(SdDocument())
    val doc: StateFlow<SdDocument> = _doc.asStateFlow()

    val rows: StateFlow<List<BbsRow>> = combine(_doc, _meta) { d, m -> SdBbs.rows(d, m?.element ?: "") }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _query = MutableStateFlow(BbsQuery())
    val query: StateFlow<BbsQuery> = _query.asStateFlow()

    val visibleRows: StateFlow<List<BbsRow>> = combine(rows, _query) { r, q -> SdBbs.apply(r, q) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val summary: StateFlow<BbsSummary> = rows.map { SdBbs.summary(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SdBbs.summary(emptyList()))

    val revisions: StateFlow<List<SdRevisionEntity>> = _meta
        .map { it?.id ?: 0L }
        .flatMapLatest { id -> if (id == 0L) flowOf(emptyList()) else dao.observeRevisions(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selection = MutableStateFlow<String?>(null)
    val selection: StateFlow<String?> = _selection.asStateFlow()

    private val _tool = MutableStateFlow(SdTool.SELECT)
    val tool: StateFlow<SdTool> = _tool.asStateFlow()

    private val _grid = MutableStateFlow(true)
    val grid: StateFlow<Boolean> = _grid.asStateFlow()

    private val _snap = MutableStateFlow(true)
    val snap: StateFlow<Boolean> = _snap.asStateFlow()

    private val _layout = MutableStateFlow(SdLayout.FULL)
    val layout: StateFlow<SdLayout> = _layout.asStateFlow()

    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }
    fun toast(text: String) { _message.value = text }

    private val _request = MutableStateFlow<SdRequest?>(null)
    val request: StateFlow<SdRequest?> = _request.asStateFlow()
    fun request(r: SdRequest?) { _request.value = r }

    /** طلب "روح للكائن ده" من الجدول — اللوحة بتنفّذه وبتمسحه. */
    private val _focus = MutableStateFlow<String?>(null)
    val focus: StateFlow<String?> = _focus.asStateFlow()
    fun consumeFocus() { _focus.value = null }

    private val _fitRequest = MutableStateFlow(0)
    val fitRequest: StateFlow<Int> = _fitRequest.asStateFlow()
    fun requestFit() { _fitRequest.value++ }

    private val saveMutex = Mutex()
    private var autosaveJob: Job? = null
    private var lastEditKey: String? = null
    private var lastEditAt = 0L

    // مفيش فتح تلقائي: الشاشة بتبدأ بقايمة المشاريع، واللوحة بتتفتح لما تختارها.

    // ═══════════════════════════════════════ المشاريع (زي الحصر)

    /** مشروع جديد = أول لوحة فيه. المشروع نفسه هو حقل project في لوحاته. */
    fun createProject(name: String) {
        val n = name.trim().ifBlank { return }
        createDrawing(defaultMeta(0).copy(project = n, number = "SD-001"))
    }

    fun newDrawingIn(project: String) {
        val count = drawings.value.count { it.project == project }
        createDrawing(defaultMeta(count).copy(project = project))
    }

    fun renameProject(old: String, new: String) {
        val n = new.trim().ifBlank { return }
        viewModelScope.launch {
            saveNow()
            dao.drawings().filter { it.project == old }.forEach { dao.upsert(it.copy(project = n)) }
            _meta.value?.let { if (it.project == old) _meta.value = it.copy(project = n) }
        }
    }

    fun deleteProject(name: String) {
        viewModelScope.launch {
            val ids = dao.drawings().filter { it.project == name }.map { it.id }
            if (_meta.value?.id in ids) closeNow()
            ids.forEach { dao.deleteDrawing(it); dao.deleteRevisions(it) }
        }
    }

    /** رجوع لقايمة المشاريع — بيحفظ الأول. */
    fun closeDrawing() { viewModelScope.launch { saveNow(); closeNow() } }

    private fun closeNow() {
        autosaveJob?.cancel()
        _meta.value = null
        _doc.value = SdDocument()
        history.clear(); syncHistory()
        _selection.value = null
        _barEditor.value = null
        _multi.value = emptySet(); _multiMode.value = false
        _dirty.value = false
    }

    // ═══════════════════════════════════════ اختيار متعدد

    private val _multiMode = MutableStateFlow(false)
    val multiMode: StateFlow<Boolean> = _multiMode.asStateFlow()
    private val _multi = MutableStateFlow<Set<String>>(emptySet())
    val multi: StateFlow<Set<String>> = _multi.asStateFlow()

    fun setMultiMode(on: Boolean) {
        _multiMode.value = on
        if (on) {
            _multi.value = setOfNotNull(_selection.value?.takeIf { _doc.value.byId(it) != null })
            _selection.value = null
            _barEditor.value = null
        } else _multi.value = emptySet()
    }

    fun toggleMulti(id: String) {
        if (_doc.value.byId(id) == null) return
        _multi.value = if (id in _multi.value) _multi.value - id else _multi.value + id
    }

    fun selectAllBars() { _multi.value = _doc.value.entities.map { it.id }.toSet() }

    /** تحديد بمستطيل: كل اللي جوّه المستطيل بالكامل بيتضاف للمختار. */
    fun selectWindow(a: Pt, b: Pt) {
        val ids = SdHit.inside(_doc.value, a, b)
        if (ids.isEmpty()) { _message.value = "Nothing fully inside the box"; return }
        _multi.value = _multi.value + ids
    }

    fun clearMulti() { _multi.value = emptySet() }

    fun deleteMulti() {
        val ids = _multi.value
        if (ids.isEmpty()) return
        deleteEntities(ids)
        _multi.value = emptySet()
    }

    // ═══════════════════════════════════════ نسخ / عكس / تفريد (زي ASD)

    /**
     * نسخة بنفس العلامة — زي Copy في ASD: نفس التشكيل (Position)، والجدول
     * بيجمع العدد. بتتحط جنب الأصل وتتحدد عشان تسحبها لمكانها.
     */
    fun copyBar(id: String) {
        val e = _doc.value.byId(id) as? SdBarEntity ?: return
        val b = SdHit.bounds(e)
        val shift = Pt(b.width + maxOf(300.0, b.width * 0.15), 0.0)
        val c = SdBarEntity(SdIds.next("b"), e.bar.copy(origin = e.bar.origin + shift))
        edit { it.add(c) }
        _selection.value = c.id
        _focus.value = c.id
        _message.value = "Copied as ${e.bar.mark} — same mark, BBS adds the quantity"
    }

    /** نسخة بعلامة جديدة — تشكيل مستقل تقدر تغيّره من غير ما يأثر على الأصل. */
    fun duplicateAsNew(id: String) {
        val e = _doc.value.byId(id) as? SdBarEntity ?: return
        val b = SdHit.bounds(e)
        val mark = _doc.value.nextMark()
        val shift = Pt(b.width + maxOf(300.0, b.width * 0.15), 0.0)
        val c = SdBarEntity(SdIds.next("b"), e.bar.copy(origin = e.bar.origin + shift, mark = mark, detail = false))
        edit { it.add(c) }
        _selection.value = c.id
        _focus.value = c.id
        _message.value = "New mark $mark"
    }

    /** Mirror مكانه (يمين↔شمال أو فوق↔تحت). نفس التشكيل، نفس العلامة. */
    fun mirrorBar(id: String, leftRight: Boolean) {
        val e = _doc.value.byId(id) as? SdBarEntity ?: return
        edit { it.replace(SdTransform.mirrorBar(e, leftRight)) }
    }

    /**
     * تفريد: كل علامة بتترسم لوحدها تحت الرسم بأبعادها وعددها الكلي وطول
     * القص (زي Reinforcement elevation في ASD). [marks] null = كل العلامات.
     */
    fun detailBars(marks: Set<String>?) {
        val add = SdDetailing.create(_doc.value, marks) { SdIds.next("b") }
        if (add.isEmpty()) {
            _message.value = if (_doc.value.bars.any { !it.bar.detail }) "Already detailed" else "Draw a bar first"
            return
        }
        edit { d -> add.fold(d) { acc, e -> acc.add(e) } }
        _message.value = "Detailed ${add.size} mark(s) below the drawing"
    }

    fun setDisplay(d: SdDisplay) = edit { it.copy(display = d) }

    // ═══════════════════════════════════════ كانات ووصف

    /** كانة مستطيلة من سحب ركن لركن — خطاطيف 135° بطول BS 8666 الأدنى (10d، 70 مم على الأقل). */
    fun createStirrup(a: Pt, b: Pt) {
        val w = kotlin.math.abs(b.x - a.x); val h = kotlin.math.abs(b.y - a.y)
        if (w < 1 || h < 1) return
        val d = _barDiameter.value
        val hook = maxOf(10.0 * d, 70.0)
        val base = SdShapes.create(BarShape.RECT_STIRRUP, _doc.value.nextMark(), d, 1, Pt(minOf(a.x, b.x), minOf(a.y, b.y)))
        val bar = base.copy(
            legs = listOf(Leg(Math.round(w).toDouble()), Leg(Math.round(h).toDouble()), Leg(Math.round(w).toDouble()), Leg(Math.round(h).toDouble())),
            startHook = Hook(135.0, hook), endHook = Hook(135.0, hook),
            element = _meta.value?.element ?: ""
        )
        val e = SdBarEntity(SdIds.next("b"), bar)
        edit { it.add(e) }
        _selection.value = e.id
        _barEditor.value = e.id
        _tool.value = SdTool.SELECT
    }

    // ═══════════════════════════════════════ البلاطات والتوزيع (Rebar set)

    /** حدود بلاطة أو فتحة من سحب ركن لركن. البلاطة الجديدة بتفتح نافذة التسليح. */
    fun createSlab(a: Pt, b: Pt, opening: Boolean) {
        val x0 = minOf(a.x, b.x); val x1 = maxOf(a.x, b.x)
        val y0 = minOf(a.y, b.y); val y1 = maxOf(a.y, b.y)
        if (x1 - x0 < 50 || y1 - y0 < 50) return
        val disp = _doc.value.display
        val n = _doc.value.entities.count { (it as? SdPolyline)?.slab?.kind == SlabKind.SLAB } + 1
        val info = SlabInfo(
            kind = if (opening) SlabKind.OPENING else SlabKind.SLAB,
            name = if (opening) "Opening" else "S$n",
            thickness = disp.slabThickness, cover = disp.slabCover
        )
        fun r(v: Double) = Math.round(v / 10.0) * 10.0
        val pts = listOf(Pt(r(x0), r(y0)), Pt(r(x1), r(y0)), Pt(r(x1), r(y1)), Pt(r(x0), r(y1)))
        val e = SdPolyline(SdIds.next("s"), pts, closed = true, slab = info)
        edit { it.add(e) }
        _selection.value = e.id
        _tool.value = SdTool.SELECT
        if (!opening) _slabDialog.value = e.id
    }

    private val _slabDialog = MutableStateFlow<String?>(null)
    /** بلاطة مفتوح لها نافذة "تسليح البلاطة". */
    val slabDialog: StateFlow<String?> = _slabDialog
    fun openSlabDialog(id: String?) { _slabDialog.value = id }

    fun updateSlab(id: String, info: SlabInfo, width: Double?, height: Double?) {
        val e = _doc.value.byId(id) as? SdPolyline ?: return
        var pts = e.points
        if (width != null && height != null && width > 0 && height > 0 && pts.size == 4) {
            val b = Bounds.of(pts)
            pts = listOf(Pt(b.minX, b.minY), Pt(b.minX + width, b.minY), Pt(b.minX + width, b.minY + height), Pt(b.minX, b.minY + height))
        }
        edit { it.replace(e.copy(slab = info, points = pts)) }
    }

    /** طبقة تسليح بلاطة واحدة (اتجاه + طبقة + قطر + تباعد) — سيخ بتوزيع. */
    data class SlabLayerSpec(val alongX: Boolean, val layer: SlabLayer, val diameter: Int, val spacing: Double)

    fun reinforceSlab(id: String, specs: List<SlabLayerSpec>, ends: SlabBarEnds, presentation: Presentation): Int {
        val slab = _doc.value.byId(id) as? SdPolyline ?: return 0
        val info = slab.slab ?: return 0
        var doc = _doc.value
        var made = 0
        var last: String? = null
        for (sp in specs) {
            val bar = SdSlabs.generate(slab, info, sp.alongX, sp.layer, sp.diameter, sp.spacing, ends, presentation, doc.nextMark())
                ?: continue
            val e = SdBarEntity(SdIds.next("b"), bar.copy(element = info.name))
            doc = doc.add(e); made++; last = e.id
        }
        if (made > 0) {
            edit { doc }
            _selection.value = last
        }
        return made
    }

    /** توزيع (Rebar set) على سيخ موجود أو تعديله؛ null = يرجع سيخ واحد. */
    fun setBarSet(id: String, set: BarSet?) {
        updateBar(id) { b ->
            if (set == null) b.copy(set = null)
            else SdBarSets.normalize(b.copy(set = set))
        }
    }

    fun rotateBarBy(id: String, deg: Double) {
        val e = _doc.value.byId(id) as? SdBarEntity ?: return
        edit { it.replace(SdTransform.rotateBar(e, deg)) }
    }

    /** تحريك سيخ بإحداثيات (dx, dy) بالمليمتر. */
    fun moveBarBy(id: String, dx: Double, dy: Double) {
        val e = _doc.value.byId(id) as? SdBarEntity ?: return
        edit { it.replace(e.copy(bar = e.bar.copy(origin = e.bar.origin + Pt(dx, dy)))) }
    }

    fun updateDescription(id: String, quantity: Int, spacing: Double?, custom: String?) {
        updateBar(id) {
            it.copy(
                quantity = quantity.coerceAtLeast(1), spacing = spacing,
                description = custom?.trim()?.takeIf { s -> s.isNotEmpty() }
            )
        }
    }

    // ═══════════════════════════════════════ تصدير أسياخ مختارة

    fun exportBars(ids: Collection<String>, pdf: Boolean, onDone: (File?) -> Unit) {
        val m = _meta.value
        val doc = _doc.value
        val list = doc.entities.filter { it.id in ids }
        if (list.isEmpty()) { _message.value = "Select something to export"; onDone(null); return }
        val bars = list.filterIsInstance<SdBarEntity>()
        viewModelScope.launch {
            val res = withContext(Dispatchers.Default) {
                runCatching {
                    val name = safeName(m?.number ?: "SD") + "-" +
                        (if (list.size == 1 && bars.size == 1) safeName(bars[0].bar.mark) else "${list.size}items") +
                        if (pdf) ".pdf" else ".png"
                    val f = File(exportDir(), name)
                    val title = listOfNotNull(m?.project?.ifBlank { null }, m?.number, m?.element?.ifBlank { null }).joinToString(" · ")
                    val job = SdBarExporter.Job(list, doc.standard, doc.display, doc.quantityByMark(), title)
                    if (pdf) SdBarExporter.exportPdf(job, f) else SdBarExporter.exportPng(job, f)
                }
            }
            res.onFailure { _message.value = "Export failed: ${it.message ?: it::class.java.simpleName}" }
            onDone(res.getOrNull())
        }
    }

    // ═══════════════════════════════════════ الأدوات والعرض

    fun setTool(t: SdTool) { _tool.value = t }

    /** قطر السيخ اللي أداة "رسم سيخ" بترسم بيه. */
    private val _barDiameter = MutableStateFlow(12)
    val barDiameter: StateFlow<Int> = _barDiameter.asStateFlow()
    fun setBarDiameter(d: Int) { _barDiameter.value = d }

    /** محرّر الأبعاد تحت اللوحة (زي ASD): بيتفتح بعد رسم السيخ أو من "Edit". */
    private val _barEditor = MutableStateFlow<String?>(null)
    val barEditor: StateFlow<String?> = _barEditor.asStateFlow()
    fun openBarEditor(id: String?) { _barEditor.value = id; if (id != null) _selection.value = id }

    /**
     * سيخ من النقط المرسومة بأداة "رسم سيخ". المقفول (كانة) بيرجع لأول نقطة.
     * بعد الإنشاء محرّر الأبعاد بيتفتح عشان المهندس يكتب الأرقام الحقيقية.
     */
    /** شكل طرفي السيخ اللي هيترسم: null = من غير، جنش أو تكسيح. */
    private val _startEnd = MutableStateFlow<HookType?>(null)
    val startEnd: StateFlow<HookType?> = _startEnd.asStateFlow()
    private val _finishEnd = MutableStateFlow<HookType?>(HookType.HOOK)
    val finishEnd: StateFlow<HookType?> = _finishEnd.asStateFlow()
    fun setEnds(start: HookType?, finish: HookType?) { _startEnd.value = start; _finishEnd.value = finish }

    fun createBarFromPoints(points: List<Pt>, closed: Boolean) {
        val pts = if (closed && points.size >= 3) points + points.first() else points
        val d = _doc.value
        val dia = _barDiameter.value
        var bar = SdShapes.fromPolyline(pts, d.nextMark(), dia, 1) ?: return
        if (!closed) {
            fun end(t: HookType?) = when (t) {
                null -> null
                HookType.HOOK -> Hook.defaultHook(dia)
                HookType.CRANK -> Hook.defaultCrank(dia)
            }
            bar = bar.copy(startHook = end(_startEnd.value), endHook = end(_finishEnd.value))
        }
        val e = SdBarEntity(SdIds.next("b"), bar.copy(element = _meta.value?.element ?: ""))
        edit { it.add(e) }
        _selection.value = e.id
        _barEditor.value = e.id
        _tool.value = SdTool.SELECT
    }

    /** تعديل زاوية ثنية — بيحتفظ باتجاهها (يمين/شمال) لو الرقم اتكتب موجب. */
    fun applyBendEdit(id: String, index: Int, value: Double) {
        updateBar(id) { b ->
            val old = b.bends.getOrNull(index) ?: return@updateBar b
            val v = if (value > 0 && old < 0) -value else value
            SdShapes.setBend(b, index, v.coerceIn(-180.0, 180.0))
        }
    }
    fun toggleGrid() { _grid.value = !_grid.value }
    fun toggleSnap() { _snap.value = !_snap.value }
    fun setLayout(l: SdLayout) { _layout.value = l }
    fun select(id: String?) { _selection.value = id }
    fun focusEntity(id: String) { _selection.value = id; _focus.value = id }
    fun setQuery(transform: (BbsQuery) -> BbsQuery) { _query.value = transform(_query.value) }

    // ═══════════════════════════════════════ التعديل والتراجع

    /**
     * تعديل الرسمة. [coalesceKey]: تعديلات متتالية بنفس المفتاح خلال ثانيتين
     * (كتابة رقم حرف بحرف) بتبقى خطوة تراجع واحدة.
     */
    fun edit(coalesceKey: String? = null, transform: (SdDocument) -> SdDocument) {
        val before = _doc.value
        val after = transform(before)
        if (after == before) return
        val now = System.currentTimeMillis()
        val merge = coalesceKey != null && coalesceKey == lastEditKey && now - lastEditAt < 2000
        if (!merge) history.record(before)
        lastEditKey = coalesceKey
        lastEditAt = now
        apply(after)
    }

    /** بداية سحب: لقطة تراجع واحدة للسحبة كلها. */
    fun checkpoint() {
        history.record(_doc.value)
        lastEditKey = null
        syncHistory()
    }

    /** تحديث أثناء السحب من غير لقطات جديدة. */
    fun live(transform: (SdDocument) -> SdDocument) = apply(transform(_doc.value))

    private fun apply(d: SdDocument) {
        _doc.value = d
        if (_selection.value != null && d.byId(_selection.value!!) == null) _selection.value = null
        syncHistory()
        markDirty()
    }

    fun undo() { history.undo(_doc.value)?.let { lastEditKey = null; apply(it) } }
    fun redo() { history.redo(_doc.value)?.let { lastEditKey = null; apply(it) } }

    private fun syncHistory() {
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
    }

    fun addEntity(e: SdEntity, select: Boolean = true) {
        edit { it.add(e) }
        if (select) _selection.value = e.id
    }

    fun deleteEntities(ids: Set<String>) {
        if (ids.isEmpty()) return
        edit { it.remove(ids) }
    }

    fun deleteSelected() { _selection.value?.let { deleteEntities(setOf(it)) } }

    fun duplicateSelected() {
        val id = _selection.value ?: return
        val e = _doc.value.byId(id) ?: return
        val shift = Pt(200.0, -200.0)
        val copy = when (val moved = SdTransform.move(e, shift)) {
            is SdBarEntity -> moved.copy(id = SdIds.next("b"), bar = moved.bar.copy(mark = _doc.value.nextMark()))
            is SdLine -> moved.copy(id = SdIds.next())
            is SdPolyline -> moved.copy(id = SdIds.next())
            is SdRect -> moved.copy(id = SdIds.next())
            is SdCircle -> moved.copy(id = SdIds.next())
            is SdArc -> moved.copy(id = SdIds.next())
            is SdFreehand -> moved.copy(id = SdIds.next())
            is SdText -> moved.copy(id = SdIds.next())
            is SdArrow -> moved.copy(id = SdIds.next())
            is SdDimension -> moved.copy(id = SdIds.next(), targetId = null)
        }
        addEntity(copy)
    }

    fun updateEntity(id: String, coalesceKey: String? = null, transform: (SdEntity) -> SdEntity) {
        edit(coalesceKey) { d -> d.byId(id)?.let { d.replace(transform(it)) } ?: d }
    }

    fun updateBar(id: String, coalesceKey: String? = null, transform: (SdBar) -> SdBar) {
        updateEntity(id, coalesceKey) { e -> if (e is SdBarEntity) e.copy(bar = transform(e.bar)) else e }
    }

    fun setStandard(s: SdStandard) = edit { it.copy(standard = s) }

    /** سيخ جديد من المكتبة في منتصف الشاشة. */
    fun addBar(bar: SdBar) {
        val e = SdBarEntity(SdIds.next("b"), bar)
        addEntity(e)
        _focus.value = e.id
    }

    /**
     * رسم يدوي ← سيخ تسليح. الكائن الأصلي بيتشال والسيخ بياخد مكانه بنفس
     * الهندسة، وبيتحدد عشان المهندس يكتب الأبعاد الحقيقية على طول.
     */
    fun convertToBar(id: String, diameter: Int = 12, quantity: Int = 1) {
        val d = _doc.value
        val e = d.byId(id) ?: return
        val mark = d.nextMark()
        val bar: SdBar? = when (e) {
            is SdLine -> SdShapes.fromPolyline(listOf(e.a, e.b), mark, diameter, quantity)
            is SdPolyline -> SdShapes.fromPolyline(
                if (e.closed) e.points + e.points.first() else e.points, mark, diameter, quantity
            )
            is SdFreehand -> SdShapes.fromPolyline(
                SdTransform.simplify(e.points, 25.0), mark, diameter, quantity
            )
            is SdArc -> SdShapes.fromArc(e, mark, diameter, quantity)
            is SdRect -> {
                val w = kotlin.math.abs(e.b.x - e.a.x); val h = kotlin.math.abs(e.b.y - e.a.y)
                SdShapes.create(BarShape.RECT_STIRRUP, mark, diameter, quantity,
                    Pt(minOf(e.a.x, e.b.x), minOf(e.a.y, e.b.y))).let {
                    SdShapes.setLeg(SdShapes.setLeg(it, 0, Math.round(w).toDouble()), 1, Math.round(h).toDouble())
                }
            }
            is SdCircle -> SdShapes.create(BarShape.CIRCULAR, mark, diameter, quantity, e.c)
                .copy(circleDiameter = Math.round(e.r * 2).toDouble())
            else -> null
        }
        if (bar == null) {
            _message.value = "This object can't become a bar"
            return
        }
        val element = _meta.value?.element ?: ""
        val be = SdBarEntity(SdIds.next("b"), bar.copy(element = element))
        edit { it.copy(entities = it.entities.map { x -> if (x.id == id) be else x }) }
        _selection.value = be.id
    }

    /** تعديل رقم بُعد من على اللوحة. */
    fun applyLegEdit(req: SdRequest.EditLeg, value: Double) {
        if (value <= 0) return
        updateBar(req.entityId) { b ->
            when (req.kind) {
                SegKind.LEG -> SdShapes.setLeg(b, req.index, value)
                SegKind.START_HOOK -> b.copy(startHook = b.startHook?.let { if (req.index == 1) it.copy(offset = value) else it.copy(length = value) })
                SegKind.END_HOOK -> b.copy(endHook = b.endHook?.let { if (req.index == 1) it.copy(offset = value) else it.copy(length = value) })
                SegKind.DIAMETER -> b.copy(circleDiameter = value)
            }
        }
    }

    fun applyDimensionEdit(id: String, value: Double) {
        val dim = _doc.value.byId(id) as? SdDimension ?: return
        edit { SdTransform.setDimensionValue(it, dim, value) }
    }

    // ═══════════════════════════════════════ اللوحات (Drawings)

    private fun today(): String = java.time.LocalDate.now().toString()

    private fun defaultMeta(count: Int) = SdDrawingEntity(
        number = "SD-" + (count + 1).toString().padStart(3, '0'),
        title = "Reinforcement shop drawing",
        revision = "0",
        drawingDate = today(),
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
    )

    fun newDrawingTemplate(): SdDrawingEntity {
        val cur = _meta.value
        return defaultMeta(drawings.value.size).copy(
            project = cur?.project ?: "", building = cur?.building ?: "",
            floor = cur?.floor ?: "", engineer = cur?.engineer ?: ""
        )
    }

    private fun load(d: SdDrawingEntity) {
        val parsed = SdJson.decode(d.documentJson)
        if (parsed == null) {
            // ملف تالف: مانكتبش فوقه بحاجة فاضية — بنفتحه للقراية بس كرسمة
            // فاضية، والحفظ التلقائي مش هيشتغل لحد أول تعديل حقيقي.
            _message.value = "Drawing ${d.number} could not be read; it was not overwritten."
        }
        _meta.value = d
        _doc.value = parsed ?: SdDocument()
        history.clear()
        syncHistory()
        _selection.value = null
        _dirty.value = false
        _fitRequest.value++
    }

    fun createDrawing(meta: SdDrawingEntity, doc: SdDocument = SdDocument()) {
        viewModelScope.launch {
            saveNow()
            val now = System.currentTimeMillis()
            val m = meta.copy(id = 0, documentJson = SdJson.encode(doc), createdAt = now, updatedAt = now)
            val id = dao.upsert(m)
            load(m.copy(id = id))
        }
    }

    fun openDrawing(id: Long) {
        if (id == _meta.value?.id) return
        viewModelScope.launch {
            saveNow()
            dao.drawing(id)?.let(::load)
        }
    }

    fun updateMeta(m: SdDrawingEntity) {
        _meta.value = m
        markDirty()
    }

    /** حفظ باسم: نسخة جديدة بالرقم والعنوان الجديدين، والشغل بيكمّل عليها. */
    fun saveAs(number: String, title: String) {
        val cur = _meta.value ?: return
        createDrawing(cur.copy(number = number, title = title, revision = "0", drawingDate = today()), _doc.value)
    }

    fun duplicateDrawing(id: Long) {
        viewModelScope.launch {
            saveNow()
            val d = dao.drawing(id) ?: return@launch
            val now = System.currentTimeMillis()
            dao.upsert(d.copy(id = 0, number = d.number + "-COPY", createdAt = now, updatedAt = now))
            _message.value = "Duplicated ${d.number}"
        }
    }

    fun renameDrawing(id: Long, number: String, title: String) {
        if (id == _meta.value?.id) {
            updateMeta(_meta.value!!.copy(number = number, title = title))
            return
        }
        viewModelScope.launch {
            dao.drawing(id)?.let { dao.upsert(it.copy(number = number, title = title, updatedAt = System.currentTimeMillis())) }
        }
    }

    fun deleteDrawing(id: Long) {
        viewModelScope.launch {
            dao.deleteDrawing(id)
            dao.deleteRevisions(id)
            if (id == _meta.value?.id) {
                autosaveJob?.cancel()
                _dirty.value = false
                val next = dao.drawings().firstOrNull()
                closeNow()
            }
        }
    }

    /**
     * إصدار مراجعة: لقطة من الرسمة الحالية ببياناتها تتحفظ، ورقم المراجعة
     * بيتغيّر. اللقطة مابتتعدّلش بعد كده.
     */
    fun issueRevision(revision: String, note: String) {
        val m = _meta.value ?: return
        val updated = m.copy(revision = revision, drawingDate = today())
        _meta.value = updated
        viewModelScope.launch {
            saveNow()
            dao.insertRevision(
                SdRevisionEntity(
                    drawingId = updated.id, revision = revision, note = note,
                    documentJson = SdJson.encode(_doc.value),
                    metaJson = metaJson.encodeToString(SdMetaSnapshot.serializer(), snapshotOf(updated)),
                    createdAt = System.currentTimeMillis()
                )
            )
            _message.value = "Revision $revision issued"
        }
    }

    /** رجوع لمراجعة قديمة — قابل للتراجع زي أي تعديل. */
    fun restoreRevision(r: SdRevisionEntity) {
        val d = SdJson.decode(r.documentJson) ?: run { _message.value = "Revision data is unreadable"; return }
        edit { d }
        _message.value = "Restored revision ${r.revision} (undo to go back)"
        _fitRequest.value++
    }

    private val metaJson = Json { ignoreUnknownKeys = true }

    private fun snapshotOf(m: SdDrawingEntity) = SdMetaSnapshot(
        m.project, m.building, m.floor, m.element, m.number, m.title, m.revision,
        m.drawingDate, m.engineer, m.notes
    )

    // ═══════════════════════════════════════ الحفظ

    private fun markDirty() {
        _dirty.value = true
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(1500)
            saveNow()
        }
    }

    suspend fun saveNow() {
        val m = _meta.value ?: return
        if (!_dirty.value) return
        saveMutex.withLock {
            val now = System.currentTimeMillis()
            val json = withContext(Dispatchers.Default) { SdJson.encode(_doc.value) }
            val saved = m.copy(documentJson = json, updatedAt = now)
            withContext(Dispatchers.IO) { dao.upsert(saved) }
            if (_meta.value?.id == m.id) _meta.value = saved
            _dirty.value = false
        }
    }

    fun save() {
        viewModelScope.launch { saveNow(); _message.value = "Saved" }
    }

    /**
     * الخروج من الشاشة أو إغلاق التطبيق: الحفظ بيكمّل في نطاق عايش مع
     * العملية، مش مع الـViewModel — مايتلغيش في نص الكتابة.
     */
    fun flush() {
        if (!_dirty.value) return
        autosaveJob?.cancel()
        ProcessScope.launch { saveNow() }
    }

    override fun onCleared() {
        flush()
        super.onCleared()
    }

    // ═══════════════════════════════════════ التصدير

    private fun exportDir(): File =
        File(getApplication<Application>().filesDir, "sd-bars/exports").apply { mkdirs() }

    private fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9._-]+"), "_").ifBlank { "drawing" }

    fun exportPdf(spec: SheetSpec, onDone: (SdPdfExporter.Result?) -> Unit) {
        val m = _meta.value ?: return
        val d = _doc.value
        val r = rows.value
        val revs = revisions.value
        viewModelScope.launch {
            saveNow()
            val res = withContext(Dispatchers.Default) {
                runCatching {
                    val f = File(exportDir(), "${safeName(m.number)}-rev${safeName(m.revision)}.pdf")
                    SdPdfExporter.export(d, m, r, revs, spec, f)
                }
            }
            res.onFailure { _message.value = "PDF failed: ${it.message ?: it::class.java.simpleName}" }
            onDone(res.getOrNull())
        }
    }

    fun exportExcel(onDone: (File?) -> Unit) {
        val m = _meta.value ?: return
        val r = rows.value
        viewModelScope.launch {
            saveNow()
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(exportDir(), "${safeName(m.number)}-BBS.xlsx")
                    f.outputStream().use {
                        SdXlsx.write(
                            r, SdXlsx.Meta(
                                m.project, m.building, m.floor, m.element, m.number,
                                m.revision, m.drawingDate, m.engineer
                            ), it
                        )
                    }
                    f
                }
            }
            res.onFailure { _message.value = "Excel failed: ${it.message ?: it::class.java.simpleName}" }
            onDone(res.getOrNull())
        }
    }

    fun share(file: File) {
        files.shareChecked(file)?.let { _message.value = "Share failed: $it" }
    }

    companion object {
        /** نطاق بيعيش مع العملية — للحفظ الأخير بس. */
        private val ProcessScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
