package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corewall.qaqc.sdbars.engine.*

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
    Col("", 48.dp, null),
    Col("", 48.dp, null)
)

/**
 * تبويب جدول التسليح — شاشة كاملة لوحدها، مش لوحة فوق الرسم.
 * الضغط على صف بيرجع للرسم ويحدّد السيخ؛ القلم بيفتح خصائصه.
 */
@Composable
fun SdBbsTab(sd: SdBarsViewModel, onShow: (String) -> Unit, onEdit: (String) -> Unit, modifier: Modifier = Modifier) {
    val summary by sd.summary.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize().background(SdColors.panel)) {
        SummaryCards(summary)
        BbsTable(sd, onShow, onEdit)
    }
}

@Composable
private fun SummaryCards(s: BbsSummary) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Total weight", fx(s.totalWeight, 2), "kg", Modifier.weight(1.2f), strong = true)
            StatCard("Total length", fx(s.totalLengthM, 2), "m", Modifier.weight(1f))
            StatCard("Bars", s.totalQuantity.toString(), "${s.rows} marks", Modifier.weight(1f))
        }
        if (s.weightByDiameter.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                s.weightByDiameter.entries.sortedBy { it.key }.forEach { (d, w) ->
                    Text(
                        "T$d  ${fx(w, 1)} kg",
                        fontSize = 12.sp, color = SdColors.text, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.background(Color.White, RoundedCornerShape(12.dp))
                            .border(1.dp, SdColors.panelLine, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
        if (s.incomplete > 0) Text(
            "⚠ ${s.incomplete} row(s) have missing data and are not counted in the totals.",
            color = SdColors.error, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, unit: String, modifier: Modifier, strong: Boolean = false) {
    Column(
        modifier
            .background(if (strong) SdColors.toolbar else Color.White, RoundedCornerShape(12.dp))
            .border(1.dp, if (strong) SdColors.toolbar else SdColors.panelLine, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(label, fontSize = 11.sp, color = if (strong) SdColors.toolbarMuted else SdColors.textMuted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = if (strong) Color.White else SdColors.text, fontFamily = FontFamily.Monospace, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(unit, fontSize = 11.sp, color = if (strong) SdColors.toolbarMuted else SdColors.textMuted, maxLines = 1)
        }
    }
}

@Composable
private fun ColumnScope.BbsTable(sd: SdBarsViewModel, onShow: (String) -> Unit, onEdit: (String) -> Unit) {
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
    Column(Modifier.weight(1f).fillMaxWidth().horizontalScroll(hScroll)) {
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
                    onClick = { onShow(r.entityIds.first()) },
                    onEdit = { onEdit(r.entityIds.first()) },
                    onDelete = { sd.deleteEntities(r.entityIds.toSet()) })
            }
        }
    }
}

@Composable
private fun BbsRowView(r: BbsRow, selected: Boolean, onClick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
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
        fun f2(v: Double?) = v?.let { fx(it, 2) } ?: "—"
        val cells = listOf(
            r.no.toString(), r.mark, "${r.shape.code} ${r.shape.label}", "T${r.diameter}", r.dimensions,
            r.quantity.toString(),
            r.cuttingLength?.let { SdCutting.fmt(it) } ?: "MISSING",
            f2(r.totalLengthM), fx(r.unitWeight, 3), f2(r.totalWeight)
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
        IconButton(onClick = onEdit, modifier = Modifier.width(COLS.last().width)) {
            Icon(Icons.Filled.Edit, "Edit bar", tint = SdColors.toolActive, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onDelete, modifier = Modifier.width(COLS.last().width)) {
            Icon(Icons.Filled.Delete, "Delete row", tint = SdColors.textMuted, modifier = Modifier.size(18.dp))
        }
    }
    HorizontalDivider(color = SdColors.panelLine, thickness = 0.5.dp)
}

