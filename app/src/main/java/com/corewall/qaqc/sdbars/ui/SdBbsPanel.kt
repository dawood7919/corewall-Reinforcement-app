package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.engine.*

enum class BbsPanelState { EXPANDED, COLLAPSED, HIDDEN }

private data class Col(val title: String, val width: Dp, val sort: BbsSort?)

private val COLS = listOf(
    Col("No.", 44.dp, BbsSort.NO),
    Col("Mark", 64.dp, BbsSort.MARK),
    Col("Shape", 96.dp, null),
    Col("Ø", 50.dp, BbsSort.DIAMETER),
    Col("Dimensions (mm)", 200.dp, null),
    Col("Qty", 52.dp, BbsSort.QUANTITY),
    Col("Cut L (mm)", 84.dp, BbsSort.CUTTING),
    Col("Total L (m)", 84.dp, null),
    Col("kg/m", 64.dp, null),
    Col("Total kg", 84.dp, BbsSort.WEIGHT),
    Col("", 48.dp, null)
)

/**
 * لوحة جدول التسليح تحت اللوحة. الارتفاع بيتغيّر بالسحب من المقبض،
 * وفيها: تصغير (شريط الإجماليات بس)، تكبير، إخفاء.
 */
@Composable
fun SdBbsPanel(
    sd: SdBarsViewModel,
    state: BbsPanelState,
    onState: (BbsPanelState) -> Unit,
    height: Dp,
    onHeight: (Dp) -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier
) {
    val summary by sd.summary.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    // المقبض بيقرا القيم الحالية — مش اللي كانت وقت بدء الإيماءة.
    val curHeight by rememberUpdatedState(height)
    val curState by rememberUpdatedState(state)
    val curOnHeight by rememberUpdatedState(onHeight)
    Column(modifier.fillMaxWidth().background(Color.White)) {
        // المقبض + شريط الإجماليات (ظاهر دايماً طالما اللوحة مش مخفية)
        Row(
            Modifier
                .fillMaxWidth()
                .background(SdColors.toolbarHigh)
                .pointerInput(maxHeight) {
                    detectVerticalDragGestures { change, dy ->
                        change.consume()
                        if (curState == BbsPanelState.EXPANDED) {
                            val nh = (curHeight - with(density) { dy.toDp() }).coerceIn(120.dp, maxHeight)
                            curOnHeight(nh)
                        }
                    }
                }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.TableRows, null, tint = SdColors.toolbarText, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("BBS", color = SdColors.toolbarText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.width(10.dp))
            SummaryText(summary, Modifier.weight(1f))
            IconButton(onClick = {
                onState(if (state == BbsPanelState.EXPANDED) BbsPanelState.COLLAPSED else BbsPanelState.EXPANDED)
            }) {
                Icon(
                    if (state == BbsPanelState.EXPANDED) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    if (state == BbsPanelState.EXPANDED) "Collapse BBS" else "Expand BBS",
                    tint = SdColors.toolbarText
                )
            }
            IconButton(onClick = { onState(BbsPanelState.HIDDEN) }) {
                Icon(Icons.Filled.Close, "Hide BBS", tint = SdColors.toolbarText)
            }
        }
        if (state == BbsPanelState.EXPANDED) {
            Column(Modifier.height(height)) { BbsTable(sd) }
        }
    }
}

@Composable
private fun SummaryText(s: BbsSummary, modifier: Modifier) {
    val dist = s.weightByDiameter.entries.sortedBy { it.key }
        .joinToString("  ") { "T${it.key}: ${"%.1f".format(it.value)}" }
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${s.rows} rows · ${s.totalQuantity} bars · ${"%.2f".format(s.totalLengthM)} m · ",
            color = SdColors.toolbarText, fontSize = 12.sp, maxLines = 1
        )
        Text("${"%.2f".format(s.totalWeight)} kg", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        if (dist.isNotEmpty()) Text("   $dist", color = SdColors.toolbarMuted, fontSize = 12.sp, maxLines = 1)
        if (s.incomplete > 0) Text(
            "   ⚠ ${s.incomplete} incomplete (excluded)", color = Color(0xFFFFB74D), fontSize = 12.sp, maxLines = 1
        )
    }
}

@Composable
private fun BbsTable(sd: SdBarsViewModel) {
    val rows by sd.visibleRows.collectAsStateWithLifecycle()
    val all by sd.rows.collectAsStateWithLifecycle()
    val q by sd.query.collectAsStateWithLifecycle()
    val selection by sd.selection.collectAsStateWithLifecycle()
    val diameters = remember(all) { all.map { it.diameter }.distinct().sorted() }

    // أدوات الجدول
    Row(
        Modifier.fillMaxWidth().background(SdColors.panel).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = q.search,
            onValueChange = { t -> sd.setQuery { it.copy(search = t) } },
            placeholder = { Text("Search mark", fontSize = 12.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(18.dp)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(170.dp).heightIn(min = 48.dp)
        )
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            SdChip("All Ø", q.diameter == null, { sd.setQuery { it.copy(diameter = null) } })
            diameters.forEach { d ->
                Spacer(Modifier.width(4.dp))
                SdChip("T$d", q.diameter == d, { sd.setQuery { it.copy(diameter = if (it.diameter == d) null else d) } })
            }
            Spacer(Modifier.width(8.dp))
            SdChip("Group similar", q.groupSimilar, { sd.setQuery { it.copy(groupSimilar = !it.groupSimilar) } })
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = { sd.request(SdRequest.ShapeLibrary) }) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text(" Add bar")
            }
        }
    }

    val hScroll = rememberScrollState()
    val tableWidth = COLS.fold(0.dp) { acc, c -> acc + c.width }
    Column(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
        // رأس الجدول — الضغط بيرتّب
        Row(Modifier.width(tableWidth).background(SdColors.toolbar)) {
            COLS.forEach { c ->
                val active = c.sort != null && q.sort == c.sort
                Row(
                    Modifier
                        .width(c.width)
                        .heightIn(min = 36.dp)
                        .clickable(enabled = c.sort != null) {
                            sd.setQuery { it.copy(sort = c.sort!!, ascending = if (it.sort == c.sort) !it.ascending else true) }
                        }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(c.title, color = SdColors.toolbarText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (active) Icon(
                        if (q.ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, null,
                        tint = SdColors.toolbarText, modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        if (rows.isEmpty()) {
            Text(
                if (all.isEmpty()) "No bars yet. Use the Shape Library or draw and convert a line to a bar."
                else "No rows match the filter.",
                color = SdColors.textMuted, fontSize = 13.sp, modifier = Modifier.padding(12.dp)
            )
        }
        LazyColumn(Modifier.width(tableWidth).weight(1f)) {
            items(rows, key = { it.entityIds.joinToString(",") }) { r ->
                val selected = selection != null && selection in r.entityIds
                BbsRowView(r, selected,
                    onClick = { sd.focusEntity(r.entityIds.first()) },
                    onDelete = { sd.deleteEntities(r.entityIds.toSet()) })
            }
        }
    }
}

@Composable
private fun BbsRowView(r: BbsRow, selected: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val bg = when {
        selected -> SdColors.rowSelected
        r.status == CutStatus.INCOMPLETE -> Color(0xFFFFEBEE)
        r.no % 2 == 0 -> Color(0xFFF7F9FC)
        else -> Color.White
    }
    Row(
        Modifier.background(bg).clickable(onClick = onClick).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        fun f2(v: Double?) = v?.let { "%.2f".format(it) } ?: "—"
        val cells = listOf(
            r.no.toString(), r.mark, "${r.shape.code} ${r.shape.label}", "T${r.diameter}", r.dimensions,
            r.quantity.toString(),
            r.cuttingLength?.let { SdCutting.fmt(it) } ?: "MISSING",
            f2(r.totalLengthM), "%.3f".format(r.unitWeight), f2(r.totalWeight)
        )
        cells.forEachIndexed { i, t ->
            val missing = i == 6 && r.cuttingLength == null
            Text(
                t + if (i == 6 && r.status == CutStatus.OVERRIDDEN) " ⚠" else "",
                modifier = Modifier.width(COLS[i].width).padding(horizontal = 4.dp),
                fontSize = 12.sp,
                fontFamily = if (i >= 5 || i == 0) FontFamily.Monospace else FontFamily.Default,
                fontWeight = if (i == 1) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    missing -> SdColors.error
                    i == 6 && r.status == CutStatus.OVERRIDDEN -> SdColors.warn
                    else -> SdColors.text
                },
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.width(COLS.last().width)) {
            Icon(Icons.Filled.Delete, "Delete row", tint = SdColors.textMuted, modifier = Modifier.size(18.dp))
        }
    }
    HorizontalDivider(color = SdColors.panelLine, thickness = 0.5.dp)
}

